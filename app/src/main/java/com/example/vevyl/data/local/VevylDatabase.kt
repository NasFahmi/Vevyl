package com.example.vevyl.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.vevyl.data.local.dao.BudgetDao
import com.example.vevyl.data.local.dao.CategoryDao
import com.example.vevyl.data.local.dao.TransactionDao
import com.example.vevyl.data.local.dao.TransferDao
import com.example.vevyl.data.local.dao.WalletDao
import com.example.vevyl.data.local.entity.BudgetEntity
import com.example.vevyl.data.local.entity.CategoryEntity
import com.example.vevyl.data.local.entity.TransactionEntity
import com.example.vevyl.data.local.entity.TransferEntity
import com.example.vevyl.data.local.entity.WalletEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        WalletEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        TransferEntity::class,
        BudgetEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class VevylDatabase : RoomDatabase() {

    abstract fun walletDao(): WalletDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun transferDao(): TransferDao
    abstract fun budgetDao(): BudgetDao

    companion object {
        @Volatile
        private var INSTANCE: VevylDatabase? = null

        fun getDatabase(context: Context): VevylDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    VevylDatabase::class.java,
                    "vevyl_database"
                )
                    .addCallback(DatabaseCallback())
                    .build()
                INSTANCE = instance
                instance
            }
        }

        private class DatabaseCallback : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                INSTANCE?.let { database ->
                    CoroutineScope(Dispatchers.IO).launch {
                        populateDefaultData(database)
                    }
                }
            }
        }

        private suspend fun populateDefaultData(database: VevylDatabase) {
            database.walletDao().insertWallet(
                WalletEntity(
                    name = "Cash",
                    type = "CASH",
                    initialBalance = 0,
                    currentBalance = 0,
                    currency = "IDR",
                    icon = "payments",
                    color = "#4CAF50"
                )
            )

            val incomeCategories = listOf(
                CategoryEntity(name = "Gaji", type = "INCOME", icon = "work", color = "#4CAF50", isDefault = true),
                CategoryEntity(name = "Bisnis", type = "INCOME", icon = "store", color = "#2196F3", isDefault = true),
                CategoryEntity(name = "Freelance", type = "INCOME", icon = "laptop", color = "#9C27B0", isDefault = true),
                CategoryEntity(name = "Investasi", type = "INCOME", icon = "trending_up", color = "#FF9800", isDefault = true),
                CategoryEntity(name = "Hadiah", type = "INCOME", icon = "card_giftcard", color = "#E91E63", isDefault = true),
                CategoryEntity(name = "Pendapatan Lainnya", type = "INCOME", icon = "attach_money", color = "#607D8B", isDefault = true)
            )

            val expenseCategories = listOf(
                CategoryEntity(name = "Makanan & Minuman", type = "EXPENSE", icon = "restaurant", color = "#F44336", isDefault = true),
                CategoryEntity(name = "Transportasi", type = "EXPENSE", icon = "directions_bus", color = "#FF9800", isDefault = true),
                CategoryEntity(name = "Belanja", type = "EXPENSE", icon = "shopping_cart", color = "#E91E63", isDefault = true),
                CategoryEntity(name = "Tagihan", type = "EXPENSE", icon = "receipt", color = "#9C27B0", isDefault = true),
                CategoryEntity(name = "Hiburan", type = "EXPENSE", icon = "movie", color = "#3F51B5", isDefault = true),
                CategoryEntity(name = "Kesehatan", type = "EXPENSE", icon = "local_hospital", color = "#00BCD4", isDefault = true),
                CategoryEntity(name = "Pendidikan", type = "EXPENSE", icon = "school", color = "#009688", isDefault = true),
                CategoryEntity(name = "Tempat Tinggal", type = "EXPENSE", icon = "home", color = "#795548", isDefault = true),
                CategoryEntity(name = "Perawatan Diri", type = "EXPENSE", icon = "face", color = "#FF5722", isDefault = true),
                CategoryEntity(name = "Pengeluaran Lainnya", type = "EXPENSE", icon = "more_horiz", color = "#9E9E9E", isDefault = true)
            )

            database.categoryDao().insertCategories(incomeCategories + expenseCategories)
        }
    }
}
