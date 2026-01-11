package com.scuba323.holyfit

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.health.connect.client.HealthConnectClient

object HealthConnectUtils {

    const val HEALTH_PERMISSION = "android.permission.health.READ_STEPS"

    fun isHealthConnectAvailable(context: Context): Boolean {
        return try {
            val status = HealthConnectClient.getSdkStatus(context)
            status == HealthConnectClient.SDK_AVAILABLE
        } catch (e: Exception) {
            false
        }
    }

    fun checkAvailabilityStatus(context: Context): Int {
         return try {
            HealthConnectClient.getSdkStatus(context)
        } catch (e: Exception) {
            HealthConnectClient.SDK_UNAVAILABLE
        }
    }
    
    fun isProviderUpdateNeeded(status: Int): Boolean {
        return status == 3
    }

    suspend fun readTodaySteps(context: Context): Long? {
        if (!isHealthConnectAvailable(context)) return null
        try {
            val client = HealthConnectClient.getOrCreate(context)
            val now = java.time.Instant.now()
            val startOfDay = now.atZone(java.time.ZoneId.systemDefault()).truncatedTo(java.time.temporal.ChronoUnit.DAYS).toInstant()

            val response = client.aggregate(
                androidx.health.connect.client.request.AggregateRequest(
                    metrics = setOf(androidx.health.connect.client.records.StepsRecord.COUNT_TOTAL),
                    timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(startOfDay, now)
                )
            )

            // DEBUG: Read individual records to see breakdown
            val records = client.readRecords(
                androidx.health.connect.client.request.ReadRecordsRequest(
                    recordType = androidx.health.connect.client.records.StepsRecord::class,
                    timeRangeFilter = androidx.health.connect.client.time.TimeRangeFilter.between(startOfDay, now)
                )
            )
            
            val sb = StringBuilder()
            sb.append("Step Breakdown:\n")
            val sourceTotals = mutableMapOf<String, Long>()
            records.records.forEach { record ->
                val count = record.count
                val source = record.metadata.dataOrigin.packageName
                sb.append(" - $source: $count steps\n")
                sourceTotals[source] = (sourceTotals[source] ?: 0L) + count
            }
            
            val aggregateTotal = response[androidx.health.connect.client.records.StepsRecord.COUNT_TOTAL] ?: 0L
            val maxSourceTotal = sourceTotals.values.maxOrNull() ?: 0L
            
            // If aggregate is significantly lower than the best single source, 
            // the user likely hasn't set data priority in HC settings.
            // We'll use the max to be more accurate to what the user expects.
            val finalSteps = if (maxSourceTotal > aggregateTotal) {
                AppLogger.log("HealthConnectUtils", "Aggregate ($aggregateTotal) is lower than max source ($maxSourceTotal). Using max.")
                maxSourceTotal
            } else {
                aggregateTotal
            }

            sb.append("Total from records: ${sourceTotals.values.sum()}\n")
            sb.append("Total from aggregate: $aggregateTotal\n")
            sb.append("Final chosen steps: $finalSteps")
            AppLogger.log("HealthConnectUtils", sb.toString())

            return finalSteps
        } catch (e: Exception) {
            AppLogger.error("HealthConnectUtils", "Error reading steps", e)
            return null
        }
    }

    /**
     * Centralized sync function:
     * 1. Reads from Health Connect
     * 2. Updates local storage if steps are higher
     * 3. Optionally attempts to publish to Nostr (Silent Background)
     */
    suspend fun syncSteps(context: Context, forcePublish: Boolean = false) {
        val steps = readTodaySteps(context) ?: return
        
        val statsPrefs = context.getSharedPreferences("StepStats", Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val lastStored = statsPrefs.getInt(today, 0)

        // Update local if HC is higher
        if (steps > lastStored || forcePublish) {
            statsPrefs.edit().putInt(today, steps.toInt()).apply()
            AppLogger.log("HealthConnectUtils", "Updated local storage. Old: $lastStored, New: $steps")
            
            // Trigger Widget Update
            val widgetUpdateIntent = android.content.Intent(context, StepWidgetProvider::class.java).apply {
                action = StepWidgetProvider.ACTION_UPDATE_COUNT
            }
            context.sendBroadcast(widgetUpdateIntent)

            // Attempt Silent Publish if configured
            val mainPrefs = context.getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
            val freq = mainPrefs.getInt("sync_frequency", 0)
            
            // Only auto-publish if "Instant/Automatic" is selected OR if forced
            if (freq == 0 || forcePublish) {
                attemptSilentSync(context, steps.toInt(), today)
            }
        } else {
             AppLogger.log("HealthConnectUtils", "No update needed. Local: $lastStored, Chosen: $steps")
        }
    }

    private fun attemptSilentSync(context: Context, steps: Int, dateStr: String) {
        val mainPrefs = context.getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val npub = mainPrefs.getString("npub", null) ?: return
        val signerPackage = mainPrefs.getString("signer_package", "com.greenart7c3.nostr.signer")
        val shouldEncrypt = mainPrefs.getBoolean("encrypt_content", false)
        
        val lastSyncTime = mainPrefs.getLong("last_background_sync_time", 0)
        val lastSyncSteps = mainPrefs.getInt("last_background_sync_steps", 0)
        val now = System.currentTimeMillis()

        // Throttling: Chill out. Max once every 20 minutes OR if steps jump significantly (> 1000)
        // Unless we are forced (handled by caller, but we check delta anyway for sanity)
        if (now - lastSyncTime < 20 * 60 * 1000 && Math.abs(steps - lastSyncSteps) < 1000) {
            AppLogger.log("HealthConnectUtils", "Skipping silent sync (throttled)")
            return 
        }

        try {
            val decoded = Bech32.decode(npub)
            val userHexPubkey = Bech32.fromWords(decoded.data).toHex()
            var content = steps.toString()

            if (shouldEncrypt) {
                AppLogger.log("HealthConnectUtils", "Attempting encryption using package: $signerPackage")
                val encrypted = NostrUtils.encryptViaContentProvider(context, signerPackage!!, content, userHexPubkey, userHexPubkey)
                if (encrypted != null) {
                    content = encrypted 
                } else {
                    AppLogger.error("HealthConnectUtils", "Encryption failed. Package: $signerPackage, PubKey: $userHexPubkey")
                    return
                }
            }

            val unsignedEvent = NostrUtils.createUnsignedEvent(userHexPubkey, content, dateStr)
            val signedEvent = NostrUtils.signViaContentProvider(context, signerPackage!!, unsignedEvent, userHexPubkey)

            if (signedEvent != null) {
                val relayString = mainPrefs.getString("nostr_relays", "") ?: ""
                val relayUrls = if (relayString.isEmpty()) emptyList<String>() else relayString.split(",")
                
                NostrUtils.publishToRelays(signedEvent, relayUrls) { success, total, logs ->
                    if (success > 0) {
                        mainPrefs.edit()
                            .putLong("last_background_sync_time", now)
                            .putInt("last_background_sync_steps", steps)
                            .apply()
                        AppLogger.log("HealthConnectUtils", "Silent background sync successful: $steps steps. Relays: $success/$total")
                    } else {
                        AppLogger.log("HealthConnectUtils", "Silent background sync failed. Relays: $success/$total\nLogs: $logs")
                    }
                }
            } else {
                 AppLogger.error("HealthConnectUtils", "Signing failed")
            }
        } catch (e: Exception) {
            AppLogger.error("HealthConnectUtils", "Background sync failed", e)
        }
    }
}
