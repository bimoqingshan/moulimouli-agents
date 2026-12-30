package org.astravia.android.domain.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

class RemoteWorkspaceFeaturesApiTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesActivityKnowledgeTeamsBatchAndArchives() {
        val act =
            RemoteWorkspaceFeaturesApi.readSessionActivity(
                json.parseToJsonElement(
                    """{"plan":{"content":"# Plan","status":"approved"},"todos":[{"id":"1","content":"Ship","status":"done"}],"backgroundTasks":[{"id":"b1","kind":"subagent","title":"Researcher","status":"running"}]}""",
                ),
            )
        assertEquals("approved", act.plan?.status)
        assertEquals(1, act.todos.size)
        assertEquals("subagent", act.backgroundTasks.first().kind)

        val kb =
            RemoteWorkspaceFeaturesApi.readKnowledgeList(
                json.parseToJsonElement(
                    """{"processing":true,"bases":[{"id":"default_kb","name":"Personal","isDefault":true,"fileCount":3}]}""",
                ),
            )
        assertTrue(kb.processing)
        assertEquals(3, kb.bases.first().fileCount)

        val catalog =
            RemoteWorkspaceFeaturesApi.readTeamCatalog(
                json.parseToJsonElement(
                    """{"agents":[{"id":"a1","name":"Alice","description":"Coder"}],"teams":[{"id":"t1","name":"Core","leaderMemberId":"m1","members":[{"id":"m1","handle":"alice","name":"Alice","isLeader":true}]}],"sessions":[{"id":"s1","teamId":"t1","teamName":"Core","title":"Launch","updatedAt":100}]}""",
                ),
            )
        assertTrue(catalog.teams.first().members.first().isLeader)
        assertEquals(1, catalog.sessions.size)

        val batches =
            RemoteWorkspaceFeaturesApi.readBatchProjects(
                json.parseToJsonElement(
                    """{"projects":[{"id":"bp1","name":"Summaries","total":2,"completed":1,"failed":1,"tasks":[{"id":"t1","name":"a.md","status":"failed","error":"timeout"}]}]}""",
                ),
            )
        assertEquals("timeout", batches.first().tasks.first().error)

        val archived =
            RemoteWorkspaceFeaturesApi.readArchivedSessions(
                json.parseToJsonElement(
                    """{"sessions":[{"id":"ar1","path":"/s/1.jsonl","title":"Old chat","archivedAt":55}]}""",
                ),
            )
        assertEquals("Old chat", archived.first().title)

        val git =
            RemoteWorkspaceFeaturesApi.readGitStatus(
                json.parseToJsonElement(
                    """{"isRepo":true,"branch":"moulimouli/dev","entries":[{"path":"README.md","status":" M"}]}""",
                ),
            )
        assertTrue(git.isRepo)
        assertEquals("moulimouli/dev", git.branch)
        assertEquals("README.md", git.entries.first().path)

        val skills =
            RemoteApi.readSkillOptions(
                json.parseToJsonElement(
                    """{"skills":[{"name":"demo","type":"skill","description":"d","source":"market","enabled":false}]}""",
                ),
            )
        assertEquals(false, skills.first().enabled)
    }
}
