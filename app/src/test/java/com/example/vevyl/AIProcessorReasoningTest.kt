package com.example.vevyl

import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.planner.AIPlanParser
import com.example.vevyl.ai.planner.StepStatus
import com.example.vevyl.ai.processor.AIActionParser
import com.example.vevyl.ai.processor.AIProcessor
import com.example.vevyl.ai.tools.FinancialToolRegistry
import com.example.vevyl.domain.model.Budget
import com.example.vevyl.domain.model.Category
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.domain.model.Transfer
import com.example.vevyl.domain.model.Wallet
import com.example.vevyl.domain.repository.BudgetRepository
import com.example.vevyl.domain.repository.CategoryRepository
import com.example.vevyl.domain.repository.TransactionRepository
import com.example.vevyl.domain.repository.WalletRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AIProcessorReasoningTest {

    private val coffeePlanJson = """
        {
          "intent": "EXECUTE_WITH_CHECKS",
          "goal": "Cek ketersediaan Jajan Rp20.000, jika aman langsung eksekusi DB, jika habis cek Dana Darurat",
          "steps": [
            {"id": 1, "action": "CHECK_BUDGET", "target": "Jajan", "amount": 20000, "condition": "ALWAYS"},
            {"id": 2, "action": "EXECUTE_TRANSACTION", "transactionType": "EXPENSE", "amount": 20000, "category": "Jajan", "description": "Beli kopi", "condition": "IF_PREVIOUS_OK"},
            {"id": 3, "action": "CHECK_WALLET", "target": "Dana Darurat", "amount": 20000, "condition": "IF_PREVIOUS_INSUFFICIENT"},
            {"id": 4, "action": "PROPOSE_CONFIRMATION", "transactionType": "EXPENSE", "amount": 20000, "category": "Jajan", "wallet": "Dana Darurat", "description": "Beli kopi (Dana Darurat)", "condition": "IF_PREVIOUS_OK"},
            {"id": 5, "action": "PROPOSE_CONFIRMATION", "transactionType": "EXPENSE", "amount": 20000, "category": "Jajan", "description": "Beli kopi", "condition": "IF_ALL_INSUFFICIENT"}
          ]
        }
    """.trimIndent()

    @Test
    fun coffeePrompt_whenJajanSufficient_directlyExecutesDbTransaction() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 500_000L, currentBalance = 500_000L),
                Wallet(id = 2L, name = "Dana Darurat", type = "BANK", initialBalance = 1_000_000L, currentBalance = 1_000_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Makanan & Minuman", year = 2026, month = 12, amountLimit = 200_000L, spentAmount = 50_000L)
            ),
            savedTransactions = savedTransactions
        )

        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    coffeePlanJson
                } else {
                    "Anggaran Jajan (Makanan & Minuman) masih cukup Rp150.000, jadi pembelian kopi Rp20.000 sudah langsung disimpan ke database."
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "saya ingin membeli kopi 20k, coba cek jajan saya saat ini sudah berapa, jika sudah habis pakai dana darurat"
        )

        assertEquals("Transaction must be directly executed to DB when Jajan is sufficient", 1, savedTransactions.size)
        assertEquals(20_000L, savedTransactions.first().amount)
        assertNotNull(response.executedTransaction)
        assertNull("Should not ask confirmation when primary check passed and DB executed", response.transactionProposal)
        assertEquals("Only the 2 actually executed steps should appear (no skipped tail steps)", 2, response.executedSteps.size)
        assertEquals(StepStatus.SUCCESS, response.executedSteps[0].status)
        assertEquals(StepStatus.EXECUTED_DB, response.executedSteps[1].status)
    }

    @Test
    fun simpleRecordInstruction_executesClean2StepPlanOnly() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 500_000L, currentBalance = 500_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Makanan & Minuman", year = 2026, month = 12, amountLimit = 500_000L, spentAmount = 0L)
            ),
            savedTransactions = savedTransactions
        )

        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    """{"intent":"RECORD_TRANSACTION","goal":"Catat beli seblak Rp20.000","steps":[{"id":1,"action":"CHECK_BUDGET","target":"Jajan","amount":20000,"condition":"ALWAYS"},{"id":2,"action":"EXECUTE_TRANSACTION","transactionType":"EXPENSE","amount":20000,"category":"Jajan","description":"Beli seblak","condition":"IF_PREVIOUS_OK"}]}"""
                } else {
                    "Sip! Beli seblak Rp20.000 udah aku catat ke database ya."
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery("catat beli seblak 20k")

        assertEquals(1, savedTransactions.size)
        assertEquals(20_000L, savedTransactions.first().amount)
        assertEquals("Simple record should finish in exactly 2 steps", 2, response.executedSteps.size)
        assertEquals(1, response.executedSteps[0].stepNumber)
        assertEquals(2, response.executedSteps[1].stepNumber)
    }

    @Test
    fun multiItemRecordPrompt_recordsAll4ItemsToRightCategories() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336"),
            Category(id = 2L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800"),
            Category(id = 3L, name = "Gaji", type = CategoryType.INCOME, icon = "work", color = "#4CAF50")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 1_000_000L, currentBalance = 1_000_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 1_000_000L, spentAmount = 0L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 300_000L, spentAmount = 0L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        // Simulate a small LLM failing JSON on a 4-item prompt, then synthesizing the final reply
        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    "Maaf ini terlalu banyak item untuk JSON."
                } else {
                    "Sip! Semua 4 item belanja (beras, sabun, galon, kopi) total Rp130.000 udah dicatat rapi ke database ya!"
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "saya mau beli kebutuhan kost, beras 75k, sabun 20k, galon 25k, sama beli kopi 10k tolong di catat"
        )

        assertEquals(4, savedTransactions.size)
        assertEquals(4, response.executedTransactions.size)
        assertEquals(130_000L, savedTransactions.sumOf { it.amount })
        assertEquals(4, response.executedSteps.size)
        assertEquals("Kebutuhan Pokok", savedTransactions.find { it.amount == 75_000L }?.categoryName)
        assertEquals("Kebutuhan Pokok", savedTransactions.find { it.amount == 20_000L }?.categoryName)
        assertEquals("Kebutuhan Pokok", savedTransactions.find { it.amount == 25_000L }?.categoryName)
        assertEquals("Jajan", savedTransactions.find { it.amount == 10_000L }?.categoryName)
    }

    @Test
    fun declarativeMultiItemPurchaseWithoutCatat_stillTriggersPlannerAndSplitsByCategory() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336"),
            Category(id = 2L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 2_500_000L, currentBalance = 2_500_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 1_750_000L, spentAmount = 0L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 500_000L, spentAmount = 0L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        // Even if tiny LLM misclassifies the declarative multi-item purchase as ANALYZE_OR_ADVISE
        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    """{"intent":"ANALYZE_OR_ADVISE","goal":"Jawab saja","steps":[{"id":1,"action":"RESPOND_ANALYSIS","condition":"ALWAYS"}]}"""
                } else {
                    "Sip! Semua 4 item (Beras, Sabun, Galon, Kopi) total Rp130.000 sudah dicatat sesuai kategorinya ya!"
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "saya beli kebuthan kost yaitu beras 75k, sabun 20k, galon 25k, sama beli kopi 10k"
        )

        assertEquals(4, savedTransactions.size)
        assertEquals(130_000L, savedTransactions.sumOf { it.amount })
        assertEquals(4, response.executedSteps.size)
        assertEquals("Beras", savedTransactions.find { it.amount == 75_000L }?.description)
        assertEquals("Kebutuhan Pokok", savedTransactions.find { it.amount == 75_000L }?.categoryName)
        assertEquals("Sabun", savedTransactions.find { it.amount == 20_000L }?.description)
        assertEquals("Galon", savedTransactions.find { it.amount == 25_000L }?.description)
        assertEquals("Kopi", savedTransactions.find { it.amount == 10_000L }?.description)
        assertEquals("Jajan", savedTransactions.find { it.amount == 10_000L }?.categoryName)
    }

    @Test
    fun waterfallSplitPrompt_allocatesJajanThenTagihanThenKebutuhanPokokExactly() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800"),
            Category(id = 2L, name = "Tagihan", type = CategoryType.EXPENSE, icon = "receipt", color = "#9C27B0"),
            Category(id = 3L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 3_370_000L, currentBalance = 3_370_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 450_000L, spentAmount = 10_000L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Tagihan", year = 2026, month = 12, amountLimit = 500_000L, spentAmount = 0L),
                Budget(id = 3L, categoryId = 3L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 1_750_000L, spentAmount = 20_000L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    """{"intent":"EXECUTE_WITH_CHECKS","goal":"Alokasi berjenjang HP Rp2.000.000","steps":[{"id":1,"action":"ALLOCATE_WATERFALL","targets":["Jajan","Tagihan","Kebutuhan Pokok"],"amount":2000000,"transactionType":"EXPENSE","description":"Beli hp","condition":"ALWAYS"}]}"""
                } else {
                    "Sip! Beli HP Rp2.000.000 udah dialokasikan berjenjang ke Jajan (Rp440.000), Tagihan (Rp500.000), dan Kebutuhan Pokok (Rp1.060.000)!"
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "saya beli hp 2 juta, alokasikan ke jajan sampai full, jika sudah full sisanya ke tagihan sampai full, jika masih sisa, sisanya alokasikan ke kebutuhan pokok"
        )

        assertEquals(3, savedTransactions.size)
        assertEquals(2_000_000L, savedTransactions.sumOf { it.amount })
        assertEquals(440_000L, savedTransactions.find { it.categoryName == "Jajan" }?.amount)
        assertEquals(500_000L, savedTransactions.find { it.categoryName == "Tagihan" }?.amount)
        assertEquals(1_060_000L, savedTransactions.find { it.categoryName == "Kebutuhan Pokok" }?.amount)
        assertNull(response.transactionProposal)
        assertTrue(response.executedSteps.any { it.status == StepStatus.EXECUTED_DB })
    }

    @Test
    fun waterfallSplitPrompt_whenTagihanEmptyOrMissing_spillsRemainderToKebutuhanPokok() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800"),
            Category(id = 2L, name = "Tagihan", type = CategoryType.EXPENSE, icon = "receipt", color = "#9C27B0"),
            Category(id = 3L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 3_370_000L, currentBalance = 3_370_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 450_000L, spentAmount = 10_000L),
                Budget(id = 3L, categoryId = 3L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 1_750_000L, spentAmount = 20_000L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        val noModelLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = false
            override suspend fun generate(prompt: String) = ""
            override suspend fun unloadModel() {}
            override fun isLoaded() = false
            override fun isModelAvailable() = false
        }

        val processor = AIProcessor(registry, noModelLlm)
        val response = processor.processQuery(
            "saya beli hp 2 juta, alokasikan ke jajan sampai full, jika sudah full sisanya ke tagihan sampai full, jika masih sisa, sisanya alokasikan ke kebutuhan pokok"
        )

        assertEquals(2, savedTransactions.size)
        assertEquals(2_000_000L, savedTransactions.sumOf { it.amount })
        assertEquals(440_000L, savedTransactions.find { it.categoryName == "Jajan" }?.amount)
        assertEquals(1_560_000L, savedTransactions.find { it.categoryName == "Kebutuhan Pokok" }?.amount)
        assertTrue(response.executedSteps.any { it.title.contains("Tagihan") && it.status == StepStatus.INSUFFICIENT })
        assertTrue(response.executedSteps.any { it.status == StepStatus.EXECUTED_DB })
    }

    @Test
    fun waterfallSplitPrompt_whenTotalShortfall_doesNotPartialWriteAndAsksConfirmation() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800"),
            Category(id = 2L, name = "Tagihan", type = CategoryType.EXPENSE, icon = "receipt", color = "#9C27B0"),
            Category(id = 3L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 1_000_000L, currentBalance = 1_000_000L),
                Wallet(id = 2L, name = "Dana Darurat", type = "SAVINGS", initialBalance = 2_000_000L, currentBalance = 2_000_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 300_000L, spentAmount = 0L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Tagihan", year = 2026, month = 12, amountLimit = 400_000L, spentAmount = 0L),
                Budget(id = 3L, categoryId = 3L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 300_000L, spentAmount = 0L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        val noModelLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = false
            override suspend fun generate(prompt: String) = ""
            override suspend fun unloadModel() {}
            override fun isLoaded() = false
            override fun isModelAvailable() = false
        }

        val processor = AIProcessor(registry, noModelLlm)
        val response = processor.processQuery(
            "saya beli hp 2 juta, alokasikan ke jajan sampai full, jika sudah full sisanya ke tagihan sampai full, jika masih sisa, sisanya alokasikan ke kebutuhan pokok"
        )

        assertTrue("Must not partially mutate DB when total waterfall capacity is short", savedTransactions.isEmpty())
        assertNotNull(response.transactionProposal)
        assertTrue(response.alternativeOptions.any { it.walletName == "Dana Darurat" })
        assertTrue(response.executedSteps.any { it.status == StepStatus.NEEDS_CONFIRMATION })
    }

    @Test
    fun multiItemWithKgUnitAndCategoryOverride_parses75kNot1kAndRespectsJajanOverride() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336"),
            Category(id = 2L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 1_000_000L, currentBalance = 1_000_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 500_000L, spentAmount = 0L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 300_000L, spentAmount = 0L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        val noModelLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = false
            override suspend fun generate(prompt: String) = ""
            override suspend fun unloadModel() {}
            override fun isLoaded() = false
            override fun isModelAvailable() = false
        }

        val processor = AIProcessor(registry, noModelLlm)
        val response = processor.processQuery(
            "Saya beli beras 1 kg 75k, lalu beli kopi 10k, dan lauk seharga 20k, oh iya untuk lauk taruh saja di jajan tidak usah di kebutuhan pokok dulu"
        )

        assertEquals(3, savedTransactions.size)
        assertEquals(105_000L, savedTransactions.sumOf { it.amount })

        val berasTx = savedTransactions.find { it.amount == 75_000L }
        val kopiTx = savedTransactions.find { it.amount == 10_000L }
        val laukTx = savedTransactions.find { it.amount == 20_000L }

        assertNotNull("1 kg 75k must parse as Rp75.000, NOT Rp1.000", berasTx)
        assertEquals("Beras 1 kg", berasTx?.description)
        assertEquals("Kebutuhan Pokok", berasTx?.categoryName)

        assertNotNull(kopiTx)
        assertEquals("Kopi", kopiTx?.description)
        assertEquals("Jajan", kopiTx?.categoryName)

        assertNotNull(laukTx)
        assertEquals("Lauk", laukTx?.description)
        assertEquals("User override 'untuk lauk taruh saja di jajan' must be respected", "Jajan", laukTx?.categoryName)
        assertEquals(3, response.executedSteps.size)
    }

    @Test
    fun multiItemWhenJajanExhausted_savesBerasAndQueuesBothKopiAndLaukForConfirmation() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val categories = listOf(
            Category(id = 1L, name = "Kebutuhan Pokok", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336"),
            Category(id = 2L, name = "Jajan", type = CategoryType.EXPENSE, icon = "local_cafe", color = "#FF9800")
        )
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 1_000_000L, currentBalance = 1_000_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Kebutuhan Pokok", year = 2026, month = 12, amountLimit = 500_000L, spentAmount = 0L),
                Budget(id = 2L, categoryId = 2L, categoryName = "Jajan", year = 2026, month = 12, amountLimit = 450_000L, spentAmount = 450_000L)
            ),
            categories = categories,
            savedTransactions = savedTransactions
        )

        val noModelLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = false
            override suspend fun generate(prompt: String) = ""
            override suspend fun unloadModel() {}
            override fun isLoaded() = false
            override fun isModelAvailable() = false
        }

        val processor = AIProcessor(registry, noModelLlm)
        val response = processor.processQuery(
            "Saya beli beras 1 kg 75k, lalu beli kopi 10k, dan lauk seharga 20k, oh iya untuk lauk taruh saja di jajan tidak usah di kebutuhan pokok dulu"
        )

        assertEquals("Beras must be saved immediately", 1, savedTransactions.size)
        assertEquals(75_000L, savedTransactions.first().amount)
        assertEquals("Beras 1 kg", savedTransactions.first().description)

        assertEquals("Both Kopi and Lauk must be queued for confirmation (loop must not abort at Kopi)", 2, response.pendingProposals.size)
        assertEquals(10_000L, response.pendingProposals[0].amount)
        assertEquals("Kopi", response.pendingProposals[0].description)
        assertEquals(20_000L, response.pendingProposals[1].amount)
        assertEquals("Lauk", response.pendingProposals[1].description)
        assertEquals("Jajan", response.pendingProposals[1].categoryName)
        assertEquals("All 3 steps must be evaluated and shown in trace", 3, response.executedSteps.size)
    }

    @Test
    fun coffeePrompt_whenJajanExhaustedAndEmergencyFundAvailable_asksConfirmationWithOptions() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 100_000L, currentBalance = 100_000L),
                Wallet(id = 2L, name = "Dana Darurat", type = "BANK", initialBalance = 1_000_000L, currentBalance = 1_000_000L),
                Wallet(id = 3L, name = "BCA", type = "BANK", initialBalance = 500_000L, currentBalance = 500_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Makanan & Minuman", year = 2026, month = 12, amountLimit = 200_000L, spentAmount = 195_000L)
            ),
            savedTransactions = savedTransactions
        )

        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    coffeePlanJson
                } else {
                    "Sisa anggaran jajan tinggal Rp5.000 (tidak cukup). Dana Darurat masih tersedia Rp1.000.000. Konfirmasi pakai Dana Darurat atau pilih opsi lain?"
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "saya ingin membeli kopi 20k, coba cek jajan saya saat ini sudah berapa, jika sudah habis pakai dana darurat"
        )

        assertTrue("DB must not be mutated without confirmation on fallback", savedTransactions.isEmpty())
        assertNull(response.executedTransaction)
        assertNotNull("Must propose confirmation to user", response.transactionProposal)
        assertEquals("Dana Darurat", response.transactionProposal?.walletName)
        assertTrue("Should offer alternative sufficient wallets", response.alternativeOptions.any { it.walletName == "BCA" })
        assertTrue(response.executedSteps.any { it.status == StepStatus.INSUFFICIENT })
        assertTrue(response.executedSteps.any { it.status == StepStatus.NEEDS_CONFIRMATION })
    }

    @Test
    fun coffeePrompt_whenBothJajanAndEmergencyFundInsufficient_offersAlternativeWallets() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val registry = createFakeRegistry(
            wallets = listOf(
                Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 5_000L, currentBalance = 5_000L),
                Wallet(id = 2L, name = "Dana Darurat", type = "BANK", initialBalance = 10_000L, currentBalance = 10_000L),
                Wallet(id = 3L, name = "GoPay", type = "EWALLET", initialBalance = 250_000L, currentBalance = 250_000L)
            ),
            budgets = listOf(
                Budget(id = 1L, categoryId = 1L, categoryName = "Makanan & Minuman", year = 2026, month = 12, amountLimit = 200_000L, spentAmount = 200_000L)
            ),
            savedTransactions = savedTransactions
        )

        val noModelLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = false
            override suspend fun generate(prompt: String) = ""
            override suspend fun unloadModel() {}
            override fun isLoaded() = false
            override fun isModelAvailable() = false
        }

        val processor = AIProcessor(registry, noModelLlm)
        val response = processor.processQuery(
            "saya ingin membeli kopi 20k, coba cek jajan saya saat ini sudah berapa, jika sudah habis pakai dana darurat"
        )

        assertTrue(savedTransactions.isEmpty())
        assertNotNull(response.transactionProposal)
        assertTrue(
            "Must suggest GoPay as an alternative sufficient wallet",
            response.alternativeOptions.any { it.walletName == "GoPay" }
        )
    }

    @Test
    fun hypotheticalPurchaseQuestion_usesAdvisoryPathWithoutDbMutationOrTemplate() = runBlocking {
        val savedTransactions = mutableListOf<Transaction>()
        val registry = createFakeRegistry(savedTransactions = savedTransactions)

        var callCount = 0
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                callCount++
                return if (callCount == 1) {
                    """{"intent":"ANALYZE_OR_ADVISE","goal":"Rekomendasi pos anggaran es krim Rp20.000","steps":[{"id":1,"action":"RESPOND_ANALYSIS","condition":"ALWAYS"}]}"""
                } else {
                    "Untuk membeli es krim Rp20.000, saya rekomendasikan memakai pos anggaran Makanan & Minuman (sisa Rp400.000) dari dompet Cash."
                }
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(registry, fakeLlm)
        val response = processor.processQuery(
            "misalkan saya ingin membeli icecrem 20k kira kira rekomendasi ini pakai bagian yang mana ?"
        )

        assertTrue(savedTransactions.isEmpty())
        assertNull(response.executedTransaction)
        assertNull("Advisory question must NOT force transaction proposal card", response.transactionProposal)
        assertTrue(response.replyText.contains("Makanan & Minuman"))
    }

    @Test
    fun casualGreeting_skipsJsonPlannerAndRepliesNaturallyWithoutLeakingPlannerMonologue() = runBlocking {
        val capturedPrompts = mutableListOf<String>()
        val fakeLlm = object : LocalLLMEngine {
            override suspend fun loadModel(modelPath: String) = true
            override suspend fun generate(prompt: String): String {
                capturedPrompts.add(prompt)
                return "Hai! Aku Vevyl, teman finansial offline kamu. Lagi di HP kamu nih, santai aja mau bahas keuangan apa hari ini?"
            }
            override suspend fun unloadModel() {}
            override fun isLoaded() = true
            override fun isModelAvailable() = true
        }

        val processor = AIProcessor(createFakeRegistry(), fakeLlm)
        val response = processor.processQuery("helo dengan siapa dimana?")

        assertEquals("Casual greeting should skip Stage 1 JSON planner and make only 1 advisory call", 1, capturedPrompts.size)
        assertTrue("Prompt must NOT be the JSON planner prompt", !capturedPrompts.first().contains("AI Planner"))
        assertTrue(response.replyText.contains("Vevyl"))
        assertNull(response.transactionProposal)
    }

    @Test
    fun planParser_buildsFallbackConditionalPlanAndParsesJson() {
        val parsed = AIPlanParser.parseFromLlmOutput("```json\n$coffeePlanJson\n```")
        assertNotNull(parsed)
        assertEquals("EXECUTE_WITH_CHECKS", parsed?.intent)
        assertEquals(5, parsed?.steps?.size)

        val fallback = AIPlanParser.buildConditionalFallbackPlan(
            "saya ingin membeli kopi 20k, coba cek jajan saya saat ini sudah berapa, jika sudah habis pakai dana darurat"
        )
        assertNotNull(fallback)
        assertEquals("EXECUTE_WITH_CHECKS", fallback?.intent)
        assertTrue(fallback!!.steps.any { it.action == "CHECK_BUDGET" && it.amount == 20_000L })
        assertTrue(fallback.steps.any { it.action == "EXECUTE_TRANSACTION" && it.condition == "IF_PREVIOUS_OK" })
        assertTrue(fallback.steps.any { it.action == "CHECK_WALLET" && it.condition == "IF_PREVIOUS_INSUFFICIENT" })
    }

    @Test
    fun actionParser_handlesFormattedAmountsAndCodeFences() {
        val llmOutput = """
            Siap, ini rincian transaksi Anda:
            [ACTION:RECORD_TRANSACTION]
            ```json
            {"type": "INCOME", "amount": "5jt", "category": "Gaji", "wallet": "BCA", "description": "Gaji bulanan"}
            ```
            [/ACTION]
        """.trimIndent()

        val parsed = AIActionParser.parse(llmOutput)
        assertEquals("Siap, ini rincian transaksi Anda:", parsed.cleanReply)
        assertNotNull(parsed.rawProposal)
        assertEquals(CategoryType.INCOME, parsed.rawProposal?.type)
        assertEquals(5_000_000L, parsed.rawProposal?.amount)
    }

    private fun createFakeRegistry(
        wallets: List<Wallet> = listOf(
            Wallet(id = 1L, name = "Cash", type = "CASH", initialBalance = 500_000L, currentBalance = 500_000L)
        ),
        budgets: List<Budget> = listOf(
            Budget(
                id = 1L,
                categoryId = 1L,
                categoryName = "Makanan & Minuman",
                year = 2026,
                month = 12,
                amountLimit = 500_000L,
                spentAmount = 100_000L
            )
        ),
        categories: List<Category> = listOf(
            Category(id = 1L, name = "Makanan & Minuman", type = CategoryType.EXPENSE, icon = "restaurant", color = "#F44336"),
            Category(id = 2L, name = "Belanja", type = CategoryType.EXPENSE, icon = "shopping_cart", color = "#E91E63"),
            Category(id = 3L, name = "Hiburan", type = CategoryType.EXPENSE, icon = "movie", color = "#3F51B5"),
            Category(id = 4L, name = "Gaji", type = CategoryType.INCOME, icon = "work", color = "#4CAF50")
        ),
        savedTransactions: MutableList<Transaction> = mutableListOf()
    ): FinancialToolRegistry {
        val txRepo = object : TransactionRepository {
            override fun getAllTransactions(): Flow<List<Transaction>> = flowOf(savedTransactions)
            override fun getTransactionsByDateRange(startDate: Long, endDate: Long): Flow<List<Transaction>> = flowOf(savedTransactions)
            override fun getAllTransfers(): Flow<List<Transfer>> = flowOf(emptyList())
            override suspend fun addTransaction(transaction: Transaction): Result<Unit> {
                savedTransactions.add(transaction)
                return Result.success(Unit)
            }
            override suspend fun updateTransaction(oldTransaction: Transaction, newTransaction: Transaction) = Result.success(Unit)
            override suspend fun deleteTransaction(transaction: Transaction): Result<Unit> {
                savedTransactions.removeIf { it.id == transaction.id }
                return Result.success(Unit)
            }
            override suspend fun addTransfer(transfer: Transfer) = Result.success(Unit)
            override suspend fun getTotalExpenseForCategory(categoryId: Long, startDate: Long, endDate: Long) = 0L
            override suspend fun getTotalByPeriod(type: CategoryType, startDate: Long, endDate: Long) = 0L
        }
        val walletRepo = object : WalletRepository {
            override fun getActiveWallets(): Flow<List<Wallet>> = flowOf(wallets)
            override fun getAllWallets(): Flow<List<Wallet>> = flowOf(wallets)
            override fun getWalletById(id: Long): Flow<Wallet?> = flowOf(wallets.find { it.id == id })
            override suspend fun addWallet(wallet: Wallet) = 1L
            override suspend fun updateWallet(wallet: Wallet) {}
            override suspend fun deleteWallet(wallet: Wallet) {}
        }
        val categoryRepo = object : CategoryRepository {
            override fun getAllCategories(): Flow<List<Category>> = flowOf(categories)
            override fun getCategoriesByType(type: CategoryType): Flow<List<Category>> =
                flowOf(categories.filter { it.type == type })
            override suspend fun getCategoryById(id: Long): Category? = categories.find { it.id == id }
            override suspend fun addCategory(category: Category) = 1L
            override suspend fun updateCategory(category: Category) {}
            override suspend fun deleteCategory(category: Category) {}
        }
        val budgetRepo = object : BudgetRepository {
            override fun getBudgetsForPeriod(year: Int, month: Int): Flow<List<Budget>> = flowOf(budgets)
            override suspend fun getBudgetForCategory(categoryId: Long, year: Int, month: Int): Budget? =
                budgets.find { it.categoryId == categoryId && it.year == year && it.month == month }
            override suspend fun saveBudget(budget: Budget) = 1L
            override suspend fun deleteBudget(budget: Budget) {}
        }
        return FinancialToolRegistry(txRepo, walletRepo, categoryRepo, budgetRepo)
    }
}
