package com.example.vevyl

import com.example.vevyl.data.local.entity.WalletEntity
import com.example.vevyl.data.mapper.toDomain
import com.example.vevyl.data.mapper.toEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class MappersTest {

    @Test
    fun testWalletMapper() {
        val entity = WalletEntity(
            id = 1L,
            name = "Cash",
            type = "CASH",
            initialBalance = 100000L,
            currentBalance = 100000L,
            currency = "IDR",
            icon = "payments",
            color = "#4CAF50"
        )

        val domain = entity.toDomain()
        assertEquals(1L, domain.id)
        assertEquals("Cash", domain.name)
        assertEquals(100000L, domain.currentBalance)

        val backToEntity = domain.toEntity()
        assertEquals(entity, backToEntity)
    }
}
