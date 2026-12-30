package com.bluevault.app

import org.json.JSONObject
import java.util.UUID

/**
 * One password entry in the vault.
 * Plaintext only ever exists in memory while the vault is unlocked;
 * on disk the whole list is serialized to JSON and encrypted (see VaultStore).
 */
data class VaultEntry(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "",
    var username: String = "",
    var password: String = "",
    var url: String = "",
    var notes: String = "",
    var category: String = CATEGORIES.first(),
    var favorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("username", username)
        put("password", password)
        put("url", url)
        put("notes", notes)
        put("category", category)
        put("favorite", favorite)
        put("createdAt", createdAt)
        put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(obj: JSONObject): VaultEntry = VaultEntry(
            id = obj.optString("id", UUID.randomUUID().toString()),
            title = obj.optString("title"),
            username = obj.optString("username"),
            password = obj.optString("password"),
            url = obj.optString("url"),
            notes = obj.optString("notes"),
            category = obj.optString("category", CATEGORIES.first()),
            favorite = obj.optBoolean("favorite", false),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        )

        /** A blank entry, optionally prefilled (used by the generator flow). */
        fun blank(prefillPassword: String = ""): VaultEntry =
            VaultEntry(password = prefillPassword)
    }
}

/** Built-in categories. Stored as plain strings so custom names keep working. */
val CATEGORIES = listOf(
    "Web",
    "App",
    "Finance",
    "Social",
    "Work",
    "Shopping",
    "Other",
)
