package com.scuba323.holyfit

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object AppLogger {
    private val logs = CopyOnWriteArrayList<String>()
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun log(tag: String, message: String) {
        val timestamp = dateFormat.format(Date())
        logs.add("[$timestamp] $tag: $message")
        if (logs.size > 200) {
            logs.removeAt(0)
        }
        android.util.Log.d(tag, message)
    }

    fun error(tag: String, message: String, e: Throwable? = null) {
        val timestamp = dateFormat.format(Date())
        val errorMsg = if (e != null) "$message\n${android.util.Log.getStackTraceString(e)}" else message
        logs.add("[$timestamp] $tag [ERROR]: $errorMsg")
        if (logs.size > 200) {
            logs.removeAt(0)
        }
        android.util.Log.e(tag, message, e)
    }

    fun getLogs(): String {
        return logs.joinToString("\n\n")
    }

    fun clear() {
        logs.clear()
    }
}

