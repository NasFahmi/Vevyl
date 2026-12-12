package com.example.vevyl.data.ai

import android.content.Context
import android.util.Log
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.ai.processor.PromptFormatter
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

class LocalLLMEngineImpl(
    private val context: Context,
    private val modelManager: ModelManager
) : LocalLLMEngine {

    private val inferenceMutex = Mutex()
    private var llmInferenceInstance: LlmInference? = null
    private var loadedModelPath: String? = null
    private var lastLoadError: String? = null

    override suspend fun loadModel(modelPath: String): Boolean = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            loadModelLocked(modelPath, maxTokens = resolveMaxTokensForPath(modelPath))
        }
    }

    private fun resolveMaxTokensForPath(modelPath: String): Int {
        val matched = modelManager.modelsState.value.find {
            modelManager.getModelFile(it).absolutePath == modelPath
        }
        return matched?.maxTokens ?: DEFAULT_MAX_TOKENS
    }

    private fun loadModelLocked(modelPath: String, maxTokens: Int): Boolean {
        val file = File(modelPath)
        if (!file.exists() || file.length() == 0L) {
            lastLoadError = "File model tidak ditemukan atau kosong."
            return false
        }

        if (loadedModelPath == modelPath && llmInferenceInstance != null) {
            return true
        }

        closeInstanceLocked()

        // LiteRT-community *_multi-prefill-seq_q8_*.task bundles are XNNPACK CPU-optimized.
        // Try CPU first for broad Android device & emulator stability, then default/GPU fallback.
        val attempts: List<Pair<String, LlmInference.Backend?>> = listOf(
            "CPU" to LlmInference.Backend.CPU,
            "AUTO" to null,
            "GPU" to LlmInference.Backend.GPU
        )

        var lastException: Throwable? = null
        for ((label, backend) in attempts) {
            try {
                val builder = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(modelPath)
                    .setMaxTokens(maxTokens)
                if (backend != null) {
                    builder.setPreferredBackend(backend)
                }
                val instance = LlmInference.createFromOptions(context, builder.build())
                llmInferenceInstance = instance
                loadedModelPath = modelPath
                lastLoadError = null
                Log.i(TAG, "Loaded MediaPipe LLM model ($label backend): $modelPath")
                return true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed loading model with $label backend: ${t.message}", t)
                lastException = t
            }
        }

        lastLoadError = lastException?.localizedMessage ?: "Gagal memuat model native."
        llmInferenceInstance = null
        loadedModelPath = null
        return false
    }

    override suspend fun generate(prompt: String): String = withContext(Dispatchers.Default) {
        val activeModel = modelManager.getActiveModel()
        val modelFile = activeModel?.let { modelManager.getModelFile(it) }

        if (activeModel != null && modelFile != null && activeModel.isDownloaded && modelFile.exists() && modelFile.length() > 0L) {
            val path = modelFile.absolutePath
            val (systemInstruction, userQuery) = splitPromptSections(prompt)

            return@withContext inferenceMutex.withLock {
                if (loadedModelPath != path || llmInferenceInstance == null) {
                    withContext(Dispatchers.IO) {
                        loadModelLocked(path, activeModel.maxTokens)
                    }
                }

                val nativeInstance = llmInferenceInstance
                if (nativeInstance != null) {
                    try {
                        val safePrompt = fitPromptWithinTokenLimit(
                            nativeInstance = nativeInstance,
                            systemInstruction = systemInstruction,
                            userQuery = userQuery,
                            promptFormat = activeModel.promptFormat,
                            maxTokens = activeModel.maxTokens
                        )
                        val raw = nativeInstance.generateResponse(safePrompt)
                        val cleaned = PromptFormatter.cleanResponse(raw)
                        if (cleaned.isNotBlank()) {
                            cleaned
                        } else {
                            runLocalPromptReasoning(prompt, activeModel.name, null)
                        }
                    } catch (e: Throwable) {
                        Log.e(TAG, "Native inference failed for ${activeModel.id}", e)
                        runLocalPromptReasoning(prompt, activeModel.name, e.localizedMessage)
                    }
                } else {
                    runLocalPromptReasoning(prompt, activeModel.name, lastLoadError)
                }
            }
        } else {
            return@withContext runStructuredFallback(prompt)
        }
    }

    private fun fitPromptWithinTokenLimit(
        nativeInstance: LlmInference,
        systemInstruction: String,
        userQuery: String,
        promptFormat: String,
        maxTokens: Int
    ): String {
        val maxInputTokens = (maxTokens - RESERVED_OUTPUT_TOKENS).coerceAtLeast(128)
        var currentSys = systemInstruction
        var currentUser = userQuery
        var formatted = PromptFormatter.formatPrompt(currentSys, currentUser, promptFormat)

        var tokenCount = safeSizeInTokens(nativeInstance, formatted)
        var attempts = 0
        while (tokenCount > maxInputTokens && attempts < 8) {
            Log.w(TAG, "Prompt too long ($tokenCount tokens > limit $maxInputTokens), trimming to prevent native SIGABRT")
            val ratio = (maxInputTokens.toDouble() / tokenCount.toDouble()).coerceIn(0.45, 0.85)
            if (currentSys.length > 180) {
                currentSys = currentSys.take((currentSys.length * ratio).toInt().coerceAtLeast(100))
            } else {
                currentUser = currentUser.take((currentUser.length * ratio).toInt().coerceAtLeast(60))
            }
            formatted = PromptFormatter.formatPrompt(currentSys, currentUser, promptFormat)
            tokenCount = safeSizeInTokens(nativeInstance, formatted)
            attempts++
        }
        return formatted
    }

    private fun safeSizeInTokens(nativeInstance: LlmInference, text: String): Int {
        return try {
            nativeInstance.sizeInTokens(text)
        } catch (t: Throwable) {
            // Conservative fallback (~1.8 chars/token for Indonesian/JSON) if tokenizer query fails
            (text.length / 1.8).toInt() + 32
        }
    }

    private fun splitPromptSections(fullPrompt: String): Pair<String, String> {
        val marker = listOf("Pertanyaan Pengguna:", "Pesan Pengguna:").firstOrNull { fullPrompt.contains(it) }
        return if (marker != null) {
            val systemPart = fullPrompt.substringBefore(marker).trim()
            val userPart = fullPrompt.substringAfter(marker).trim()
            systemPart to userPart
        } else {
            "Kamu adalah Vevyl, teman finansial AI yang santai, luwes, sopan ala Milenial & Gen Z, pakai sapaan aku/kamu." to fullPrompt.trim()
        }
    }

    private fun runLocalPromptReasoning(fullPrompt: String, modelName: String, errorNote: String?): String {
        val contextData = fullPrompt.substringAfter("DATA KEUANGAN AKTUAL:", "").substringBefore("ATURAN JAWAB:", "").substringBefore("PERINTAH:", "").trim()
        val userQuery = fullPrompt.substringAfter("Pertanyaan Pengguna:", fullPrompt.substringAfter("Pesan Pengguna:", "")).trim()
        val diagnosticSuffix = if (!errorNote.isNullOrBlank()) {
            "\n\n⚠️ *Info Engine:* Model *$modelName* lagi belum bisa jalan di perangkat ini ($errorNote), jadi sementara aku jawab dari data terstruktur dulu ya."
        } else {
            ""
        }

        return when {
            userQuery.equals("test", ignoreCase = true) || userQuery.equals("tes", ignoreCase = true) -> {
                "Halo! Aman, masuk kok 👋 Aku Vevyl ($modelName), jalan 100% offline & privat di HP kamu. Mau cek pengeluaran, sisa budget, atau ngobrolin rencana jajan hari ini?$diagnosticSuffix"
            }
            userQuery.contains("dimana", ignoreCase = true) || userQuery.contains("di mana", ignoreCase = true) -> {
                "Hai! Aku Vevyl ($modelName) ✨ Kalau ditanya lagi di mana, aku lagi nongkrong nyaman di dalam memori HP kamu sambil jagain dompet biar nggak boncos 😄 Ada budget atau saldo yang mau kita cek bareng?$diagnosticSuffix"
            }
            userQuery.contains("halo", ignoreCase = true) || userQuery.contains("helo", ignoreCase = true) || userQuery.contains("hai", ignoreCase = true) -> {
                "Hai! Aku Vevyl ($modelName), teman finansial offline kamu ✨ Santai aja, mau cek saldo, pantau budget biar nggak boncos, atau catat transaksi?$diagnosticSuffix"
            }
            contextData.isNotBlank() -> {
                "Ini kondisi keuangan kamu sekarang berdasarkan data terbaru:\n\n$contextData$diagnosticSuffix"
            }
            else -> {
                "Siap, aku udah baca pesan kamu: \"$userQuery\". Ada data keuangan spesifik yang mau kita cek bareng?$diagnosticSuffix"
            }
        }
    }

    private fun runStructuredFallback(fullPrompt: String): String {
        val contextData = fullPrompt.substringAfter("DATA KEUANGAN AKTUAL:", "").substringBefore("ATURAN JAWAB:", "").substringBefore("PERINTAH:", "").trim()
        val userQuery = fullPrompt.substringAfter("Pertanyaan Pengguna:", fullPrompt.substringAfter("Pesan Pengguna:", "")).trim()

        return when {
            userQuery.equals("test", ignoreCase = true) || userQuery.equals("tes", ignoreCase = true) -> {
                "Halo! Masuk kok 👋 Sekarang aku masih di Mode Fakta Terstruktur. Kalau mau ngobrol lebih luwes sama Local AI, tinggal unduh model gratis (.task) di AI Model Gallery ya!"
            }
            userQuery.contains("dimana", ignoreCase = true) || userQuery.contains("di mana", ignoreCase = true) -> {
                "Hai! Aku Vevyl ✨ Posisiku sekarang lagi rebahan santai di dalam memori HP kamu sambil jagain dompet biar aman terus 😄 Mau cek saldo atau sisa budget hari ini?"
            }
            userQuery.contains("halo", ignoreCase = true) || userQuery.contains("helo", ignoreCase = true) || userQuery.contains("hai", ignoreCase = true) -> {
                "Hai! Aku Vevyl, teman finansial kamu ✨ Mau cek saldo, pengeluaran bulan ini, atau sisa budget kamu?"
            }
            contextData.isNotBlank() -> {
                "Ini rangkuman data keuangan kamu saat ini:\n\n$contextData\n\n💡 *Tips:* Unduh model open-source gratis (kayak Qwen 2.5 0.5B) di AI Model Gallery tanpa login biar obrolan & analisis AI-nya makin luwes!"
            }
            else -> {
                "Siap, aku terima pesan kamu: \"$userQuery\". Unduh model gratis (.task) di AI Model Gallery yuk biar aku bisa bantu analisis lebih dalam!"
            }
        }
    }

    private fun closeInstanceLocked() {
        try {
            llmInferenceInstance?.close()
        } catch (e: Throwable) {
            Log.w(TAG, "Error closing LlmInference instance", e)
        } finally {
            llmInferenceInstance = null
            loadedModelPath = null
        }
    }

    override suspend fun unloadModel() = withContext(Dispatchers.IO) {
        inferenceMutex.withLock {
            closeInstanceLocked()
        }
    }

    override fun isLoaded(): Boolean {
        return llmInferenceInstance != null
    }

    override fun isModelAvailable(): Boolean {
        val activeModel = modelManager.getActiveModel() ?: return false
        val modelFile = modelManager.getModelFile(activeModel)
        return activeModel.isDownloaded && modelFile.exists() && modelFile.length() > 0L
    }

    companion object {
        private const val TAG = "LocalLLMEngineImpl"
        private const val DEFAULT_MAX_TOKENS = 1024
        private const val RESERVED_OUTPUT_TOKENS = 256
    }
}
