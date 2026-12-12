package com.example.vevyl.ai.processor

import com.example.vevyl.presentation.common.CurrencyFormatter
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.roundToLong

/**
 * Formats prompts according to the active open-source LLM's chat template
 * and cleans special/reasoning tokens + MediaPipe byte-level BPE emoji artifacts.
 */
object PromptFormatter {

    /**
     * Inverse lookup of GPT-2 / Qwen / DeepSeek byte-level BPE `bytes_to_unicode()`.
     * MediaPipe's `.task` decoder sometimes emits raw BPE surrogate glyphs (e.g. `ĠðŁĺĦ`)
     * instead of UTF-8 decoded spaces/newlines/emojis (` 😄`).
     */
    private val bpeUnicodeToByte: Map<Char, Byte> by lazy {
        val directBytes = mutableListOf<Int>()
        for (b in '!'.code..'~'.code) directBytes.add(b)
        for (b in '¡'.code..'¬'.code) directBytes.add(b)
        for (b in '®'.code..'ÿ'.code) directBytes.add(b)

        val directSet = directBytes.toSet()
        val map = HashMap<Char, Byte>(256)
        for (b in directBytes) {
            map[b.toChar()] = b.toByte()
        }
        var shifted = 256
        for (b in 0..255) {
            if (b !in directSet) {
                map[shifted.toChar()] = b.toByte()
                shifted++
            }
        }
        map
    }

    private val shorthandCurrencyRegex = Regex(
        """(?i)(?<![a-zA-Z0-9])(?:rp\.?\s*)?(\d+(?:[.,]\d+)?)\s*(k|rb|ribu|jt|juta)(?![a-zA-Z])"""
    )

    /**
     * Deterministically expands Indonesian currency shorthand before sending text to small LLMs,
     * preventing small models from misreading e.g. "25k" as "25 juta".
     * Examples: "25k" -> "Rp25.000", "2,5rb" -> "Rp2.500", "1,5jt" -> "Rp1.500.000".
     * Leaves units like "25kg" or "25km" untouched.
     */
    fun normalizeIndonesianCurrencyShorthand(input: String): String {
        return shorthandCurrencyRegex.replace(input) { match ->
            val numericPart = match.groupValues[1].replace(',', '.')
            val unit = match.groupValues[2].lowercase()
            val value = numericPart.toDoubleOrNull() ?: return@replace match.value
            val multiplier = when (unit) {
                "k", "rb", "ribu" -> 1_000.0
                "jt", "juta" -> 1_000_000.0
                else -> 1.0
            }
            val rupiahAmount = (value * multiplier).roundToLong()
            if (rupiahAmount > 0L) CurrencyFormatter.formatRupiah(rupiahAmount) else match.value
        }
    }

    fun formatPrompt(
        systemInstruction: String,
        userQuery: String,
        promptFormat: String
    ): String {
        val sys = systemInstruction.trim()
        val usr = userQuery.trim()
        return when (promptFormat.lowercase()) {
            "chatml" -> buildString {
                append("<|im_start|>system\n")
                append(sys)
                append("<|im_end|>\n")
                append("<|im_start|>user\n")
                append(usr)
                append("<|im_end|>\n")
                append("<|im_start|>assistant\n")
            }
            "zephyr" -> buildString {
                append("<|system|>\n")
                append(sys)
                append("</s>\n")
                append("<|user|>\n")
                append(usr)
                append("</s>\n")
                append("<|assistant|>\n")
            }
            "phi" -> buildString {
                append("<|system|>")
                append(sys)
                append("<|end|><|user|>")
                append(usr)
                append("<|end|><|assistant|>")
            }
            "deepseek" -> buildString {
                // DeepSeek-R1-Distill-Qwen uses full-width <｜User｜> / <｜Assistant｜> turn tokens.
                // Closing an empty <think></think> block lets it output the direct Indonesian answer cleanly.
                append("<｜User｜>")
                append(sys)
                append("\n\n")
                append(usr)
                append("<｜Assistant｜><think>\n</think>\n")
            }
            else -> buildString {
                append(sys)
                append("\n\nPertanyaan Pengguna: ")
                append(usr)
                append("\nJawaban:\n")
            }
        }
    }

    fun cleanResponse(rawOutput: String): String {
        var cleaned = rawOutput

        // 1. Remove paired <think>...</think> reasoning blocks
        cleaned = cleaned.replace(Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE), "")

        // 2. Handle unmatched closing </think> (DeepSeek-R1 often omits opening <think> tag)
        val closeTagIndex = cleaned.lastIndexOf("</think>", ignoreCase = true)
        if (closeTagIndex != -1) {
            cleaned = cleaned.substring(closeTagIndex + "</think>".length)
        }

        // 3. Handle unclosed <think> (generation hit maxTokens mid-thought):
        // Never leak internal chain-of-thought monologue to the user.
        val openTagIndex = cleaned.indexOf("<think>", ignoreCase = true)
        if (openTagIndex != -1) {
            cleaned = cleaned.substring(0, openTagIndex)
        }

        // 4. Strip common end-of-turn / control tokens
        val controlTokens = listOf(
            "<|im_end|>",
            "<|im_start|>",
            "<|endoftext|>",
            "<|end|>",
            "<|assistant|>",
            "<|user|>",
            "<|system|>",
            "<｜User｜>",
            "<｜Assistant｜>",
            "<｜end▁of▁sentence｜>",
            "<｜begin▁of▁sentence｜>",
            "</s>"
        )
        for (token in controlTokens) {
            cleaned = cleaned.replace(token, "")
        }

        // 5. Repair GPT-2 / Qwen byte-level BPE emoji & whitespace mojibake (e.g. `ĠðŁĺĦ` -> ` 😄`)
        cleaned = decodeByteLevelBpeArtifacts(cleaned)

        return cleaned.trim()
    }

    /**
     * Reconstructs UTF-8 emojis, spaces (`Ġ`), and newlines (`Ċ`) when MediaPipe emits raw
     * GPT-2/Qwen byte-level BPE characters, while leaving normal Latin/Indonesian text untouched.
     */
    fun decodeByteLevelBpeArtifacts(text: String): String {
        if (text.isEmpty()) return text
        val result = StringBuilder(text.length)
        var i = 0
        val n = text.length

        while (i < n) {
            if (isNonAsciiBpeChar(text[i])) {
                var j = i
                while (j < n && isNonAsciiBpeChar(text[j])) {
                    j++
                }
                val run = text.substring(i, j)
                val hasShiftedBpe = run.any { it.code in 0x0100..0x0143 }
                val bytes = ByteArray(run.length)
                var allMapped = true
                for (k in run.indices) {
                    val b = bpeUnicodeToByte[run[k]]
                    if (b == null) {
                        allMapped = false
                        break
                    }
                    bytes[k] = b
                }

                if (allMapped) {
                    val decoded = tryDecodeStrictUtf8(bytes)
                    if (decoded != null && (hasShiftedBpe || decoded.any { it.code > 0x7F })) {
                        result.append(decoded)
                    } else {
                        result.append(run)
                    }
                } else {
                    result.append(run)
                }
                i = j
            } else {
                result.append(text[i])
                i++
            }
        }
        return result.toString()
    }

    private fun isNonAsciiBpeChar(ch: Char): Boolean {
        val code = ch.code
        return (code in 0x00A1..0x00AC) || (code in 0x00AE..0x00FF) || (code in 0x0100..0x0143)
    }

    private fun tryDecodeStrictUtf8(bytes: ByteArray): String? {
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }
}
