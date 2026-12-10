package com.example.vevyl.presentation.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Wallet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionSheet(
    wallets: List<Wallet>,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onSaveTransaction: (walletId: Long, categoryId: Long?, type: CategoryType, amount: Long, description: String?, date: Long) -> Unit,
    onSaveTransfer: (sourceWalletId: Long, destWalletId: Long, amount: Long, description: String?, date: Long) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var amountText by remember { mutableStateOf("") }
    var descriptionText by remember { mutableStateOf("") }

    var selectedWallet by remember { mutableStateOf(wallets.firstOrNull()) }
    var selectedDestWallet by remember { mutableStateOf(wallets.getOrNull(1) ?: wallets.firstOrNull()) }

    val expenseCategories = remember(categories) { categories.filter { it.type == CategoryType.EXPENSE } }
    val incomeCategories = remember(categories) { categories.filter { it.type == CategoryType.INCOME } }

    var selectedCategory by remember(selectedTabIndex) {
        mutableStateOf(if (selectedTabIndex == 0) expenseCategories.firstOrNull() else incomeCategories.firstOrNull())
    }

    var walletDropdownExpanded by remember { mutableStateOf(false) }
    var destWalletDropdownExpanded by remember { mutableStateOf(false) }
    var categoryDropdownExpanded by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            Text(
                text = "Tambah Transaksi",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(12.dp))

            PrimaryTabRow(selectedTabIndex = selectedTabIndex) {
                Tab(
                    selected = selectedTabIndex == 0,
                    onClick = { selectedTabIndex = 0; selectedCategory = expenseCategories.firstOrNull() },
                    text = { Text("Pengeluaran") }
                )
                Tab(
                    selected = selectedTabIndex == 1,
                    onClick = { selectedTabIndex = 1; selectedCategory = incomeCategories.firstOrNull() },
                    text = { Text("Pemasukan") }
                )
                Tab(
                    selected = selectedTabIndex == 2,
                    onClick = { selectedTabIndex = 2 },
                    text = { Text("Transfer") }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = amountText,
                onValueChange = { if (it.all { char -> char.isDigit() }) amountText = it },
                label = { Text("Nominal (Rp)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(12.dp))

            ExposedDropdownMenuBox(
                expanded = walletDropdownExpanded,
                onExpandedChange = { walletDropdownExpanded = !walletDropdownExpanded }
            ) {
                OutlinedTextField(
                    value = selectedWallet?.name ?: "Pilih Dompet",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(if (selectedTabIndex == 2) "Dompet Asal" else "Dompet") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = walletDropdownExpanded) },
                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = walletDropdownExpanded,
                    onDismissRequest = { walletDropdownExpanded = false }
                ) {
                    wallets.forEach { wallet ->
                        DropdownMenuItem(
                            text = { Text(wallet.name) },
                            onClick = {
                                selectedWallet = wallet
                                walletDropdownExpanded = false
                            }
                        )
                    }
                }
            }

            if (selectedTabIndex == 2) {
                Spacer(modifier = Modifier.height(12.dp))
                ExposedDropdownMenuBox(
                    expanded = destWalletDropdownExpanded,
                    onExpandedChange = { destWalletDropdownExpanded = !destWalletDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedDestWallet?.name ?: "Pilih Dompet Tujuan",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Dompet Tujuan") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = destWalletDropdownExpanded) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = destWalletDropdownExpanded,
                        onDismissRequest = { destWalletDropdownExpanded = false }
                    ) {
                        wallets.filter { it.id != selectedWallet?.id }.forEach { wallet ->
                            DropdownMenuItem(
                                text = { Text(wallet.name) },
                                onClick = {
                                    selectedDestWallet = wallet
                                    destWalletDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                val currentCategoryList = if (selectedTabIndex == 0) expenseCategories else incomeCategories
                ExposedDropdownMenuBox(
                    expanded = categoryDropdownExpanded,
                    onExpandedChange = { categoryDropdownExpanded = !categoryDropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedCategory?.name ?: "Pilih Kategori",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Kategori") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryDropdownExpanded) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = categoryDropdownExpanded,
                        onDismissRequest = { categoryDropdownExpanded = false }
                    ) {
                        currentCategoryList.forEach { category ->
                            DropdownMenuItem(
                                text = { Text(category.name) },
                                onClick = {
                                    selectedCategory = category
                                    categoryDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = descriptionText,
                onValueChange = { descriptionText = it },
                label = { Text("Catatan / Deskripsi (Opsional)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Spacer(modifier = Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = {
                        val amount = amountText.toLongOrNull() ?: 0L
                        if (amount > 0 && selectedWallet != null) {
                            if (selectedTabIndex == 2) {
                                val dest = selectedDestWallet
                                if (dest != null && dest.id != selectedWallet!!.id) {
                                    onSaveTransfer(
                                        selectedWallet!!.id,
                                        dest.id,
                                        amount,
                                        descriptionText.ifBlank { null },
                                        System.currentTimeMillis()
                                    )
                                    onDismiss()
                                }
                            } else {
                                onSaveTransaction(
                                    selectedWallet!!.id,
                                    selectedCategory?.id,
                                    if (selectedTabIndex == 0) CategoryType.EXPENSE else CategoryType.INCOME,
                                    amount,
                                    descriptionText.ifBlank { null },
                                    System.currentTimeMillis()
                                )
                                onDismiss()
                            }
                        }
                    },
                    enabled = amountText.isNotBlank() && (amountText.toLongOrNull() ?: 0L) > 0 && selectedWallet != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Simpan Transaksi")
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
