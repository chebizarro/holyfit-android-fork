package com.scuba323.holyfit

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

class SyncWorker(appContext: Context, workerParams: WorkerParameters) :
    CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val freq = prefs.getInt("sync_frequency", 0) 
        
        // Freq 0 = Automatic (Chill Background)
        // Freq 1 = Daily (Notification)

        if (freq == 0) {
            // Background Periodic Sync
            HealthConnectUtils.syncSteps(applicationContext)
        } else if (freq == 1) {
            // Daily check - we still sync stats locally, then show notification for manual signature
            HealthConnectUtils.syncSteps(applicationContext)
            showSyncNotification()
        }

        return Result.success()
    }

    private fun showSyncNotification() {
        val intent = Intent(applicationContext, SignActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, "StepSyncChannel")
            .setContentTitle("Daily Step Sync")
            .setContentText("Tap to sign and publish today's step count.")
            .setSmallIcon(R.drawable.ic_lock)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setFullScreenIntent(pendingIntent, true)
            .setAutoCancel(true)
            .build()

        val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(3, notification)
    }
}