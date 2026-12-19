package com.lion.ossdiscovery.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lion.ossdiscovery.data.model.CustomProject
import com.lion.ossdiscovery.data.repository.CustomProjectRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FavoritesUiState(
    val projects: List<CustomProject> = emptyList(),
    val isEditorVisible: Boolean = false,
    val editingProject: CustomProject? = null,
    val editorError: String? = null,
    val pendingDelete: CustomProject? = null,
)

@HiltViewModel
class CustomProjectsViewModel @Inject constructor(
    private val repository: CustomProjectRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(FavoritesUiState())
    val uiState: StateFlow<FavoritesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.projects.collect { projects ->
                _uiState.update { it.copy(projects = projects) }
            }
        }
    }

    fun openAdd() {
        _uiState.update {
            it.copy(isEditorVisible = true, editingProject = null, editorError = null)
        }
    }

    fun openEdit(project: CustomProject) {
        _uiState.update {
            it.copy(isEditorVisible = true, editingProject = project, editorError = null)
        }
    }

    fun dismissEditor() {
        _uiState.update {
            it.copy(isEditorVisible = false, editingProject = null, editorError = null)
        }
    }

    fun requestDelete(project: CustomProject) {
        _uiState.update { it.copy(pendingDelete = project) }
    }

    fun dismissDelete() {
        _uiState.update { it.copy(pendingDelete = null) }
    }

    fun confirmDelete() {
        val target = _uiState.value.pendingDelete ?: return
        _uiState.update { it.copy(pendingDelete = null) }
        viewModelScope.launch {
            repository.deleteProject(target)
        }
    }

    fun saveProject(
        repoInput: String,
        description: String,
        tagsInput: String,
        note: String,
    ) {
        val normalized = normalizeRepoInput(repoInput)
        if (normalized == null) {
            _uiState.update {
                it.copy(editorError = "请输入有效的仓库，例如 owner/repo 或 GitHub 链接")
            }
            return
        }
        val tags = parseTags(tagsInput)
        val trimmedDescription = description.trim().takeIf { it.isNotEmpty() }
        val trimmedNote = note.trim()
        val editing = _uiState.value.editingProject
        viewModelScope.launch {
            if (editing == null) {
                repository.addProject(
                    fullName = normalized.first,
                    htmlUrl = normalized.second,
                    description = trimmedDescription,
                    tags = tags,
                    note = trimmedNote,
                )
            } else {
                repository.updateProject(
                    editing.copy(
                        fullName = normalized.first,
                        htmlUrl = normalized.second,
                        description = trimmedDescription,
                        tags = tags,
                        note = trimmedNote,
                    ),
                )
            }
            _uiState.update {
                it.copy(isEditorVisible = false, editingProject = null, editorError = null)
            }
        }
    }

    private companion object {
        private val repoPattern = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

        fun parseTags(input: String): List<String> =
            input.split(',', '，', '、', ';', '；', '\n', ' ', '\t')
                .map { it.trim().removePrefix("#") }
                .filter { it.isNotEmpty() }
                .distinct()

        fun normalizeRepoInput(input: String): Pair<String, String>? {
            val raw = input.trim()
            if (raw.isEmpty()) return null
            var candidate = raw
            val urlPrefixes = listOf(
                "https://github.com/",
                "http://github.com/",
                "https://www.github.com/",
                "http://www.github.com/",
                "github.com/",
                "www.github.com/",
            )
            urlPrefixes.firstOrNull { raw.startsWith(it, ignoreCase = true) }?.let {
                candidate = raw.substring(it.length)
            }
            candidate = candidate.substringBefore('?').substringBefore('#').trim('/')
            val parts = candidate.split('/')
            if (parts.size < 2) return null
            var fullName = "${parts[0]}/${parts[1].removeSuffix(".git")}"
            if (!repoPattern.matches(fullName)) return null
            return fullName to "https://github.com/$fullName"
        }
    }
}
