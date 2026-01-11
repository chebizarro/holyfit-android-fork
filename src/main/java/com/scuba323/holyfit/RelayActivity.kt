package com.scuba323.holyfit

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

class RelayActivity : AppCompatActivity() {

    private lateinit var etRelayUrl: EditText
    private lateinit var btnAddRelay: MaterialButton
    private lateinit var btnFetchNip65: MaterialButton
    private lateinit var btnResetDefault: MaterialButton
    private lateinit var recyclerRelays: RecyclerView
    private lateinit var adapter: RelayAdapter

    private val relays = mutableListOf<String>()
    
    // Fallback bootstrap relays to find user's NIP-65 list
    private val BOOTSTRAP_RELAYS = listOf(
        "wss://relay.damus.io",
        "wss://nos.lol",
        "wss://relay.primal.net",
        "wss://relay.nostr.band"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_relay)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.relayRoot)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Relays"

        etRelayUrl = findViewById(R.id.etRelayUrl)
        btnAddRelay = findViewById(R.id.btnAddRelay)
        btnFetchNip65 = findViewById(R.id.btnFetchNip65)
        btnResetDefault = findViewById(R.id.btnResetDefault)
        recyclerRelays = findViewById(R.id.recyclerRelays)

        loadRelays()

        adapter = RelayAdapter(relays) { position ->
            relays.removeAt(position)
            adapter.notifyItemRemoved(position)
            saveRelays()
        }
        
        recyclerRelays.layoutManager = LinearLayoutManager(this)
        recyclerRelays.adapter = adapter

        btnAddRelay.setOnClickListener {
            val url = etRelayUrl.text.toString().trim()
            if (url.isNotEmpty() && (url.startsWith("wss://") || url.startsWith("ws://"))) {
                if (!relays.contains(url)) {
                    relays.add(url)
                    adapter.notifyItemInserted(relays.size - 1)
                    saveRelays()
                    etRelayUrl.text.clear()
                } else {
                    Toast.makeText(this, "Relay already exists", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "Invalid WebSocket URL", Toast.LENGTH_SHORT).show()
            }
        }

        btnFetchNip65.setOnClickListener {
            fetchNip65()
        }

        btnResetDefault.setOnClickListener {
            relays.clear()
            adapter.notifyDataSetChanged()
            saveRelays()
            Toast.makeText(this, "Reset to default app relay", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun loadRelays() {
        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val relayString = prefs.getString("nostr_relays", "")
        relays.clear()
        if (!relayString.isNullOrEmpty()) {
            relays.addAll(relayString.split(","))
        }
    }

    private fun saveRelays() {
        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        if (relays.isEmpty()) {
            prefs.edit().remove("nostr_relays").apply()
        } else {
            prefs.edit().putString("nostr_relays", relays.joinToString(",")).apply()
        }
    }

    private fun fetchNip65() {
        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        val npub = prefs.getString("npub", null)
        
        if (npub == null) {
            Toast.makeText(this, "Please save your npub in Settings first", Toast.LENGTH_LONG).show()
            return
        }

        val userHexPubkey = try {
            val decoded = Bech32.decode(npub)
            val eightBitData = Bech32.fromWords(decoded.data)
            eightBitData.toHex()
        } catch (e: Exception) {
            null
        }

        if (userHexPubkey == null) {
             Toast.makeText(this, "Invalid npub", Toast.LENGTH_SHORT).show()
             return
        }

        Toast.makeText(this, "Fetching relays...", Toast.LENGTH_SHORT).show()
        btnFetchNip65.isEnabled = false

        NostrUtils.fetchRelays(userHexPubkey, BOOTSTRAP_RELAYS) { fetchedRelays ->
            runOnUiThread {
                btnFetchNip65.isEnabled = true
                if (fetchedRelays.isNotEmpty()) {
                    var addedCount = 0
                    fetchedRelays.forEach { url ->
                        if (!relays.contains(url)) {
                            relays.add(url)
                            addedCount++
                        }
                    }
                    if (addedCount > 0) {
                        adapter.notifyDataSetChanged()
                        saveRelays()
                        Toast.makeText(this, "Added $addedCount relays from NIP-65", Toast.LENGTH_SHORT).show()
                    } else {
                         Toast.makeText(this, "No new relays found", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(this, "No relays found for this user", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    class RelayAdapter(
        private val items: List<String>,
        private val onDelete: (Int) -> Unit
    ) : RecyclerView.Adapter<RelayAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvUrl: TextView = view.findViewById(R.id.tvRelayUrl)
            val btnDelete: ImageView = view.findViewById(R.id.btnDeleteRelay)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_relay, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.tvUrl.text = items[position]
            holder.btnDelete.setOnClickListener { onDelete(position) }
        }

        override fun getItemCount() = items.size
    }
}
