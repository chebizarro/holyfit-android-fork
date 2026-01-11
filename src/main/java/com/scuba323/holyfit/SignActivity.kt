package com.scuba323.holyfit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import org.json.JSONObject
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SignActivity : AppCompatActivity() {
    private val REQUEST_CODE_SIGN = 100
    private val REQUEST_CODE_ENCRYPT = 101
    private var lastUnsignedEvent: String? = null
    private var userHexPubkey: String? = null
    
    private var targetDate: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val npub = prefs.getString("npub", null)
        
        if (npub == null) {
            finish()
            return
        }

        try {
            val decoded = Bech32.decode(npub)
            val eightBitData = Bech32.fromWords(decoded.data)
            userHexPubkey = eightBitData.toHex()
        } catch (e: Exception) {
            finish()
            return
        }

        initiateSign()
    }

    private fun getTargetDateAndCount(): Pair<String, Int> {
        val statsPrefs = getSharedPreferences("StepStats", Context.MODE_PRIVATE)
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = java.util.Calendar.getInstance()
        val today = sdf.format(cal.time)
        return today to statsPrefs.getInt(today, 0)
    }

    private fun initiateSign() {
        val (date, count) = getTargetDateAndCount()
        targetDate = date

        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val shouldEncrypt = prefs.getBoolean("encrypt_content", false)
        val signerPackage = prefs.getString("signer_package", "com.greenart7c3.nostrsigner")

        if (shouldEncrypt) {
             val contentToEncrypt = count.toString()
             val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:${Uri.encode(contentToEncrypt)}"))
             intent.putExtra("type", "nip44_encrypt")
             intent.putExtra("pubKey", userHexPubkey)
             intent.putExtra("content", contentToEncrypt)
             intent.setPackage(signerPackage)
             try {
                startActivityForResult(intent, REQUEST_CODE_ENCRYPT)
             } catch (e: Exception) {
                Toast.makeText(this, "Nostr signer not found for encryption", Toast.LENGTH_SHORT).show()
                finish()
             }
        } else {
             signEvent(count.toString())
        }
    }

    private fun signEvent(content: String) {
        if (targetDate == null) {
            finish()
            return
        }
        val eventJson = NostrUtils.createUnsignedEvent(userHexPubkey!!, content.trim(), targetDate!!)
        lastUnsignedEvent = eventJson
        
        // Use raw JSON in URI to match SettingsActivity behavior (Amber expects this)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("nostrsigner:$eventJson"))
        intent.addCategory(Intent.CATEGORY_DEFAULT)
        intent.putExtra("type", "sign_event")
        intent.putExtra("event", eventJson) 
        intent.putExtra("returnType", "event")
        intent.putExtra("current_user", userHexPubkey)

        val signerPackage = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
            .getString("signer_package", "com.greenart7c3.nostrsigner")
        intent.setPackage(signerPackage)

        try {
            startActivityForResult(intent, REQUEST_CODE_SIGN)
        } catch (e: Exception) {
            Toast.makeText(this, "Nostr signer not found", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            when (requestCode) {
                REQUEST_CODE_ENCRYPT -> {
                    val ciphertext = data.getStringExtra("result")
                    if (ciphertext != null) {
                        signEvent(ciphertext)
                    } else {
                        Toast.makeText(this, "Encryption failed", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
                REQUEST_CODE_SIGN -> {
                    val result = data.getStringExtra("result")
                    Log.d("SignActivity", "Signer result: $result")
                    val signedEventJson = when {
                        result == null -> null
                        result.trim().startsWith("{") -> NostrUtils.fixEventId(result)
                        result.length == 128 && lastUnsignedEvent != null -> {
                            NostrUtils.finalizeEvent(lastUnsignedEvent!!, result)
                        }
                        else -> null
                    }

                    if (signedEventJson != null) {
                        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
                        val relayString = prefs.getString("nostr_relays", "") ?: ""
                        val relayUrls = if (relayString.isEmpty()) emptyList<String>() else relayString.split(",")
                        
                        NostrUtils.publishToRelays(signedEventJson, relayUrls) { success, total, logs ->
                            runOnUiThread {
                                val showLogs = prefs.getBoolean("show_debug_logs", true)
                                // We do NOT launch LogActivity here anymore to preserve the 'invisible' feel.
                                // Just show a toast.
                                if (success > 0) {
                                    Toast.makeText(this@SignActivity, "Published to $success/$total relays", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(this@SignActivity, "Publish failed", Toast.LENGTH_SHORT).show()
                                }
                                finish()
                            }
                        }
                    } else {
                        finish()
                    }
                }
                else -> finish()
            }
        } else {
            finish()
        }
    }
}
