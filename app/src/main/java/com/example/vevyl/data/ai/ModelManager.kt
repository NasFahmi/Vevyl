package com.example.vevyl.data.ai

import android.content.Context
import android.util.Log
import com.example.vevyl.domain.model.AIModelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ModelManager(
    context: Context
) {
    private val modelsDir = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }
    private val catalogFile = File(context.filesDir, "models_catalog.json")
    private val prefs = context.getSharedPreferences("vevyl_ai_prefs", Context.MODE_PRIVATE)

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private var currentCatalog: List<AIModelInfo> = loadCatalogFromStorage()

    private val _modelsState = MutableStateFlow<List<AIModelInfo>>(emptyList())
    val modelsState: StateFlow<List<AIModelInfo>> = _modelsState.asStateFlow()

    private val _isFetchingCatalog = MutableStateFlow(false)
    val isFetchingCatalog: StateFlow<Boolean> = _isFetchingCatalog.asStateFlow()

    init {
        cleanupLegacyFiles()
        ensureValidActiveModelId()
        refreshModelStatuses()
    }

    private fun cleanupLegacyFiles() {
        try {
            modelsDir.listFiles()?.forEach { file ->
                val name = file.name.lowercase()
                if (name.endsWith(".part") || name.endsWith(".gguf") || name.endsWith(".bin")) {
                    file.delete()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed cleaning legacy model files", e)
        }
    }

    private fun ensureValidActiveModelId() {
        val savedId = prefs.getString(KEY_ACTIVE_MODEL_ID, null)
        if (savedId == null || currentCatalog.none { it.id == savedId }) {
            prefs.edit().putString(KEY_ACTIVE_MODEL_ID, DEFAULT_MODEL_ID).apply()
        }
    }

    private fun loadCatalogFromStorage(): List<AIModelInfo> {
        return try {
            if (catalogFile.exists()) {
                val content = catalogFile.readText()
                val parsed = json.decodeFromString<List<AIModelInfo>>(content)
                val hasInvalidEntries = parsed.isEmpty() || parsed.any { model ->
                    !model.localFileName.endsWith(".task", ignoreCase = true) ||
                        model.downloadUrl.contains("storage.googleapis.com/mediapipe-models/llm") ||
                        model.downloadUrl.endsWith(".gguf", ignoreCase = true) ||
                        model.downloadUrl.endsWith(".bin", ignoreCase = true)
                }
                if (hasInvalidEntries) {
                    saveCatalogToStorage(DEFAULT_MODELS)
                    DEFAULT_MODELS
                } else {
                    mergeWithDefaultCatalog(parsed)
                }
            } else {
                saveCatalogToStorage(DEFAULT_MODELS)
                DEFAULT_MODELS
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading cached catalog, resetting to defaults", e)
            saveCatalogToStorage(DEFAULT_MODELS)
            DEFAULT_MODELS
        }
    }

    private fun mergeWithDefaultCatalog(existing: List<AIModelInfo>): List<AIModelInfo> {
        val byId = LinkedHashMap<String, AIModelInfo>()
        DEFAULT_MODELS.forEach { byId[it.id] = it }
        existing.forEach { model ->
            if (!byId.containsKey(model.id) && model.localFileName.endsWith(".task", ignoreCase = true)) {
                byId[model.id] = model
            }
        }
        return byId.values.toList()
    }

    private fun saveCatalogToStorage(models: List<AIModelInfo>) {
        try {
            val content = json.encodeToString(models)
            catalogFile.writeText(content)
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving catalog to storage", e)
        }
    }

    private fun getRedirectedConnection(urlString: String, maxRedirects: Int = 10): HttpURLConnection {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < maxRedirects) {
            val url = URL(currentUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 25000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "VevylAndroid/1.0 (MediaPipe LiteRT)")
            connection.setRequestProperty("Accept", "*/*")

            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 || status == 308
            ) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (!location.isNullOrBlank()) {
                    currentUrl = URL(url, location).toString()
                    redirects++
                    continue
                }
            }
            if (status != HttpURLConnection.HTTP_OK) {
                val message = connection.responseMessage ?: "Unknown Error"
                connection.disconnect()
                throw IOException("HTTP $status ($message) untuk $currentUrl")
            }
            return connection
        }
        throw IOException("Terlalu banyak redirect ($maxRedirects) untuk $urlString")
    }

    fun getActiveModelId(): String {
        val saved = prefs.getString(KEY_ACTIVE_MODEL_ID, DEFAULT_MODEL_ID) ?: DEFAULT_MODEL_ID
        return if (currentCatalog.any { it.id == saved }) saved else DEFAULT_MODEL_ID
    }

    fun getActiveModel(): AIModelInfo? {
        val activeId = getActiveModelId()
        return _modelsState.value.find { it.id == activeId }
            ?: currentCatalog.find { it.id == activeId }
    }

    fun getModelFile(model: AIModelInfo): File {
        return File(modelsDir, model.localFileName)
    }

    fun setActiveModelId(modelId: String) {
        if (currentCatalog.any { it.id == modelId }) {
            prefs.edit().putString(KEY_ACTIVE_MODEL_ID, modelId).apply()
            refreshModelStatuses()
        }
    }

    fun refreshModelStatuses() {
        val activeId = getActiveModelId()
        val downloadingMap = _modelsState.value.associate { it.id to Pair(it.isDownloading, it.downloadProgress) }
        _modelsState.value = currentCatalog.map { model ->
            val file = File(modelsDir, model.localFileName)
            val downloaded = isFileComplete(file, model.expectedSizeBytes)
            val dlState = downloadingMap[model.id]
            model.copy(
                isDownloaded = downloaded,
                isActive = (model.id == activeId),
                isDownloading = dlState?.first == true,
                downloadProgress = if (dlState?.first == true) dlState.second else 0f
            )
        }
    }

    private fun isFileComplete(file: File, expectedSizeBytes: Long): Boolean {
        if (!file.exists()) return false
        val length = file.length()
        if (length <= 0L) return false
        // Guard against partial/truncated files (require at least 95% of expected size when known)
        if (expectedSizeBytes > 0L && length < (expectedSizeBytes * 0.95).toLong()) {
            return false
        }
        return true
    }

    suspend fun fetchRemoteCatalogFromGoogleEdgeGallery(): Result<Int> {
        _isFetchingCatalog.value = true
        return withContext(Dispatchers.IO) {
            try {
                val connection = getRedirectedConnection(HF_LITERT_COMMUNITY_API)
                val content = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()

                val repos = json.decodeFromString<List<HfModelRepo>>(content)
                val discovered = parseUngatedTaskModels(repos)

                val merged = mergeWithDefaultCatalog(discovered)
                currentCatalog = merged
                saveCatalogToStorage(merged)

                withContext(Dispatchers.Main) {
                    refreshModelStatuses()
                    _isFetchingCatalog.value = false
                }
                Result.success(merged.size)
            } catch (e: Exception) {
                Log.w(TAG, "Failed fetching remote LiteRT catalog", e)
                withContext(Dispatchers.Main) {
                    _isFetchingCatalog.value = false
                }
                Result.failure(e)
            }
        }
    }

    private fun parseUngatedTaskModels(repos: List<HfModelRepo>): List<AIModelInfo> {
        val results = mutableListOf<AIModelInfo>()
        for (repo in repos) {
            // Strictly allow ONLY ungated (freely downloadable without login/token) repos
            if (isRepoGated(repo.gated)) continue

            val repoName = repo.id.substringAfter("/")
            // Skip non-LLM models (e.g. MediaPipe vision/pose landmarker tasks)
            val lowerRepo = repoName.lowercase()
            if (lowerRepo.contains("pose") || lowerRepo.contains("vision") || lowerRepo.contains("landmarker")) {
                continue
            }

            // Pick a mobile-friendly quantized .task file (skip f32 bloat and web-only bundles)
            val taskFile = repo.siblings
                .map { it.rfilename }
                .firstOrNull { fileName ->
                    fileName.endsWith(".task", ignoreCase = true) &&
                        !fileName.contains("-web", ignoreCase = true) &&
                        !fileName.contains("_f32_", ignoreCase = true) &&
                        (fileName.contains("_q8_", ignoreCase = true) || fileName.contains("_q4", ignoreCase = true))
                } ?: continue

            val normalizedId = "${repoName.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-task"
            val promptFormat = when {
                lowerRepo.contains("deepseek") -> "deepseek"
                lowerRepo.contains("tinyllama") -> "zephyr"
                lowerRepo.contains("phi") -> "phi"
                else -> "chatml"
            }
            val maxTokens = if (taskFile.contains("ekv4096")) 2048 else 1024

            results.add(
                AIModelInfo(
                    id = normalizedId,
                    name = "$repoName (LiteRT .task)",
                    family = "LiteRT Community",
                    parameterSize = extractParamSize(repoName),
                    sizeDisplay = "Open .task",
                    downloadUrl = "https://huggingface.co/${repo.id}/resolve/main/$taskFile",
                    localFileName = taskFile,
                    description = "Model open-source publik dari HuggingFace litert-community (format MediaPipe .task, bebas diunduh tanpa login/token).",
                    license = "Open Source",
                    promptFormat = promptFormat,
                    maxTokens = maxTokens
                )
            )
        }
        return results
    }

    private fun isRepoGated(gated: JsonElement?): Boolean {
        if (gated == null) return false
        val primitive = gated as? JsonPrimitive ?: return true
        val boolVal = primitive.booleanOrNull
        if (boolVal != null) return boolVal
        // Strings like "auto" or "manual" mean the repo IS gated
        return primitive.content.isNotBlank() && !primitive.content.equals("false", ignoreCase = true)
    }

    private fun extractParamSize(name: String): String {
        val match = Regex("""(\d+(?:\.\d+)?[BMbm])""").find(name)
        return match?.groupValues?.get(1)?.uppercase() ?: "SLM"
    }

    suspend fun downloadModel(
        modelId: String,
        onProgress: (Float) -> Unit,
        onComplete: (Boolean, String?) -> Unit
    ) {
        val model = currentCatalog.find { it.id == modelId } ?: run {
            onComplete(false, "Model tidak ditemukan di katalog.")
            return
        }

        if (_modelsState.value.find { it.id == modelId }?.isDownloading == true) {
            return
        }

        _modelsState.value = _modelsState.value.map {
            if (it.id == modelId) it.copy(isDownloading = true, downloadProgress = 0.01f) else it
        }

        withContext(Dispatchers.IO) {
            val targetFile = File(modelsDir, model.localFileName)
            val tempFile = File(modelsDir, "${model.localFileName}.part")
            var connection: HttpURLConnection? = null
            try {
                if (tempFile.exists()) {
                    tempFile.delete()
                }

                connection = getRedirectedConnection(model.downloadUrl)
                val contentLength = connection.contentLengthLong
                val expectedLength = if (contentLength > 0L) contentLength else model.expectedSizeBytes

                connection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var total: Long = 0
                        var lastReportedPercent = 0
                        var count: Int

                        while (input.read(buffer).also { count = it } != -1) {
                            total += count
                            output.write(buffer, 0, count)
                            if (expectedLength > 0L) {
                                val progress = (total.toFloat() / expectedLength.toFloat()).coerceIn(0.01f, 0.99f)
                                val percent = (progress * 100).toInt()
                                if (percent > lastReportedPercent) {
                                    lastReportedPercent = percent
                                    onProgress(progress)
                                    _modelsState.value = _modelsState.value.map {
                                        if (it.id == modelId) it.copy(downloadProgress = progress) else it
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (contentLength > 0L && tempFile.length() != contentLength) {
                    throw IOException("Unduhan tidak lengkap (${tempFile.length()} / $contentLength bytes).")
                }
                if (tempFile.length() == 0L) {
                    throw IOException("File model kosong (0 bytes).")
                }

                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                withContext(Dispatchers.Main) {
                    _modelsState.value = _modelsState.value.map {
                        if (it.id == modelId) it.copy(isDownloading = false, downloadProgress = 1f, isDownloaded = true) else it
                    }
                    refreshModelStatuses()
                    onComplete(true, null)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed downloading model $modelId", e)
                if (tempFile.exists()) {
                    tempFile.delete()
                }
                withContext(Dispatchers.Main) {
                    _modelsState.value = _modelsState.value.map {
                        if (it.id == modelId) it.copy(isDownloading = false, downloadProgress = 0f) else it
                    }
                    onComplete(false, e.localizedMessage ?: "Gagal mengunduh model.")
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    fun deleteModel(modelId: String) {
        val model = currentCatalog.find { it.id == modelId } ?: return
        val file = File(modelsDir, model.localFileName)
        if (file.exists()) {
            file.delete()
        }
        val partFile = File(modelsDir, "${model.localFileName}.part")
        if (partFile.exists()) {
            partFile.delete()
        }
        refreshModelStatuses()
    }

    @Serializable
    private data class HfModelRepo(
        val id: String,
        val gated: JsonElement? = null,
        val siblings: List<HfSibling> = emptyList()
    )

    @Serializable
    private data class HfSibling(
        val rfilename: String
    )

    companion object {
        private const val TAG = "ModelManager"
        private const val KEY_ACTIVE_MODEL_ID = "active_model_id"
        private const val HF_LITERT_COMMUNITY_API =
            "https://huggingface.co/api/models?author=litert-community&limit=50&full=true"

        const val DEFAULT_MODEL_ID = "qwen2.5-0.5b-instruct-task"

        /**
         * Curated catalog of 100% freely downloadable (ungated, open-license, no login/token)
         * MediaPipe .task LLM bundles hosted on HuggingFace litert-community.
         */
        val DEFAULT_MODELS: List<AIModelInfo> = listOf(
            AIModelInfo(
                id = "qwen2.5-0.5b-instruct-task",
                name = "Qwen 2.5 0.5B Instruct",
                family = "Alibaba Qwen",
                parameterSize = "0.5B",
                sizeDisplay = "521 MB",
                downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                localFileName = "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                description = "Direkomendasikan untuk mayoritas HP Android (RAM 4GB+). Ringan, cepat, mendukung Bahasa Indonesia & Inggris, bebas diunduh tanpa login/token.",
                license = "Apache 2.0",
                promptFormat = "chatml",
                maxTokens = 1024,
                expectedSizeBytes = 546_660_344L
            ),
            AIModelInfo(
                id = "phi-4-mini-instruct-3.8b-task",
                name = "Phi-4 Mini Instruct (3.8B • 4K)",
                family = "Microsoft Phi-4",
                parameterSize = "3.8B",
                sizeDisplay = "3.7 GB",
                downloadUrl = "https://huggingface.co/litert-community/Phi-4-mini-instruct/resolve/main/Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.task",
                localFileName = "Phi-4-mini-instruct_multi-prefill-seq_q8_ekv4096.task",
                description = "Model 3.8B paling pintar di format MediaPipe .task (konteks 4096 token, lisensi MIT, bebas login). Sangat kuat untuk penalaran & kerangka kompleks. Disarankan RAM 8GB+.",
                license = "MIT",
                promptFormat = "phi",
                maxTokens = 2048,
                expectedSizeBytes = 3_910_050_199L
            ),
            AIModelInfo(
                id = "qwen2.5-1.5b-instruct-4k-task",
                name = "Qwen 2.5 1.5B Instruct (4K Context)",
                family = "Alibaba Qwen",
                parameterSize = "1.5B",
                sizeDisplay = "1.5 GB",
                downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task",
                localFileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.task",
                description = "Versi konteks panjang (4096 token) dari Qwen 2.5 1.5B. Bahasa Indonesia paling luwes & lebih stabil untuk rencana multi-langkah (RAM 6GB+).",
                license = "Apache 2.0",
                promptFormat = "chatml",
                maxTokens = 2048,
                expectedSizeBytes = 1_598_556_720L
            ),
            AIModelInfo(
                id = "qwen2.5-1.5b-instruct-task",
                name = "Qwen 2.5 1.5B Instruct",
                family = "Alibaba Qwen",
                parameterSize = "1.5B",
                sizeDisplay = "1.5 GB",
                downloadUrl = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                localFileName = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task",
                description = "Kualitas analisis keuangan & Bahasa Indonesia terbaik (disarankan RAM 6GB+). Format resmi MediaPipe .task, bebas diunduh tanpa login/token.",
                license = "Apache 2.0",
                promptFormat = "chatml",
                maxTokens = 1024,
                expectedSizeBytes = 1_597_913_616L
            ),
            AIModelInfo(
                id = "smollm-135m-instruct-task",
                name = "SmolLM 135M Instruct",
                family = "HuggingFaceTB",
                parameterSize = "135M",
                sizeDisplay = "159 MB",
                downloadUrl = "https://huggingface.co/litert-community/SmolLM-135M-Instruct/resolve/main/SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
                localFileName = "SmolLM-135M-Instruct_multi-prefill-seq_q8_ekv1280.task",
                description = "Model super kecil & instan (159 MB) untuk uji coba cepat atau perangkat dengan RAM terbatas. Format MediaPipe .task, 100% bebas diunduh.",
                license = "Apache 2.0",
                promptFormat = "chatml",
                maxTokens = 1024,
                expectedSizeBytes = 166_754_726L
            ),
            AIModelInfo(
                id = "deepseek-r1-qwen-1.5b-task",
                name = "DeepSeek-R1 Distill Qwen 1.5B",
                family = "DeepSeek",
                parameterSize = "1.5B",
                sizeDisplay = "1.7 GB",
                downloadUrl = "https://huggingface.co/litert-community/DeepSeek-R1-Distill-Qwen-1.5B/resolve/main/DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv1280.task",
                localFileName = "DeepSeek-R1-Distill-Qwen-1.5B_multi-prefill-seq_q8_ekv1280.task",
                description = "Model reasoning berbasis Qwen 1.5B (MIT, dominan logika/Inggris; untuk obrolan Bahasa Indonesia paling luwes disarankan Qwen 2.5 1.5B/0.5B).",
                license = "MIT",
                promptFormat = "deepseek",
                maxTokens = 1024,
                expectedSizeBytes = 1_861_094_737L
            ),
            AIModelInfo(
                id = "tinyllama-1.1b-chat-task",
                name = "TinyLlama 1.1B Chat",
                family = "TinyLlama",
                parameterSize = "1.1B",
                sizeDisplay = "1.1 GB",
                downloadUrl = "https://huggingface.co/litert-community/TinyLlama-1.1B-Chat-v1.0/resolve/main/TinyLlama-1.1B-Chat-v1.0_multi-prefill-seq_q8_ekv1280.task",
                localFileName = "TinyLlama-1.1B-Chat-v1.0_multi-prefill-seq_q8_ekv1280.task",
                description = "Model chat 1.1B ringan berlisensi Apache 2.0 dalam format MediaPipe .task. Bebas diunduh tanpa akun atau token.",
                license = "Apache 2.0",
                promptFormat = "zephyr",
                maxTokens = 1024,
                expectedSizeBytes = 1_148_331_545L
            )
        )
    }
}
