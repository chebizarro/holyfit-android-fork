package com.scuba323.holyfit

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.button.MaterialButton

class OnboardingActivity : AppCompatActivity() {

    private lateinit var viewPager: ViewPager2
    private lateinit var btnNext: MaterialButton

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        updatePermissionsUI()
    }

    private val requestActivityPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        updatePermissionsUI()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_onboarding)

        viewPager = findViewById(R.id.viewPagerOnboarding)
        btnNext = findViewById(R.id.btnOnboardingNext)

        val adapter = OnboardingAdapter()
        viewPager.adapter = adapter

        viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                super.onPageSelected(position)
                updateNextButtonState()
            }
        })

        btnNext.setOnClickListener {
            if (viewPager.currentItem < 2) {
                viewPager.currentItem = viewPager.currentItem + 1
            } else {
                completeOnboarding()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionsUI()
    }

    private fun updateNextButtonState() {
        val position = viewPager.currentItem
        if (position == 2) {
            btnNext.text = "Finish"
            btnNext.isEnabled = areAllPermissionsGranted()
        } else {
            btnNext.text = "Next"
            btnNext.isEnabled = true
        }
    }

    private fun areAllPermissionsGranted(): Boolean {
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true

        val battery = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(packageName)
        } else true

        val overlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else true
        
        val activity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        } else true

        return notifications && battery && overlay && activity
    }

    private fun updatePermissionsUI() {
        if (viewPager.currentItem == 2) {
            val adapter = viewPager.adapter as? OnboardingAdapter
            adapter?.updateUI()
        }
        updateNextButtonState()
    }

    private fun completeOnboarding() {
        val prefs = getSharedPreferences("StepMonitorPrefs", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("onboarding_completed", true).apply()
        
        val intent = Intent(this, MainActivity::class.java)
        startActivity(intent)
        finish()
    }

    inner class OnboardingAdapter : RecyclerView.Adapter<OnboardingAdapter.OnboardingViewHolder>() {
        private var currentHolder: OnboardingViewHolder? = null

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): OnboardingViewHolder {
            val layout = when (viewType) {
                0 -> R.layout.item_onboarding_page1
                1 -> R.layout.item_onboarding_page2
                2 -> R.layout.item_onboarding_page3
                else -> R.layout.item_onboarding_page1
            }
            val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
            return OnboardingViewHolder(view, viewType)
        }

        override fun onBindViewHolder(holder: OnboardingViewHolder, position: Int) {
            if (position == 2) {
                currentHolder = holder
                updateUI()
                
                holder.itemView.findViewById<MaterialButton>(R.id.btnPermissionNotifications).setOnClickListener {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        Toast.makeText(this@OnboardingActivity, "Permission already granted or not needed", Toast.LENGTH_SHORT).show()
                    }
                }

                holder.itemView.findViewById<MaterialButton>(R.id.btnPermissionBattery).setOnClickListener {
                    requestIgnoreBatteryOptimizations()
                }

                holder.itemView.findViewById<MaterialButton>(R.id.btnPermissionOverlay).setOnClickListener {
                    requestOverlayPermission()
                }
                
                holder.itemView.findViewById<MaterialButton>(R.id.btnPermissionActivity).setOnClickListener {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        requestActivityPermissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                    } else {
                         Toast.makeText(this@OnboardingActivity, "Permission already granted or not needed", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        fun updateUI() {
            currentHolder?.let { holder ->
                if (holder.viewType == 2) {
                    val statusNotif = holder.itemView.findViewById<TextView>(R.id.statusNotifications)
                    val statusBattery = holder.itemView.findViewById<TextView>(R.id.statusBattery)
                    val statusOverlay = holder.itemView.findViewById<TextView>(R.id.statusOverlay)
                    val statusActivity = holder.itemView.findViewById<TextView>(R.id.statusActivity)

                    val isNotifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ContextCompat.checkSelfPermission(this@OnboardingActivity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                    } else true

                    val isBatteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
                    } else true

                    val isOverlayGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        Settings.canDrawOverlays(this@OnboardingActivity)
                    } else true
                    
                    val isActivityGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContextCompat.checkSelfPermission(this@OnboardingActivity, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
                    } else true

                    statusNotif.text = if (isNotifGranted) "Status: Granted" else "Status: Pending"
                    statusBattery.text = if (isBatteryIgnored) "Status: Granted" else "Status: Pending"
                    statusOverlay.text = if (isOverlayGranted) "Status: Granted" else "Status: Pending"
                    statusActivity.text = if (isActivityGranted) "Status: Granted" else "Status: Pending"

                    // Visual feedback
                    statusNotif.setTextColor(if (isNotifGranted) 0xFF4CAF50.toInt() else 0xFFF44336.toInt())
                    statusBattery.setTextColor(if (isBatteryIgnored) 0xFF4CAF50.toInt() else 0xFFF44336.toInt())
                    statusOverlay.setTextColor(if (isOverlayGranted) 0xFF4CAF50.toInt() else 0xFFF44336.toInt())
                    statusActivity.setTextColor(if (isActivityGranted) 0xFF4CAF50.toInt() else 0xFFF44336.toInt())
                }
            }
        }

        override fun getItemViewType(position: Int): Int = position

        override fun getItemCount(): Int = 3

        inner class OnboardingViewHolder(itemView: View, val viewType: Int) : RecyclerView.ViewHolder(itemView)
    }

    private fun requestIgnoreBatteryOptimizations() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent()
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                intent.action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                intent.data = Uri.parse("package:$packageName")
                startActivity(intent)
            } else {
                Toast.makeText(this, "Battery optimizations already ignored", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Overlay permission already granted", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
