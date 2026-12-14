package com.example.vevyl.presentation.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.vevyl.ai.planner.StepStatus
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.presentation.common.CurrencyFormatter
import com.example.vevyl.presentation.common.vevylViewModel

@Composable
fun AIAssistantScreen(
    onNavigateToModelManagement: () -> Unit = {},
    viewModel: AIAssistantViewModel = vevylViewModel { container ->
        AIAssistantViewModel(
            transactionRepository = container.transactionRepository,
            walletRepository = container.walletRepository,
            categoryRepository = container.categoryRepository,
            budgetRepository = container.budgetRepository,
            localLLMEngine = container.localLLMEngine,
            modelManager = container.modelManager,
            chatHistoryStorage = container.chatHistoryStorage
        )
    }
) {
    val state by viewModel.uiState.collectAsState()
    var inputText by remember { mutableStateOf("") }
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    val suggestedQuestions = listOf(
        "Beli kopi 20k, cek jajan dulu, jika habis pakai dana darurat",
        "Misalkan beli es krim 20k rekomendasi pakai bagian mana?",
        "Berapa pengeluaran saya bulan ini?",
        "Berapa sisa budget bulan ini?",
        "Rincian saldo dompet saya"
    )

    Scaffold(
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(12.dp)
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    items(suggestedQuestions) { question ->
                        AssistChip(
                            onClick = {
                                if (!state.isProcessing) {
                                    viewModel.sendMessage(question)
                                }
                            },
                            enabled = !state.isProcessing,
                            label = { Text(question) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = { Text("Ngobrol atau tanya keuanganmu di sini...") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (state.isProcessing) {
                        IconButton(
                            onClick = { viewModel.cancelCurrentPrompt() }
                        ) {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = "Batalkan Prompt",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    } else {
                        IconButton(
                            onClick = {
                                if (inputText.isNotBlank()) {
                                    viewModel.sendMessage(inputText)
                                    inputText = ""
                                }
                            },
                            enabled = inputText.isNotBlank()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Kirim",
                                tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary else Color.Gray
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        val statusText = if (state.isModelLoaded && !state.activeModelName.isNullOrBlank()) {
                            "Aktif: ${state.activeModelName} • 100% Offline"
                        } else {
                            "Mode Fakta Terstruktur • Unduh model .task gratis untuk AI generatif"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onNavigateToModelManagement,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Kelola Model AI", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { showClearHistoryDialog = true },
                            enabled = state.hasHistoryToClear
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "Hapus Riwayat Chat",
                                tint = if (state.hasHistoryToClear) MaterialTheme.colorScheme.error else Color.Gray,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Hapus Chat",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (state.hasHistoryToClear) MaterialTheme.colorScheme.error else Color.Gray
                            )
                        }
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(state.messages, key = { it.id }) { msg ->
                    ChatMessageBubble(
                        message = msg,
                        onConfirmProposals = { proposals ->
                            viewModel.confirmProposals(msg.id, proposals)
                        },
                        onUndoAutoTransactions = { txs ->
                            viewModel.undoAutoExecutedTransactions(msg.id, txs)
                        }
                    )
                }

                if (state.isProcessing) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Vevyl lagi mikir & Sebentar ya...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = { viewModel.cancelCurrentPrompt() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "Batalkan",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            title = { Text("Hapus Semua Riwayat Chat?") },
            text = {
                Text(
                    "Apakah kamu yakin ingin menghapus semua riwayat percakapan dengan Vevyl AI? Semua pesan yang sudah tercatat akan dihapus permanen."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearChatHistory()
                        showClearHistoryDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Ya, Hapus Semua")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatMessageBubble(
    message: ChatMessage,
    onConfirmProposals: (List<ParsedTransactionProposal>) -> Unit,
    onUndoAutoTransactions: (List<Transaction>) -> Unit
) {
    val isUser = message.sender == MessageSender.USER

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        Card(
            modifier = Modifier.fillMaxWidth(0.88f),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
            ),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Structured Execution Plan Trace Card
                if (message.executedSteps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Kerangka & Eksekusi AI",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            message.planGoal?.let { goal ->
                                Text(
                                    text = goal,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            message.executedSteps.forEach { step ->
                                val (icon, tint) = when (step.status) {
                                    StepStatus.SUCCESS -> Icons.Default.CheckCircle to Color(0xFF2E7D32)
                                    StepStatus.EXECUTED_DB -> Icons.Default.Save to Color(0xFF1565C0)
                                    StepStatus.INSUFFICIENT -> Icons.Default.WarningAmber to Color(0xFFE65100)
                                    StepStatus.NEEDS_CONFIRMATION -> Icons.AutoMirrored.Filled.HelpOutline to Color(
                                        0xFF6A1B9A
                                    )

                                    StepStatus.SKIPPED -> Icons.Default.RemoveCircleOutline to Color.Gray
                                }
                                Row(
                                    modifier = Modifier.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier
                                            .padding(top = 2.dp)
                                            .size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column {
                                        Text(
                                            text = "${step.stepNumber}. ${step.title}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (step.status == StepStatus.SKIPPED) Color.Gray else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = step.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (step.status == StepStatus.SKIPPED) Color.Gray else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Auto-Executed DB Transaction(s) Card (with Undo)
                val autoSavedList = message.executedTransactions.ifEmpty {
                    listOfNotNull(message.executedTransaction)
                }
                if (autoSavedList.isNotEmpty()) {
                    val totalSaved = autoSavedList.sumOf { it.amount }
                    Spacer(modifier = Modifier.height(10.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (message.isAutoTxUndone) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                Color(0xFFE8F5E9)
                            }
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        message.isAutoTxUndone -> "Transaksi Dibatalkan"
                                        autoSavedList.size > 1 -> "${autoSavedList.size} Transaksi Tersimpan ke DB"
                                        else -> "Tersimpan Otomatis ke DB"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (message.isAutoTxUndone) Color.Gray else Color(0xFF1B5E20),
                                    modifier = Modifier.weight(1f)
                                )
                                if (!message.isAutoTxUndone) {
                                    TextButton(
                                        onClick = { onUndoAutoTransactions(autoSavedList) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Undo,
                                            contentDescription = "Batalkan",
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Urungkan",
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            if (autoSavedList.size == 1) {
                                val savedTx = autoSavedList.first()
                                Text(
                                    text = "Nominal: ${CurrencyFormatter.formatRupiah(savedTx.amount)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Black
                                )
                                Text(
                                    text = "Kategori: ${savedTx.categoryName ?: "Umum"} • Dompet: ${savedTx.walletName ?: "Cash"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.DarkGray
                                )
                            } else {
                                autoSavedList.forEach { tx ->
                                    Text(
                                        text = "• ${tx.description ?: "Transaksi"}: ${CurrencyFormatter.formatRupiah(tx.amount)} (${tx.categoryName ?: "Umum"})",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Black
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Total: ${CurrencyFormatter.formatRupiah(totalSaved)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1B5E20)
                                )
                            }
                        }
                    }
                }

                // Confirmation Proposal(s) Card with Selectable Alternative Options
                val proposalsList = message.pendingProposals.ifEmpty {
                    listOfNotNull(message.proposal)
                }
                if (proposalsList.isNotEmpty()) {
                    var selectedWallet by remember(message.id) { mutableStateOf(proposalsList.first().walletName) }
                    var selectedCategoryOverride by remember(message.id) { mutableStateOf<String?>(null) }
                    val effectiveProposals = proposalsList.map { item ->
                        item.copy(
                            walletName = selectedWallet ?: item.walletName,
                            categoryName = selectedCategoryOverride ?: item.categoryName
                        )
                    }
                    val totalPending = effectiveProposals.sumOf { it.amount }

                    Spacer(modifier = Modifier.height(12.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = when {
                                    message.isProposalConfirmed -> "Transaksi Dikonfirmasi"
                                    effectiveProposals.size > 1 -> "Konfirmasi ${effectiveProposals.size} Transaksi & Sumber Dana"
                                    else -> "Konfirmasi & Pilihan Sumber Dana"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            if (effectiveProposals.size == 1) {
                                val single = effectiveProposals.first()
                                Text(text = "Nominal: ${CurrencyFormatter.formatRupiah(single.amount)}")
                                Text(text = "Kategori: ${single.categoryName ?: "Umum"}")
                                Text(text = "Dompet: ${single.walletName ?: "Cash"}")
                                Text(text = "Catatan: ${single.description ?: "-"}")
                            } else {
                                effectiveProposals.forEach { item ->
                                    Text(
                                        text = "• ${item.description ?: "Transaksi"}: ${CurrencyFormatter.formatRupiah(item.amount)} (${item.categoryName ?: "Umum"})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Total: ${CurrencyFormatter.formatRupiah(totalPending)} • Dompet: ${selectedWallet ?: "Cash"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (message.alternativeOptions.isNotEmpty() && !message.isProposalConfirmed) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Pilih opsi sumber dana lain yang tersedia:",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    message.alternativeOptions.forEach { option ->
                                        val isSelected =
                                            (option.walletName == null || option.walletName.equals(
                                                selectedWallet,
                                                ignoreCase = true
                                            )) &&
                                                (option.categoryName == null || option.categoryName.equals(
                                                    selectedCategoryOverride ?: proposalsList.first().categoryName,
                                                    ignoreCase = true
                                                ))
                                        FilterChip(
                                            selected = isSelected,
                                            onClick = {
                                                if (option.walletName != null) selectedWallet = option.walletName
                                                if (option.categoryName != null) selectedCategoryOverride = option.categoryName
                                            },
                                            label = { Text(option.label, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = { onConfirmProposals(effectiveProposals) },
                                enabled = !message.isProposalConfirmed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(imageVector = Icons.Default.Check, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    when {
                                        message.isProposalConfirmed -> "Sudah Disimpan"
                                        effectiveProposals.size > 1 -> "Konfirmasi Simpan (${effectiveProposals.size} Item)"
                                        else -> "Konfirmasi Simpan"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
