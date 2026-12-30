package org.astravia.android.domain.remote

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

enum class ApprovalFieldKind { Text, Integer, Number, Boolean, Single, Multi }

data class ApprovalField(
    val key: String,
    val title: String,
    val kind: ApprovalFieldKind,
    val required: Boolean,
    val description: String?,
    val format: String?,
    val options: Map<String, String>,
    val defaultValue: JsonElement?,
    val min: Double?,
    val max: Double?,
) {
    private fun withinBounds(value: Double) =
        value.isFinite() && (min == null || value >= min) && (max == null || value <= max)

    fun checked(value: JsonElement): JsonElement? {
        val primitive = value as? JsonPrimitive
        val text = primitive?.takeIf { it.isString }?.content
        return when (kind) {
            ApprovalFieldKind.Text -> value.takeIf { text != null && withinBounds(text.length.toDouble()) }
            ApprovalFieldKind.Single -> value.takeIf { text in options }
            ApprovalFieldKind.Boolean -> value.takeIf { primitive?.isString == false && primitive.booleanOrNull != null }
            ApprovalFieldKind.Number, ApprovalFieldKind.Integer -> {
                val number = primitive?.doubleOrNull ?: return null
                if (!withinBounds(number) || (kind == ApprovalFieldKind.Integer && number % 1.0 != 0.0)) null else JsonPrimitive(number)
            }
            ApprovalFieldKind.Multi -> (value as? JsonArray)?.takeIf { list ->
                withinBounds(list.size.toDouble()) && list.all { it is JsonPrimitive && it.isString && it.content in options }
            }
        }
    }
}

data class RemoteApproval(
    val requestId: String,
    val kind: String,
    val title: String,
    val sessionId: String?,
    val sessionTitle: String?,
    val message: String?,
    val scope: String?,
    val target: String?,
    val details: String?,
    val fields: List<ApprovalField>,
    val desktopOnly: Boolean,
    val expiresAt: Long?,
) {
    val id get() = "$kind/$requestId"

    fun defaults() = fields.mapNotNull { field -> field.defaultValue?.let { field.key to it } }.toMap()

    fun answer(allow: Boolean, values: Map<String, JsonElement>): JsonObject? {
        if (desktopOnly) return null
        val data = mutableMapOf<String, JsonElement>()
        if (allow && kind == "mcp") {
            for (field in fields) {
                val raw = values[field.key]
                if (raw == null || (raw == JsonPrimitive("") && field.kind != ApprovalFieldKind.Single)) {
                    if (field.required) return null
                    continue
                }
                data[field.key] = field.checked(raw) ?: return null
            }
        }
        return buildJsonObject {
            put("kind", kind)
            put("requestId", requestId)
            put("decision", if (allow) "allow_once" else "deny")
            if (allow && kind == "mcp") put("content", JsonObject(data))
        }
    }
}

private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.takeIf { it.isString }?.content
private fun JsonObject.requiredText(key: String) = requireNotNull(text(key))

private fun readField(raw: JsonObject): ApprovalField {
    val kind = when (raw.requiredText("kind")) {
        "string" -> ApprovalFieldKind.Text
        "integer" -> ApprovalFieldKind.Integer
        "number" -> ApprovalFieldKind.Number
        "boolean" -> ApprovalFieldKind.Boolean
        "single-select" -> ApprovalFieldKind.Single
        "multi-select" -> ApprovalFieldKind.Multi
        else -> error("Unknown field kind")
    }
    val options = raw["options"]?.jsonArray.orEmpty().associate {
        it.jsonObject.requiredText("value") to it.jsonObject.requiredText("label")
    }
    return ApprovalField(
        key = raw.requiredText("key"), title = raw.requiredText("title"), kind = kind,
        required = requireNotNull(raw["required"]?.jsonPrimitive?.booleanOrNull),
        description = raw.text("description"), format = raw.text("format"), options = options,
        defaultValue = raw["defaultValue"],
        min = (raw["minimum"] ?: raw["minLength"] ?: raw["minItems"])?.jsonPrimitive?.doubleOrNull,
        max = (raw["maximum"] ?: raw["maxLength"] ?: raw["maxItems"])?.jsonPrimitive?.doubleOrNull,
    )
}

data class ApprovalPage(val items: List<RemoteApproval>, val nextOffset: Int?)

fun readApprovalPage(value: JsonElement?): ApprovalPage {
    val page = requireNotNull(value).jsonObject
    val items = page.getValue("items").jsonArray.map { element ->
        val raw = element.jsonObject
        val kind = raw.requiredText("kind")
        require(kind == "sandbox" || kind == "mcp" || kind == "action")
        val desktopOnly = raw["desktopOnly"]?.let { requireNotNull(it.jsonPrimitive.booleanOrNull) } ?: false
        require(kind != "mcp" || desktopOnly || raw["fields"] is JsonArray)
        RemoteApproval(
            requestId = raw.requiredText("requestId"), kind = kind, title = raw.requiredText("title"),
            sessionId = raw.text("sessionId"), sessionTitle = raw.text("sessionTitle"), message = raw.text("message"),
            scope = raw.text("scope"), target = raw.text("target"), details = raw.text("details"),
            fields = raw["fields"]?.jsonArray.orEmpty().map { readField(it.jsonObject) },
            desktopOnly = desktopOnly, expiresAt = raw["expiresAt"]?.jsonPrimitive?.longOrNull,
        )
    }
    return ApprovalPage(items, page["nextOffset"]?.let { requireNotNull(it.jsonPrimitive.intOrNull) })
}
