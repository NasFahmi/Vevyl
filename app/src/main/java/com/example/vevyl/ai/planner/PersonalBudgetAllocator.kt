package com.example.vevyl.ai.planner

import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.presentation.common.CurrencyFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToInt

enum class BudgetBucketKind {
    EXPENSE_BUDGET,  // Stored as Category + Monthly Budget (funded from primary wallet)
    RESERVE_WALLET   // Stored as dedicated Wallet (e.g., Dana Darurat, Tabungan / Investasi)
}

data class BudgetBucketOption(
    val id: String,
    val name: String,
    val kind: BudgetBucketKind,
    val defaultWeight: Int,
    val icon: String,
    val colorHex: String,
    val isCustom: Boolean = false
)

data class BudgetAllocationItem(
    val bucket: BudgetBucketOption,
    val percentage: Int,
    val amount: Long,
    val reason: String
)

data class BudgetRecommendationResult(
    val totalIncome: Long,
    val items: List<BudgetAllocationItem>,
    val aiAdvice: String,
    val generatedByLlm: Boolean
)

/**
 * Generates AI-recommended Personal Budgeting splits from an income amount and user-selected buckets.
 * Uses the on-device Local LLM when available and always deterministically normalizes percentages
 * to 100% and exact Rupiah totals so the math never drifts.
 */
