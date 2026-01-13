package com.scuba323.holyfit

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.lifecycleScope
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private val REQUEST_CODE_GET_PUBKEY = 101
    private val REQUEST_CODE_ENCRYPT = 102
    private val REQUEST_CODE_SIGN = 100
    private val TAG = "SettingsActivity"

    private lateinit var btnStart: MaterialSwitch
    private lateinit var btnEncrypt: MaterialSwitch
    private lateinit var btnShowDebugLogs: MaterialSwitch
    private lateinit var npubInput: TextInputEditText
    private lateinit var btnSaveNpub: Button
    private lateinit var btnGetNpubFromAmber: Button
    private lateinit var btnSyncFrequency: Button
    private lateinit var tvNextSync: TextView
    private lateinit var btnSyncHealthConnect: Button
    private lateinit var btnPublish: Button
    private lateinit var btnManageRelays: Button
    private lateinit var tvCurrentRelay: TextView
    private lateinit var btnViewLogs: Button

    private var userHexPubkey: String? = null
    private var signerPackageName: String? = null
    private var originalNpub: String? = null
    private var lastUnsignedEvent: String? = null
    private var pendingDateStr: String? = null

    companion object {
        private const val PREFS_NAME = "StepMonitorPrefs"
        private const val SYNC_FREQUENCY_KEY = "sync_frequency"
        private const val ENCRYPT_CONTENT_KEY = "encrypt_content"
        private const val SHOW_DEBUG_LOGS_KEY = "show_debug_logs"
        const val FREQUENCY_INSTANT = 0
        const val FREQUENCY_DAILY = 1
        private val FREQUENCY_OPTIONS = arrayOf("Automatic (Background)", "Daily")
    }
    
    private val requestHealthConnectLauncher = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.contains(HealthConnectUtils.HEALTH_PERMISSION)) {
            AppLogger.log("SettingsActivity", "Health Connect permission granted")
            syncHealthConnect()
        } else {
             AppLogger.log("SettingsActivity", "Health Connect permission denied")
             Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.settingsRoot)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Settings"

        btnStart = findViewById(R.id.btnStartService)
        btnEncrypt = findViewById(R.id.btnEncrypt)
        btnShowDebugLogs = findViewById(R.id.btnShowDebugLogs)
        npubInput = findViewById(R.id.npubInput)
        btnSaveNpub = findViewById(R.id.btnSaveNpub)
        btnGetNpubFromAmber = findViewById(R.id.btnGetNpubFromAmber)
        btnSyncFrequency = findViewById(R.id.btnSyncFrequency)
        tvNextSync = findViewById(R.id.tvNextSync)
        btnSyncHealthConnect = findViewById(R.id.btnSyncHealthConnect)
        btnPublish = findViewById(R.id.btnPublish)
        btnManageRelays = findViewById(R.id.btnManageRelays)
        tvCurrentRelay = findViewById(R.id.tvCurrentRelay)
        btnViewLogs = findViewById(R.id.btnViewLogs)

        loadNpub()
        loadSignerPackageName()
        updateSyncFrequencyInfo()

        btnManageRelays.setOnClickListener {
            startActivity(Intent(this, RelayActivity::class.java))
        }

        btnViewLogs.setOnClickListener {
            val logIntent = Intent(this, LogActivity::class.java)
            logIntent.putExtra("log_content", AppLogger.getLogs())
            startActivity(logIntent)
        }

        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        btnEncrypt.isChecked = prefs.getBoolean(ENCRYPT_CONTENT_KEY, false)
        btnEncrypt.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(ENCRYPT_CONTENT_KEY, isChecked).apply()
        }

        btnShowDebugLogs.isChecked = prefs.getBoolean(SHOW_DEBUG_LOGS_KEY, true)
        btnShowDebugLogs.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(SHOW_DEBUG_LOGS_KEY, isChecked).apply()
        }

        btnStart.isChecked = isServiceRunning(StepService::class.java)
        btnStart.setOnCheckedChangeListener { _, isChecked: Boolean ->
            if (isChecked) {
                startStepService()
            } else {
                stopStepService()
            }
        }

        btnSaveNpub.setOnClickListener {
            saveNpub()
        }

        btnGetNpubFromAmber.setOnClickListener {
            getNpubFromAmber()
        }

        btnSyncFrequency.setOnClickListener {
            showSyncFrequencyDialog()
        }
        
        btnSyncHealthConnect.setOnClickListener {
            syncHealthConnect()
        }

        btnPublish.setOnClickListener {
            initiateNostrSign()
        }

        npubInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSaveButtonState()
            }
        })
    }

    override fun onResume() {
        super.onResume()
        updateRelayStatus()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
    
    private fun syncHealthConnect() {
        if (!HealthConnectUtils.isHealthConnectAvailable(this)) {
            AppLogger.log("SettingsActivity", "Health Connect not available on this device")
            Toast.makeText(this, "Health Connect not available", Toast.LENGTH_SHORT).show()
            return
        }

        lifecycleScope.launch {
            val client = HealthConnectClient.getOrCreate(this@SettingsActivity)
            val granted = client.permissionController.getGrantedPermissions()
            
            if (granted.contains(HealthConnectUtils.HEALTH_PERMISSION)) {
                AppLogger.log("SettingsActivity", "Starting Health Connect sync...")
                Toast.makeText(this@SettingsActivity, "Syncing Health Connect...", Toast.LENGTH_SHORT).show()
                HealthConnectUtils.syncSteps(this@SettingsActivity, forcePublish = false)
            } else {
                AppLogger.log("SettingsActivity", "Requesting Health Connect permissions...")
                Toast.makeText(this@SettingsActivity, "Requesting permissions...", Toast.LENGTH_SHORT).show()
                requestHealthConnectLauncher.launch(setOf(HealthConnectUtils.HEALTH_PERMISSION))
            }
        }
    }

    private fun updateRelayStatus() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val relayString = prefs.getString("nostr_relays", "")
        if (relayString.isNullOrEmpty()) {
            tvCurrentRelay.text = "Using Default Relay"
        } else {
            val count = relayString.split(",").size
            tvCurrentRelay.text = "Using $count custom relay(s)"
        }
    }

    private fun updateSaveButtonState() {
        val currentNpub = npubInput.text.toString().trim()
        btnSaveNpub.isEnabled = currentNpub != originalNpub
    }

    private fun showSyncFrequencyDialog() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentFreq = prefs.getInt(SYNC_FREQUENCY_KEY, FREQUENCY_INSTANT)

        AlertDialog.Builder(this)
            .setTitle("Select Sync Frequency")
            .setSingleChoiceItems(FREQUENCY_OPTIONS, currentFreq) { dialog, which ->
                prefs.edit().putInt(SYNC_FREQUENCY_KEY, which).apply()
                updateSyncFrequencyInfo()
                dialog.dismiss()
                Toast.makeText(this, "Sync frequency updated", Toast.LENGTH_SHORT).show()
                
                if (which == FREQUENCY_INSTANT) {
                    checkOverlayPermission()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                AlertDialog.Builder(this)
                    .setTitle("Permission Required")
                    .setMessage("For background sync to work automatically, Holy Fit needs the 'Display over other apps' permission.")
                    .setPositiveButton("Grant") { _, _ ->
                        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                        startActivity(intent)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
    }

    private fun updateSyncFrequencyInfo() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val freq = prefs.getInt(SYNC_FREQUENCY_KEY, FREQUENCY_INSTANT)
        btnSyncFrequency.text = "Sync: ${FREQUENCY_OPTIONS[freq]}"
        
        val nextSyncText = when (freq) {
            FREQUENCY_INSTANT -> "Next Sync: Periodic Background"
            FREQUENCY_DAILY -> {
                val next = java.util.Calendar.getInstance().apply {
                    add(java.util.Calendar.DAY_OF_YEAR, 1)
                    set(java.util.Calendar.HOUR_OF_DAY, 0)
                    set(java.util.Calendar.MINUTE, 0)
                    set(java.util.Calendar.SECOND, 0)
                }
                val sdf = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
                "Next Sync: ${sdf.format(next.time)}"
            }
            else -> "Next Sync: N/A"
        }
        tvNextSync.text = nextSyncText
    }

    private fun getNpubFromAmber() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:"))
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.putExtra("type", "get_public_key")
        signerPackageName?.let { intent.setPackage(it) }

        try {
            startActivityForResult(intent, REQUEST_CODE_GET_PUBKEY)
        } catch (e: Exception) {
            Toast.makeText(this, "No Nostr signing app found.", Toast.LENGTH_LONG).show()
        }
    }

    private fun loadNpub() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val npub = prefs.getString("npub", null)
        if (npub != null) {
            npubInput.setText(npub)
            originalNpub = npub
            try {
                val decoded = Bech32.decode(npub)
                val eightBitData = Bech32.fromWords(decoded.data)
                userHexPubkey = eightBitData.toHex()
            } catch (e: Exception) {
                userHexPubkey = null
            }
        }
        updateSaveButtonState()
    }
    
    private fun loadSignerPackageName() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        signerPackageName = prefs.getString("signer_package", null)
        
        // Fix incorrect package name from previous versions if it was set to the one with dots
        if (signerPackageName == "com.greenart7c3.nostr.signer") {
            signerPackageName = "com.greenart7c3.nostrsigner"
            prefs.edit().putString("signer_package", signerPackageName).apply()
        }
    }

    private fun saveNpub() {
        val npub = npubInput.text.toString().trim()
        if (npub.startsWith("npub1")) {
            try {
                val decoded = Bech32.decode(npub)
                val eightBitData = Bech32.fromWords(decoded.data)
                userHexPubkey = eightBitData.toHex()
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString("npub", npub).apply()
                originalNpub = npub
                updateSaveButtonState()
                Toast.makeText(this, "Public key saved!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Invalid npub format", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(this, "Invalid format.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startStepService() {
        val intent = Intent(this, StepService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun stopStepService() {
        stopService(Intent(this, StepService::class.java))
    }

    private fun isServiceRunning(serviceClass: Class<*>): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Integer.MAX_VALUE)) {
            if (serviceClass.name == service.service.className) return true
        }
        return false
    }

    private fun initiateNostrSign() {
        if (userHexPubkey == null) {
            Toast.makeText(this, "Please save a valid Nostr public key first.", Toast.LENGTH_LONG).show()
            return
        }

        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val statsPrefs = getSharedPreferences("StepStats", Context.MODE_PRIVATE)
        val count = statsPrefs.getInt(today, 0)
        
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val shouldEncrypt = prefs.getBoolean(ENCRYPT_CONTENT_KEY, false)

        if (shouldEncrypt) {
             pendingDateStr = today
             val contentToEncrypt = count.toString()
             // Use Uri.encode for the simple string content for encryption intent
             val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:${Uri.encode(contentToEncrypt)}"))
             intent.putExtra("type", "nip44_encrypt")
             intent.putExtra("pubKey", userHexPubkey)
             intent.putExtra("content", contentToEncrypt)
             signerPackageName?.let { intent.setPackage(it) } ?: run {
                 intent.setPackage("com.greenart7c3.nostrsigner")
             }
             try {
                startActivityForResult(intent, REQUEST_CODE_ENCRYPT)
             } catch (e: Exception) {
                Toast.makeText(this, "No Nostr signing app found for encryption!", Toast.LENGTH_LONG).show()
             }
        } else {
             signEvent(count.toString(), today)
        }
    }

    private fun signEvent(content: String, dateStr: String) {
        val eventJson = NostrUtils.createUnsignedEvent(userHexPubkey!!, content.trim(), dateStr)
        lastUnsignedEvent = eventJson
        
        // Revert to raw JSON in URI as this was confirmed working for the user initially
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:$eventJson"))
        intent.addCategory(Intent.CATEGORY_DEFAULT)
        intent.putExtra("type", "sign_event")
        intent.putExtra("event", eventJson) 
        intent.putExtra("returnType", "event")
        intent.putExtra("current_user", userHexPubkey)
        
        signerPackageName?.let { intent.setPackage(it) } ?: run {
            intent.setPackage("com.greenart7c3.nostrsigner")
        }

        try {
            startActivityForResult(intent, REQUEST_CODE_SIGN)
        } catch (e: Exception) {
            Toast.makeText(this, "No Nostr signing app found!", Toast.LENGTH_LONG).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            when (requestCode) {
                REQUEST_CODE_GET_PUBKEY -> {
                    val npub = data.getStringExtra("result")
                    val packageName = data.getStringExtra("package")
                    if (npub != null) {
                        npubInput.setText(npub)
                        saveNpub()
                        if (packageName != null) {
                            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString("signer_package", packageName).apply()
                            signerPackageName = packageName
                        }
                    }
                }
                REQUEST_CODE_ENCRYPT -> {
                    val ciphertext = data.getStringExtra("result")
                    if (ciphertext != null && pendingDateStr != null) {
                         signEvent(ciphertext, pendingDateStr!!)
                    } else {
                         Toast.makeText(this, "Encryption failed or cancelled", Toast.LENGTH_SHORT).show()
                    }
                }
                REQUEST_CODE_SIGN -> {
                    val result = data.getStringExtra("result")
                    val signedEventJson = when {
                        result == null -> null
                        result.trim().startsWith("{") -> NostrUtils.fixEventId(result)
                        result.length == 128 && lastUnsignedEvent != null -> NostrUtils.finalizeEvent(lastUnsignedEvent!!, result)
                        else -> null
                    }

                    if (signedEventJson != null) {
                        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        val relayString = prefs.getString("nostr_relays", "") ?: ""
                        val relayUrls = if (relayString.isEmpty()) emptyList<String>() else relayString.split(",")

                        NostrUtils.publishToRelays(signedEventJson, relayUrls) { success, total, logs ->
                            val showLogs = prefs.getBoolean(SHOW_DEBUG_LOGS_KEY, true)
                            
                            if (showLogs) {
                                runOnUiThread {
                                    val fullLog = StringBuilder()
                                    fullLog.append("=== SIGNER RESULT ===\n")
                                    fullLog.append(result ?: "null")
                                    fullLog.append("\n\n=== SIGNED EVENT (SENT) ===\n")
                                    fullLog.append(signedEventJson)
                                    fullLog.append("\n\n=== RELAY LOGS ===\n")
                                    fullLog.append(logs)

                                    val logIntent = Intent(this, LogActivity::class.java)
                                    logIntent.putExtra("log_content", fullLog.toString())
                                    startActivity(logIntent)
                                }
                            } else {
                                runOnUiThread {
                                    Toast.makeText(this, "Published to $success/$total relays", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}