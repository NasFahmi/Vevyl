package com.example.vevyl.ai.engine

/**
 * Interface abstraction for local LLM inference engines.
 * Allows switching between LiteRT-LM, llama.cpp, or other local inference backends.
 */
interface LocalLLMEngine {
    suspend fun loadModel(modelPath: String): Boolean
    suspend fun generate(prompt: String): String
    suspend fun unloadModel()
    fun isLoaded(): Boolean
    fun isModelAvailable(): Boolean = isLoaded()
}
