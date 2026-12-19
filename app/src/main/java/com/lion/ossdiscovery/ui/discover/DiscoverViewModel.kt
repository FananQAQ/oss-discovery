package com.lion.ossdiscovery.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lion.ossdiscovery.data.model.RepoCategory
import com.lion.ossdiscovery.data.model.RepoCategoryIds
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val categories: List<RepoCategory> = emptyList(),
    val selectedCategoryId: String = RepoCategoryIds.CURATED,
    val isLoading: Boolean = true,
    val projects: List<RepoSummary> = emptyList(),
    val hintVisible: Boolean = true,
    val errorMessage: String? = null,
) {
    val selectedCategory: RepoCategory?
        get() = categories.firstOrNull { it.id == selectedCategoryId }
}

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val repoRepository: RepoRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    private var categoryLoadJob: Job? = null

    init {
        viewModelScope.launch {
            preferencesRepository.hintDismissed.collect { dismissed ->
                _uiState.update { it.copy(hintVisible = !dismissed) }
            }
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            loadInitial()
        }
    }

    private suspend fun loadInitial() {
        val categories = try {
            repoRepository.getCategories()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            _uiState.update {
                it.copy(isLoading = false, errorMessage = CATEGORY_LOAD_ERROR)
            }
            return
        }
        _uiState.update { it.copy(categories = categories) }
        val initialCategoryId = categories.firstOrNull { it.id == RepoCategoryIds.CURATED }?.id
            ?: categories.firstOrNull()?.id
            ?: RepoCategoryIds.CURATED
        startCategoryLoad(initialCategoryId)
    }

    fun selectCategory(categoryId: String) {
        val state = _uiState.value
        if (state.selectedCategoryId == categoryId && state.errorMessage == null) return
        startCategoryLoad(categoryId)
    }

    fun retry() {
        val state = _uiState.value
        if (state.categories.isEmpty()) {
            viewModelScope.launch {
                _uiState.update { it.copy(isLoading = true, errorMessage = null) }
                loadInitial()
            }
        } else {
            startCategoryLoad(state.selectedCategoryId)
        }
    }

    private fun startCategoryLoad(categoryId: String) {
        categoryLoadJob?.cancel()
        _uiState.update {
            it.copy(
                selectedCategoryId = categoryId,
                isLoading = true,
                projects = emptyList(),
                errorMessage = null,
            )
        }
        categoryLoadJob = viewModelScope.launch {
            try {
                val repos = repoRepository.getReposByCategory(categoryId)
                _uiState.update { state ->
                    if (state.selectedCategoryId == categoryId) {
                        state.copy(isLoading = false, projects = repos, errorMessage = null)
                    } else {
                        state
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update { state ->
                    if (state.selectedCategoryId == categoryId) {
                        state.copy(isLoading = false, errorMessage = PROJECT_LOAD_ERROR)
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun dismissHint() {
        viewModelScope.launch {
            preferencesRepository.setHintDismissed(true)
        }
    }

    private companion object {
        const val CATEGORY_LOAD_ERROR = "加载分类失败，请稍后重试"
        const val PROJECT_LOAD_ERROR = "加载项目失败，请稍后重试"
    }
}
