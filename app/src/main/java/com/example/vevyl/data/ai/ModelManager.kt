package com.example.vevyl.data.ai

import android.content.Context
import com.example.vevyl.domain.model.AIModelInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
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
    }

    private val defaultModels = listOf(
        AIModelInfo(
            id = "gemma-2b-it-gpu-int4",
            name = "Gemma 2B Instruct (LiteRT GPU)",
            family = "Google Gemma",
            parameterSize = "2.0B",
            sizeDisplay = "1.3 GB",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/llm/gemma-2b-it-gpu-int4.bin",
            localFileName = "gemma-2b-it-gpu-int4.bin",
            description = "Biner Google AI Edge LiteRT GPU resmi. 100% Publik tanpa login/token."
        ),
        AIModelInfo(
            id = "gemma-2b-it-cpu-int4",
            name = "Gemma 2B Instruct (LiteRT CPU)",
            family = "Google Gemma",
            parameterSize = "2.0B",
            sizeDisplay = "1.3 GB",
            downloadUrl = "https://storage.googleapis.com/mediapipe-models/llm/gemma-2b-it-cpu-int4.bin",
            localFileName = "gemma-2b-it-cpu-int4.bin",
            description = "Biner Google AI Edge LiteRT CPU resmi. 100% Publik tanpa login/token."
        ),
        AIModelInfo(
            id = "qwen2.5-1.5b-instruct-q4",
            name = "Qwen 2.5 1.5B Instruct (Open Mirror)",
            family = "Alibaba Qwen",
            parameterSize = "1.5B",
            sizeDisplay = "980 MB",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
            localFileName = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            description = "Model Qwen 2.5 1.5B Instruct publik dari HuggingFace GGUF Open Mirror."
        ),
        AIModelInfo(
            id = "llama-3.2-1b-instruct-q4",
            name = "Llama 3.2 1B Instruct (Open Mirror)",
            family = "Meta Llama",
            parameterSize = "1.1B",
            sizeDisplay = "750 MB",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            localFileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            description = "Model Llama 3.2 1B Instruct publik dari HuggingFace Open Mirror."
        )
    )

    private var currentCatalog: List<AIModelInfo> = loadCatalogFromStorage()

    private val _modelsState = MutableStateFlow<List<AIModelInfo>>(emptyList())
    val modelsState: StateFlow<List<AIModelInfo>> = _modelsState.asStateFlow()

    private val _isFetchingCatalog = MutableStateFlow(false)
    val isFetchingCatalog: StateFlow<Boolean> = _isFetchingCatalog.asStateFlow()

    init {
        refreshModelStatuses()
    }

    private fun loadCatalogFromStorage(): List<AIModelInfo> {
        return try {
            if (catalogFile.exists()) {
                val content = catalogFile.readText()
                val parsed = json.decodeFromString<List<AIModelInfo>>(content)
                if (parsed.any { it.downloadUrl.contains("litert-community") || it.localFileName.endsWith(".gguf") }) {
                    saveCatalogToStorage(defaultModels)
                    defaultModels
                } else {
                    parsed
                }
            } else {
                saveCatalogToStorage(defaultModels)
                defaultModels
            }
        } catch (e: Exception) {
            defaultModels
        }
    }

    private fun saveCatalogToStorage(models: List<AIModelInfo>) {
        try {
            val content = json.encodeToString(models)
            catalogFile.writeText(content)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun getRedirectedConnection(urlString: String, maxRedirects: Int = 10): HttpURLConnection {
        var currentUrl = urlString
        var redirects = 0
        while (redirects < maxRedirects) {
            val url = URL(currentUrl)
            val connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; Vevyl App)")

            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                status == HttpURLConnection.HTTP_MOVED_PERM ||
                status == HttpURLConnection.HTTP_SEE_OTHER ||
                status == 307 || status == 308
            ) {
                val newUrl = connection.getHeaderField("Location")
                if (!newUrl.isNullOrEmpty()) {
                    currentUrl = newUrl
                    redirects++
                    connection.disconnect()
                    continue
                }
            }
            if (status != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("HTTP Error $status: ${connection.responseMessage} for $currentUrl")
            }
            return connection
        }
        throw java.io.IOException("Too many redirects ($maxRedirects) for $urlString")
    }

    fun getActiveModelId(): String {
        return prefs.getString("active_model_id", "gemma-2b-it-gpu-int4") ?: "gemma-2b-it-gpu-int4"
    }

    fun setActiveModelId(modelId: String) {
        prefs.edit().putString("active_model_id", modelId).apply()
        refreshModelStatuses()
    }

    fun refreshModelStatuses() {
        val activeId = getActiveModelId()
        _modelsState.value = currentCatalog.map { model ->
            val file = File(modelsDir, model.localFileName)
            val downloaded = file.exists() && file.length() > 0
            model.copy(
                isDownloaded = downloaded,
                isActive = (model.id == activeId)
            )
        }
    }

    suspend fun fetchRemoteCatalogFromGoogleEdgeGallery(): Result<Unit> {
        _isFetchingCatalog.value = true
        return withContext(Dispatchers.IO) {
            try {
                val galleryUrl = "https://raw.githubusercontent.com/google-ai-edge/gallery/main/models.json"
                val connection = getRedirectedConnection(galleryUrl)
                val content = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()

                val remoteModels = json.decodeFromString<List<AIModelInfo>>(content)
                if (remoteModels.isNotEmpty()) {
                    currentCatalog = remoteModels
                    saveCatalogToStorage(remoteModels)
                }

                withContext(Dispatchers.Main) {
                    refreshModelStatuses()
                    _isFetchingCatalog.value = false
                }
                Result.success(Unit)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _isFetchingCatalog.value = false
                }
                Result.failure(e)
            }
        }
    }

    suspend fun downloadModel(modelId: String, onProgress: (Float) -> Unit, onComplete: (Boolean) -> Unit) {
        val model = currentCatalog.find { it.id == modelId } ?: run {
            onComplete(false)
            return
        }

        _modelsState.value = _modelsState.value.map {
            if (it.id == modelId) it.copy(isDownloading = true, downloadProgress = 0.01f) else it
        }

        withContext(Dispatchers.IO) {
            try {
                val file = File(modelsDir, model.localFileName)
                val connection = getRedirectedConnection(model.downloadUrl)

                val fileLength = connection.contentLengthLong
                val input = connection.inputStream
                val output = FileOutputStream(file)

                val buffer = ByteArray(8192)
                var total: Long = 0
                var count: Int

                while (input.read(buffer).also { count = it } != -1) {
                    total += count
                    output.write(buffer, 0, count)
                    if (fileLength > 0) {
                        val progress = total.toFloat() / fileLength.toFloat()
                        onProgress(progress)
                        _modelsState.value = _modelsState.value.map {
                            if (it.id == modelId) it.copy(downloadProgress = progress) else it
                        }
                    }
                }

                output.flush()
                output.close()
                input.close()
                connection.disconnect()

                withContext(Dispatchers.Main) {
                    refreshModelStatuses()
                    onComplete(true)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    _modelsState.value = _modelsState.value.map {
                        if (it.id == modelId) it.copy(isDownloading = false, downloadProgress = 0f) else it
                    }
                    onComplete(false)
                }
            }
        }
    }

    fun deleteModel(modelId: String) {
        val model = currentCatalog.find { it.id == modelId } ?: return
        val file = File(modelsDir, model.localFileName)
        if (file.exists()) {
            file.delete()
        }
        refreshModelStatuses()
    }
}
