package com.example.vevyl.data.ai

import android.content.Context
import android.util.Log
import com.example.vevyl.ai.planner.AlternativeOption
import com.example.vevyl.ai.planner.ExecutedStepTrace
import com.example.vevyl.ai.planner.StepStatus
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.presentation.ai.ChatMessage
import com.example.vevyl.presentation.ai.MessageSender
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Local offline storage for AI chat conversation history.
 * Persists full message records (including execution plan steps, auto-saved transactions,
 * and confirmation cards) atomically inside app-private storage.
 */
open class ChatHistoryStorage(
    private val historyFile: File
) {
    constructor(context: Context) : this(File(context.filesDir, HISTORY_FILE_NAME))

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    open suspend fun loadMessages(): List<ChatMessage> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (!historyFile.exists() || historyFile.length() == 0L) {
                    return@withLock emptyList()
                }
                val content = historyFile.readText()
                if (content.isBlank()) return@withLock emptyList()
                val stored = json.decodeFromString<List<StoredChatMessage>>(content)
                stored.map { it.toChatMessage() }
            } catch (e: Exception) {
                Log.w(TAG, "Failed loading chat history", e)
                emptyList()
            }
        }
    }

    open suspend fun saveMessages(messages: List<ChatMessage>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                historyFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                val stored = messages.map { it.toStored() }
                val encoded = json.encodeToString(stored)
                val tempFile = File(historyFile.parentFile, "${historyFile.name}.tmp")
                tempFile.writeText(encoded)
                if (historyFile.exists()) {
                    historyFile.delete()
                }
                if (!tempFile.renameTo(historyFile)) {
                    tempFile.copyTo(historyFile, overwrite = true)
                    tempFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed saving chat history", e)
            }
        }
    }

    open suspend fun clearMessages() = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (historyFile.exists()) {
                    historyFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed clearing chat history", e)
            }
        }
    }

    @Serializable
    private data class StoredChatMessage(
        val id: String,
        val sender: String,
        val text: String,
        val timestamp: Long,
        val proposal: StoredProposal? = null,
        val pendingProposals: List<StoredProposal> = emptyList(),
        val planGoal: String? = null,
        val executedSteps: List<StoredStepTrace> = emptyList(),
        val executedTransaction: StoredTransaction? = null,
        val executedTransactions: List<StoredTransaction> = emptyList(),
        val alternativeOptions: List<StoredAlternativeOption> = emptyList(),
        val isProposalConfirmed: Boolean = false,
        val isAutoTxUndone: Boolean = false
    )

    @Serializable
    private data class StoredProposal(
        val type: String,
        val amount: Long,
        val categoryName: String? = null,
        val walletName: String? = null,
        val description: String? = null
    )

    @Serializable
    private data class StoredStepTrace(
        val stepNumber: Int,
        val title: String,
        val detail: String,
        val status: String
    )

    @Serializable
    private data class StoredTransaction(
        val id: String,
        val walletId: Long,
        val categoryId: Long? = null,
        val type: String,
        val amount: Long,
        val description: String? = null,
        val transactionDate: Long,
        val walletName: String? = null,
        val categoryName: String? = null
    )

    @Serializable
    private data class StoredAlternativeOption(
        val label: String,
        val walletName: String? = null,
        val categoryName: String? = null,
        val availableAmount: Long
    )

    private fun ChatMessage.toStored(): StoredChatMessage = StoredChatMessage(
        id = id,
        sender = sender.name,
        text = text,
        timestamp = timestamp,
        proposal = proposal?.toStoredProposal(),
        pendingProposals = pendingProposals.map { it.toStoredProposal() },
        planGoal = planGoal,
        executedSteps = executedSteps.map {
            StoredStepTrace(
                stepNumber = it.stepNumber,
                title = it.title,
                detail = it.detail,
                status = it.status.name
            )
        },
        executedTransaction = executedTransaction?.toStoredTx(),
        executedTransactions = executedTransactions.map { it.toStoredTx() },
        alternativeOptions = alternativeOptions.map {
            StoredAlternativeOption(
                label = it.label,
                walletName = it.walletName,
                categoryName = it.categoryName,
                availableAmount = it.availableAmount
            )
        },
        isProposalConfirmed = isProposalConfirmed,
        isAutoTxUndone = isAutoTxUndone
    )

    private fun StoredChatMessage.toChatMessage(): ChatMessage = ChatMessage(
        id = id,
        sender = runCatching { MessageSender.valueOf(sender) }.getOrDefault(MessageSender.ASSISTANT),
        text = text,
        timestamp = timestamp,
        proposal = proposal?.toDomainProposal(),
        pendingProposals = pendingProposals.map { it.toDomainProposal() },
        planGoal = planGoal,
        executedSteps = executedSteps.map {
            ExecutedStepTrace(
                stepNumber = it.stepNumber,
                title = it.title,
                detail = it.detail,
                status = runCatching { StepStatus.valueOf(it.status) }.getOrDefault(StepStatus.SUCCESS)
            )
        },
        executedTransaction = executedTransaction?.toDomainTx(),
        executedTransactions = executedTransactions.map { it.toDomainTx() },
        alternativeOptions = alternativeOptions.map {
            AlternativeOption(
                label = it.label,
                walletName = it.walletName,
                categoryName = it.categoryName,
                availableAmount = it.availableAmount
            )
        },
        isProposalConfirmed = isProposalConfirmed,
        isAutoTxUndone = isAutoTxUndone
    )

    private fun ParsedTransactionProposal.toStoredProposal(): StoredProposal = StoredProposal(
        type = type.name,
        amount = amount,
        categoryName = categoryName,
        walletName = walletName,
        description = description
    )

    private fun StoredProposal.toDomainProposal(): ParsedTransactionProposal = ParsedTransactionProposal(
        type = runCatching { CategoryType.valueOf(type) }.getOrDefault(CategoryType.EXPENSE),
        amount = amount,
        categoryName = categoryName,
        walletName = walletName,
        description = description
    )

    private fun Transaction.toStoredTx(): StoredTransaction = StoredTransaction(
        id = id,
        walletId = walletId,
        categoryId = categoryId,
        type = type.name,
        amount = amount,
        description = description,
        transactionDate = transactionDate,
        walletName = walletName,
        categoryName = categoryName
    )

    private fun StoredTransaction.toDomainTx(): Transaction = Transaction(
        id = id,
        walletId = walletId,
        categoryId = categoryId,
        type = runCatching { CategoryType.valueOf(type) }.getOrDefault(CategoryType.EXPENSE),
        amount = amount,
        description = description,
        transactionDate = transactionDate,
        walletName = walletName,
        categoryName = categoryName
    )

    companion object {
        private const val TAG = "ChatHistoryStorage"
        private const val HISTORY_FILE_NAME = "ai_chat_history.json"
    }
}
