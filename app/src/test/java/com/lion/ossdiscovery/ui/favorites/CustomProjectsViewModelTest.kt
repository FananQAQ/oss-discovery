package com.lion.ossdiscovery.ui.favorites

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lion.ossdiscovery.core.time.TimeProvider
import com.lion.ossdiscovery.data.local.AppDatabase
import com.lion.ossdiscovery.data.repository.CustomProjectRepository
import com.lion.ossdiscovery.data.repository.DefaultCustomProjectRepository
import com.lion.ossdiscovery.testing.MainDispatcherRule
import java.util.concurrent.Executor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomProjectsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: CustomProjectRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        repository = DefaultCustomProjectRepository(
            dao = database.customProjectDao(),
            timeProvider = FixedTimeProvider,
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saving a project normalizes the github url and parses tags`() = runTest {
        val viewModel = CustomProjectsViewModel(repository)
        viewModel.openAdd()
        viewModel.saveProject(
            repoInput = "https://github.com/immich-app/immich.git",
            description = "自托管相册",
            tagsInput = "自托管，相册 备份,#自托管",
            note = "下载 APK 体验一下",
        )

        val state = viewModel.uiState.first { it.projects.size == 1 }
        val project = state.projects.single()
        assertEquals("immich-app/immich", project.fullName)
        assertEquals("https://github.com/immich-app/immich", project.htmlUrl)
        assertEquals("自托管相册", project.description)
        assertEquals(listOf("自托管", "相册", "备份"), project.tags)
        assertEquals("下载 APK 体验一下", project.note)
        assertFalse(state.isEditorVisible)
        assertNull(state.editorError)
    }

    @Test
    fun `invalid repository input keeps the editor open with an error`() = runTest {
        val viewModel = CustomProjectsViewModel(repository)
        viewModel.openAdd()
        viewModel.saveProject("not a repo", "", "", "")

        val state = viewModel.uiState.value
        assertTrue(state.isEditorVisible)
        assertNotNull(state.editorError)
        assertTrue(state.projects.isEmpty())
    }

    @Test
    fun `editing and deleting a project updates the list`() = runTest {
        val viewModel = CustomProjectsViewModel(repository)
        viewModel.openAdd()
        viewModel.saveProject("owner/repo", "", "旧标签", "旧笔记")
        val added = viewModel.uiState.first { it.projects.size == 1 }.projects.single()

        viewModel.openEdit(added)
        viewModel.saveProject("other/project", "新简介", "新标签", "新笔记")
        val edited = viewModel.uiState.first {
            it.projects.singleOrNull()?.fullName == "other/project"
        }.projects.single()
        assertEquals("https://github.com/other/project", edited.htmlUrl)
        assertEquals("新简介", edited.description)
        assertEquals(listOf("新标签"), edited.tags)
        assertEquals("新笔记", edited.note)
        assertEquals(added.id, edited.id)

        viewModel.requestDelete(edited)
        assertNotNull(viewModel.uiState.value.pendingDelete)
        viewModel.confirmDelete()
        val afterDelete = viewModel.uiState.first { it.projects.isEmpty() }
        assertTrue(afterDelete.projects.isEmpty())
        assertNull(afterDelete.pendingDelete)
    }

    private object FixedTimeProvider : TimeProvider {
        override fun nowMillis(): Long = 1_700_000_000_000L
    }
}
