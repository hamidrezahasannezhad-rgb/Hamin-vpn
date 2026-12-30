package com.v2ray.ang.core

import com.google.gson.JsonElement
import com.google.gson.JsonParser

/** Keep the existing CSV profile format while editing each OAuth value independently. */
internal object DriveFields {
    fun read(csv: String): List<String> {
        val parts = csv.split(',', limit = 3)
        return List(3) { parts.getOrNull(it).orEmpty() }
    }

    fun replace(csv: String, index: Int, value: String): String {
        if (',' in value || '،' in value) return csv
        val updated = read(csv).toMutableList()
        updated[index] = value
        return if (updated.all { it.isBlank() }) "" else updated.joinToString(",")
    }

    fun valid(values: List<String?>?): Boolean =
        values?.size == 3 && values.all { value ->
            !value.isNullOrBlank() && value.trim().none { it.isWhitespace() || it == ',' || it == '،' }
        }

    fun validFolder(folder: String?): Boolean =
        !folder.isNullOrBlank() && folder.trim().all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' || it == '-' }

    // Check the final JSON too, including chained and custom outbounds.
    fun canCopy(json: String): Boolean = try {
        val root = JsonParser.parseString(json)
        root.isJsonObject && !containsDrive(root)
    } catch (_: com.google.gson.JsonParseException) {
        false
    }

    private fun containsDrive(root: JsonElement): Boolean {
        val pending = ArrayDeque<JsonElement>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeLast()
            when {
                node.isJsonArray -> node.asJsonArray.forEach { pending.add(it) }
                node.isJsonObject -> for ((key, value) in node.asJsonObject.entrySet()) {
                    if (key.equals("xdriveSettings", true)) return true
                    pending.add(value)
                }
            }
        }
        return false
    }
}
