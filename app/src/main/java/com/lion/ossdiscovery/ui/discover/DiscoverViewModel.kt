package com.lion.ossdiscovery.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lion.ossdiscovery.data.model.RepoSummary
import com.lion.ossdiscovery.data.repository.RepoRepository
import com.lion.ossdiscovery.data.repository.UserPreferencesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val selectedCategory: String = "精选",
    val isLoading: Boolean = true,
    val projects: List<RepoSummary> = emptyList(),
    val hintVisible: Boolean = true,
    val errorMessage: String? = null,
)

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val repoRepository: RepoRepository,
    private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DiscoverUiState())
    val uiState: StateFlow<DiscoverUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferencesRepository.hintDismissed.collect { dismissed ->
                _uiState.update { it.copy(hintVisible = !dismissed) }
            }
        }
        viewModelScope.launch {
            try {
                val repos = repoRepository.getFeaturedRepos()
                _uiState.update { it.copy(isLoading = false, projects = repos) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "加载精选项目失败，请稍后重试",
                    )
                }
            }
        }
    }

    fun dismissHint() {
        viewModelScope.launch {
            preferencesRepository.setHintDismissed(true)
        }
    }
}
