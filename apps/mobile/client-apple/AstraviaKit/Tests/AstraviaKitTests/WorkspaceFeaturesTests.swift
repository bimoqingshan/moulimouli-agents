import Foundation
import Testing
@testable import AstraviaKit

@Suite("Workspace feature protocol parsers")
struct WorkspaceFeaturesTests {
	@Test func parsesActivityKnowledgeTeamsBatchAndArchives() throws {
		let act = RemoteAPI.readSessionActivity(try JSONValue.parse("""
		{
		  "plan": { "content": "# Plan", "status": "approved" },
		  "todos": [{ "id": "1", "content": "Ship", "status": "done" }],
		  "backgroundTasks": [{ "id": "b1", "kind": "subagent", "title": "Researcher", "status": "running" }]
		}
		"""))
		#expect(act.plan?.status == "approved")
		#expect(act.todos.count == 1)
		#expect(act.backgroundTasks.first?.kind == "subagent")

		let kb = RemoteAPI.readKnowledgeList(try JSONValue.parse("""
		{ "processing": true, "bases": [{ "id": "default_kb", "name": "Personal", "isDefault": true, "fileCount": 3 }] }
		"""))
		#expect(kb.processing == true)
		#expect(kb.bases.first?.fileCount == 3)

		let catalog = RemoteAPI.readTeamCatalog(try JSONValue.parse("""
		{
		  "agents": [{ "id": "a1", "name": "Alice", "description": "Coder" }],
		  "teams": [{ "id": "t1", "name": "Core", "leaderMemberId": "m1", "members": [{ "id": "m1", "handle": "alice", "name": "Alice", "isLeader": true }] }],
		  "sessions": [{ "id": "s1", "teamId": "t1", "teamName": "Core", "title": "Launch", "updatedAt": 100 }]
		}
		"""))
		#expect(catalog.teams.first?.members.first?.isLeader == true)
		#expect(catalog.sessions.count == 1)

		let batches = RemoteAPI.readBatchProjects(try JSONValue.parse("""
		{ "projects": [{ "id": "bp1", "name": "Summaries", "total": 2, "completed": 1, "failed": 1, "tasks": [{ "id": "t1", "name": "a.md", "status": "failed", "error": "timeout" }] }] }
		"""))
		#expect(batches.first?.tasks.first?.error == "timeout")

		let archived = RemoteAPI.readArchivedSessions(try JSONValue.parse("""
		{ "sessions": [{ "id": "ar1", "path": "/s/1.jsonl", "title": "Old chat", "archivedAt": 55 }] }
		"""))
		#expect(archived.first?.title == "Old chat")

		let git = RemoteAPI.readGitStatus(try JSONValue.parse("""
		{ "isRepo": true, "branch": "moulimouli/dev", "entries": [{ "path": "README.md", "status": " M" }] }
		"""))
		#expect(git.isRepo == true)
		#expect(git.branch == "moulimouli/dev")
		#expect(git.entries.first?.path == "README.md")

		let skills = RemoteAPI.readSkillOptions(try JSONValue.parse("""
		{ "skills": [{ "name": "demo", "type": "skill", "description": "d", "source": "market", "enabled": false }] }
		"""))
		#expect(skills.first?.enabled == false)
	}
}
