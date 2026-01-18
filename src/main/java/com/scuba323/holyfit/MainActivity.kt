package com.scuba323.holyfit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var statusText: TextView
    private var stepReceiver: BroadcastReceiver? = null
    
    // Health Connect
    private val requestHealthConnectLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.contains(HealthConnectUtils.HEALTH_PERMISSION)) {
            fetchHealthConnectData()
        }
    }

    companion object {
        private const val PREFS_NAME = "StepMonitorPrefs"
        private const val ONBOARDING_COMPLETED_KEY = "onboarding_completed"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val onboardingCompleted = prefs.getBoolean(ONBOARDING_COMPLETED_KEY, false)

        if (!onboardingCompleted) {
            val intent = Intent(this, OnboardingActivity::class.java)
            startActivity(intent)
            finish()
            return
        }

        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        val fabSettings = findViewById<FloatingActionButton>(R.id.fabSettings)

        fabSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        
        // Initial Health Connect Check
        checkHealthConnectPermissions()

        handleIntent(intent)
        
        // Schedule Background Sync
        scheduleBackgroundSync()
    }

    private fun scheduleBackgroundSync() {
        val workManager = androidx.work.WorkManager.getInstance(this)
        val syncRequest = androidx.work.PeriodicWorkRequestBuilder<SyncWorker>(1, java.util.concurrent.TimeUnit.HOURS)
            .setConstraints(androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build())
            .build()
        
        workManager.enqueueUniquePeriodicWork(
            "HolyFitSync",
            androidx.work.ExistingPeriodicWorkPolicy.KEEP,
            syncRequest
        )
    }

    private fun fetchHealthConnectData() {
        lifecycleScope.launch {
            HealthConnectUtils.syncSteps(this@MainActivity)
            refreshStats()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStats()
        registerStepReceiver()
        fetchHealthConnectData() 
    }

    override fun onPause() {
        super.onPause()
        unregisterStepReceiver()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.let { handleIntent(it) }
    }

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            "com.scuba323.holyfit.ACTION_SIGN_PUBLISH" -> {
                val signIntent = Intent(this, SignActivity::class.java)
                startActivity(signIntent)
                intent.action = null
            }
            "com.scuba323.holyfit.ACTION_SYNC_STATS" -> {
                fetchHealthConnectData()
                intent.action = null
            }
        }
    }

    private fun checkHealthConnectPermissions() {
        val status = HealthConnectUtils.checkAvailabilityStatus(this)
        if (status == HealthConnectClient.SDK_AVAILABLE) {
            lifecycleScope.launch {
                val client = HealthConnectClient.getOrCreate(this@MainActivity)
                val granted = client.permissionController.getGrantedPermissions()
                if (!granted.contains(HealthConnectUtils.HEALTH_PERMISSION)) {
                     requestHealthConnectLauncher.launch(setOf(HealthConnectUtils.HEALTH_PERMISSION))
                }
            }
        } else if (HealthConnectUtils.isProviderUpdateNeeded(status)) {
            Toast.makeText(this, "Health Connect update needed", Toast.LENGTH_LONG).show()
        }
    }

    private fun registerStepReceiver() {
        if (stepReceiver == null) {
            val filter = IntentFilter(StepWidgetProvider.ACTION_UPDATE_COUNT)
            stepReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == StepWidgetProvider.ACTION_UPDATE_COUNT) {
                        refreshStats()
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(stepReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(stepReceiver, filter)
            }
        }
    }

    private fun unregisterStepReceiver() {
        stepReceiver?.let {
            unregisterReceiver(it)
            stepReceiver = null
        }
    }

    private fun refreshStats() {
        if (!::statusText.isInitialized) return
        val prefs = getSharedPreferences("StepStats", Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val count = prefs.getInt(today, 0)
        statusText.text = "$count"
    }
}
