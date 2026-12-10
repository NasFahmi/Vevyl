package com.example.vevyl.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.AIModelInfo
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelManagementUiState(
    val models: List<AIModelInfo> = emptyList(),
    val activeModel: AIModelInfo? = null,
    val isFetchingCatalog: Boolean = false,
    val userMessage: String? = null
)

class ModelManagementViewModel(
    private val modelManager: ModelManager
) : ViewModel() {

    val uiState: StateFlow<ModelManagementUiState> = combine(
        modelManager.modelsState,
        modelManager.isFetchingCatalog
    ) { models, isFetching ->
        ModelManagementUiState(
            models = models,
            activeModel = models.find { it.isActive },
            isFetchingCatalog = isFetching
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ModelManagementUiState()
    )

    fun refreshCatalogFromRemote() {
        viewModelScope.launch {
            modelManager.fetchRemoteCatalogFromGoogleEdgeGallery()
        }
    }

    fun applyModel(modelId: String) {
        modelManager.setActiveModelId(modelId)
    }

    fun downloadModel(modelId: String) {
        viewModelScope.launch {
            modelManager.downloadModel(
                modelId = modelId,
                onProgress = { },
                onComplete = { success ->
                    if (success) {
                        modelManager.setActiveModelId(modelId)
                    }
                }
            )
        }
    }

    fun deleteModel(modelId: String) {
        modelManager.deleteModel(modelId)
    }
}
