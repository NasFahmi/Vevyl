package com.example.vevyl

import com.example.vevyl.ai.planner.AlternativeOption
import com.example.vevyl.ai.planner.ExecutedStepTrace
import com.example.vevyl.ai.planner.StepStatus
import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.data.ai.ChatHistoryStorage
import com.example.vevyl.domain.model.CategoryType
import com.example.vevyl.domain.model.Transaction
import com.example.vevyl.presentation.ai.ChatMessage
import com.example.vevyl.presentation.ai.MessageSender
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChatHistoryStorageTest {

    @Test
    fun saveLoadAndClearMessages_preservesAllRichFields() = runBlocking {
        val tempFile = File.createTempFile("vevyl_chat_history_test", ".json")
        tempFile.delete()

        try {
            val storage = ChatHistoryStorage(tempFile)
            assertTrue(storage.loadMessages().isEmpty())

            val original = listOf(
                ChatMessage(
                    id = "msg-1",
                    sender = MessageSender.USER,
                    text = "catat beli seblak 20k",
                    timestamp = 1_700_000_000_000L
                ),
                ChatMessage(
                    id = "msg-2",
                    sender = MessageSender.ASSISTANT,
                    text = "Sip! Beli seblak Rp20.000 udah dicatat.",
                    timestamp = 1_700_000_001_000L,
                    planGoal = "Catat beli seblak Rp20.000",
                    executedSteps = listOf(
                        ExecutedStepTrace(1, "Cek Jajan (Rp20.000)", "Anggaran cukup", StepStatus.SUCCESS),
                        ExecutedStepTrace(2, "Eksekusi Simpan ke Database", "Berhasil disimpan", StepStatus.EXECUTED_DB)
                    ),
                    executedTransaction = Transaction(
                        id = "tx-1",
                        walletId = 1L,
                        categoryId = 2L,
                        type = CategoryType.EXPENSE,
                        amount = 20_000L,
                        description = "Beli seblak",
                        transactionDate = 1_700_000_001_000L,
                        walletName = "Cash",
                        categoryName = "Jajan"
                    ),
                    proposal = ParsedTransactionProposal(
                        type = CategoryType.EXPENSE,
                        amount = 20_000L,
                        categoryName = "Jajan",
                        walletName = "Cash",
                        description = "Beli seblak"
                    ),
                    alternativeOptions = listOf(
                        AlternativeOption("Dompet BCA (Rp500.000)", "BCA", null, 500_000L)
                    ),
                    isProposalConfirmed = true,
                    isAutoTxUndone = false
                )
            )

            storage.saveMessages(original)
            val reloaded = storage.loadMessages()

            assertEquals(2, reloaded.size)
            assertEquals("catat beli seblak 20k", reloaded[0].text)
            assertEquals(MessageSender.USER, reloaded[0].sender)
            assertEquals("Catat beli seblak Rp20.000", reloaded[1].planGoal)
            assertEquals(2, reloaded[1].executedSteps.size)
            assertEquals(StepStatus.EXECUTED_DB, reloaded[1].executedSteps[1].status)
            assertEquals(20_000L, reloaded[1].executedTransaction?.amount)
            assertEquals("BCA", reloaded[1].alternativeOptions.first().walletName)
            assertTrue(reloaded[1].isProposalConfirmed)

            storage.clearMessages()
            assertTrue(storage.loadMessages().isEmpty())
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }
}
