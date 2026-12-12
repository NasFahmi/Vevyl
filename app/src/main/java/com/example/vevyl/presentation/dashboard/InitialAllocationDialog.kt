package com.example.vevyl.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.vevyl.ai.planner.BudgetAllocationItem
import com.example.vevyl.ai.planner.BudgetBucketKind
import com.example.vevyl.ai.planner.BudgetBucketOption
import com.example.vevyl.ai.planner.BudgetRecommendationResult
import com.example.vevyl.ai.planner.PersonalBudgetAllocator
import com.example.vevyl.presentation.common.CurrencyFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InitialAllocationDialog(
    isAiModelLoaded: Boolean,
    activeModelName: String?,
    isGeneratingRecommendation: Boolean,
    recommendation: BudgetRecommendationResult?,
    onRequestRecommendation: (totalIncome: Long, selectedBuckets: List<BudgetBucketOption>) -> Unit,
    onDismiss: () -> Unit,
    onApplyAllocation: (totalIncome: Long, items: List<BudgetAllocationItem>) -> Unit
) {
    var incomeText by remember { mutableStateOf("") }
    val allBuckets = remember {
        mutableStateListOf<BudgetBucketOption>().apply {
            addAll(PersonalBudgetAllocator.PRESET_BUCKETS)
        }
    }
    var selectedIds by remember { mutableStateOf(PersonalBudgetAllocator.DEFAULT_SELECTED_IDS) }

    var showCustomInput by remember { mutableStateOf(false) }
    var customName by remember { mutableStateOf("") }
    var customIsReserve by remember { mutableStateOf(false) }

    // Editable copy of AI-recommended items so user can fine-tune percentages if desired
    var editableItems by remember { mutableStateOf<List<BudgetAllocationItem>>(emptyList()) }

    LaunchedEffect(recommendation) {
        editableItems = recommendation?.items ?: emptyList()
    }

    val incomeAmount = incomeText.toLongOrNull() ?: 0L
    val selectedBuckets = allBuckets.filter { it.id in selectedIds }
    val totalPercent = editableItems.sumOf { it.percentage }

    val quickAmounts = listOf(
        "2 jt" to 2_000_000L,
        "5 jt" to 5_000_000L,
        "8 jt" to 8_000_000L,
        "10 jt" to 10_000_000L
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Personal Budgeting AI",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Input nominal pemasukanmu dulu, lalu pilih mau dibagi ke pos apa saja. Vevyl AI bakal kasih rekomendasi pembagian yang pas!",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Step 1: Nominal Pemasukan
                OutlinedTextField(
                    value = incomeText,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() }) {
                            incomeText = raw
                            if (editableItems.isNotEmpty()) {
                                val updatedIncome = raw.toLongOrNull() ?: 0L
                                editableItems = recalculateAmounts(updatedIncome, editableItems)
                            }
                        }
                    },
                    label = { Text("1. Nominal Pemasukan (Rp)") },
                    placeholder = { Text("Contoh: 5000000") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quickAmounts.forEach { (label, value) ->
                        AssistChip(
                            onClick = {
                                incomeText = value.toString()
                                if (editableItems.isNotEmpty()) {
                                    editableItems = recalculateAmounts(value, editableItems)
                                }
                            },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                // Step 2: Pilih Pos Pembagian
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "2. Mau dibagi ke apa saja? (${selectedBuckets.size} dipilih)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { showCustomInput = !showCustomInput }) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(2.dp))
                        Text("Pos Custom", style = MaterialTheme.typography.labelSmall)
                    }
                }

                if (showCustomInput) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = customName,
                                onValueChange = { customName = it },
                                label = { Text("Nama Pos Baru (mis. Skincare / Cicilan)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !customIsReserve,
                                    onClick = { customIsReserve = false },
                                    label = { Text("Anggaran Belanja", style = MaterialTheme.typography.labelSmall) }
                                )
                                FilterChip(
                                    selected = customIsReserve,
                                    onClick = { customIsReserve = true },
                                    label = { Text("Dompet Tabungan", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            Button(
                                onClick = {
                                    val trimmed = customName.trim()
                                    if (trimmed.isNotBlank()) {
                                        val id = "custom_${trimmed.lowercase().replace(Regex("[^a-z0-9]+"), "_")}_${allBuckets.size}"
                                        val newBucket = BudgetBucketOption(
                                            id = id,
                                            name = trimmed,
                                            kind = if (customIsReserve) BudgetBucketKind.RESERVE_WALLET else BudgetBucketKind.EXPENSE_BUDGET,
                                            defaultWeight = 10,
                                            icon = if (customIsReserve) "savings" else "category",
                                            colorHex = if (customIsReserve) "#1565C0" else "#607D8B",
                                            isCustom = true
                                        )
                                        allBuckets.add(newBucket)
                                        selectedIds = selectedIds + id
                                        customName = ""
                                        showCustomInput = false
                                    }
                                },
                                enabled = customName.trim().isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Tambahkan Pos")
                            }
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allBuckets.forEach { bucket ->
                        val isSelected = bucket.id in selectedIds
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedIds = if (isSelected) {
                                    if (selectedIds.size > 1) selectedIds - bucket.id else selectedIds
                                } else {
                                    selectedIds + bucket.id
                                }
                            },
                            leadingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            label = { Text(bucket.name, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                // Step 3: Trigger AI Recommendation
                OutlinedButton(
                    onClick = { onRequestRecommendation(incomeAmount, selectedBuckets) },
                    enabled = incomeAmount > 0L && selectedBuckets.isNotEmpty() && !isGeneratingRecommendation,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isGeneratingRecommendation) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Vevyl AI lagi ngitung pembagiannya...")
                    } else {
                        Icon(imageVector = Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (isAiModelLoaded) "Minta Rekomendasi AI ($activeModelName)"
                            else "Hitung Rekomendasi Pembagian"
                        )
                    }
                }

                // Step 4: Display AI Recommendation + Fine-tuning
                if (recommendation != null && editableItems.isNotEmpty()) {
                    HorizontalDivider()

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = if (recommendation.generatedByLlm) "✨ Saran Vevyl AI (${activeModelName ?: "Local LLM"})"
                                else "✨ Rekomendasi Cerdas Vevyl",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = recommendation.aiAdvice,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    editableItems.forEachIndexed { index, item ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.bucket.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = if (item.bucket.kind == BudgetBucketKind.RESERVE_WALLET) "Dompet Cadangan" else "Anggaran Bulanan",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                if (item.percentage > 5) {
                                                    editableItems = updatePercentageAt(incomeAmount, editableItems, index, item.percentage - 5)
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Remove, contentDescription = "Kurangi", modifier = Modifier.size(16.dp))
                                        }
                                        Text(
                                            text = "${item.percentage}%",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(
                                            onClick = {
                                                if (item.percentage < 95) {
                                                    editableItems = updatePercentageAt(incomeAmount, editableItems, index, item.percentage + 5)
                                                }
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Add, contentDescription = "Tambah", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }

                                Text(
                                    text = CurrencyFormatter.formatRupiah(item.amount),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                if (item.reason.isNotBlank()) {
                                    Text(
                                        text = item.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Total Alokasi: $totalPercent%",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (totalPercent == 100) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                        )
                        if (totalPercent != 100) {
                            TextButton(
                                onClick = {
                                    val allocator = PersonalBudgetAllocator()
                                    editableItems = allocator.normalizeToExact100(
                                        incomeAmount,
                                        editableItems.map { Triple(it.bucket, it.percentage, it.reason) }
                                    )
                                }
                            ) {
                                Text("Pas-kan 100%", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (incomeAmount > 0L && editableItems.isNotEmpty()) {
                        val finalItems = if (totalPercent == 100) {
                            editableItems
                        } else {
                            PersonalBudgetAllocator().normalizeToExact100(
                                incomeAmount,
                                editableItems.map { Triple(it.bucket, it.percentage, it.reason) }
                            )
                        }
                        onApplyAllocation(incomeAmount, finalItems)
                    }
                },
                enabled = incomeAmount > 0L && editableItems.isNotEmpty() && !isGeneratingRecommendation
            ) {
                Text("Terapkan Pembagian")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

private fun updatePercentageAt(
    totalIncome: Long,
    items: List<BudgetAllocationItem>,
    index: Int,
    newPercent: Int
): List<BudgetAllocationItem> {
    val updated = items.mapIndexed { i, item ->
        if (i == index) item.copy(percentage = newPercent.coerceIn(1, 99)) else item
    }
    return recalculateAmounts(totalIncome, updated)
}

private fun recalculateAmounts(
    totalIncome: Long,
    items: List<BudgetAllocationItem>
): List<BudgetAllocationItem> {
    val sumPct = items.sumOf { it.percentage }
    return if (sumPct == 100) {
        var remaining = totalIncome
        items.mapIndexed { idx, item ->
            val amt = if (idx == items.lastIndex) {
                remaining.coerceAtLeast(0L)
            } else {
                val c = (totalIncome * item.percentage) / 100L
                remaining -= c
                c
            }
            item.copy(amount = amt)
        }
    } else {
        items.map { item ->
            item.copy(amount = (totalIncome * item.percentage) / 100L)
        }
    }
}
