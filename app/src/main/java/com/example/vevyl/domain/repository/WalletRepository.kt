package com.example.vevyl.domain.repository

import com.example.vevyl.domain.model.Wallet
import kotlinx.coroutines.flow.Flow

interface WalletRepository {
    fun getActiveWallets(): Flow<List<Wallet>>
    fun getAllWallets(): Flow<List<Wallet>>
    fun getWalletById(id: Long): Flow<Wallet?>
    suspend fun addWallet(wallet: Wallet): Long
    suspend fun updateWallet(wallet: Wallet)
    suspend fun deleteWallet(wallet: Wallet)
}
