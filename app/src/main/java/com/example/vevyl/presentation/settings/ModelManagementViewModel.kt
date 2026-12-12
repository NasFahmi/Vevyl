package com.example.vevyl.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.vevyl.ai.engine.LocalLLMEngine
import com.example.vevyl.data.ai.ModelManager
import com.example.vevyl.domain.model.AIModelInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelManagementUiState(
    val models: List<AIModelInfo> = emptyList(),
    val activeModel: AIModelInfo? = null,
    val isFetchingCatalog: Boolean = false,
    val userMessage: String? = null,
    val isErrorMessage: Boolean = false
)

class ModelManagementViewModel(
    private val modelManager: ModelManager,
    private val localLLMEngine: LocalLLMEngine? = null
) : ViewModel() {

    private val _feedback = MutableStateFlow<Pair<String, Boolean>?>(null)

    val uiState: StateFlow<ModelManagementUiState> = combine(
        modelManager.modelsState,
        modelManager.isFetchingCatalog,
        _feedback
    ) { models, isFetching, feedback ->
        ModelManagementUiState(
            models = models,
            activeModel = models.find { it.isActive },
            isFetchingCatalog = isFetching,
            userMessage = feedback?.first,
            isErrorMessage = feedback?.second == true
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ModelManagementUiState()
    )

    fun refreshCatalogFromRemote() {
        viewModelScope.launch {
            _feedback.value = null
            val result = modelManager.fetchRemoteCatalogFromGoogleEdgeGallery()
            result.onSuccess { count ->
                _feedback.value = "Katalog diperbarui: $count model open-source (.task) siap diunduh tanpa login." to false
            }.onFailure { err ->
                _feedback.value = "Gagal menyinkronkan katalog publik: ${err.localizedMessage ?: "Periksa koneksi internet"}" to true
            }
        }
    }

    fun applyModel(modelId: String) {
        viewModelScope.launch {
            localLLMEngine?.unloadModel()
            modelManager.setActiveModelId(modelId)
            val modelName = modelManager.modelsState.value.find { it.id == modelId }?.name ?: modelId
            _feedback.value = "Model aktif diubah ke $modelName." to false
        }
    }

    fun downloadModel(modelId: String) {
        viewModelScope.launch {
            _feedback.value = null
            modelManager.downloadModel(
                modelId = modelId,
                onProgress = { },
                onComplete = { success, errorMessage ->
                    if (success) {
                        viewModelScope.launch {
                            localLLMEngine?.unloadModel()
                            modelManager.setActiveModelId(modelId)
                            val modelName = modelManager.modelsState.value.find { it.id == modelId }?.name ?: modelId
                            _feedback.value = "Berhasil mengunduh dan mengaktifkan $modelName!" to false
                        }
                    } else {
                        _feedback.value = "Unduhan gagal: ${errorMessage ?: "Periksa koneksi internet atau ruang penyimpanan."}" to true
                    }
                }
            )
        }
    }

    fun deleteModel(modelId: String) {
        viewModelScope.launch {
            if (modelManager.getActiveModelId() == modelId) {
                localLLMEngine?.unloadModel()
            }
            modelManager.deleteModel(modelId)
            _feedback.value = "File model berhasil dihapus dari penyimpanan." to false
        }
    }

    fun clearMessage() {
        _feedback.value = null
    }
}
