package org.modelcontextprotocol.android.sample

import android.content.Context

/**
 * Which agent apps the user has allowed to use this app's MCP tools.
 *
 * Default-deny: a package is denied until it appears here. This is the store behind
 * [NotesMcpProvider.isCallerAllowed], and the thing [MainActivity] edits.
 *
 * The interesting property is that the decision lives here, in the app that owns the data, rather
 * than in a manifest permission. `android:permission` can only express "any app holding this
 * permission", which is either everyone (`normal`) or only your own apps (`signature`) — neither is
 * "the assistant the user picked".
 */
class AgentAccessStore(context: Context) {

    private val prefs = context.getSharedPreferences("agent_access", Context.MODE_PRIVATE)

    fun isAllowed(packageName: String): Boolean = packageName in allowed()

    fun allowed(): Set<String> = prefs.getStringSet(KEY_ALLOWED, emptySet()).orEmpty()

    fun setAllowed(packageName: String, allowed: Boolean) {
        val updated = allowed().toMutableSet().apply {
            if (allowed) add(packageName) else remove(packageName)
        }
        prefs.edit().putStringSet(KEY_ALLOWED, updated).apply()
    }

    /**
     * Packages that have called and been turned away, so the UI can offer them to the user rather
     * than making them type a package name.
     */
    fun pending(): Set<String> = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty() - allowed()

    fun recordDeniedCaller(packageName: String) {
        val updated = prefs.getStringSet(KEY_PENDING, emptySet()).orEmpty() + packageName
        prefs.edit().putStringSet(KEY_PENDING, updated).apply()
    }

    private companion object {
        const val KEY_ALLOWED = "allowed"
        const val KEY_PENDING = "pending"
    }
}
