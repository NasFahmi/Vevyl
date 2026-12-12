package com.example.vevyl.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class AIModelInfo(
    val id: String,
    val name: String,
    val family: String,
    val parameterSize: String,
    val sizeDisplay: String,
    val downloadUrl: String,
    val localFileName: String,
    val description: String,
    val license: String = "Apache 2.0",
    val promptFormat: String = "chatml",
    val maxTokens: Int = 1024,
    val expectedSizeBytes: Long = 0L,
    val isDownloaded: Boolean = false,
    val isActive: Boolean = false,
    val downloadProgress: Float = 0f,
    val isDownloading: Boolean = false
)
