package com.example.isolation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Runs in the main app process and ingests real-time ML Kit OCR telemetry events
 * emitted from isolated :prism_clone_N WebView processes before and after Groq AI Agent calls.
 */
class MlKitOcrDebugReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MlKitOcrDebugBus.ACTION_MLKIT_OCR_DEBUG_EVENT) return
        val rawJson = intent.getStringExtra(MlKitOcrDebugBus.EXTRA_EVENT_JSON) ?: return
        val event = MlKitOcrDebugEvent.fromJsonOrNull(rawJson) ?: return
        MlKitOcrDebugBus.init(context.applicationContext)
        MlKitOcrDebugBus.recordEvent(context.applicationContext, event)
    }
}
