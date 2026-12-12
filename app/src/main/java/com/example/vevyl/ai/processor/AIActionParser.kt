package com.example.vevyl.ai.processor

import com.example.vevyl.ai.tools.ParsedTransactionProposal
import com.example.vevyl.domain.model.CategoryType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

data class ParsedAIActionResult(
    val cleanReply: String,
    val rawProposal: ParsedTransactionProposal? = null
)

/**
 * Interprets the Local LLM's reasoned output and extracts an optional structured
 * tool execution block ONLY when the AI itself decides an action is appropriate.
 */
object AIActionParser {

    private val lenientJson = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    private val actionBlockRegex = Regex(
        """\[ACTION\s*:\s*RECORD_TRANSACTION\s*\]([\s\S]*?)(?:\[/ACTION\]|$)""",
        RegexOption.IGNORE_CASE
    )

    fun parse(llmOutput: String): ParsedAIActionResult {
        val match = actionBlockRegex.find(llmOutput)
            ?: return ParsedAIActionResult(cleanReply = llmOutput.trim(), rawProposal = null)

        val payloadRaw = match.groupValues[1]
            .replace(Regex("""```(?:json)?""", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        val cleanText = llmOutput
            .replaceRange(match.range, "")
            .replace(Regex("""\n{3,}"""), "\n\n")
            .trim()

        val jsonStart = payloadRaw.indexOf('{')
        val jsonEnd = payloadRaw.lastIndexOf('}')
        if (jsonStart == -1 || jsonEnd <= jsonStart) {
            return ParsedAIActionResult(cleanReply = cleanText.ifBlank { llmOutput.trim() }, rawProposal = null)
        }

        val jsonSlice = payloadRaw.substring(jsonStart, jsonEnd + 1)
        val proposal = try {
            val element = lenientJson.parseToJsonElement(jsonSlice) as? JsonObject ?: return ParsedAIActionResult(
                cleanReply = cleanText.ifBlank { llmOutput.trim() },
                rawProposal = null
            )

            val amount = parseAmount(element["amount"])
            if (amount <= 0L) {
                null
            } else {
                val typeStr = (element["type"] as? JsonPrimitive)?.contentOrNull?.uppercase().orEmpty()
                val type = when {
                    typeStr.contains("INCOME") || typeStr.contains("MASUK") -> CategoryType.INCOME
                    else -> CategoryType.EXPENSE
                }
                val category = (element["category"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val wallet = (element["wallet"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                val description = (element["description"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }

                ParsedTransactionProposal(
                    type = type,
                    amount = amount,
                    categoryName = category,
                    walletName = wallet,
                    description = description
                )
            }
        } catch (_: Exception) {
            null
        }

        return ParsedAIActionResult(
            cleanReply = cleanText,
            rawProposal = proposal
        )
    }

    private fun parseAmount(element: kotlinx.serialization.json.JsonElement?): Long {
        val primitive = element as? JsonPrimitive ?: return 0L
        primitive.longOrNull?.let { return it }
        val text = primitive.contentOrNull?.trim()?.lowercase() ?: return 0L

        val jutaMatch = Regex("""(\d+(?:[.,]\d+)?)\s*(jt|juta)""").find(text)
        if (jutaMatch != null) {
            val value = jutaMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            return (value * 1_000_000L).toLong()
        }

        val ribuMatch = Regex("""(\d+(?:[.,]\d+)?)\s*(k|rb|ribu)""").find(text)
        if (ribuMatch != null) {
            val value = ribuMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            return (value * 1_000L).toLong()
        }

        val digitsOnly = text.replace(Regex("""[^\d]"""), "")
        return digitsOnly.toLongOrNull() ?: 0L
    }
}