class PersonalBudgetAllocator(
    private val llmEngine: LocalLLMEngine? = null
) {

    private val lenientJson = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    suspend fun recommend(
        totalIncome: Long,
        selectedBuckets: List<BudgetBucketOption>
    ): BudgetRecommendationResult {
        require(totalIncome > 0L) { "Nominal pemasukan harus lebih dari 0." }
        require(selectedBuckets.isNotEmpty()) { "Pilih minimal 1 pos pembagian anggaran." }

        if (llmEngine != null && llmEngine.isModelAvailable()) {
            val prompt = buildRecommendationPrompt(totalIncome, selectedBuckets)
            val rawOutput = try {
                llmEngine.generate(prompt)
            } catch (_: Throwable) {
                ""
            }
            val parsed = parseLlmRecommendation(rawOutput, totalIncome, selectedBuckets)
            if (parsed != null) {
                return parsed
            }
        }

        return buildSmartFallbackRecommendation(totalIncome, selectedBuckets)
    }

    private fun buildRecommendationPrompt(
        totalIncome: Long,
        selectedBuckets: List<BudgetBucketOption>
    ): String {
        val bucketNames = selectedBuckets.joinToString(", ") { it.name }
        return """
            Kamu adalah Vevyl, teman finansial AI yang santai, luwes, sopan ala Milenial & Gen Z (pakai sapaan aku/kamu).
            Tugasmu: rekomendasikan pembagian Personal Budgeting untuk pemasukan ${CurrencyFormatter.formatRupiah(totalIncome)} ke pos-pos yang dipilih user: $bucketNames.

            Keluarkan JSON SAJA (tanpa teks lain) dengan total percentage HARUS 100:
            {"advice":"1-2 kalimat saran santai dan sopan kenapa pembagian ini cocok","allocations":[{"name":"Nama Pos","percentage":40,"reason":"Alasan singkat 1 kalimat"}]}

            Aturan:
            - Wajib sertakan SEMUA pos yang dipilih: $bucketNames.
            - Prioritaskan kebutuhan pokok/tagihan lebih besar, jaga tabungan/dana darurat tetap sehat, dan sisakan porsi wajar untuk jajan/hiburan biar nggak stres.

            Pertanyaan Pengguna: Tolong bagi pemasukan ${CurrencyFormatter.formatRupiah(totalIncome)} ke: $bucketNames
        """.trimIndent()
    }

    internal fun parseLlmRecommendation(
        rawOutput: String,
        totalIncome: Long,
        selectedBuckets: List<BudgetBucketOption>
    ): BudgetRecommendationResult? {
        val cleaned = rawOutput
            .replace(Regex("""```(?:json)?""", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start == -1 || end <= start) return null

        val slice = cleaned.substring(start, end + 1)
        return try {
            val root = lenientJson.parseToJsonElement(slice) as? JsonObject ?: return null
            val allocationsArr = root["allocations"] as? JsonArray ?: return null
            val advice = (root["advice"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

            val llmByBucketId = mutableMapOf<String, Pair<Int, String>>()
            for (el in allocationsArr) {
                val obj = el as? JsonObject ?: continue
                val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val pctPrim = obj["percentage"] as? JsonPrimitive
                val pct = pctPrim?.intOrNull
                    ?: pctPrim?.doubleOrNull?.roundToInt()
                    ?: pctPrim?.contentOrNull?.replace(Regex("""[^\d]"""), "")?.toIntOrNull()
                    ?: 0
                val reason = (obj["reason"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

                val matchedBucket = matchBucket(name, selectedBuckets) ?: continue
                if (pct > 0) {
                    llmByBucketId[matchedBucket.id] = pct to reason
                }
            }

            if (llmByBucketId.isEmpty()) return null

            // Fill any bucket the LLM omitted with a reasonable proportional weight
            val rawWeights = selectedBuckets.map { bucket ->
                val found = llmByBucketId[bucket.id]
                val weight = found?.first ?: bucket.defaultWeight.coerceAtLeast(5)
                val reason = found?.second?.takeIf { it.isNotBlank() } ?: defaultReasonFor(bucket)
                Triple(bucket, weight, reason)
            }

            val normalizedItems = normalizeToExact100(totalIncome, rawWeights)
            val finalAdvice = advice.ifBlank {
                buildFriendlyAdvice(totalIncome, normalizedItems)
            }

            BudgetRecommendationResult(
                totalIncome = totalIncome,
                items = normalizedItems,
                aiAdvice = finalAdvice,
                generatedByLlm = true
            )
        } catch (_: Exception) {
            null
        }
    }

    fun buildSmartFallbackRecommendation(
        totalIncome: Long,
        selectedBuckets: List<BudgetBucketOption>
    ): BudgetRecommendationResult {
        val rawWeights = selectedBuckets.map { bucket ->
            Triple(bucket, bucket.defaultWeight.coerceAtLeast(5), defaultReasonFor(bucket))
        }
        val items = normalizeToExact100(totalIncome, rawWeights)
        return BudgetRecommendationResult(
            totalIncome = totalIncome,
            items = items,
            aiAdvice = buildFriendlyAdvice(totalIncome, items),
            generatedByLlm = false
        )
    }

    fun normalizeToExact100(
        totalIncome: Long,
        rawWeights: List<Triple<BudgetBucketOption, Int, String>>
    ): List<BudgetAllocationItem> {
        val sumWeights = rawWeights.sumOf { it.second.coerceAtLeast(1) }.coerceAtLeast(1)
        val rawPcts = rawWeights.map { (_, w, _) ->
            ((w.coerceAtLeast(1).toDouble() / sumWeights.toDouble()) * 100.0)
        }

        // Largest-remainder method so integer percentages ALWAYS sum to exactly 100
        val floors = rawPcts.map { it.toInt().coerceAtLeast(1) }.toMutableList()
        var diff = 100 - floors.sum()
        if (diff > 0) {
            val remaindersOrder = rawPcts.indices.sortedByDescending { rawPcts[it] - floors[it] }
            var cursor = 0
            while (diff > 0) {
                val idx = remaindersOrder[cursor % remaindersOrder.size]
                floors[idx] += 1
                diff--
                cursor++
            }
        } else if (diff < 0) {
            val largestOrder = floors.indices.sortedByDescending { floors[it] }
            var cursor = 0
            while (diff < 0) {
                val idx = largestOrder[cursor % largestOrder.size]
                if (floors[idx] > 1) {
                    floors[idx] -= 1
                    diff++
                }
                cursor++
            }
        }

        // Distribute exact Rupiah amounts so sum(amounts) == totalIncome
        var remainingIncome = totalIncome
        return rawWeights.mapIndexed { index, (bucket, _, reason) ->
            val pct = floors[index]
            val amount = if (index == rawWeights.lastIndex) {
                remainingIncome.coerceAtLeast(0L)
            } else {
                val calc = (totalIncome * pct) / 100L
                remainingIncome -= calc
                calc
            }
            BudgetAllocationItem(
                bucket = bucket,
                percentage = pct,
                amount = amount,
                reason = reason
            )
        }
    }

    private fun matchBucket(name: String, buckets: List<BudgetBucketOption>): BudgetBucketOption? {
        val lower = name.lowercase().trim()
        if (lower.isBlank()) return null
        return buckets.find { it.name.equals(lower, ignoreCase = true) }
            ?: buckets.find { it.name.lowercase().contains(lower) || lower.contains(it.name.lowercase()) }
            ?: buckets.firstOrNull { bucket ->
                lower.split(Regex("""[\s/,&-]+""")).any { token ->
                    token.length >= 3 && bucket.name.lowercase().contains(token)
                }
            }
    }

    private fun defaultReasonFor(bucket: BudgetBucketOption): String {
        val lower = bucket.name.lowercase()
        return when {
            lower.contains("pokok") || lower.contains("makan") -> "Prioritas utama buat kebutuhan harian biar aman sebulan penuh."
            lower.contains("tagihan") || lower.contains("kost") -> "Diamankan di awal supaya kewajiban rutin nggak telat bayar."
            lower.contains("darurat") -> "Bantalan aman kalau ada kebutuhan mendadak di luar rencana."
            lower.contains("tabung") || lower.contains("invest") -> "Biar aset kamu terus bertumbuh buat target jangka panjang."
            lower.contains("jajan") || lower.contains("kopi") -> "Porsi santai buat ngopi/cemilan tanpa bikin budget utama bocor."
            lower.contains("transport") -> "Dialokasikan khusus buat mobilitas harian biar terukur."
            lower.contains("hiburan") || lower.contains("self") -> "Ruang self-reward secukupnya supaya tetap balance."
            lower.contains("keluarga") || lower.contains("sedekah") -> "Porsi khusus berbagi & dukungan keluarga dengan tenang."
            else -> "Porsi proporsional sesuai prioritas pos ${bucket.name} kamu."
        }
    }

    private fun buildFriendlyAdvice(totalIncome: Long, items: List<BudgetAllocationItem>): String {
        val top = items.maxByOrNull { it.percentage }
        return "Sip! Buat pemasukan ${CurrencyFormatter.formatRupiah(totalIncome)} yang dibagi ke ${items.size} pos, " +
            "porsi paling gede aku arahin ke ${top?.bucket?.name ?: "kebutuhan utama"} (${top?.percentage ?: 0}%) " +
            "biar cashflow kamu tetap aman dan nggak boncos di akhir bulan. Kamu tetap bisa geser persentasenya kalau mau disesuaikan ya!"
    }

    companion object {
        val PRESET_BUCKETS: List<BudgetBucketOption> = listOf(
            BudgetBucketOption(
                id = "kebutuhan_pokok",
                name = "Kebutuhan Pokok",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 40,
                icon = "restaurant",
                colorHex = "#F44336"
            ),
            BudgetBucketOption(
                id = "tabungan_investasi",
                name = "Tabungan & Investasi",
                kind = BudgetBucketKind.RESERVE_WALLET,
                defaultWeight = 20,
                icon = "savings",
                colorHex = "#2E7D32"
            ),
            BudgetBucketOption(
                id = "dana_darurat",
                name = "Dana Darurat",
                kind = BudgetBucketKind.RESERVE_WALLET,
                defaultWeight = 15,
                icon = "shield",
                colorHex = "#1565C0"
            ),
            BudgetBucketOption(
                id = "jajan",
                name = "Jajan",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 10,
                icon = "local_cafe",
                colorHex = "#FF9800"
            ),
            BudgetBucketOption(
                id = "transportasi",
                name = "Transportasi",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 10,
                icon = "directions_bus",
                colorHex = "#009688"
            ),
            BudgetBucketOption(
                id = "tagihan",
                name = "Tagihan & Kost",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 20,
                icon = "receipt",
                colorHex = "#9C27B0"
            ),
            BudgetBucketOption(
                id = "hiburan",
                name = "Hiburan & Self-Reward",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 10,
                icon = "movie",
                colorHex = "#3F51B5"
            ),
            BudgetBucketOption(
                id = "keluarga_sedekah",
                name = "Keluarga / Sedekah",
                kind = BudgetBucketKind.EXPENSE_BUDGET,
                defaultWeight = 10,
                icon = "volunteer_activism",
                colorHex = "#E91E63"
            )
        )

        val DEFAULT_SELECTED_IDS: Set<String> = setOf(
            "kebutuhan_pokok",
            "tabungan_investasi",
            "dana_darurat",
            "jajan"
        )
    }
}
