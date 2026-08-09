package org.modelcontextprotocol.android.sample

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Lets an instrumented test grant and revoke agent access without driving the UI.
 *
 * This is a test hook, not part of [org.modelcontextprotocol.android.McpProviderContract]. It is
 * exported, so who may send to it matters, and that is enforced declaratively: the manifest
 * requires senders to hold `android.permission.WRITE_SECURE_SETTINGS`, which the shell holds and a
 * third-party app cannot obtain. `adb shell am broadcast` and
 * `UiAutomation.executeShellCommand` both run as the shell, so the test works while the sample's
 * default-deny posture survives having a test hook in it.
 *
 * Checking the sender in code would not work here: [android.os.Binder.getCallingUid] inside
 * `onReceive` reports this process, not the broadcaster, because the system delivers broadcasts on
 * the main looper rather than on the binder thread that carried them.
 *
 * ```
 * adb shell am broadcast -a org.modelcontextprotocol.android.sample.SET_AGENT_ACCESS \
 *     -n org.modelcontextprotocol.android.sample/.AccessControlReceiver \
 *     --es package com.example.agent --ez allowed true
 * ```
 */
class AccessControlReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.getStringExtra("package") ?: return
        val allowed = intent.getBooleanExtra("allowed", false)
        AgentAccessStore(context).setAllowed(packageName, allowed)
        Log.i(TAG, "Set MCP access for $packageName to $allowed")
    }

    private companion object {
        const val TAG = "AccessControlReceiver"
    }
}
