package com.example.vevyl.ai.processor

import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.AIExecutionPlan
import com.example.vevyl.ai.planner.AIPlanExecutor
import com.example.vevyl.ai.planner.AIPlanParser
import com.example.vevyl.ai.planner.AlternativeOption
import com.example.vevyl.ai.planner.ExecutedStepTrace
import com.example.vevyl.ai.planner.PlanStep
import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.presentation.common.CurrencyFormatter
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class AIResponse(
    val replyText: String,
    val transactionProposal: ParsedTransactionProposal? = null,
    val pendingProposals: List<ParsedTransactionProposal> = emptyList(),
    val planGoal: String? = null,
    val executedSteps: List<ExecutedStepTrace> = emptyList(),
    val executedTransaction: Transaction? = null,
    val executedTransactions: List<Transaction> = emptyList(),
    val alternativeOptions: List<AlternativeOption> = emptyList()
)

class AIProcessor(
    private val toolRegistry: FinancialToolRegistry,
    private val llmEngine: LocalLLMEngine? = null
) {

    private val planExecutor = AIPlanExecutor(toolRegistry)

    suspend fun processQuery(userInput: String): AIResponse {
        val normalizedInput = PromptFormatter.normalizeIndonesianCurrencyShorthand(userInput)
        val summary = toolRegistry.getFinancialSummaryForCurrentMonth()
        val categoryExpenses = toolRegistry.getExpensesByCategoryCurrentMonth()
        val wallets = toolRegistry.getWalletBalances()
        val budgets = toolRegistry.getBudgetStatusCurrentMonth()
        val expenseCategories = toolRegistry.getAvailableCategoryNames(CategoryType.EXPENSE)
        val incomeCategories = toolRegistry.getAvailableCategoryNames(CategoryType.INCOME)

        val structuredFacts = buildStructuredFacts(
            summary = summary,
            wallets = wallets,
            budgets = budgets,
            categoryExpenses = categoryExpenses,
            expenseCategories = expenseCategories,
            incomeCategories = incomeCategories
        )

        val hasLlm = llmEngine != null && llmEngine.isModelAvailable()
        val needsActionPlanning = shouldInvokePlanner(userInput)

        // =====================================================================
        // STAGE 1: LLM creates a Structured Problem-Solving Plan (JSON)
        // Only invoked when user input contains transaction/check/amount cues;
        // pure casual chat & greetings go straight to Stage 3 for faster, natural replies.
        // =====================================================================
        var plan: AIExecutionPlan? = null

        if (needsActionPlanning) {
            val walletNames = wallets.map { it.walletName }
            val budgetNames = budgets.map { it.categoryName }
            val waterfallFallback = AIPlanParser.buildWaterfallFallbackPlan(
                userInput = userInput,
                walletNames = walletNames,
                budgetNames = budgetNames,
                expenseCategories = expenseCategories
            )
            val conditionalFallback = if (waterfallFallback == null) {
                AIPlanParser.buildConditionalFallbackPlan(userInput)
            } else {
                null
            }
            val directRecordFallback = if (waterfallFallback == null && conditionalFallback == null) {
                AIPlanParser.buildDirectRecordFallbackPlan(userInput, expenseCategories, incomeCategories)
            } else {
                null
            }

            if (hasLlm) {
                val plannerPrompt = buildPlannerPrompt(
                    userInput = normalizedInput,
                    walletNames = walletNames,
                    budgetNames = budgetNames,
                    expenseCategories = expenseCategories,
                    incomeCategories = incomeCategories
                )
                val rawPlanOutput = llmEngine!!.generate(plannerPrompt)
                plan = AIPlanParser.parseFromLlmOutput(rawPlanOutput)

                // Guard against small-LLM planning slips:
                // 1) JSON failed/truncated -> use structured fallback plan
                // 2) Waterfall split request ("alokasikan ke A sampai full, sisanya ke B...") -> ensure ALLOCATE_WATERFALL has all ordered targets
                // 3) Clear declarative/multi-item purchase wrongly classified as ANALYZE_OR_ADVISE or missing items -> use complete directRecordFallback
                if (plan == null) {
                    plan = waterfallFallback ?: conditionalFallback ?: directRecordFallback
                } else if (waterfallFallback != null) {
                    val llmWaterfallTargets = plan.steps
                        .firstOrNull { it.action == "ALLOCATE_WATERFALL" }
                        ?.targets
                        .orEmpty()
                    val expectedTargets = waterfallFallback.steps.firstOrNull()?.targets.orEmpty()
                    if (llmWaterfallTargets.size < expectedTargets.size) {
                        plan = waterfallFallback
                    }
                } else if (directRecordFallback != null) {
                    val llmExecCount = plan.steps.count { it.action == "EXECUTE_TRANSACTION" }
                    val expectedItemCount = directRecordFallback.steps.count { it.action == "EXECUTE_TRANSACTION" }
                    if (plan.intent == "ANALYZE_OR_ADVISE" ||
                        (expectedItemCount > 1 && llmExecCount < expectedItemCount)
                    ) {
                        plan = directRecordFallback
                    }
                }
            } else {
                plan = waterfallFallback ?: conditionalFallback ?: directRecordFallback
            }
        }

        // =====================================================================
        // STAGE 2: Execute the Structured Plan Deterministically against Room DB
        // =====================================================================
        currentCoroutineContext().ensureActive()
        if (plan != null && plan.intent != "ANALYZE_OR_ADVISE") {
            val execResult = planExecutor.execute(plan, userInput)

            // If plan resolved to pure analysis (no checks, no DB write, no confirmation), fall through to advisory
            if (execResult.executedTransactions.isNotEmpty() ||
                execResult.executedTransaction != null ||
                execResult.transactionProposal != null ||
                execResult.traces.isNotEmpty()
            ) {
                currentCoroutineContext().ensureActive()
                val finalReply = if (hasLlm) {
                    synthesizeFinalReply(
                        userInput = normalizedInput,
                        goal = execResult.goal,
                        traces = execResult.traces,
                        deterministicSummary = execResult.deterministicSummary
                    ).ifBlank { execResult.deterministicSummary }
                } else {
                    execResult.deterministicSummary
                }

                return AIResponse(
                    replyText = finalReply.ifBlank { execResult.deterministicSummary },
                    transactionProposal = execResult.transactionProposal,
                    pendingProposals = execResult.pendingProposals,
                    planGoal = execResult.goal.takeIf { it.isNotBlank() },
                    executedSteps = execResult.traces,
                    executedTransaction = execResult.executedTransaction,
                    executedTransactions = execResult.executedTransactions,
                    alternativeOptions = execResult.alternativeOptions
                )
            }
        }

        // =====================================================================
        // STAGE 3: Advisory / Simulation / Casual Chat Path (NO DB mutation, NO template)
        // =====================================================================
        currentCoroutineContext().ensureActive()
        if (hasLlm) {
            val promptForLlm = if (isFinancialTopic(userInput)) {
                buildAdvisoryPrompt(normalizedInput, structuredFacts)
            } else {
                buildCasualChatPrompt(normalizedInput)
            }
            val advisoryReply = llmEngine!!.generate(promptForLlm)
            if (advisoryReply.isNotBlank()) {
                val cleaned = AIActionParser.parse(advisoryReply).cleanReply
                if (cleaned.isNotBlank()) {
                    return AIResponse(
                        replyText = cleaned,
                        planGoal = plan?.goal?.takeIf { it.isNotBlank() }
                    )
                }
            }
        }

        // Fallback when no model is downloaded and not a conditional check-and-execute prompt
        val lower = userInput.lowercase()
        val hasExplicitRecordCue = lower.contains("catat") ||
            lower.contains("barusan") ||
            lower.contains("tadi") ||
            lower.contains("sudah beli") ||
            lower.contains("sudah bayar")

        if (!toolRegistry.isAdvisoryOrHypotheticalQuery(userInput) && hasExplicitRecordCue) {
            val proposal = toolRegistry.parseNaturalLanguageTransaction(userInput)
            if (proposal != null) {
                val formattedAmount = CurrencyFormatter.formatRupiah(proposal.amount)
                val typeName = if (proposal.type == CategoryType.INCOME) "Pemasukan" else "Pengeluaran"
                return AIResponse(
                    replyText = "Sip, aku tangkap ada catatan $typeName sebesar $formattedAmount nih (mode tanpa model lokal). Cek dulu detailnya di bawah ya, kalau udah pas tinggal konfirmasi simpan!",
                    transactionProposal = proposal
                )
            }
        }

        val fallbackReply = llmEngine?.generate(buildAdvisoryPrompt(userInput, structuredFacts))
        if (!fallbackReply.isNullOrBlank()) {
            return AIResponse(replyText = fallbackReply)
        }

        return AIResponse(
            replyText = "Ini rangkuman keuangan kamu buat ${summary.period}:\n$structuredFacts"
        )
    }

    private fun shouldInvokePlanner(userInput: String): Boolean {
        val lower = userInput.lowercase()
        val hasNumber = Regex("""\d""").containsMatchIn(lower)
        val actionKeywords = listOf(
            "beli", "bayar", "catat", "keluar", "gaji", "dapat", "masuk", "transfer",
            "cek ", "periksa ", "jika ", "kalau ", "habis", "darurat", "jajan", "budget", "anggaran"
        )
        return hasNumber || actionKeywords.any { lower.contains(it) }
    }

    private suspend fun synthesizeFinalReply(
        userInput: String,
        goal: String,
        traces: List<ExecutedStepTrace>,
        deterministicSummary: String
    ): String {
        val traceLines = traces.joinToString("\n") { trace ->
            "${trace.stepNumber}. [${trace.status.name}] ${trace.title}: ${trace.detail}"
        }
        val synthesisPrompt = """
            Kamu adalah Vevyl, teman finansial AI yang asyik diajak ngobrol, santai ala Milenial & Gen Z, tapi tetap sopan, suportif, dan nggak lebay. Gunakan sapaan "aku" dan "kamu" (hindari bahasa kaku seperti robot/CS formal).
            Tujuan: $goal

            HASIL EKSEKUSI AKTUAL DI DATABASE:
            $traceLines

            RINGKASAN STATUS:
            $deterministicSummary

            ATURAN JAWAB:
            - Sampaikan hasil di atas secara singkat (2-3 kalimat), luwes, hangat, dan gampang dipahami.
            - Gunakan HANYA angka dari HASIL EKSEKUSI AKTUAL (jangan mengarang angka).
            - Jika transaksi sudah tersimpan (EXECUTED_DB), kasih tahu dengan santai kalau udah aman dan otomatis tercatat.
            - Jika butuh konfirmasi (NEEDS_CONFIRMATION), ajak user diskusi singkat mau lanjut pakai opsi cadangan atau pilih dompet/anggaran lain yang masih aman.

            Pesan Pengguna: $userInput
        """.trimIndent()

        return try {
            val reply = llmEngine?.generate(synthesisPrompt).orEmpty()
            AIActionParser.parse(reply).cleanReply.trim()
        } catch (_: Exception) {
            deterministicSummary
        }
    }

    private fun buildPlannerPrompt(
        userInput: String,
        walletNames: List<String>,
        budgetNames: List<String>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): String {
        val walletsText = walletNames.take(6).joinToString(",").ifBlank { "Cash" }
        val budgetsText = budgetNames.take(6).joinToString(",").ifBlank { "-" }
        val expCatText = expenseCategories.take(8).joinToString(",").ifBlank { "Kebutuhan Pokok,Jajan" }

        return """
            AI Planner Vevyl. Balas JSON SAJA tanpa teks lain.
            Dompet: $walletsText
            Anggaran: $budgetsText
            Kategori: $expCatText
            intent: "RECORD_TRANSACTION"|"EXECUTE_WITH_CHECKS"|"ANALYZE_OR_ADVISE"
            action: "CHECK_BUDGET"|"CHECK_WALLET"|"EXECUTE_TRANSACTION"|"ALLOCATE_WATERFALL"|"PROPOSE_CONFIRMATION"|"RESPOND_ANALYSIS"
            condition: "ALWAYS"|"IF_PREVIOUS_OK"|"IF_PREVIOUS_INSUFFICIENT"
            Aturan:
            - Catat 1 item: 2 langkah (CHECK_BUDGET->EXECUTE_TRANSACTION).
            - Catat banyak item: 1 EXECUTE_TRANSACTION(ALWAYS) per item.
            - Alokasi sampai full ke beberapa pos: 1 langkah ALLOCATE_WATERFALL dgn "targets":[...].
            - Cek+cadangan: CHECK_BUDGET->EXECUTE_TRANSACTION->CHECK_WALLET->PROPOSE_CONFIRMATION.
            - Tanya/rekomendasi: 1 langkah intent ANALYZE_OR_ADVISE action RESPOND_ANALYSIS.
            Contoh: {"intent":"RECORD_TRANSACTION","goal":"Catat seblak","steps":[{"id":1,"action":"CHECK_BUDGET","target":"Jajan","amount":20000,"condition":"ALWAYS"},{"id":2,"action":"EXECUTE_TRANSACTION","transactionType":"EXPENSE","amount":20000,"category":"Jajan","description":"Seblak","condition":"IF_PREVIOUS_OK"}]}

            Pertanyaan Pengguna: $userInput
        """.trimIndent()
    }

    private fun isFinancialTopic(userInput: String): Boolean {
        val lower = userInput.lowercase()
        val hasNumber = Regex("""\d""").containsMatchIn(lower)
        val financeKeywords = listOf(
            "saldo", "uang", "duit", "dompet", "wallet", "budget", "anggaran", "pengeluaran",
            "pemasukan", "gaji", "transaksi", "kategori", "tabung", "invest", "darurat",
            "jajan", "beli", "bayar", "catat", "hemat", "boros", "cash", "bca", "gopay",
            "ovo", "dana", "biaya", "harga", "cicilan", "tagihan", "bulan", "laporan", "keuangan",
            "rekomendasi", "bagian", "pos"
        )
        return hasNumber || financeKeywords.any { lower.contains(it) }
    }

    private fun buildCasualChatPrompt(userInput: String): String {
        return """
            Kamu adalah Vevyl, teman finansial AI yang santai, sopan, dan ramah di HP user.
            Balas sapaan/obrolan user dalam 1-2 kalimat Bahasa Indonesia yang luwes pakai sapaan "aku" dan "kamu".
            Jika user tanya hal random/di luar data (seperti "dimana?", "siapa?", dll), balas dengan candaan ringan yang sopan (misal: "Aku Vevyl, lagi nongkrong di HP kamu sambil jagain dompet biar nggak boncos 😄"), lalu tawarkan bantuan soal keuangan.
            Langsung tulis jawabannya saja tanpa menjelaskan cara berpikir.

            Pertanyaan Pengguna: $userInput
        """.trimIndent()
    }

    private fun buildAdvisoryPrompt(userInput: String, structuredFacts: String): String {
        return """
            Kamu adalah Vevyl, teman finansial AI yang 100% offline dan privat.
            Gaya bicaramu santai, ramah, luwes, tapi tetap sopan dan langsung ke inti (pakai "aku" dan "kamu", jangan pakai "gue/lo", jangan bertele-tele).

            DATA KEUANGAN AKTUAL:
            $structuredFacts

            ATURAN JAWAB:
            - Jawab singkat dan jelas dalam 2-3 kalimat Bahasa Indonesia saja.
            - Gunakan angka PERSIS seperti di pertanyaan user dan DATA KEUANGAN AKTUAL (Rp25.000 = dua puluh lima ribu rupiah, jangan ubah satuan angka).
            - Jika user tanya rekomendasi penempatan pengeluaran, pilihkan 1 pos kategori/anggaran dan dompet yang paling cocok beserta sisa dananya.
            - Jika user tanya hal di luar konteks/tidak ada datanya, balas dengan candaan ringan yang sopan lalu tawarkan bantuan keuangan.

            Pertanyaan Pengguna: $userInput
        """.trimIndent()
    }

    private fun buildStructuredFacts(
        summary: com.example.vevyl.ai.tools.FinancialSummaryResult,
        wallets: List<com.example.vevyl.ai.tools.WalletBalanceResult>,
        budgets: List<com.example.vevyl.ai.tools.BudgetStatusResult>,
        categoryExpenses: List<com.example.vevyl.ai.tools.CategoryExpenseResult>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): String = buildString {
        append("Periode: ${summary.period}\n")
        append("• Total Pemasukan: ${CurrencyFormatter.formatRupiah(summary.totalIncome)}\n")
        append("• Total Pengeluaran: ${CurrencyFormatter.formatRupiah(summary.totalExpense)}\n")
        append("• Net Cash Flow: ${CurrencyFormatter.formatRupiah(summary.netCashFlow)}\n")

        if (wallets.isNotEmpty()) {
            val walletStr = wallets.joinToString(", ") {
                "${it.walletName}: ${CurrencyFormatter.formatRupiah(it.currentBalance)}"
            }
            append("• Saldo Dompet: $walletStr\n")
        }

        if (budgets.isNotEmpty()) {
            val budgetStr = budgets.joinToString("; ") {
                val remaining = it.limit - it.spent
                "${it.categoryName}: terpakai ${CurrencyFormatter.formatRupiah(it.spent)}/${CurrencyFormatter.formatRupiah(it.limit)} (sisa ${CurrencyFormatter.formatRupiah(remaining)}, ${it.percentage}%)"
            }
            append("• Anggaran & Sisa: $budgetStr\n")
        }

        if (categoryExpenses.isNotEmpty()) {
            val topStr = categoryExpenses.take(3).joinToString(", ") {
                "${it.categoryName} (${CurrencyFormatter.formatRupiah(it.totalExpense)})"
            }
            append("• Pengeluaran Terbesar: $topStr\n")
        }

        if (expenseCategories.isNotEmpty()) {
            append("• Kategori Pengeluaran Tersedia: ${expenseCategories.joinToString(", ")}\n")
        }

        if (incomeCategories.isNotEmpty()) {
            append("• Kategori Pemasukan Tersedia: ${incomeCategories.joinToString(", ")}\n")
        }
    }
}
