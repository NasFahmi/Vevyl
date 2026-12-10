package com.example.vevyl.data.repository

import com.example.vevyl.data.local.dao.WalletDao
import com.example.vevyl.data.mapper.toDomain
import com.example.vevyl.data.mapper.toEntity
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class WalletRepositoryImpl(
    private val walletDao: WalletDao
) : WalletRepository {

    override fun getActiveWallets(): Flow<List<Wallet>> {
        return walletDao.getActiveWallets().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getAllWallets(): Flow<List<Wallet>> {
        return walletDao.getAllWallets().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override fun getWalletById(id: Long): Flow<Wallet?> {
        return walletDao.getWalletById(id).map { it?.toDomain() }
    }

    override suspend fun addWallet(wallet: Wallet): Long {
        return walletDao.insertWallet(wallet.toEntity())
    }

    override suspend fun updateWallet(wallet: Wallet) {
        walletDao.updateWallet(wallet.toEntity())
    }

    override suspend fun deleteWallet(wallet: Wallet) {
        walletDao.deleteWallet(wallet.toEntity())
    }
}
