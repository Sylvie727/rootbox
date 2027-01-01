package dev.rootbox.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxApp
import dev.rootbox.app.ui.theme.RootBoxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RootBoxTheme {
                val vm: MainViewModel = viewModel()
                RootBoxApp(viewModel = vm)
            }
        }
    }
}
