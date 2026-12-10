package com.example.vevyl

import com.example.vevyl.data.exporter.VevylBackupData
import com.example.vevyl.data.exporter.WalletBackupModel
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataExporterTest {

    @Test
    fun testJsonSerialization() {
        val backup = VevylBackupData(
            walletCount = 1,
            transactionCount = 0,
            wallets = listOf(WalletBackupModel(1L, "Cash", "CASH", 50000L)),
            categories = emptyList(),
            transactions = emptyList()
        )

        val jsonString = Json { prettyPrint = true }.encodeToString(backup)
        assertTrue(jsonString.contains("Cash"))
        assertTrue(jsonString.contains("50000"))

        val decoded = Json.decodeFromString<VevylBackupData>(jsonString)
        assertEquals(1, decoded.walletCount)
        assertEquals("Cash", decoded.wallets.first().name)
    }
}
