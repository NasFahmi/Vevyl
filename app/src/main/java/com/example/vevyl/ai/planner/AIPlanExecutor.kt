package com.example.vevyl.ai.planner

import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.ai.tools.ResourceCheckResult
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.presentation.common.CurrencyFormatter

/**
 * Deterministically executes the Local LLM's structured AIExecutionPlan against the
 * real Room database via FinancialToolRegistry.
 *
 * - Runs balance/budget checks with exact math
 * - Supports both single conditional workflows and multi-item batch recording
 * - Directly commits DB transactions when safety checks pass
 * - Falls back to confirmation + alternative options when funds are insufficient or missing
 */
class AIPlanExecutor(
    private val toolRegistry: FinancialToolRegistry
) {

    suspend fun execute(plan: AIExecutionPlan, originalUserInput: String): PlanExecutionResult {
        val traces = mutableListOf<ExecutedStepTrace>()
        var lastCheck: ResourceCheckResult? = null
        var lastSufficientCheck: ResourceCheckResult? = null
        var checksPerformed = 0
        var anyCheckSucceeded = false
        val checkedNames = mutableSetOf<String>()

        val executedTransactions = mutableListOf<Transaction>()
        val pendingProposals = mutableListOf<ParsedTransactionProposal>()
        var executedInCurrentCheckGroup = false
        var proposalInCurrentCheckGroup = false
        var alternatives: List<AlternativeOption> = emptyList()
        var lastRequestedAmount = plan.steps.firstOrNull { it.amount > 0L }?.amount ?: 0L
        var lastRequestedCategory: String? = null

        for (step in plan.steps) {
            if (step.amount > 0L) {
                lastRequestedAmount = step.amount
            }
            if (!step.category.isNullOrBlank()) {
                lastRequestedCategory = step.category
            }

            val condition = step.condition.uppercase()
            // For conditional fallback branches, stop once the current check group already resolved
            if ((executedInCurrentCheckGroup || proposalInCurrentCheckGroup) && condition != "ALWAYS") {
                continue
            }

            val shouldRun = when (condition) {
                "ALWAYS" -> true
                "IF_PREVIOUS_OK" -> lastCheck?.isSufficient == true
                "IF_PREVIOUS_INSUFFICIENT" -> lastCheck?.isSufficient == false
                "IF_ALL_INSUFFICIENT" -> checksPerformed > 0 && !anyCheckSucceeded
                else -> true
            }

            if (!shouldRun) {
                continue
            }

            if (condition == "ALWAYS") {
                executedInCurrentCheckGroup = false
                proposalInCurrentCheckGroup = false
            }

            val stepNum = traces.size + 1

            when (step.action.uppercase()) {
                "CHECK_BUDGET", "CHECK_WALLET" -> {
                    if (condition == "ALWAYS") {
                        executedInCurrentCheckGroup = false
                    }
                    val amount = if (step.amount > 0L) step.amount else lastRequestedAmount
                    val target = step.target ?: step.category ?: step.wallet
                    val result = toolRegistry.checkResourceAvailability(target, amount)
                    checksPerformed++
                    lastCheck = result
                    if (!target.isNullOrBlank()) checkedNames.add(target)
                    if (result.sourceType == "WALLET") {
                        result.matchedWalletName?.let { checkedNames.add(it) }
                    }
                    result.matchedCategoryName?.let {
                        checkedNames.add(it)
                        if (lastRequestedCategory == null) lastRequestedCategory = it
                    }

                    if (result.isSufficient) {
                        anyCheckSucceeded = true
                        lastSufficientCheck = result
                    }

                    traces.add(
                        ExecutedStepTrace(
                            stepNumber = stepNum,
                            title = "Cek ${target ?: "sumber dana"} (${CurrencyFormatter.formatRupiah(amount)})",
                            detail = result.detailMessage,
                            status = if (result.isSufficient) StepStatus.SUCCESS else StepStatus.INSUFFICIENT
                        )
                    )
                }

                "CHECK_SUMMARY" -> {
                    val summary = toolRegistry.getFinancialSummaryForCurrentMonth()
                    val wallets = toolRegistry.getWalletBalances()
                    val walletSummary = wallets.joinToString(", ") {
                        "${it.walletName}: ${CurrencyFormatter.formatRupiah(it.currentBalance)}"
                    }.ifBlank { "Belum ada dompet" }

                    traces.add(
                        ExecutedStepTrace(
                            stepNumber = stepNum,
                            title = "Cek Ringkasan Keuangan (${summary.period})",
                            detail = "Pemasukan ${CurrencyFormatter.formatRupiah(summary.totalIncome)}, " +
                                "Pengeluaran ${CurrencyFormatter.formatRupiah(summary.totalExpense)}, " +
                                "Saldo: $walletSummary.",
                            status = StepStatus.SUCCESS
                        )
                    )
                }

                "EXECUTE_TRANSACTION" -> {
                    val amount = if (step.amount > 0L) step.amount else lastRequestedAmount
                    val type = resolveType(step.transactionType)
                    val targetWallet = step.wallet ?: lastSufficientCheck?.matchedWalletName
                    val targetCategory = step.category ?: lastSufficientCheck?.matchedCategoryName ?: lastRequestedCategory
                    val desc = step.description ?: originalUserInput

                    if (amount <= 0L) {
                        traces.add(
                            ExecutedStepTrace(
                                stepNumber = stepNum,
                                title = "Eksekusi Transaksi",
                                detail = "Nominal transaksi tidak valid.",
                                status = StepStatus.INSUFFICIENT
                            )
                        )
                        continue
                    }

                    // Safety guard for EXPENSE: check budget/wallet availability before DB commit
                    val safetyCheck = if (type == CategoryType.EXPENSE) {
                        val checkTarget = targetWallet ?: targetCategory
                        val check = toolRegistry.checkResourceAvailability(checkTarget, amount)
                        // If a budget/category wasn't explicitly set up, still allow if a wallet has enough cash
                        if (!check.found) {
                            val wallets = toolRegistry.getWalletBalances()
                            val bestWallet = wallets.maxByOrNull { it.currentBalance }
                            if (bestWallet != null && bestWallet.currentBalance >= amount) {
                                check.copy(
                                    found = true,
                                    sourceType = "WALLET",
                                    matchedWalletName = bestWallet.walletName,
                                    availableAmount = bestWallet.currentBalance,
                                    isSufficient = true
                                )
                            } else {
                                check
                            }
                        } else {
                            check
                        }
                    } else {
                        null
                    }

                    val isSafeToCommit = type == CategoryType.INCOME || safetyCheck?.isSufficient == true
                    val commitWallet = targetWallet ?: safetyCheck?.matchedWalletName

                    if (isSafeToCommit) {
                        val execResult = toolRegistry.executeTransactionDirect(
                            type = type,
                            amount = amount,
                            categoryName = targetCategory,
                            walletName = commitWallet,
                            description = desc
                        )
                        execResult.onSuccess { savedTx ->
                            executedTransactions.add(savedTx)
                            executedInCurrentCheckGroup = true
                            traces.add(
                                ExecutedStepTrace(
                                    stepNumber = stepNum,
                                    title = "Simpan ${savedTx.description ?: "Transaksi"} (${CurrencyFormatter.formatRupiah(savedTx.amount)})",
                                    detail = "Berhasil dicatat sebagai ${if (type == CategoryType.INCOME) "pemasukan" else "pengeluaran"} " +
                                        "(Kategori: ${savedTx.categoryName ?: "-"}, Dompet: ${savedTx.walletName ?: "-"}).",
                                    status = StepStatus.EXECUTED_DB
                                )
                            )
                        }.onFailure { err ->
                            alternatives = toolRegistry.findAlternativeOptions(amount, checkedNames)
                            pendingProposals.add(buildProposal(type, amount, targetCategory, commitWallet, desc))
                            proposalInCurrentCheckGroup = true
                            traces.add(
                                ExecutedStepTrace(
                                    stepNumber = stepNum,
                                    title = "Butuh Konfirmasi Pengguna",
                                    detail = "Eksekusi otomatis tertahan (${err.localizedMessage ?: "error DB"}). Silakan konfirmasi manual.",
                                    status = StepStatus.NEEDS_CONFIRMATION
                                )
                            )
                        }
                    } else {
                        alternatives = toolRegistry.findAlternativeOptions(amount, checkedNames)
                        pendingProposals.add(buildProposal(type, amount, targetCategory, commitWallet, desc))
                        proposalInCurrentCheckGroup = true
                        traces.add(
                            ExecutedStepTrace(
                                stepNumber = stepNum,
                                title = "Butuh Konfirmasi ($desc)",
                                detail = safetyCheck?.detailMessage
                                    ?: "Dana tidak mencukupi untuk eksekusi otomatis ${CurrencyFormatter.formatRupiah(amount)}.",
                                status = StepStatus.NEEDS_CONFIRMATION
                            )
                        )
                    }
                }

                "PROPOSE_CONFIRMATION" -> {
                    val amount = if (step.amount > 0L) step.amount else lastRequestedAmount
                    val type = resolveType(step.transactionType)
                    val targetWallet = step.wallet ?: lastSufficientCheck?.matchedWalletName
                    val targetCategory = step.category ?: lastSufficientCheck?.matchedCategoryName ?: lastRequestedCategory
                    val desc = step.description ?: originalUserInput

                    if (amount > 0L) {
                        val exclude = if (lastCheck?.isSufficient == false) checkedNames else emptySet()
                        alternatives = toolRegistry.findAlternativeOptions(amount, exclude)
                        pendingProposals.add(buildProposal(type, amount, targetCategory, targetWallet, desc))
                        proposalInCurrentCheckGroup = true

                        val altHint = if (alternatives.isNotEmpty()) {
                            " Opsi tersedia: ${alternatives.joinToString(", ") { it.label }}."
                        } else {
                            " Tidak ada dompet/anggaran lain yang mencukupi saat ini."
                        }
                        traces.add(
                            ExecutedStepTrace(
                                stepNumber = stepNum,
                                title = "Konfirmasi & Opsi Alternatif",
                                detail = (step.note ?: "Meminta konfirmasi pengguna sebelum menyimpan transaksi.") + altHint,
                                status = StepStatus.NEEDS_CONFIRMATION
                            )
                        )
                    }
                }

                "RESPOND_ANALYSIS" -> {
                    traces.add(
                        ExecutedStepTrace(
                            stepNumber = stepNum,
                            title = "Analisis & Rekomendasi",
                            detail = step.note ?: "Menyusun analisis berdasarkan data keuangan aktual tanpa mengubah database.",
                            status = StepStatus.SUCCESS
                        )
                    )
                }

                "ALLOCATE_WATERFALL" -> {
                    val amount = if (step.amount > 0L) step.amount else lastRequestedAmount
                    val type = resolveType(step.transactionType)
                    val desc = step.description ?: originalUserInput
                    val targets = step.targets.ifEmpty { listOfNotNull(step.target, step.category, step.wallet) }

                    if (amount <= 0L || targets.isEmpty()) {
                        traces.add(
                            ExecutedStepTrace(
                                stepNumber = stepNum,
                                title = "Alokasi Berjenjang",
                                detail = "Nominal atau daftar pos alokasi tidak lengkap.",
                                status = StepStatus.INSUFFICIENT
                            )
                        )
                        continue
                    }

                    val walletsSnapshot = toolRegistry.getWalletBalances()
                    val simulatedWallets = walletsSnapshot
                        .associate { it.walletName.lowercase() to it.currentBalance }
                        .toMutableMap()
                    val canonicalWalletName = walletsSnapshot.associate { it.walletName.lowercase() to it.walletName }

                    var remainingNeeded = amount
                    val slices = mutableListOf<WaterfallSlice>()

                    for (targetName in targets) {
                        if (remainingNeeded <= 0L) break

                        val check = toolRegistry.checkResourceAvailability(targetName, remainingNeeded)
                        checksPerformed++
                        checkedNames.add(targetName)

                        if (!check.found) {
                            traces.add(
                                ExecutedStepTrace(
                                    stepNumber = traces.size + 1,
                                    title = "Cek $targetName",
                                    detail = "Pos '$targetName' belum ada anggarannya/belum terdaftar — lanjut ke pos berikutnya (sisa kebutuhan: ${CurrencyFormatter.formatRupiah(remainingNeeded)}).",
                                    status = StepStatus.INSUFFICIENT
                                )
                            )
                            continue
                        }

                        if (check.sourceType == "BUDGET") {
                            val catName = check.matchedCategoryName ?: targetName
                            checkedNames.add(catName)
                            val budgetRemaining = ((check.limitAmount ?: 0L) - (check.spentAmount ?: 0L)).coerceAtLeast(0L)
                            val preferredWalletKey = check.matchedWalletName?.lowercase()
                                ?: simulatedWallets.maxByOrNull { it.value }?.key
                            val walletKey = if (preferredWalletKey != null && (simulatedWallets[preferredWalletKey] ?: 0L) > 0L) {
                                preferredWalletKey
                            } else {
                                simulatedWallets.maxByOrNull { it.value }?.key
                            }
                            val walletRemaining = walletKey?.let { simulatedWallets[it] } ?: 0L
                            val walletDisplay = walletKey?.let { canonicalWalletName[it] } ?: check.matchedWalletName

                            val take = minOf(remainingNeeded, budgetRemaining, walletRemaining)
                            if (take > 0L && walletKey != null) {
                                simulatedWallets[walletKey] = (walletRemaining - take).coerceAtLeast(0L)
                                remainingNeeded -= take
                                anyCheckSucceeded = true
                                slices.add(
                                    WaterfallSlice(
                                        categoryName = catName,
                                        walletName = walletDisplay,
                                        allocatedAmount = take
                                    )
                                )
                                val fullnessText = if (take >= budgetRemaining) {
                                    "Ambil ${CurrencyFormatter.formatRupiah(take)} sampai full (dari sisa ${CurrencyFormatter.formatRupiah(budgetRemaining)})."
                                } else {
                                    "Ambil ${CurrencyFormatter.formatRupiah(take)} dari sisa ${CurrencyFormatter.formatRupiah(budgetRemaining)} (tersisa ${CurrencyFormatter.formatRupiah(budgetRemaining - take)})."
                                }
                                val remainText = if (remainingNeeded > 0L) {
                                    " Sisa kebutuhan: ${CurrencyFormatter.formatRupiah(remainingNeeded)}."
                                } else {
                                    " Seluruh ${CurrencyFormatter.formatRupiah(amount)} terpenuhi!"
                                }
                                traces.add(
                                    ExecutedStepTrace(
                                        stepNumber = traces.size + 1,
                                        title = "Alokasi $catName (${CurrencyFormatter.formatRupiah(take)})",
                                        detail = fullnessText + remainText,
                                        status = StepStatus.SUCCESS
                                    )
                                )
                            } else {
                                val reason = if (budgetRemaining <= 0L) {
                                    "Anggaran $catName sudah habis (sisa Rp0)"
                                } else {
                                    "Saldo dompet untuk $catName tidak tersisa (Rp0)"
                                }
                                traces.add(
                                    ExecutedStepTrace(
                                        stepNumber = traces.size + 1,
                                        title = "Cek $catName",
                                        detail = "$reason — lanjut ke pos berikutnya (sisa kebutuhan: ${CurrencyFormatter.formatRupiah(remainingNeeded)}).",
                                        status = StepStatus.INSUFFICIENT
                                    )
                                )
                            }
                        } else {
                            // WALLET source (e.g. Dana Darurat, Tabungan & Investasi, Cash)
                            val walletDisplay = check.matchedWalletName ?: targetName
                            val walletKey = walletDisplay.lowercase()
                            checkedNames.add(walletDisplay)
                            val walletRemaining = simulatedWallets[walletKey] ?: check.availableAmount
                            val take = minOf(remainingNeeded, walletRemaining)

                            if (take > 0L) {
                                simulatedWallets[walletKey] = (walletRemaining - take).coerceAtLeast(0L)
                                remainingNeeded -= take
                                anyCheckSucceeded = true
                                slices.add(
                                    WaterfallSlice(
                                        categoryName = check.matchedCategoryName ?: lastRequestedCategory,
                                        walletName = walletDisplay,
                                        allocatedAmount = take
                                    )
                                )
                                val fullnessText = if (take >= walletRemaining) {
                                    "Ambil ${CurrencyFormatter.formatRupiah(take)} dari Dompet $walletDisplay sampai habis."
                                } else {
                                    "Ambil ${CurrencyFormatter.formatRupiah(take)} dari Dompet $walletDisplay (sisa ${CurrencyFormatter.formatRupiah(walletRemaining - take)})."
                                }
                                val remainText = if (remainingNeeded > 0L) {
                                    " Sisa kebutuhan: ${CurrencyFormatter.formatRupiah(remainingNeeded)}."
                                } else {
                                    " Seluruh ${CurrencyFormatter.formatRupiah(amount)} terpenuhi!"
                                }
                                traces.add(
                                    ExecutedStepTrace(
                                        stepNumber = traces.size + 1,
                                        title = "Alokasi Dompet $walletDisplay (${CurrencyFormatter.formatRupiah(take)})",
                                        detail = fullnessText + remainText,
                                        status = StepStatus.SUCCESS
                                    )
                                )
                            } else {
                                traces.add(
                                    ExecutedStepTrace(
                                        stepNumber = traces.size + 1,
                                        title = "Cek Dompet $walletDisplay",
                                        detail = "Saldo Dompet $walletDisplay sudah habis (Rp0) — lanjut ke pos berikutnya (sisa kebutuhan: ${CurrencyFormatter.formatRupiah(remainingNeeded)}).",
                                        status = StepStatus.INSUFFICIENT
                                    )
                                )
                            }
                        }
                    }

                    if (remainingNeeded == 0L && slices.isNotEmpty()) {
                        // All funds fully covered across the waterfall chain -> commit every slice to Room DB
                        var allSaved = true
                        var saveError: String? = null
                        for (slice in slices) {
                            val sliceDesc = if (slices.size > 1) {
                                "$desc (${slice.categoryName ?: slice.walletName ?: "Alokasi"})"
                            } else {
                                desc
                            }
                            val res = toolRegistry.executeTransactionDirect(
                                type = type,
                                amount = slice.allocatedAmount,
                                categoryName = slice.categoryName,
                                walletName = slice.walletName,
                                description = sliceDesc
                            )
                            res.onSuccess { savedTx ->
                                executedTransactions.add(savedTx)
                            }.onFailure { err ->
                                allSaved = false
                                saveError = err.localizedMessage
                            }
                        }

                        if (allSaved && executedTransactions.isNotEmpty()) {
                            executedInCurrentCheckGroup = true
                            val breakdown = slices.joinToString(" + ") {
                                "${it.categoryName ?: it.walletName}: ${CurrencyFormatter.formatRupiah(it.allocatedAmount)}"
                            }
                            traces.add(
                                ExecutedStepTrace(
                                    stepNumber = traces.size + 1,
                                    title = "Eksekusi Simpan ${slices.size} Pecahan ke DB",
                                    detail = "Berhasil mencatat total ${CurrencyFormatter.formatRupiah(amount)} ($breakdown).",
                                    status = StepStatus.EXECUTED_DB
                                )
                            )
                        } else {
                            alternatives = toolRegistry.findAlternativeOptions(amount, checkedNames)
                            pendingProposals.add(buildProposal(type, amount, targets.firstOrNull(), null, desc))
                            proposalInCurrentCheckGroup = true
                            traces.add(
                                ExecutedStepTrace(
                                    stepNumber = traces.size + 1,
                                    title = "Butuh Konfirmasi Pengguna",
                                    detail = "Gagal menyimpan sebagian alokasi (${saveError ?: "error DB"}).",
                                    status = StepStatus.NEEDS_CONFIRMATION
                                )
                            )
                        }
                    } else {
                        // Combined capacity across all specified targets still short -> do NOT partial-write DB
                        val coveredTotal = amount - remainingNeeded
                        alternatives = toolRegistry.findAlternativeOptions(remainingNeeded, checkedNames)
                        pendingProposals.add(
                            buildProposal(
                                type = type,
                                amount = amount,
                                categoryName = slices.firstOrNull()?.categoryName ?: targets.firstOrNull(),
                                walletName = alternatives.firstOrNull()?.walletName,
                                description = desc
                            )
                        )
                        proposalInCurrentCheckGroup = true
                        val altHint = if (alternatives.isNotEmpty()) {
                            " Opsi sumber dana lain yang cukup menutup kekurangan: ${alternatives.joinToString(", ") { it.label }}."
                        } else {
                            " Belum ada pos/dompet lain yang mencukupi sisa kekurangan."
                        }
                        traces.add(
                            ExecutedStepTrace(
                                stepNumber = traces.size + 1,
                                title = "Butuh Konfirmasi (Kurang ${CurrencyFormatter.formatRupiah(remainingNeeded)})",
                                detail = "Total kapasitas dari pos yang diminta hanya ${CurrencyFormatter.formatRupiah(coveredTotal)} dari ${CurrencyFormatter.formatRupiah(amount)} (kurang ${CurrencyFormatter.formatRupiah(remainingNeeded)}).$altHint",
                                status = StepStatus.NEEDS_CONFIRMATION
                            )
                        )
                    }
                }
            }
        }

        // Safety net: if all checks failed in a transaction/check plan and no confirmation step fired, generate one
        if ((plan.intent == "EXECUTE_WITH_CHECKS" || plan.intent == "RECORD_TRANSACTION") &&
            executedTransactions.isEmpty() &&
            pendingProposals.isEmpty() &&
            checksPerformed > 0 &&
            !anyCheckSucceeded &&
            lastRequestedAmount > 0L
        ) {
            alternatives = toolRegistry.findAlternativeOptions(lastRequestedAmount, checkedNames)
            pendingProposals.add(
                buildProposal(
                    type = CategoryType.EXPENSE,
                    amount = lastRequestedAmount,
                    categoryName = lastRequestedCategory,
                    walletName = alternatives.firstOrNull()?.walletName,
                    description = originalUserInput
                )
            )
            traces.add(
                ExecutedStepTrace(
                    stepNumber = traces.size + 1,
                    title = "Konfirmasi & Opsi Alternatif",
                    detail = if (alternatives.isNotEmpty()) {
                        "Semua pos yang diperiksa tidak mencukupi. Opsi lain yang tersedia: " +
                            alternatives.joinToString(", ") { it.label }
                    } else {
                        "Semua pos yang diperiksa tidak mencukupi dan belum ada sumber dana lain yang cukup."
                    },
                    status = StepStatus.NEEDS_CONFIRMATION
                )
            )
        }

        // Refresh alternatives against total pending amount if multiple items need confirmation
        if (pendingProposals.size > 1) {
            val pendingTotal = pendingProposals.sumOf { it.amount }
            alternatives = toolRegistry.findAlternativeOptions(pendingTotal, checkedNames)
        }

        val deterministicSummary = buildDeterministicSummary(
            goal = plan.goal,
            traces = traces,
            executedTransactions = executedTransactions,
            pendingProposals = pendingProposals,
            alternatives = alternatives
        )

        return PlanExecutionResult(
            intent = plan.intent,
            goal = plan.goal,
            traces = traces,
            executedTransaction = executedTransactions.firstOrNull(),
            executedTransactions = executedTransactions,
            transactionProposal = pendingProposals.firstOrNull(),
            pendingProposals = pendingProposals,
            alternativeOptions = alternatives,
            deterministicSummary = deterministicSummary
        )
    }

    private suspend fun buildProposal(
        type: CategoryType,
        amount: Long,
        categoryName: String?,
        walletName: String?,
        description: String?
    ): ParsedTransactionProposal {
        val resolvedCat = toolRegistry.resolveCategoryName(type, categoryName)
        val resolvedWallet = toolRegistry.resolveWalletName(walletName)
        return ParsedTransactionProposal(
            type = type,
            amount = amount,
            categoryName = resolvedCat,
            walletName = resolvedWallet,
            description = description
        )
    }

    private fun resolveType(raw: String?): CategoryType {
        val upper = raw?.uppercase().orEmpty()
        return if (upper.contains("INCOME") || upper.contains("MASUK")) {
            CategoryType.INCOME
        } else {
            CategoryType.EXPENSE
        }
    }

    private data class WaterfallSlice(
        val categoryName: String?,
        val walletName: String?,
        val allocatedAmount: Long
    )

    private fun buildDeterministicSummary(
        goal: String,
        traces: List<ExecutedStepTrace>,
        executedTransactions: List<Transaction>,
        pendingProposals: List<ParsedTransactionProposal>,
        alternatives: List<AlternativeOption>
    ): String = buildString {
        if (executedTransactions.size > 1) {
            val total = executedTransactions.sumOf { it.amount }
            append("Beres banget! ${executedTransactions.size} transaksi dengan total ${CurrencyFormatter.formatRupiah(total)} udah langsung aku catat ke database ya.")
        } else if (executedTransactions.size == 1) {
            val tx = executedTransactions.first()
            append("Aman banget! ")
            append(if (tx.type == CategoryType.INCOME) "Pemasukan" else "Pengeluaran")
            append(" ${tx.description ?: ""} ${CurrencyFormatter.formatRupiah(tx.amount)} ")
            append("(${tx.categoryName ?: "Umum"} • ${tx.walletName ?: "Cash"}) ")
            append("udah langsung aku catat ke database ya.")
        }

        if (pendingProposals.isNotEmpty()) {
            if (isNotEmpty()) append("\n\n")
            if (pendingProposals.size == 1) {
                val p = pendingProposals.first()
                if (executedTransactions.isEmpty()) {
                    val failedDetails = traces
                        .filter { it.status == StepStatus.INSUFFICIENT }
                        .joinToString(" ") { it.detail }
                    if (failedDetails.isNotBlank()) {
                        append(failedDetails)
                        append("\n\n")
                    }
                }
                if (alternatives.isNotEmpty()) {
                    append("Untuk ${p.description ?: "transaksi"} (${CurrencyFormatter.formatRupiah(p.amount)}), pos anggarannya lagi habis/mepet nih. Mau tetap lanjut atau pindah ke opsi sumber dana lain di bawah?")
                } else {
                    append("Untuk ${p.description ?: "transaksi"} (${CurrencyFormatter.formatRupiah(p.amount)}), pos dananya lagi mepet. Konfirmasi di bawah ya kalau tetap mau dicatat.")
                }
            } else {
                val pendingTotal = pendingProposals.sumOf { it.amount }
                val names = pendingProposals.joinToString(", ") {
                    "${it.description ?: "Item"} (${CurrencyFormatter.formatRupiah(it.amount)})"
                }
                append("Sementara ${pendingProposals.size} item lainnya — $names (total ${CurrencyFormatter.formatRupiah(pendingTotal)}) — pos anggarannya sudah penuh/habis. Mau tetap disimpan atau dialihkan ke opsi lain di bawah?")
            }
        } else if (isEmpty() && goal.isNotBlank()) {
            append(goal)
        }
    }.trim()
}
