package app.mimic.vpn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.mimic.vpn.ui.MimicRoot
import app.mimic.vpn.ui.MimicViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MimicViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MimicRoot(viewModel = viewModel)
        }
        val container = (application as MimicApplication).container
        container.totsMaxBridge.attachHost(findViewById(android.R.id.content))
    }

    override fun onDestroy() {
        val container = (application as MimicApplication).container
        container.totsMaxBridge.detachHost()
        super.onDestroy()
    }
}
