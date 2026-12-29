package app.mimic.vpn

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import app.mimic.vpn.ui.MimicRoot
import app.mimic.vpn.ui.MimicViewModel
import app.mimic.vpn.ui.theme.MimicTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MimicViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MimicTheme {
                MimicRoot(viewModel = viewModel)
            }
        }
    }
}
