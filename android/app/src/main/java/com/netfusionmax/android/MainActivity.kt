package com.netfusionmax.android

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.netfusionmax.android.ui.NetFusionApp
import com.netfusionmax.android.ui.NetFusionViewModel
import com.netfusionmax.android.ui.theme.NetFusionMaxTheme

class MainActivity : ComponentActivity() {

    private val viewModel: NetFusionViewModel by viewModels()

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.startVpnEngine()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            NetFusionMaxTheme {
                NetFusionApp(
                    viewModel = viewModel,
                    onRequestStartVpn = { authorizeAndStartVpn() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshQuotaOnly()
    }

    private fun authorizeAndStartVpn() {
        val intent: Intent? = VpnService.prepare(this)
        if (intent != null) {
            vpnPermissionLauncher.launch(intent)
        } else {
            viewModel.startVpnEngine()
        }
    }
}
