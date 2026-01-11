package com.scuba323.holyfit

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import fr.acinq.secp256k1.Hex
import java.security.MessageDigest
import java.util.UUID

object NostrUtils {

    // === CONFIGURATION ===
    const val DEFAULT_RELAY_URL = "wss://holyfit.scuba323.com/relay/"
    
    // Function to create an Unsigned Event JSON
    fun createUnsignedEvent(pubkey: String, content: String, dateStr: String): String {
        val event = JSONObject()
        event.put("kind", 30078)
        event.put("created_at", System.currentTimeMillis() / 1000)
        val tags = JSONArray()
        // Back to per-day d-tags for clean client-side aggregation
        tags.put(JSONArray().put("d").put("holyfit:" + dateStr))
        event.put("tags", tags)
        event.put("content", content)
        event.put("pubkey", pubkey)
        
        return event.toString()
    }

    fun finalizeEvent(unsignedEventJson: String, signature: String): String {
        val event = JSONObject(unsignedEventJson)
        val pubkey = event.getString("pubkey")
        val createdAt = event.getLong("created_at")
        val kind = event.getInt("kind")
        val tags = event.getJSONArray("tags")
        val content = event.getString("content")

        val id = calculateEventId(pubkey, createdAt, kind, tags, content)
        event.put("id", id)
        event.put("sig", signature)
        return event.toString()
    }

    // Recalculates the ID of a signed event to ensure it matches our canonicalization
    fun fixEventId(signedEventJson: String): String {
        val event = JSONObject(signedEventJson)
        val pubkey = event.getString("pubkey")
        val createdAt = event.getLong("created_at")
        val kind = event.getInt("kind")
        val tags = event.getJSONArray("tags")
        val content = event.getString("content")
        val signature = event.getString("sig")

        val id = calculateEventId(pubkey, createdAt, kind, tags, content)
        event.put("id", id)
        event.put("sig", signature)
        return event.toString()
    }

    private fun calculateEventId(pubkey: String, createdAt: Long, kind: Int, tags: JSONArray, content: String): String {
        val rawEvent = JSONArray()
        rawEvent.put(0)
        rawEvent.put(pubkey)
        rawEvent.put(createdAt)
        rawEvent.put(kind)
        rawEvent.put(tags)
        rawEvent.put(content)
        
        // Critical Fix: org.json escapes forward slashes (e.g. in Base64 content).
        // NIP-01 canonicalization typically expects unescaped slashes.
        // We must revert \/ to / before hashing.
        val serialized = rawEvent.toString().replace("\\/", "/")
        
        Log.d("NostrUtils", "Serialized for ID: $serialized")

        val digest = MessageDigest.getInstance("SHA-256")
        val hash = digest.digest(serialized.toByteArray(Charsets.UTF_8))
        return hash.toHex()
    }

    // Attempt to sign via Content Provider (Background Signing)
    fun signViaContentProvider(context: android.content.Context, signerPackage: String, unsignedEventJson: String, pubkey: String): String? {
        val uri = android.net.Uri.parse("content://$signerPackage.SIGNER_PROVIDER/sign_event")
        try {
            Log.d("NostrUtils", "Attempting background sign via $uri")
            val cursor = context.contentResolver.query(
                uri,
                arrayOf(unsignedEventJson),
                pubkey,
                null,
                null
            )
            
            if (cursor != null && cursor.moveToFirst()) {
                var result: String? = null
                
                // Try "signature" column first
                val sigIndex = cursor.getColumnIndex("signature")
                if (sigIndex >= 0) {
                    val signature = cursor.getString(sigIndex)
                    Log.d("NostrUtils", "Got signature from provider: $signature")
                    result = finalizeEvent(unsignedEventJson, signature)
                } 
                // Try "event" column (full signed JSON)
                else {
                    val eventIndex = cursor.getColumnIndex("event")
                    if (eventIndex >= 0) {
                        result = cursor.getString(eventIndex)
                        Log.d("NostrUtils", "Got full event from provider")
                    } else {
                        // Fallback: Column 0 often contains the result in some implementations
                        val col0 = cursor.getString(0)
                        if (col0 != null) {
                            if (col0.trim().startsWith("{")) {
                                result = col0
                            } else if (col0.length == 128) {
                                result = finalizeEvent(unsignedEventJson, col0)
                            }
                        }
                    }
                }
                cursor.close()
                
                // Ensure ID is correct if we got a full event
                if (result != null && result.trim().startsWith("{")) {
                    return fixEventId(result)
                }
                return result
            } else {
                Log.w("NostrUtils", "Content provider returned empty cursor")
            }
        } catch (e: Exception) {
            Log.e("NostrUtils", "Content Provider Sign Failed: ${e.message}")
        }
        return null
    }

    // Attempt to encrypt via Content Provider (Background Encryption)
    fun encryptViaContentProvider(context: android.content.Context, signerPackage: String, plainText: String, recipientHex: String, myPubkey: String): String? {
        val uri = android.net.Uri.parse("content://$signerPackage.SIGNER_PROVIDER/nip44_encrypt")
        try {
            Log.d("NostrUtils", "Attempting background encrypt via $uri")
            val cursor = context.contentResolver.query(
                uri,
                arrayOf(plainText),
                recipientHex,
                arrayOf(myPubkey),
                null
            )
            if (cursor != null && cursor.moveToFirst()) {
                val result = cursor.getString(0)
                cursor.close()
                Log.d("NostrUtils", "Got encrypted content from provider")
                return result
            } else {
                Log.w("NostrUtils", "Content provider (encrypt) returned empty cursor")
            }
        } catch (e: Exception) {
             Log.e("NostrUtils", "Content Provider Encrypt Failed: ${e.message}")
        }
        return null
    }

