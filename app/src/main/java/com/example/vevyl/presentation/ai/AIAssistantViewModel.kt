package com.example.vevyl.presentation.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.AlternativeOption
import com.example.vevyl.ai.planner.ExecutedStepTrace
import com.example.vevyl.ai.processor.AIProcessor
import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.data.ai.ChatHistoryStorage
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: MessageSender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val proposal: ParsedTransactionProposal? = null,
    val pendingProposals: List<ParsedTransactionProposal> = emptyList(),
    val planGoal: String? = null,
    val executedSteps: List<ExecutedStepTrace> = emptyList(),
    val executedTransaction: Transaction? = null,
    val executedTransactions: List<Transaction> = emptyList(),
    val alternativeOptions: List<AlternativeOption> = emptyList(),
    val isProposalConfirmed: Boolean = false,
    val isAutoTxUndone: Boolean = false
)

enum class MessageSender {
    USER,
    ASSISTANT
}

data class AIAssistantUiState(
    val messages: List<ChatMessage> = emptyList(),
    val isProcessing: Boolean = false,
    val isModelLoaded: Boolean = false,
    val activeModelName: String? = null,
    val hasHistoryToClear: Boolean = false
)

class AIAssistantViewModel(
    private val transactionRepository: TransactionRepository,
    private val walletRepository: WalletRepository,
    private val categoryRepository: CategoryRepository,
    private val budgetRepository: BudgetRepository,
    private val localLLMEngine: LocalLLMEngine,
    private val modelManager: ModelManager? = null,
    private val chatHistoryStorage: ChatHistoryStorage? = null
) : ViewModel() {

    private val toolRegistry = FinancialToolRegistry(
        transactionRepository = transactionRepository,
        walletRepository = walletRepository,
        categoryRepository = categoryRepository,
        budgetRepository = budgetRepository
    )

    private val aiProcessor = AIProcessor(
        toolRegistry = toolRegistry,
        llmEngine = localLLMEngine
    )

    private var currentPromptJob: Job? = null
    private var activeRequestId: Long = 0L

    private val _uiState = MutableStateFlow(
        AIAssistantUiState(
            messages = listOf(createWelcomeMessage()),
            hasHistoryToClear = false
        )
    )
    val uiState: StateFlow<AIAssistantUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val savedMessages = chatHistoryStorage?.loadMessages().orEmpty()
            if (savedMessages.isNotEmpty()) {
                updateMessages(savedMessages, persist = false)
            }
        }

        modelManager?.let { manager ->
            viewModelScope.launch {
                manager.modelsState.collect { models ->
                    val active = models.find { it.isActive }
                    _uiState.value = _uiState.value.copy(
                        isModelLoaded = active?.isDownloaded == true,
                        activeModelName = active?.name
                    )
                }
            }
        }
    }

    fun sendMessage(prompt: String) {
        if (prompt.isBlank() || _uiState.value.isProcessing) return

        val userMsg = ChatMessage(sender = MessageSender.USER, text = prompt.trim())
        val updatedAfterUser = _uiState.value.messages + userMsg
        _uiState.value = _uiState.value.copy(
            messages = updatedAfterUser,
            isProcessing = true,
            hasHistoryToClear = computeHasHistory(updatedAfterUser)
        )
        persistHistoryAsync(updatedAfterUser)

        val requestId = ++activeRequestId
        currentPromptJob = viewModelScope.launch {
            try {
                val response = aiProcessor.processQuery(prompt.trim())
                // Ignore stale result if prompt was cancelled or history cleared while native JNI ran
                if (requestId != activeRequestId) return@launch

                val aiMsg = ChatMessage(
                    sender = MessageSender.ASSISTANT,
                    text = response.replyText,
                    proposal = response.transactionProposal,
                    pendingProposals = response.pendingProposals,
                    planGoal = response.planGoal,
                    executedSteps = response.executedSteps,
                    executedTransaction = response.executedTransaction,
                    executedTransactions = response.executedTransactions,
                    alternativeOptions = response.alternativeOptions
                )

                val updated = _uiState.value.messages + aiMsg
                _uiState.value = _uiState.value.copy(
                    messages = updated,
                    isProcessing = false,
                    hasHistoryToClear = computeHasHistory(updated)
                )
                persistHistoryAsync(updated)
            } catch (_: CancellationException) {
                // Cancellation handled cleanly in cancelCurrentPrompt() / clearChatHistory()
            } catch (e: Throwable) {
                if (requestId != activeRequestId) return@launch
                val errMsg = ChatMessage(
                    sender = MessageSender.ASSISTANT,
                    text = "Waduh, ada kendala waktu memproses pesanmu (${e.localizedMessage ?: "error tidak dikenal"}). Coba kirim ulang ya!"
                )
                val updated = _uiState.value.messages + errMsg
                _uiState.value = _uiState.value.copy(
                    messages = updated,
                    isProcessing = false,
                    hasHistoryToClear = computeHasHistory(updated)
                )
                persistHistoryAsync(updated)
            }
        }
    }

    fun cancelCurrentPrompt() {
        if (!_uiState.value.isProcessing) return
        activeRequestId++
        currentPromptJob?.cancel()
        currentPromptJob = null

        val cancelMsg = ChatMessage(
            sender = MessageSender.ASSISTANT,
            text = "Oke, proses prompt barusan udah aku batalkan ya."
        )
        val updated = _uiState.value.messages + cancelMsg
        _uiState.value = _uiState.value.copy(
            messages = updated,
            isProcessing = false,
            hasHistoryToClear = computeHasHistory(updated)
        )
        persistHistoryAsync(updated)
    }

    fun clearChatHistory() {
        activeRequestId++
        currentPromptJob?.cancel()
        currentPromptJob = null

        val fresh = listOf(createWelcomeMessage())
        _uiState.value = _uiState.value.copy(
            messages = fresh,
            isProcessing = false,
            hasHistoryToClear = false
        )
        viewModelScope.launch {
            chatHistoryStorage?.clearMessages()
        }
    }

    fun confirmProposals(messageId: String, proposals: List<ParsedTransactionProposal>) {
        if (proposals.isEmpty()) return
        viewModelScope.launch {
            val wallets = walletRepository.getActiveWallets().first()
            var savedCount = 0
            var lastError: String? = null

            for (proposal in proposals) {
                val categories = categoryRepository.getCategoriesByType(proposal.type).first()
                val walletId = wallets.find { it.name.equals(proposal.walletName, ignoreCase = true) }?.id
                    ?: wallets.firstOrNull()?.id ?: 1L
                val categoryId = categories.find { it.name.equals(proposal.categoryName, ignoreCase = true) }?.id
                    ?: categories.firstOrNull()?.id

                val transaction = Transaction(
                    id = UUID.randomUUID().toString(),
                    walletId = walletId,
                    categoryId = categoryId,
                    type = proposal.type,
                    amount = proposal.amount,
                    description = proposal.description,
                    transactionDate = System.currentTimeMillis()
                )
                val result = transactionRepository.addTransaction(transaction)
                if (result.isSuccess) {
                    savedCount++
                } else {
                    lastError = result.exceptionOrNull()?.message
                }
            }

            val allOk = savedCount == proposals.size
            val first = proposals.first()
            val replyText = if (allOk) {
                if (proposals.size > 1) {
                    "Sip, beres! Semua ${proposals.size} transaksi udah tersimpan rapi (Dompet: ${first.walletName ?: "Cash"}, Kategori: ${first.categoryName ?: "Umum"}) 👍"
                } else {
                    "Sip, beres! Transaksinya udah tersimpan rapi (Dompet: ${first.walletName ?: "Cash"}, Kategori: ${first.categoryName ?: "Umum"}) 👍"
                }
            } else {
                "Waduh, gagal nyimpen sebagian transaksi nih ($savedCount/${proposals.size} tersimpan): $lastError"
            }

            val updated = _uiState.value.messages.map { msg ->
                if (msg.id == messageId && allOk) msg.copy(isProposalConfirmed = true) else msg
            } + ChatMessage(sender = MessageSender.ASSISTANT, text = replyText)

            updateMessages(updated, persist = true)
        }
    }

    fun undoAutoExecutedTransactions(messageId: String, transactions: List<Transaction>) {
        if (transactions.isEmpty()) return
        viewModelScope.launch {
            var allOk = true
            var lastError: String? = null
            for (tx in transactions) {
                val res = toolRegistry.undoTransaction(tx)
                if (res.isFailure) {
                    allOk = false
                    lastError = res.exceptionOrNull()?.message
                }
            }
            val replyText = if (allOk) {
                if (transactions.size > 1) {
                    "Oke aman, semua ${transactions.size} transaksi otomatisnya udah aku batalin dan saldo dompet balik lagi kayak semula 👌"
                } else {
                    "Oke aman, transaksi otomatisnya udah aku batalin dan saldo dompet balik lagi kayak semula 👌"
                }
            } else {
                "Hmm, gagal ngebatalin transaksi nih: $lastError"
            }
            val updated = _uiState.value.messages.map { msg ->
                if (msg.id == messageId && allOk) msg.copy(isAutoTxUndone = true) else msg
            } + ChatMessage(sender = MessageSender.ASSISTANT, text = replyText)

            updateMessages(updated, persist = true)
        }
    }

    private fun updateMessages(messages: List<ChatMessage>, persist: Boolean) {
        _uiState.value = _uiState.value.copy(
            messages = messages,
            hasHistoryToClear = computeHasHistory(messages)
        )
        if (persist) {
            persistHistoryAsync(messages)
        }
    }

    private fun persistHistoryAsync(messages: List<ChatMessage>) {
        viewModelScope.launch {
            chatHistoryStorage?.saveMessages(messages)
        }
    }

    private fun computeHasHistory(messages: List<ChatMessage>): Boolean {
        return messages.size > 1 || messages.any { it.sender == MessageSender.USER }
    }

    private fun createWelcomeMessage(): ChatMessage = ChatMessage(
        sender = MessageSender.ASSISTANT,
        text = "Hai! Aku Vevyl, teman finansial offline kamu ✨ Santai aja, mau tanya rekomendasi jajan, cek sisa budget, atau sekalian aku bantu cek & catat transaksi kalau dananya aman?"
    )
}
