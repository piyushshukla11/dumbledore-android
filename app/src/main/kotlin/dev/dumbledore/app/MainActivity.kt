package dev.dumbledore.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import dev.dumbledore.app.ui.DumbledoreRoot

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val askForNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* the user decides; the worker checks */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleLink(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                DumbledoreRoot(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent?) {
        // Another app can send us a dumbledore:// link. It only fills in the confirmation
        // screen; nothing is paired until the user reads it and agrees.
        if (intent?.action == Intent.ACTION_VIEW) intent.data?.toString()?.let(viewModel::onLink)
    }
}
