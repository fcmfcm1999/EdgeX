package com.fan.edgex.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.fan.edgex.config.FreezerBootstrap
import com.fan.edgex.config.ModuleActivationState
import com.fan.edgex.config.broadcastFullConfigSnapshot
import com.fan.edgex.config.syncRuntimeEnableFlagsFromConfiguredActions
import com.fan.edgex.service.UpdateCheckJobService
import com.fan.edgex.ui.compose.EdgeXApp
import com.fan.edgex.utils.LauncherIconController
import com.fan.edgex.utils.UpdateChecker
import com.fan.edgex.utils.UpdateNotificationManager

class MainActivity : AppCompatActivity() {

    private val pendingLaunchIntent = mutableStateOf<Intent?>(null)

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Whether granted or denied, Option 1 handles delivery automatically.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        syncRuntimeEnableFlagsFromConfiguredActions()
        ModuleActivationState.requestRefresh(this)
        broadcastFullConfigSnapshot()
        FreezerBootstrap.ensureMigrated(this)
        LauncherIconController.syncFromConfig(this)
        UpdateCheckJobService.syncSchedule(this)
        UpdateNotificationManager.cancelStaleAppNotification(this)
        requestNotificationPermissionOnceIfNeeded()
        pendingLaunchIntent.value = intent

        setContent {
            EdgeXApp(
                launchIntent = pendingLaunchIntent.value,
                onConsumeLaunchIntent = { pendingLaunchIntent.value = null },
                onRequestNotificationPermission = ::requestNotificationPermissionIfNeeded,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingLaunchIntent.value = intent
    }

    private fun requestNotificationPermissionOnceIfNeeded() {
        if (!UpdateChecker.isAutoCheckEnabled(this)) return
        if (UpdateChecker.hasAskedNotificationPermission(this)) return
        requestNotificationPermissionIfNeeded()
    }

    private fun requestNotificationPermissionIfNeeded() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return
        UpdateChecker.markNotificationPermissionAsked(this)
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
