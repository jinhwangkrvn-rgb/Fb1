package com.example.isolation

import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import java.security.MessageDigest

/**
 * Runs inside a strict Android OS isolated process context (android:isolatedProcess="true").
 * Android assigns this service an unprivileged isolated UID (99000..99999) with zero direct
 * filesystem, network, or package-manager access; it communicates strictly via Binder IPC.
 */
class IsolatedCloneProcessService : Service() {

    private class IncomingHandler : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            when (msg.what) {
                MSG_PROVISION_CLONE -> {
                    val data = msg.data ?: Bundle()
                    val pkg = data.getString(KEY_PACKAGE_NAME).orEmpty()
                    val appId = data.getString(KEY_APP_ID).orEmpty()
                    val profileId = data.getString(KEY_PROFILE_ID).orEmpty()
                    val signingDigest = data.getString(KEY_SIGNING_DIGEST).orEmpty()
                    val slotIndex = data.getInt(KEY_SLOT_INDEX, 0)

                    val pid = Process.myPid()
                    val uid = Process.myUid()
                    val isolated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Process.isIsolated()
                    } else {
                        uid in 99000..99999
                    }

                    val rawSeed = "$pkg|$appId|$profileId|$signingDigest|$pid|$uid|${System.nanoTime()}"
                    val isolatedToken = sha256Short(rawSeed)

                    val replyBundle = Bundle().apply {
                        putInt(KEY_RESULT_PID, pid)
                        putInt(KEY_RESULT_UID, uid)
                        putBoolean(KEY_RESULT_IS_ISOLATED, isolated)
                        putString(KEY_RESULT_TOKEN, isolatedToken)
                        putInt(KEY_SLOT_INDEX, slotIndex)
                    }

                    val replyMsg = Message.obtain(null, MSG_PROVISION_RESULT).apply {
                        this.data = replyBundle
                    }
                    try {
                        msg.replyTo?.send(replyMsg)
                    } catch (_: Exception) {
                        // Client disconnected before reply delivery
                    }
                }
                else -> super.handleMessage(msg)
            }
        }
    }

    private val messenger = Messenger(IncomingHandler())

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val MSG_PROVISION_CLONE = 1001
        const val MSG_PROVISION_RESULT = 1002

        const val KEY_PACKAGE_NAME = "pkg_name"
        const val KEY_APP_ID = "app_id"
        const val KEY_PROFILE_ID = "profile_id"
        const val KEY_SIGNING_DIGEST = "signing_digest"
        const val KEY_SLOT_INDEX = "slot_index"

        const val KEY_RESULT_PID = "result_pid"
        const val KEY_RESULT_UID = "result_uid"
        const val KEY_RESULT_IS_ISOLATED = "result_is_isolated"
        const val KEY_RESULT_TOKEN = "result_token"

        private fun sha256Short(input: String): String {
            return try {
                val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
                digest.take(8).joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                Integer.toHexString(input.hashCode())
            }
        }
    }
}
