package com.example.vevyl.ai.planner

import com.example.vevyl.presentation.common.CurrencyFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Parses the Local LLM's structured problem-solving plan JSON leniently so small
 * on-device models (0.5B–1.5B) work reliably without strict formatting crashes.
 */
object AIPlanParser {

    private val lenientJson = Json {
        isLenient = true
        ignoreUnknownKeys = true
    }

    fun parseFromLlmOutput(rawOutput: String): AIExecutionPlan? {
        val cleaned = rawOutput
            .replace(Regex("""```(?:json)?""", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()

        val jsonStart = cleaned.indexOf('{')
        val jsonEnd = cleaned.lastIndexOf('}')
        if (jsonStart == -1 || jsonEnd <= jsonStart) return null

        val jsonSlice = cleaned.substring(jsonStart, jsonEnd + 1)
        return try {
            val root = lenientJson.parseToJsonElement(jsonSlice) as? JsonObject ?: return null
            val rawIntent = (root["intent"] as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase().orEmpty()
            val intent = when {
                rawIntent.contains("WATERFALL") || rawIntent.contains("SPLIT") || rawIntent.contains("CHECK") || rawIntent.contains("CONDITIONAL") -> "EXECUTE_WITH_CHECKS"
                rawIntent.contains("RECORD") || rawIntent.contains("EXECUTE") || rawIntent.contains("TRANSACTION") -> "RECORD_TRANSACTION"
                rawIntent.contains("ANALYZE") || rawIntent.contains("ADVISE") || rawIntent.contains("CHAT") || rawIntent.contains("QUESTION") -> "ANALYZE_OR_ADVISE"
                else -> ""
            }

            val goal = (root["goal"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val stepsArray = root["steps"] as? JsonArray ?: return null

            val parsedSteps = stepsArray.mapIndexedNotNull { index, item ->
                val obj = item as? JsonObject ?: return@mapIndexedNotNull null
                val rawAction = (obj["action"] as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase()
                    ?: return@mapIndexedNotNull null
                val action = normalizeAction(rawAction)
                val rawCondition = (obj["condition"] as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase() ?: "ALWAYS"
                val condition = normalizeCondition(rawCondition)

                val parsedTargets = (obj["targets"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { s -> s.isNotBlank() } }
                    ?: emptyList()

                PlanStep(
                    id = (obj["id"] as? JsonPrimitive)?.intOrNull ?: (index + 1),
                    action = action,
                    target = (obj["target"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() },
                    targets = parsedTargets,
                    amount = parseAmount(obj["amount"]),
                    transactionType = (obj["transactionType"] ?: obj["type"])
                        ?.let { (it as? JsonPrimitive)?.contentOrNull?.trim()?.uppercase() }
                        ?.takeIf { it.isNotBlank() },
                    category = (obj["category"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() },
                    wallet = (obj["wallet"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() },
                    description = (obj["description"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() },
                    condition = condition,
                    note = (obj["note"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                )
            }

            if (parsedSteps.isEmpty()) return null

            val resolvedIntent = intent.ifBlank {
                when {
                    parsedSteps.any { it.action == "ALLOCATE_WATERFALL" } -> "EXECUTE_WITH_CHECKS"
                    parsedSteps.any { it.action == "CHECK_BUDGET" || it.action == "CHECK_WALLET" } &&
                        parsedSteps.any { it.action == "EXECUTE_TRANSACTION" || it.action == "PROPOSE_CONFIRMATION" } -> "EXECUTE_WITH_CHECKS"
                    parsedSteps.any { it.action == "EXECUTE_TRANSACTION" || it.action == "PROPOSE_CONFIRMATION" } -> "RECORD_TRANSACTION"
                    else -> "ANALYZE_OR_ADVISE"
                }
            }

            AIExecutionPlan(
                intent = resolvedIntent,
                goal = goal,
                steps = parsedSteps
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Detects cascading / waterfall split allocation requests across 2+ ordered pots, e.g.:
     * "saya beli hp 2 juta, alokasikan ke jajan sampai full, jika sudah full sisanya ke tagihan
     * sampai full, jika masih sisa, sisanya alokasikan ke kebutuhan pokok"
     */
    fun buildWaterfallFallbackPlan(
        userInput: String,
        walletNames: List<String> = emptyList(),
        budgetNames: List<String> = emptyList(),
        expenseCategories: List<String> = emptyList()
    ): AIExecutionPlan? {
        val lower = userInput.lowercase()
        val isHypothetical = lower.contains("misal") || lower.contains("rekomendasi") ||
            lower.contains("kira-kira") || lower.contains("kira kira") || lower.contains("?")
        if (isHypothetical) return null

        val hasWaterfallCue = lower.contains("sampai full") ||
            lower.contains("sampe full") ||
            lower.contains("sampai habis") ||
            lower.contains("sampe habis") ||
            lower.contains("sisanya") ||
            lower.contains("sisa nya") ||
            lower.contains("masih sisa") ||
            lower.contains("alokasikan") ||
            lower.contains("alokasi")
        if (!hasWaterfallCue) return null

        val amount = extractAmountFromText(lower)
        if (amount <= 0L) return null

        val orderedTargets = extractOrderedWaterfallTargets(
            lower = lower,
            knownNames = (budgetNames + walletNames + expenseCategories).distinct()
        )
        if (orderedTargets.size < 2) return null

        val description = extractDescription(userInput)
        val chainLabel = orderedTargets.joinToString(" → ")

        return AIExecutionPlan(
            intent = "EXECUTE_WITH_CHECKS",
            goal = "Alokasi berjenjang ($chainLabel) untuk $description",
            steps = listOf(
                PlanStep(
                    id = 1,
                    action = "ALLOCATE_WATERFALL",
                    targets = orderedTargets,
                    amount = amount,
                    transactionType = "EXPENSE",
                    description = description,
                    condition = "ALWAYS",
                    note = "Potong berjenjang sesuai urutan prioritas: $chainLabel"
                )
            )
        )
    }

    private fun extractOrderedWaterfallTargets(
        lower: String,
        knownNames: List<String>
    ): List<String> {
        val foundWithPos = mutableListOf<Pair<Int, String>>()

        // 1. Match known DB wallets/budgets/categories (longest names first to avoid partial overlap)
        val sortedKnown = knownNames
            .map { it.trim() }
            .filter { it.length >= 3 }
            .sortedByDescending { it.length }

        val occupiedRanges = mutableListOf<IntRange>()
        for (name in sortedKnown) {
            val idx = lower.indexOf(name.lowercase())
            if (idx >= 0) {
                val range = idx until (idx + name.length)
                if (occupiedRanges.none { it.first <= range.last && range.first <= it.last }) {
                    foundWithPos.add(idx to name)
                    occupiedRanges.add(range)
                }
            } else {
                // Also match first significant word of compound DB names like "Tagihan & Kost" -> "tagihan"
                val firstWord = name.lowercase().split(Regex("""[\s&/,]+""")).firstOrNull { it.length >= 4 }
                if (firstWord != null) {
                    val wordIdx = Regex("""\b${Regex.escape(firstWord)}\b""").find(lower)?.range?.first ?: -1
                    if (wordIdx >= 0) {
                        val range = wordIdx until (wordIdx + firstWord.length)
                        if (occupiedRanges.none { it.first <= range.last && range.first <= it.last }) {
                            foundWithPos.add(wordIdx to name)
                            occupiedRanges.add(range)
                        }
                    }
                }
            }
        }

        // 2. Also capture any target written after "ke " / "pakai " / "dari " not yet in DB names
        val clauseRegex = Regex("""(?i)\b(?:ke|pakai|pake|dari)\s+([a-zA-Z]+(?:\s+[a-zA-Z]+)?)""")
        val stopTokens = setOf("sampai", "sampe", "full", "habis", "jika", "kalau", "sisanya", "sisa", "masih", "dan", "lalu", "untuk", "buat", "saya", "aku")
        for (match in clauseRegex.findAll(lower)) {
            val startPos = match.groups[1]?.range?.first ?: continue
            val rawTokens = match.groupValues[1]
                .split(Regex("""\s+"""))
                .takeWhile { it.lowercase() !in stopTokens }
            val candidate = rawTokens.joinToString(" ").trim()
            if (candidate.length < 3) continue
            val range = startPos until (startPos + candidate.length)
            if (occupiedRanges.none { it.first <= range.last && range.first <= it.last }) {
                val formatted = candidate.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                foundWithPos.add(startPos to formatted)
                occupiedRanges.add(range)
            }
        }

        return foundWithPos
            .sortedBy { it.first }
            .map { it.second }
            .distinctBy { it.lowercase() }
    }

    /**
     * Builds a structured conditional execution plan when a prompt explicitly describes a
     * check-and-execute workflow (e.g. "beli kopi 20k, cek jajan dulu, jika habis pakai dana darurat")
     * and either no model is downloaded or a tiny model failed to return valid JSON.
     */
    fun buildConditionalFallbackPlan(userInput: String): AIExecutionPlan? {
        val lower = userInput.lowercase()
        val hasCheckCue = lower.contains("cek ") || lower.contains("periksa ") ||
            lower.contains("jika ") || lower.contains("kalau ") || lower.contains("apakah cukup")
        val amount = extractAmountFromText(lower)

        if (!hasCheckCue || amount <= 0L) return null

        // Extract primary target (e.g. after "cek ..."): "cek jajan saya", "cek budget makan"
        val primaryTarget = extractTargetAfterCue(
            lower,
            listOf("cek budget ", "cek anggaran ", "cek dana ", "cek dompet ", "cek saldo ", "cek ")
        )
        // Extract fallback target (e.g. after "pakai ..."): "jika sudah habis pakai dana darurat"
        val fallbackTarget = extractTargetAfterCue(
            lower,
            listOf("pakai ", "gunakan ", "ambil dari ", "pake ")
        )?.takeIf { !it.equals(primaryTarget, ignoreCase = true) }

        val description = extractDescription(userInput)
        val steps = mutableListOf<PlanStep>()
        var stepId = 1

        steps.add(
            PlanStep(
                id = stepId++,
                action = "CHECK_BUDGET",
                target = primaryTarget ?: "Makanan & Minuman",
                amount = amount,
                condition = "ALWAYS",
                note = "Periksa ketersediaan ${primaryTarget ?: "anggaran utama"} untuk nominal Rp$amount"
            )
        )

        steps.add(
            PlanStep(
                id = stepId++,
                action = "EXECUTE_TRANSACTION",
                transactionType = "EXPENSE",
                amount = amount,
                category = primaryTarget,
                description = description,
                condition = "IF_PREVIOUS_OK",
                note = "Jika aman dan mencukupi, langsung simpan transaksi ke database"
            )
        )

        if (!fallbackTarget.isNullOrBlank()) {
            steps.add(
                PlanStep(
                    id = stepId++,
                    action = "CHECK_WALLET",
                    target = fallbackTarget,
                    amount = amount,
                    condition = "IF_PREVIOUS_INSUFFICIENT",
                    note = "Jika pos utama habis/tidak cukup, periksa ketersediaan $fallbackTarget"
                )
            )
            steps.add(
                PlanStep(
                    id = stepId++,
                    action = "PROPOSE_CONFIRMATION",
                    transactionType = "EXPENSE",
                    amount = amount,
                    category = primaryTarget,
                    wallet = fallbackTarget,
                    description = "$description (pakai $fallbackTarget)",
                    condition = "IF_PREVIOUS_OK",
                    note = "Pos utama tidak cukup namun $fallbackTarget tersedia — konfirmasi penggunaan $fallbackTarget atau opsi lain"
                )
            )
        }

        steps.add(
            PlanStep(
                id = stepId,
                action = "PROPOSE_CONFIRMATION",
                transactionType = "EXPENSE",
                amount = amount,
                category = primaryTarget,
                wallet = fallbackTarget,
                description = description,
                condition = "IF_ALL_INSUFFICIENT",
                note = "Jika dana belum mencukupi, tawarkan konfirmasi dan opsi dompet/anggaran lain yang tersedia"
            )
        )

        return AIExecutionPlan(
            intent = "EXECUTE_WITH_CHECKS",
            goal = "Verifikasi kecukupan ${primaryTarget ?: "anggaran"}" +
                (if (!fallbackTarget.isNullOrBlank()) " dengan cadangan $fallbackTarget" else "") +
                " sebelum mengeksekusi transaksi",
            steps = steps
        )
    }

    /**
     * Builds a clean single- or multi-item direct-record plan when the user explicitly asks to
     * record transaction(s) (e.g. "beras 75k, sabun 20k, galon 25k, sama beli kopi 10k tolong di catat")
     * and the small on-device LLM failed/truncated JSON output.
     */
    fun buildDirectRecordFallbackPlan(
        userInput: String,
        expenseCategories: List<String> = emptyList(),
        incomeCategories: List<String> = emptyList()
    ): AIExecutionPlan? {
        val lower = userInput.lowercase().trim()
        val isHypotheticalOrAdvisory = lower.contains("misal") ||
            lower.contains("andai") ||
            lower.contains("rekomendasi") ||
            lower.contains("rekoemdansi") ||
            lower.contains("saran") ||
            lower.contains("kira-kira") ||
            lower.contains("kira kira") ||
            lower.contains("sebaiknya") ||
            lower.contains("bagusnya") ||
            lower.contains("pakai bagian") ||
            lower.contains("taruh dimana") ||
            lower.contains("taruh di mana") ||
            lower.contains("apakah") ||
            lower.contains("berapa") ||
            lower.contains("?")
        if (isHypotheticalOrAdvisory) return null

        val hasExplicitRecordWord = lower.contains("catat") ||
            lower.contains("barusan") ||
            lower.contains("tadi ") ||
            lower.contains("sudah beli") ||
            lower.contains("sudah bayar")

        // Declarative purchase/payment/income statement (e.g. "saya beli ... beras 75k, sabun 20k...")
        // Exclude unconfirmed future wishes ("ingin beli"/"mau beli"/"rencana beli") unless "catat" is also present.
        val isUnconfirmedWish = (lower.contains("ingin ") || lower.contains("mau ") || lower.contains("rencana ")) &&
            !hasExplicitRecordWord
        if (isUnconfirmedWish) return null

        val hasDeclarativeTxCue = hasExplicitRecordWord ||
            lower.contains("beli ") ||
            lower.contains("membeli ") ||
            lower.contains("bayar ") ||
            lower.contains("membayar ") ||
            lower.contains("jajan ") ||
            lower.contains("gaji ") ||
            lower.contains("dapat bonus") ||
            lower.contains("terima ")
        if (!hasDeclarativeTxCue) return null

        val isIncome = lower.contains("gaji") || lower.contains("dapat bonus") ||
            lower.contains("terima ") || lower.contains("pemasukan")
        val txType = if (isIncome) "INCOME" else "EXPENSE"

        val segments = userInput
            .split(Regex("""[,;\n]+|\s+(?:sama|dan|serta|lalu|kemudian|\+)\s+""", RegexOption.IGNORE_CASE))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val categoryOverrides = extractCategoryOverrides(userInput, expenseCategories)

        val extractedItems = mutableListOf<Pair<String, Long>>()
        for (segment in segments) {
            val amount = extractAmountFromText(segment.lowercase())
            if (amount <= 0L) continue
            val itemLabel = cleanItemLabel(segment)
            extractedItems.add(itemLabel to amount)
        }

        if (extractedItems.isEmpty()) return null

        val steps = if (extractedItems.size == 1) {
            val (itemName, amount) = extractedItems.first()
            val category = resolveOverrideCategory(itemName, categoryOverrides)
                ?: inferCategoryForItem(itemName, userInput, isIncome, expenseCategories, incomeCategories)
            listOf(
                PlanStep(
                    id = 1,
                    action = "CHECK_BUDGET",
                    target = category,
                    amount = amount,
                    condition = "ALWAYS",
                    note = "Cek kecukupan $category"
                ),
                PlanStep(
                    id = 2,
                    action = "EXECUTE_TRANSACTION",
                    transactionType = txType,
                    amount = amount,
                    category = category,
                    description = itemName,
                    condition = "IF_PREVIOUS_OK",
                    note = "Simpan $itemName ke database"
                )
            )
        } else {
            extractedItems.mapIndexed { idx, (itemName, amount) ->
                val category = resolveOverrideCategory(itemName, categoryOverrides)
                    ?: inferCategoryForItem(itemName, userInput, isIncome, expenseCategories, incomeCategories)
                PlanStep(
                    id = idx + 1,
                    action = "EXECUTE_TRANSACTION",
                    transactionType = txType,
                    amount = amount,
                    category = category,
                    description = itemName,
                    condition = "ALWAYS",
                    note = "Cek & catat $itemName"
                )
            }
        }

        val total = extractedItems.sumOf { it.second }
        val formattedTotal = CurrencyFormatter.formatRupiah(total)
        val goal = if (extractedItems.size == 1) {
            "Catat ${extractedItems.first().first} ($formattedTotal)"
        } else {
            "Catat ${extractedItems.size} item transaksi (Total $formattedTotal)"
        }

        return AIExecutionPlan(
            intent = "RECORD_TRANSACTION",
            goal = goal,
            steps = steps
        )
    }

    private fun extractCategoryOverrides(
        userInput: String,
        expenseCategories: List<String>
    ): Map<String, String> {
        if (expenseCategories.isEmpty()) return emptyMap()
        val overrides = mutableMapOf<String, String>()
        val clauses = userInput.split(Regex("""[,;.\n]+""")).map { it.trim() }.filter { it.isNotBlank() }
        val sortedCats = expenseCategories.sortedByDescending { it.length }

        // Matches explicit placement instructions like:
        // "oh iya untuk lauk taruh saja di jajan tidak usah di kebutuhan pokok dulu"
        val placementRegex = Regex(
            """(?i)(?:untuk|buat|kalau|kalo|khusus)?\s*([a-zA-Z]+(?:\s+[a-zA-Z]+)?)\s+(?:tolong\s+)?(?:taruh|taro|masukin|masukkan|masuk|simpan|catat|alokasikan|pindahkan|pindah)\s+(?:saja\s+|aja\s+)?(?:ke|di)\s+(.+)"""
        )

        for (clause in clauses) {
            val match = placementRegex.find(clause) ?: continue
            val itemKey = match.groupValues[1]
                .replace(Regex("""(?i)\b(oh|iya|ya|yang|itu|ini|nya|saja|aja)\b"""), "")
                .trim()
                .lowercase()
            if (itemKey.length < 2) continue

            // Ignore negated portion (e.g. "tidak usah di kebutuhan pokok", "jangan di ...", "bukan di ...")
            val positiveTail = match.groupValues[2]
                .split(Regex("""(?i)\b(?:tidak\s+usah|nggak\s+usah|gak\s+usah|ga\s+usah|jangan|bukan)\b"""))
                .firstOrNull()
                ?.trim()
                ?.lowercase()
                .orEmpty()
            if (positiveTail.isBlank()) continue

            val matchedCat = sortedCats.find { cat ->
                positiveTail.contains(cat.lowercase())
            } ?: sortedCats.find { cat ->
                val firstWord = cat.lowercase().split(Regex("""[\s&/,]+""")).firstOrNull { it.length >= 4 }
                firstWord != null && positiveTail.contains(firstWord)
            }

            if (matchedCat != null) {
                overrides[itemKey] = matchedCat
            }
        }
        return overrides
    }

    private fun resolveOverrideCategory(
        itemName: String,
        overrides: Map<String, String>
    ): String? {
        if (overrides.isEmpty()) return null
        val lowerItem = itemName.lowercase()
        return overrides.entries.firstOrNull { (key, _) ->
            lowerItem == key || lowerItem.contains(key) || key.contains(lowerItem)
        }?.value
    }

    private fun cleanItemLabel(segment: String): String {
        // Strip leading intro phrases like "saya beli kebuthan kost yaitu beras 75k" -> "beras 75k"
        val afterIntro = segment
            .replace(Regex("""(?i)^.*?(?:\byaitu\b|\bberupa\b|\bantara lain\b|:)\s*"""), "")
        // Remove ONLY currency amounts (e.g. "75k", "Rp75.000", "20000"), preserving quantity units like "1 kg"
        val withoutAmount = afterIntro
            .replace(Regex("""(?i)(?<![a-zA-Z0-9])(?:rp\.?\s*)?\d+(?:[.,]\d+)?\s*(?:k|rb|ribu|jt|juta)(?![a-zA-Z])"""), "")
            .replace(Regex("""(?i)\brp\.?\s*\d[\d.,]*"""), "")
            .replace(Regex("""\b\d{4,}\b"""), "")
            .replace(Regex("""(?i)\b(tolong|di\s*catat|dicatat|catat|saya|aku|mau|ingin|beli|membeli|bayar|membayar|pakai|pake|dari|untuk|buat|sama|dan|lalu|terus|kemudian|seharga|harga|senilai|sebesar|yang|dong|ya|tadi|barusan|sudah)\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim(',', '.', '-', ':')
        return if (withoutAmount.isNotBlank()) {
            withoutAmount.replaceFirstChar { it.uppercase() }
        } else {
            "Transaksi"
        }
    }

    private fun inferCategoryForItem(
        itemName: String,
        fullInput: String,
        isIncome: Boolean,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ): String {
        val lowerItem = itemName.lowercase()
        val lowerFull = fullInput.lowercase()

        if (isIncome) {
            return incomeCategories.find { lowerItem.contains(it.lowercase()) || lowerFull.contains(it.lowercase()) }
                ?: incomeCategories.firstOrNull()
                ?: "Gaji"
        }

        // 1. Direct match with existing category names
        expenseCategories.find { lowerItem.contains(it.lowercase()) }?.let { return it }

        // 2. Snack / coffee / drink -> prefer "Jajan", then "Makanan & Minuman"
        val jajanKeywords = listOf("kopi", "ngopi", "es krim", "ice", "seblak", "boba", "snack", "cemilan", "jajan", "cilok", "bakso", "teh", "minum", "cafe")
        if (jajanKeywords.any { lowerItem.contains(it) }) {
            return expenseCategories.find { it.equals("Jajan", ignoreCase = true) }
                ?: expenseCategories.find { it.contains("Makan", ignoreCase = true) }
                ?: "Jajan"
        }

        // 3. Household / daily essentials -> prefer "Kebutuhan Pokok", then "Belanja" / "Makanan & Minuman"
        val essentialKeywords = listOf("beras", "sabun", "galon", "air", "sembako", "telur", "minyak", "odol", "shampo", "deterjen", "gas", "kost", "kos", "listrik", "makan", "lauk", "sayur")
        if (essentialKeywords.any { lowerItem.contains(it) }) {
            return expenseCategories.find { it.contains("Kebutuhan Pokok", ignoreCase = true) }
                ?: expenseCategories.find { it.contains("Makan", ignoreCase = true) }
                ?: expenseCategories.find { it.contains("Belanja", ignoreCase = true) }
                ?: "Kebutuhan Pokok"
        }

        // 4. Transport
        val transportKeywords = listOf("bensin", "parkir", "ojol", "gojek", "grab", "tol", "kereta", "bus", "transport")
        if (transportKeywords.any { lowerItem.contains(it) }) {
            return expenseCategories.find { it.contains("Transport", ignoreCase = true) } ?: "Transportasi"
        }

        // 5. Fallback using context hint in full message (e.g. "kebutuhan kost")
        if (lowerFull.contains("kebutuhan") || lowerFull.contains("kost") || lowerFull.contains("pokok")) {
            expenseCategories.find { it.contains("Kebutuhan Pokok", ignoreCase = true) }?.let { return it }
        }

        return expenseCategories.firstOrNull() ?: "Pengeluaran Lainnya"
    }

    private fun normalizeAction(raw: String): String = when {
        raw.contains("WATERFALL") || raw.contains("SPLIT") || raw.contains("CASCADE") || raw.contains("ALOKASI") -> "ALLOCATE_WATERFALL"
        raw.contains("BUDGET") || raw.contains("ANGGARAN") -> "CHECK_BUDGET"
        raw.contains("WALLET") || raw.contains("DOMPET") || raw.contains("SALDO") -> "CHECK_WALLET"
        raw.contains("SUMMARY") || raw.contains("RINGKASAN") -> "CHECK_SUMMARY"
        raw.contains("CHECK") || raw.contains("CEK") -> "CHECK_BUDGET"
        raw.contains("EXECUTE") || raw.contains("SAVE") || raw.contains("COMMIT") || raw.contains("SIMPAN") -> "EXECUTE_TRANSACTION"
        raw.contains("CONFIRM") || raw.contains("PROPOSE") || raw.contains("ASK") || raw.contains("KONFIRMASI") -> "PROPOSE_CONFIRMATION"
        else -> "RESPOND_ANALYSIS"
    }

    private fun normalizeCondition(raw: String): String = when {
        raw.contains("ALL_INSUFFICIENT") || raw.contains("ALL_FAIL") || raw.contains("NONE") -> "IF_ALL_INSUFFICIENT"
        raw.contains("INSUFFICIENT") || raw.contains("FAIL") || raw.contains("HABIS") || raw.contains("TIDAK_CUKUP") || raw.contains("FALSE") -> "IF_PREVIOUS_INSUFFICIENT"
        raw.contains("OK") || raw.contains("SUFFICIENT") || raw.contains("CUKUP") || raw.contains("AMAN") || raw.contains("TRUE") -> "IF_PREVIOUS_OK"
        else -> "ALWAYS"
    }

    private fun parseAmount(element: JsonElement?): Long {
        val primitive = element as? JsonPrimitive ?: return 0L
        primitive.longOrNull?.let { return it }
        val text = primitive.contentOrNull?.trim()?.lowercase() ?: return 0L
        return extractAmountFromText(text)
    }

    fun extractAmountFromText(lowerText: String): Long {
        // Negative lookahead (?![a-zA-Z]) prevents matching units like "1 kg" as "1k" or "10 km" as "10k"
        val jtMatch = Regex("""(?<![a-zA-Z0-9])(\d+(?:[.,]\d+)?)\s*(jt|juta)(?![a-zA-Z])""").find(lowerText)
        if (jtMatch != null) {
            val value = jtMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            return (value * 1_000_000L).toLong()
        }
        val kMatch = Regex("""(?<![a-zA-Z0-9])(\d+(?:[.,]\d+)?)\s*(k|rb|ribu)(?![a-zA-Z])""").find(lowerText)
        if (kMatch != null) {
            val value = kMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return 0L
            return (value * 1_000L).toLong()
        }
        val rpPlainMatch = Regex("""rp\.?\s*(\d[\d.]*)""").find(lowerText)
        if (rpPlainMatch != null) {
            val digits = rpPlainMatch.groupValues[1].replace(".", "")
            digits.toLongOrNull()?.let { if (it > 0L) return it }
        }
        val plainMatch = Regex("""\b(\d{4,})\b""").find(lowerText.replace(".", ""))
        if (plainMatch != null) {
            return plainMatch.groupValues[1].toLongOrNull() ?: 0L
        }
        return 0L
    }

    private fun extractTargetAfterCue(lower: String, cues: List<String>): String? {
        for (cue in cues) {
            val idx = lower.indexOf(cue)
            if (idx >= 0) {
                val tail = lower.substring(idx + cue.length).trim()
                val stopWords = setOf(
                    "saya", "aku", "ku", "saat", "ini", "sudah", "berapa", "jika", "kalau",
                    "habis", "cukup", "dulu", "ya", "aja", "saja", "atau", "yang", "untuk", "sekarang"
                )
                val tokens = tail
                    .split(Regex("""[\s,?.!]+"""))
                    .takeWhile { token -> token.isNotBlank() && token !in stopWords }
                    .take(3)
                val candidate = tokens.joinToString(" ").trim()
                if (candidate.isNotBlank()) {
                    return candidate.replaceFirstChar { it.uppercase() }
                }
            }
        }
        return null
    }

    private fun extractDescription(userInput: String): String {
        val buyMatch = Regex("""(?:beli|membeli|bayar|membayar)\s+([a-zA-Z0-9\s]{2,30})""", RegexOption.IGNORE_CASE)
            .find(userInput)
        if (buyMatch != null) {
            val raw = buyMatch.groupValues[1]
                .replace(Regex("""(?<![a-zA-Z0-9])\d+(?:[.,]\d+)?\s*(k|rb|ribu|jt|juta)(?![a-zA-Z])""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\b\d{4,}\b"""), "")
                .trim()
                .trimEnd(',', '.', '?')
            if (raw.isNotBlank()) {
                return "Beli $raw"
            }
        }
        return userInput.take(60)
    }
}
