package com.example.vevyl.ai.planner

import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.Transaction
import kotlinx.serialization.Serializable

@Serializable
data class AIExecutionPlan(
    val intent: String = "ANALYZE_OR_ADVISE", // "EXECUTE_WITH_CHECKS", "RECORD_TRANSACTION", "ANALYZE_OR_ADVISE"
    val goal: String = "",
    val steps: List<PlanStep> = emptyList()
)

@Serializable
data class PlanStep(
    val id: Int = 1,
    val action: String, // "CHECK_BUDGET", "CHECK_WALLET", "CHECK_SUMMARY", "EXECUTE_TRANSACTION", "ALLOCATE_WATERFALL", "PROPOSE_CONFIRMATION", "RESPOND_ANALYSIS"
    val target: String? = null,
    val targets: List<String> = emptyList(),
    val amount: Long = 0L,
    val transactionType: String? = null, // "EXPENSE" or "INCOME"
    val category: String? = null,
    val wallet: String? = null,
    val description: String? = null,
    val condition: String = "ALWAYS", // "ALWAYS", "IF_PREVIOUS_OK", "IF_PREVIOUS_INSUFFICIENT", "IF_ALL_INSUFFICIENT"
    val note: String? = null
)

enum class StepStatus {
    SUCCESS,
    INSUFFICIENT,
    SKIPPED,
    EXECUTED_DB,
    NEEDS_CONFIRMATION
}

data class ExecutedStepTrace(
    val stepNumber: Int,
    val title: String,
    val detail: String,
    val status: StepStatus
)

data class AlternativeOption(
    val label: String,
    val walletName: String?,
    val categoryName: String?,
    val availableAmount: Long
)

data class PlanExecutionResult(
    val intent: String,
    val goal: String,
    val traces: List<ExecutedStepTrace>,
    val executedTransaction: Transaction? = null,
    val executedTransactions: List<Transaction> = emptyList(),
    val transactionProposal: ParsedTransactionProposal? = null,
    val pendingProposals: List<ParsedTransactionProposal> = emptyList(),
    val alternativeOptions: List<AlternativeOption> = emptyList(),
    val deterministicSummary: String = ""
)
