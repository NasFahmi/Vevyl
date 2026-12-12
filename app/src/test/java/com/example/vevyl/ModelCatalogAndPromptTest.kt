package com.example.vevyl

import com.example.vevyl.ai.processor.PromptFormatter
import com.example.vevyl.data.ai.ModelManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogAndPromptTest {

    @Test
    fun defaultModels_areAllUngatedMediaPipeTaskBundles() {
        val models = ModelManager.DEFAULT_MODELS
        assertTrue("Default catalog must not be empty", models.isNotEmpty())
        assertTrue(
            "DEFAULT_MODEL_ID must exist in DEFAULT_MODELS",
            models.any { it.id == ModelManager.DEFAULT_MODEL_ID }
        )

        for (model in models) {
            assertTrue(
                "${model.id} must use .task format for MediaPipe LlmInference",
                model.localFileName.endsWith(".task")
            )
            assertTrue(
                "${model.id} must download from public HuggingFace litert-community",
                model.downloadUrl.startsWith("https://huggingface.co/litert-community/") &&
                    model.downloadUrl.endsWith(".task")
            )
            assertFalse(
                "${model.id} must not reference gated Gemma models",
                model.id.contains("gemma", ignoreCase = true) ||
                    model.downloadUrl.contains("gemma", ignoreCase = true)
            )
            assertFalse(
                "${model.id} must not use legacy .bin or incompatible .gguf files",
                model.localFileName.endsWith(".bin") || model.localFileName.endsWith(".gguf")
            )
            assertTrue("${model.id} must declare expectedSizeBytes", model.expectedSizeBytes > 0L)
            assertTrue("${model.id} must have sensible maxTokens", model.maxTokens in 512..4096)
        }
    }

    @Test
    fun promptFormatter_formatsChatMlCorrectly() {
        val formatted = PromptFormatter.formatPrompt(
            systemInstruction = "Anda adalah asisten keuangan.",
            userQuery = "Berapa saldo saya?",
            promptFormat = "chatml"
        )
        assertTrue(formatted.startsWith("<|im_start|>system\nAnda adalah asisten keuangan.<|im_end|>"))
        assertTrue(formatted.contains("<|im_start|>user\nBerapa saldo saya?<|im_end|>"))
        assertTrue(formatted.endsWith("<|im_start|>assistant\n"))
    }

    @Test
    fun promptFormatter_cleansThinkingTagsAndControlTokens() {
        val raw = "<think>Menghitung pengeluaran...</think>\nTotal pengeluaran bulan ini Rp500.000.<|im_end|></s>"
        val cleaned = PromptFormatter.cleanResponse(raw)
        assertEquals("Total pengeluaran bulan ini Rp500.000.", cleaned)
    }

    @Test
    fun promptFormatter_stripsUnmatchedClosingThinkAndUnclosedThink() {
        val unmatchedClose = "Okay, let me think about this JSON response...</think>\nHai! Aku Vevyl, teman finansial kamu."
        assertEquals("Hai! Aku Vevyl, teman finansial kamu.", PromptFormatter.cleanResponse(unmatchedClose))

        val unclosedOpen = "<think>Okay, so I need to help create this JSON response..."
        assertEquals("", PromptFormatter.cleanResponse(unclosedOpen))
    }

    @Test
    fun promptFormatter_decodesByteLevelBpeEmojiArtifacts() {
        val raw = "Aku Vevyl, lagi nongkrong di HP kamu sambil jagain dompet biar nggak boncosĠðŁĺĦ Selamat berkeuangan!"
        assertEquals(
            "Aku Vevyl, lagi nongkrong di HP kamu sambil jagain dompet biar nggak boncos 😄 Selamat berkeuangan!",
            PromptFormatter.cleanResponse(raw)
        )

        val multiEmoji = "Halo!âľ¨ kopiâĺķ Rp20.000ĠðŁĴ¸ĊAman!"
        assertEquals(
            "Halo!✨ kopi☕ Rp20.000 💸\nAman!",
            PromptFormatter.cleanResponse(multiEmoji)
        )

        val normalLatin = "Kopi café 25°C © 2026 😄"
        assertEquals(normalLatin, PromptFormatter.cleanResponse(normalLatin))
    }

    @Test
    fun promptFormatter_normalizesIndonesianCurrencyShorthand() {
        assertEquals(
            "misalkan saya beli seblak Rp25.000, rekomendasi di taruh dimana?",
            PromptFormatter.normalizeIndonesianCurrencyShorthand("misalkan saya beli seblak 25k, rekomendasi di taruh dimana?")
        )
        assertEquals(
            "beli kopi Rp20.000 dan parkir Rp2.500",
            PromptFormatter.normalizeIndonesianCurrencyShorthand("beli kopi 20K dan parkir 2,5rb")
        )
        assertEquals(
            "gaji Rp5.000.000 dan bonus Rp1.500.000",
            PromptFormatter.normalizeIndonesianCurrencyShorthand("gaji 5jt dan bonus 1,5 juta")
        )
        assertEquals(
            "beli Rp25.000 tapi beras 25kg jarak 10km",
            PromptFormatter.normalizeIndonesianCurrencyShorthand("beli Rp25k tapi beras 25kg jarak 10km")
        )
    }
}
