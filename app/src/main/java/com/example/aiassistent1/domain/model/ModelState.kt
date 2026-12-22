package com.example.aiassistent1.domain.model

/** A live operation, independent of whether the model has ever started successfully. */
enum class ModelLoadStage {
    INITIALIZING, PREPARING_GPU, LOADING_MODEL, PREPARING_CONTEXT, VERIFYING,
    LOADING_CACHE, CREATING_CACHE, SAVING_CACHE,
}

sealed interface ModelState {
    data object Unloaded : ModelState
    data object Loading : ModelState
    data object Ready : ModelState
    data class Error(val message: String) : ModelState
    data class Importing(val progress: Float) : ModelState
}
