package com.example.vevyl.presentation.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.vevyl.presentation.common.CurrencyFormatter

@Composable
fun InitialAllocationDialog(
    isAiModelLoaded: Boolean,
    activeModelName: String?,
    onDismiss: () -> Unit,
    onApplyAllocation: (initialBalance: Long, needsAmount: Long, wantsAmount: Long, savingsAmount: Long) -> Unit
) {
    var balanceText by remember { mutableStateOf("") }
    var needsPercent by remember { mutableFloatStateOf(0.50f) }
    var wantsPercent by remember { mutableFloatStateOf(0.30f) }
    var savingsPercent by remember { mutableFloatStateOf(0.20f) }

    val initialAmount = balanceText.toLongOrNull() ?: 0L
    val needsAmount = (initialAmount * needsPercent).toLong()
    val wantsAmount = (initialAmount * wantsPercent).toLong()
    val savingsAmount = (initialAmount * savingsPercent).toLong()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Atur Saldo Awal & Alokasi Anggaran") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = balanceText,
                    onValueChange = { if (it.all { char -> char.isDigit() }) balanceText = it },
                    label = { Text("Input Total Saldo / Pendapatan (Rp)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isAiModelLoaded) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isAiModelLoaded) Icons.Default.AutoAwesome else Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isAiModelLoaded) "✨ Pembagian Otomatis Direkomendasikan oleh AI ($activeModelName)"
                            else "⚙️ Alokasi Manual (Unduh AI Model untuk Rekomendasi Otomatis)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (initialAmount > 0) {
                    Text(
                        text = "Rencana Pembagian Anggaran:",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("1. Kebutuhan Pokok (${(needsPercent * 100).toInt()}%):", style = MaterialTheme.typography.bodySmall)
                            Text(CurrencyFormatter.formatRupiah(needsAmount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                        if (!isAiModelLoaded) {
                            Slider(
                                value = needsPercent,
                                onValueChange = {
                                    needsPercent = it
                                    val rem = 1f - needsPercent
                                    wantsPercent = rem * 0.6f
                                    savingsPercent = rem * 0.4f
                                }
                            )
                        }
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("2. Keinginan & Hiburan (${(wantsPercent * 100).toInt()}%):", style = MaterialTheme.typography.bodySmall)
                            Text(CurrencyFormatter.formatRupiah(wantsAmount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }

                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("3. Tabungan & Investasi (${(savingsPercent * 100).toInt()}%):", style = MaterialTheme.typography.bodySmall)
                            Text(CurrencyFormatter.formatRupiah(savingsAmount), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (initialAmount > 0) {
                        onApplyAllocation(initialAmount, needsAmount, wantsAmount, savingsAmount)
                    }
                },
                enabled = initialAmount > 0
            ) {
                Text("Terapkan Alokasi Saldo")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}