    // Fetch NIP-65 relays from a list of bootstrap relays
    fun fetchRelays(pubkey: String, bootstrapRelays: List<String>, callback: (List<String>) -> Unit) {
        val relays = mutableSetOf<String>()
        val client = OkHttpClient()
        var completed = 0
        
        if (bootstrapRelays.isEmpty()) {
            callback(emptyList())
            return
        }

        bootstrapRelays.forEach { url ->
            val request = Request.Builder().url(url).build()
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val filter = JSONObject()
                    filter.put("kinds", JSONArray().put(10002))
                    filter.put("authors", JSONArray().put(pubkey))
                    filter.put("limit", 1)

                    val req = JSONArray()
                    req.put("REQ")
                    req.put(UUID.randomUUID().toString())
                    req.put(filter)

                    webSocket.send(req.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val msg = JSONArray(text)
                        if (msg.getString(0) == "EVENT") {
                            val event = msg.getJSONObject(2)
                            val tags = event.getJSONArray("tags")
                            for (i in 0 until tags.length()) {
                                val tag = tags.getJSONArray(i)
                                if (tag.getString(0) == "r") {
                                    val relayUrl = tag.getString(1)
                                    val marker = if (tag.length() > 2) tag.getString(2) else ""
                                    // If marker is missing or "write", we use it
                                    if (marker == "" || marker == "write") {
                                        relays.add(relayUrl)
                                    }
                                }
                            }
                            webSocket.close(1000, "Found")
                        } else if (msg.getString(0) == "EOSE") {
                            webSocket.close(1000, "End of subscription")
                        }
                    } catch (e: Exception) {
                        Log.e("NostrUtils", "Error parsing message", e)
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    checkComplete()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.e("NostrUtils", "Relay fetch failed for $url", t)
                    checkComplete()
                }

                private fun checkComplete() {
                    completed++
                    if (completed == bootstrapRelays.size) {
                        callback(relays.toList())
                    }
                }
            }
            client.newWebSocket(request, listener)
        }
    }

    // Function to publish Signed JSON to multiple Relays
    fun publishToRelays(signedEventJson: String, relayUrls: List<String>, callback: (Int, Int, String) -> Unit) {
        val client = OkHttpClient()
        val urls = (relayUrls + DEFAULT_RELAY_URL).distinct()
        var totalProcessed = 0
        var successCount = 0
        val debugLog = StringBuilder()
        debugLog.append("Starting publish to ${urls.size} relays...\n")

        urls.forEach { url ->
            debugLog.append("Connecting to $url...\n")
            val request = Request.Builder().url(url).build()
            val listener = object : WebSocketListener() {
                private var wasSuccessful = false

                override fun onOpen(webSocket: WebSocket, response: Response) {
                    // Manually construct the EVENT message to avoid re-serializing the signed event JSON
                    // This ensures bit-perfect forwarding of what the signer produced.
                    val msg = "[\"EVENT\",$signedEventJson]"
                    webSocket.send(msg)
                    debugLog.append("[$url] Connection open, EVENT sent.\n")
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    debugLog.append("[$url] Received: $text\n")
                    try {
                        val msg = JSONArray(text)
                        if (msg.getString(0) == "OK") {
                            val success = msg.getBoolean(2)
                            val message = if (msg.length() > 3) msg.getString(3) else ""
                            wasSuccessful = success
                            debugLog.append("[$url] Publish ${if (success) "SUCCESS" else "FAILED"}: $message\n")
                            webSocket.close(1000, "OK received")
                        } else if (msg.getString(0) == "NOTICE") {
                             val message = if (msg.length() > 1) msg.getString(1) else ""
                             debugLog.append("[$url] NOTICE: $message\n")
                        }
                    } catch (e: Exception) {
                        debugLog.append("[$url] Error parsing response: ${e.message}\n")
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    debugLog.append("[$url] Closing: $code $reason\n")
                    handleCompletion(wasSuccessful)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    debugLog.append("[$url] Failure: ${t.message}\n")
                    handleCompletion(false)
                }

                private fun handleCompletion(success: Boolean) {
                    synchronized(this@NostrUtils) {
                        if (success) successCount++
                        totalProcessed++
                        if (totalProcessed == urls.size) {
                            debugLog.append("Publishing complete. Total successful: $successCount/$totalProcessed\n")
                            callback(successCount, urls.size, debugLog.toString())
                        }
                    }
                }
            }
            client.newWebSocket(request, listener)
        }
    }

    // Keep old function for compatibility or remove it if not used
    fun publishToRelay(signedEventJson: String, callback: (Boolean, String) -> Unit) {
        publishToRelays(signedEventJson, listOf(DEFAULT_RELAY_URL)) { success, total, logs ->
            callback(success > 0, "Published to $success/$total relays\n\n$logs")
        }
    }
}

// Extension function to convert ByteArray to Hex String
fun ByteArray.toHex(): String = Hex.encode(this)
