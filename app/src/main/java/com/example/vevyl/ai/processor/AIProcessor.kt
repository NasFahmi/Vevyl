package com.example.vevyl.ai.processor

import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.presentation.common.CurrencyFormatter

data class AIResponse(
    val replyText: String,
    val transactionProposal: ParsedTransactionProposal? = null
)

class AIProcessor(
    private val toolRegistry: FinancialToolRegistry,
    private val llmEngine: LocalLLMEngine? = null
) {

    suspend fun processQuery(userInput: String): AIResponse {
        val lower = userInput.lowercase()

        if (lower.contains("beli") || lower.contains("bayar") || lower.contains("catat") || lower.contains("keluar") || lower.contains("gaji")) {
            val proposal = toolRegistry.parseNaturalLanguageTransaction(userInput)
            if (proposal != null) {
                val formattedAmount = CurrencyFormatter.formatRupiah(proposal.amount)
                val typeName = if (proposal.type == com.example.vevyl.domain.model.CategoryType.INCOME) "Pemasukan" else "Pengeluaran"
                return AIResponse(
                    replyText = "Saya mendeteksi transaksi baru ($typeName: $formattedAmount). Silakan konfirmasi rincian di bawah sebelum disimpan ke database:",
                    transactionProposal = proposal
                )
            }
        }

        val summary = toolRegistry.getFinancialSummaryForCurrentMonth()
        val categoryExpenses = toolRegistry.getExpensesByCategoryCurrentMonth()
        val wallets = toolRegistry.getWalletBalances()
        val budgets = toolRegistry.getBudgetStatusCurrentMonth()

        val structuredFacts = StringBuilder()
        structuredFacts.append("Periode: ${summary.period}\n")
        structuredFacts.append("• Total Pemasukan: ${CurrencyFormatter.formatRupiah(summary.totalIncome)}\n")
        structuredFacts.append("• Total Pengeluaran: ${CurrencyFormatter.formatRupiah(summary.totalExpense)}\n")
        structuredFacts.append("• Net Cash Flow: ${CurrencyFormatter.formatRupiah(summary.netCashFlow)}\n")

        if (categoryExpenses.isNotEmpty()) {
            val top = categoryExpenses.first()
            structuredFacts.append("• Kategori Terbesar: ${top.categoryName} (${CurrencyFormatter.formatRupiah(top.totalExpense)})\n")
        }

        if (wallets.isNotEmpty()) {
            val walletStr = wallets.joinToString(", ") { "${it.walletName}: ${CurrencyFormatter.formatRupiah(it.currentBalance)}" }
            structuredFacts.append("• Saldo Dompet: $walletStr\n")
        }

        if (budgets.isNotEmpty()) {
            val budgetStr = budgets.joinToString(", ") { "${it.categoryName}: ${CurrencyFormatter.formatRupiah(it.spent)} / ${CurrencyFormatter.formatRupiah(it.limit)} (${it.percentage}%)" }
            structuredFacts.append("• Status Anggaran: $budgetStr\n")
        }

        val systemPrompt = """
            Anda adalah Vevyl AI Financial Assistant.
            
            DATA KEUANGAN AKTUAL:
            $structuredFacts
            
            PERINTAH:
            Jawablah pertanyaan pengguna dengan sopan dan ramah berdasarkan DATA KEUANGAN AKTUAL di atas.
            
            Pertanyaan Pengguna: $userInput
        """.trimIndent()

        val generatedReply = llmEngine?.generate(systemPrompt)

        if (!generatedReply.isNullOrBlank()) {
            return AIResponse(replyText = generatedReply)
        }

        return AIResponse(
            replyText = "Ringkasan Keuangan Anda (${summary.period}):\n" +
                    "• Pemasukan: ${CurrencyFormatter.formatRupiah(summary.totalIncome)}\n" +
                    "• Pengeluaran: ${CurrencyFormatter.formatRupiah(summary.totalExpense)}\n" +
                    "• Net Cash Flow: ${CurrencyFormatter.formatRupiah(summary.netCashFlow)}"
        )
    }
}
