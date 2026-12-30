package com.netprobe.usb

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.netprobe.usb.ui.NetProbeScreen
import com.netprobe.usb.ui.NetProbeViewModel
import com.netprobe.usb.ui.theme.NetProbeTheme

class MainActivity : ComponentActivity() {

    private val viewModel: NetProbeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NetProbeTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                NetProbeScreen(
                    state = uiState,
                    onRefresh = viewModel::refreshAll,
                    onRunFullTest = viewModel::runFullNetworkTest,
                    onStartCapture = viewModel::startDiscoveryCapture,
                    onStopCapture = viewModel::stopDiscoveryCapture,
                    onPingGateway = viewModel::pingGateway,
                    onPingInternet = viewModel::pingInternet,
                    onTargetChanged = viewModel::updateInternetTarget,
                    onSelectUsbNic = viewModel::selectUsbNic,
                    onLoadSample = viewModel::loadSampleDiscoveryFrames,
                    onClear = viewModel::clearResults,
                    onBuildReport = viewModel::buildShareReport,
                    onShareReport = ::shareTextReport
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        viewModel.refreshAll()
    }

    private fun shareTextReport(report: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "NetProbe USB Network Report")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        startActivity(Intent.createChooser(shareIntent, "Share Network Report"))
    }
}
