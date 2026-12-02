package com.dshpet.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.dshpet.R
import com.dshpet.service.PetService

/**
 * Launcher screen. Its only jobs are: walk the user through the two permissions
 * the overlay cannot work without, and start/stop the pet service.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun buildUi(): ScrollView {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.main_intro)
            textSize = 14f
            setPadding(0, pad / 2, 0, pad)
        })

        status = TextView(this).apply {
            textSize = 13f
            setPadding(0, 0, 0, pad)
        }
        root.addView(status)

        root.addView(button(getString(R.string.perm_overlay)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"),
                ),
            )
        })
        root.addView(button(getString(R.string.perm_notification)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
            }
        })
        root.addView(button(getString(R.string.perm_battery)) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                @Suppress("BatteryLife")
                startActivity(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName"),
                    ),
                )
            }
        })

        root.addView(button(getString(R.string.action_start)) {
            if (Settings.canDrawOverlays(this)) PetService.start(this) else requestOverlay()
        })
        root.addView(button(getString(R.string.action_stop)) { PetService.stop(this) })
        root.addView(button(getString(R.string.action_settings)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })

        return ScrollView(this).apply { addView(root) }
    }

    private fun button(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            setOnClickListener { onClick() }
        }

    private fun requestOverlay() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
        )
    }

    private fun refreshStatus() {
        val overlay = if (Settings.canDrawOverlays(this)) "✔" else "✘"
        val notif = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) "✔" else "✘"
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        val battery = if (pm.isIgnoringBatteryOptimizations(packageName)) "✔" else "✘"
        status.text = getString(R.string.main_status, overlay, notif, battery)
    }
}
