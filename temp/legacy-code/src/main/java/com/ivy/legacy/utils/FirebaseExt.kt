package com.ivy.legacy.utils

import android.util.Log

private const val TAG = "Wallety"

fun sendToCrashlytics(
    msg: String
) {
    DeveloperException(msg).sendToCrashlytics(msg)
}

fun Exception.sendToCrashlytics(
    clarification: String? = null
) {
    Log.e(TAG, clarification ?: "Error", this)
}

fun logToCrashlytics(msg: String) {
    Log.d(TAG, msg)
}

class DeveloperException(msg: String) : Exception(msg)
