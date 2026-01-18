package com.scuba323.holyfit

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.work.*
import com.google.android.material.color.DynamicColors
import java.util.*
import java.util.concurrent.TimeUnit

class HolyFitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        createNotificationChannels()
        scheduleDailySync()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            
            val monitorChannel = NotificationChannel(
                "StepMonitorChannel",
                "Holy Fit Monitor",
                NotificationManager.IMPORTANCE_LOW
            )
            
            val syncChannel = NotificationChannel(
                "StepSyncChannel",
                "Holy Fit Sync",
                NotificationManager.IMPORTANCE_HIGH
            )
            
            manager.createNotificationChannel(monitorChannel)
            manager.createNotificationChannel(syncChannel)
        }
    }

    private fun scheduleDailySync() {
        val currentDate = Calendar.getInstance()
        val dueDate = Calendar.getInstance()

        // Set Execution at 11:59:00 PM
        dueDate.set(Calendar.HOUR_OF_DAY, 23)
        dueDate.set(Calendar.MINUTE, 59)
        dueDate.set(Calendar.SECOND, 0)

        if (dueDate.before(currentDate)) {
            dueDate.add(Calendar.HOUR_OF_DAY, 24)
        }

        val timeDiff = dueDate.timeInMillis - currentDate.timeInMillis

        val dailyWorkRequest = PeriodicWorkRequestBuilder<SyncWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(timeDiff, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "DailySyncWork",
            ExistingPeriodicWorkPolicy.KEEP,
            dailyWorkRequest
        )
    }
}