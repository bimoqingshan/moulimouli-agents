package org.astravia.android.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import org.astravia.android.app.ThemeMode
import org.astravia.android.domain.remote.RemoteDeviceStatus
import org.astravia.android.domain.remote.RemoteSessionStatus
import org.astravia.android.domain.remote.RemoteSessionSummary
import org.astravia.android.domain.remote.link.LinkSnapshot
import org.astravia.android.domain.remote.link.LinkStatus
import org.astravia.android.domain.work.GitChange
import org.astravia.android.domain.work.GitFileChange
import org.astravia.android.domain.work.GitFileDiff
import org.astravia.android.domain.work.GitWorkspace
import org.astravia.android.domain.work.ManagedProject
import org.astravia.android.domain.work.ManagedWorktree
import org.astravia.android.domain.work.MirrorState
import org.astravia.android.domain.work.ProjectCatalog
import org.astravia.android.domain.work.ProjectChange
import org.astravia.android.domain.work.ProjectIssue
import org.astravia.android.domain.work.ProjectJob
import org.astravia.android.domain.work.ProjectJobKind
import org.astravia.android.domain.work.ProjectJobStatus
import org.astravia.android.domain.work.ProjectRequest
import org.astravia.android.domain.work.ProjectResult
import org.astravia.android.ui.theme.AstraviaTheme
import org.junit.Rule
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProjectManagementScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun linked(allowed: Boolean) = MirrorState(
        ready = true,
        paired = true,
        link = LinkSnapshot(
            LinkStatus.Online,
            peerOnline = true,
            desktop = RemoteDeviceStatus("desk", null, emptyList(), false, 0, projectManagement = allowed),
        ),
    )

    private var current by mutableStateOf(linked(true))
    private var opened: String? = null
    private var job: ProjectJob? = null
    private var project = ManagedProject("one", "Docs", "docs", archived = false)
    private var git = GitWorkspace(
        version = "initial", current = "main", branches = listOf("main", "fix"),
        dirty = true, hasHead = true, canCommit = false, truncated = false,
        changes = listOf(GitFileChange("docs.md", " M", canStage = true, canUnstage = false)),
        worktrees = listOf(ManagedWorktree("tree", "draft", snapshot = false, undoable = false)),
    )

    private fun mount(action: (ProjectRequest) -> ProjectResult) {
        composeRule.setContent {
            AstraviaTheme(ThemeMode.Light) {
                ProjectManagementScreen(
                    workState = current,
                    request = {
                        when (it) {
                            ProjectRequest.Catalog -> ProjectResult.Catalog(ProjectCatalog("list", listOf(project), job))
                            is ProjectRequest.Git -> ProjectResult.Git(git)
                            else -> action(it)
                        }
                    },
                    onBack = {},
                    onOpenSession = { opened = it },
                    onRefreshProjects = {},
                )
            }
        }
    }

    private fun tap(tag: String) = composeRule.onNodeWithTag(tag).performClick()

    private fun gitRow(tag: String) {
        composeRule.onNodeWithTag("git.list").performScrollToNode(hasTestTag(tag))
        tap(tag)
    }

    @Test
    fun renamesArchivesRestoresAndClosesAnOpenFormOnRevocation() {
        current = linked(false)
        mount { command ->
            val request = command as ProjectRequest.Manage
            assertEquals("list", request.version)
            when (val change = request.action) {
                is ProjectChange.Rename -> {
                    if (change.name == "Taken") return@mount ProjectResult.Problem(ProjectIssue.Exists)
                    project = project.copy(name = change.name)
                }
                ProjectChange.Archive("one") -> project = project.copy(archived = true)
                ProjectChange.Unarchive("one") -> project = project.copy(archived = false)
                else -> error("Unexpected change")
            }
            ProjectResult.Saved
        }
        composeRule.onNodeWithTag("projects.locked").assertIsDisplayed()
        composeRule.onNodeWithTag("projects.add").assertDoesNotExist()
        composeRule.runOnIdle { current = linked(true) }
        tap("projects.actions.one")
        tap("projects.rename")
        composeRule.onNodeWithTag("projects.input").performTextReplacement("Taken")
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.formError").assertExists()
        composeRule.onNodeWithText("Taken").assertExists()
        composeRule.onNodeWithTag("projects.input").performTextReplacement("Manual")
        tap("projects.confirm")
        composeRule.onNodeWithText("Manual").assertIsDisplayed()
        tap("projects.actions.one")
        tap("projects.archive")
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.git.one").assertDoesNotExist()
        tap("projects.actions.one")
        tap("projects.unarchive")
        composeRule.onNodeWithTag("projects.git.one").assertIsDisplayed()
        tap("projects.add")
        tap("projects.create")
        composeRule.onNodeWithTag("projects.confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("projects.input").performTextInput("Private")
        composeRule.runOnIdle { current = linked(false) }
        composeRule.onNodeWithText("Private").assertDoesNotExist()
        composeRule.onNodeWithTag("projects.locked").assertIsDisplayed()
    }

    @Test
    fun handsFileSelectionToTheComputerAndReportsAnIncompleteImport() {
        val actions = mutableListOf<ProjectChange>()
        mount { command ->
            val change = (command as ProjectRequest.Manage).action
            actions += change
            job = when (change) {
                ProjectChange.Choose -> ProjectJob("directory", ProjectJobKind.Choose, ProjectJobStatus.Declined)
                ProjectChange.Import -> ProjectJob("zip", ProjectJobKind.Import, ProjectJobStatus.Done, missingSources = 2)
                ProjectChange.Export("one") -> ProjectJob("export", ProjectJobKind.Export, ProjectJobStatus.Confirming, project.name)
                else -> error("Unexpected action")
            }
            ProjectResult.Pending
        }
        tap("projects.add")
        tap("projects.choose")
        composeRule.onNodeWithTag("projects.input").assertDoesNotExist()
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.job").assertIsDisplayed()
        tap("projects.add")
        tap("projects.import")
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.missingSources").assertIsDisplayed()
        composeRule.onNodeWithTag("projects.list").performScrollToNode(hasTestTag("projects.actions.one"))
        tap("projects.actions.one")
        tap("projects.export")
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.add").assertIsNotEnabled()
        composeRule.onNodeWithTag("projects.cancelClone").assertDoesNotExist()
        composeRule.runOnIdle {
            assertEquals(listOf<ProjectChange>(ProjectChange.Choose, ProjectChange.Import, ProjectChange.Export("one")), actions)
            current = linked(false)
        }
        composeRule.onNodeWithTag("projects.job").assertDoesNotExist()
    }

    @Test
    fun validatesThePullRequestBeforeCreatingAWorktreeOnTheComputer() {
        var requested = false
        mount { command ->
            assertEquals(ProjectRequest.Change("one", "initial", GitChange.PullRequest(42)), command)
            requested = true
            git = git.copy(
                version = "after",
                job = ProjectJob("pr", ProjectJobKind.PullRequest, ProjectJobStatus.Done),
                worktrees = git.worktrees + ManagedWorktree("pr42", "pr-42", snapshot = false, undoable = false),
            )
            ProjectResult.Pending
        }
        tap("projects.git.one")
        gitRow("git.pullRequest")
        composeRule.onNodeWithTag("projects.input").performTextInput("0")
        tap("projects.confirm")
        composeRule.onNodeWithTag("projects.formError").assertIsDisplayed()
        composeRule.runOnIdle { assertTrue(!requested) }
        composeRule.onNodeWithTag("projects.input").performTextReplacement("42")
        tap("projects.confirm")
        composeRule.runOnIdle { assertTrue(requested) }
        composeRule.onNodeWithTag("git.list").performScrollToNode(hasTestTag("git.chat.pr42"))
        composeRule.onNodeWithTag("git.chat.pr42").assertIsDisplayed()
    }

    @Test
    fun reviewsStagesCommitsAndOpensAWorktreeSession() {
        mount { command ->
            val request = command as ProjectRequest.Change
            assertEquals("one", request.projectId)
            assertEquals(git.version, request.version)
            when (val action = request.action) {
                GitChange.Preview("docs.md") -> ProjectResult.Preview(GitFileDiff("docs.md", "", "+updated", false, false))
                GitChange.Stage("docs.md") -> {
                    git = git.copy(version = "staged", changes = listOf(GitFileChange("docs.md", "M ", false, true)), canCommit = true)
                    ProjectResult.Saved
                }
                is GitChange.Commit -> {
                    assertEquals("Docs", action.message)
                    git = git.copy(version = "clean", changes = emptyList(), canCommit = false, dirty = false)
                    ProjectResult.Saved
                }
                GitChange.Chat("tree") -> ProjectResult.Session(RemoteSessionSummary("chat", "/a", "Docs", "Draft", null, 2, RemoteSessionStatus.Idle, true))
                else -> error("Unexpected Git action")
            }
        }
        tap("projects.git.one")
        composeRule.onNodeWithTag("git.switch").assertIsNotEnabled()
        gitRow("git.preview.docs.md")
        composeRule.onNodeWithText("+updated", substring = true).assertIsDisplayed()
        tap("projects.preview.close")
        gitRow("git.stage.docs.md")
        composeRule.onNodeWithTag("git.unstage.docs.md").assertExists()
        gitRow("git.commit")
        composeRule.onNodeWithTag("projects.confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("projects.input").performTextInput("Docs")
        tap("projects.confirm")
        composeRule.runOnIdle { assertTrue(!git.dirty) }
        composeRule.onNodeWithTag("git.commit").assertDoesNotExist()
        gitRow("git.chat.tree")
        composeRule.runOnIdle { assertEquals("chat", opened) }
    }

    @Test
    fun createsABranchAndMakesApplyingAndUndoingAWorktreeExplicit() {
        git = git.copy(changes = emptyList(), dirty = false)
        mount { command ->
            val request = command as ProjectRequest.Change
            assertEquals(git.version, request.version)
            when (request.action) {
                GitChange.Branch("topic") -> {
                    git = git.copy(version = "branch", current = "topic", branches = git.branches + "topic")
                    ProjectResult.Saved
                }
                GitChange.Apply("tree") -> {
                    git = git.copy(version = "applied", dirty = true, worktrees = listOf(git.worktrees.single().copy(undoable = true)))
                    ProjectResult.Applied(1, 0)
                }
                GitChange.Undo("tree") -> {
                    git = git.copy(version = "undone", dirty = false, worktrees = listOf(git.worktrees.single().copy(undoable = false)))
                    ProjectResult.Saved
                }
                else -> error("Unexpected Git action")
            }
        }
        tap("projects.git.one")
        gitRow("git.branch")
        composeRule.onNodeWithTag("projects.input").performTextInput("topic")
        tap("projects.confirm")
        composeRule.onNodeWithText("topic").assertIsDisplayed()
        gitRow("git.apply.tree")
        tap("projects.cancel")
        composeRule.runOnIdle { assertEquals("branch", git.version) }
        gitRow("git.apply.tree")
        tap("projects.confirm")
        gitRow("git.undo.tree")
        tap("projects.confirm")
        composeRule.runOnIdle { assertEquals("undone", git.version) }
        composeRule.onNodeWithTag("git.undo.tree").assertDoesNotExist()
    }
}
