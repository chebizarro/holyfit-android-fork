package com.scuba323.holyfit

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StepService : Service(), SensorEventListener {

    private val CHANNEL_ID = "StepMonitorChannel"
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.Main + serviceJob)
    
    private lateinit var sensorManager: SensorManager
    private var stepSensor: Sensor? = null
    
    private var lastHcQueryTime = 0L

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        startForeground(1, createNotification("Syncing stats..."))
        
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        stepSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        
        if (stepSensor != null) {
            sensorManager.registerListener(this, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
        }

        // Initial sync
        updateNotificationFromHealthConnect()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        serviceJob.cancel()
        sensorManager.unregisterListener(this)
    }
    
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // No-op
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        
        // When the sensor detects movement, we use it as a trigger to check Health Connect.
        // We throttle this query to once every 30 seconds to save battery while moving.
        val now = System.currentTimeMillis()
        if (now - lastHcQueryTime > 30000) {
            updateNotificationFromHealthConnect()
        }
    }

    private fun updateNotificationFromHealthConnect() {
        lastHcQueryTime = System.currentTimeMillis()
        serviceScope.launch {
            val steps = HealthConnectUtils.readTodaySteps(this@StepService)
            if (steps != null) {
                // Update local storage so other parts of the app stay in sync
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val statsPrefs = getSharedPreferences("StepStats", Context.MODE_PRIVATE)
                statsPrefs.edit().putInt(today, steps.toInt()).apply()

                // Update Foreground Notification
                val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.notify(1, createNotification("Today's steps: $steps"))

                // Notify UI components (Widget, etc.)
                val widgetUpdateIntent = Intent(this@StepService, StepWidgetProvider::class.java).apply {
                    action = StepWidgetProvider.ACTION_UPDATE_COUNT
                }
                sendBroadcast(widgetUpdateIntent)
            }
        }
    }

    private fun createNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Holy Fit")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_lock)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val mainChannel = NotificationChannel(
                CHANNEL_ID,
                "Holy Fit Service",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(mainChannel)
        }
    }
}
