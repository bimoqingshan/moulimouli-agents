package org.astravia.android.domain.work

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.astravia.android.domain.remote.RemoteFileEntry

sealed interface FileManagementResult {
    class Ready internal constructor(
        private val owner: FileEditOwner,
        private val sessionId: String,
        val entry: RemoteFileEntry,
        internal val version: String,
        val count: Long,
        val bytes: Long,
    ) : FileManagementResult {
        internal fun belongsTo(computer: FileEditOwner, session: String) = computer === owner && session == sessionId
    }

    data class Changed(val path: String) : FileManagementResult
    enum class Problem : FileManagementResult {
        Permission, Unavailable, Conflict, Exists, Busy, TooLarge, Failed, ReadFailed, TrashFailed,
    }
}

sealed interface FileCommand {
    data class Inspect(val entry: RemoteFileEntry) : FileCommand
    data class Create(val directory: String, val name: String, val folder: Boolean) : FileCommand
    data class Rename(val selection: FileManagementResult.Ready, val name: String) : FileCommand
    data class Move(val selection: FileManagementResult.Ready, val directory: String) : FileCommand
    data class Copy(val selection: FileManagementResult.Ready, val directory: String, val name: String) : FileCommand
    data class Trash(val selection: FileManagementResult.Ready, val confirmed: Boolean) : FileCommand
}

internal object FileManagement {
    fun validName(name: String) = '/' !in name && FileChanges.editablePath(name) && name.encodeToByteArray().size <= 255

    fun request(owner: FileEditOwner, sessionId: String, command: FileCommand): JsonObject? {
        val selected = when (command) {
            is FileCommand.Inspect, is FileCommand.Create -> null
            is FileCommand.Rename -> command.selection
            is FileCommand.Move -> command.selection
            is FileCommand.Copy -> command.selection
            is FileCommand.Trash -> if (command.confirmed) command.selection else return null
        }
        if (selected != null && !selected.belongsTo(owner, sessionId)) return null
        val entry = selected?.entry ?: (command as? FileCommand.Inspect)?.entry
        if (entry != null && !FileChanges.editablePath(entry.path)) return null
        val directory = when (command) {
            is FileCommand.Create -> command.directory
            is FileCommand.Move -> command.directory
            is FileCommand.Copy -> command.directory
            else -> null
        }
        if (!directory.isNullOrEmpty() && !FileChanges.editablePath(directory)) return null
        val name = when (command) {
            is FileCommand.Create -> command.name
            is FileCommand.Rename -> command.name
            is FileCommand.Copy -> command.name
            else -> null
        }
        if (name != null && !validName(name)) return null
        return buildJsonObject {
            if (entry != null) {
                put("path", entry.path)
                put("isDirectory", entry.isDirectory)
            }
            if (selected != null) put("version", selected.version)
            if (directory != null) put("directory", directory)
            if (name != null) put("name", name)
            when (command) {
                is FileCommand.Inspect -> {
                    put("action", "inspect")
                    put("size", command.entry.size)
                    put("modifiedAt", command.entry.modifiedAt)
                }
                is FileCommand.Create -> put("action", if (command.folder) "createFolder" else "createFile")
                is FileCommand.Rename -> put("action", "rename")
                is FileCommand.Move -> put("action", "move")
                is FileCommand.Copy -> put("action", "copy")
                is FileCommand.Trash -> {
                    put("action", "trash")
                    put("confirmed", true)
                }
            }
        }
    }

    fun read(owner: FileEditOwner, sessionId: String, command: FileCommand, value: JsonElement?): FileManagementResult {
        val failed = if (command is FileCommand.Inspect) FileManagementResult.Problem.ReadFailed else FileManagementResult.Problem.Failed
        val obj = value as? JsonObject ?: return failed
        fun integer(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it.isString }?.longOrNull
        return when (obj["status"]) {
            JsonPrimitive("ready") -> {
                if (command !is FileCommand.Inspect) return failed
                FileManagementResult.Ready(
                    owner, sessionId, command.entry, FileChanges.version(obj),
                    integer("count")?.takeIf { it > 0 } ?: return failed,
                    integer("bytes")?.takeIf { it >= 0 } ?: return failed,
                )
            }
            JsonPrimitive("changed") -> {
                if (command is FileCommand.Inspect) return failed
                val path = (obj["path"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return failed
                if (FileChanges.editablePath(path)) FileManagementResult.Changed(path) else failed
            }
            JsonPrimitive("conflict") -> FileManagementResult.Problem.Conflict
            JsonPrimitive("exists") -> FileManagementResult.Problem.Exists
            JsonPrimitive("busy") -> FileManagementResult.Problem.Busy
            JsonPrimitive("tooLarge") -> FileManagementResult.Problem.TooLarge
            JsonPrimitive("unsupported") -> FileManagementResult.Problem.Unavailable
            else -> failed
        }
    }
}
