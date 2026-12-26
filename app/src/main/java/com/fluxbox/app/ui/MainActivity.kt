package com.fluxbox.app.ui

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxbox.app.core.Links
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handle(intent)
            requestNotifications()
        }
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            var showSettings by rememberSaveable { mutableStateOf(false) }
            FluxboxTheme(settings.theme) {
                if (showSettings) {
                    SettingsScreen(viewModel, ::requestNotifications) { showSettings = false }
                } else {
                    HomeScreen(viewModel) { showSettings = true }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.resumeQueueIfNeeded()
    }

    /** Android 10+ hanya mengizinkan baca clipboard saat jendela punya fokus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val clipboard = getSystemService(ClipboardManager::class.java)
        val description = clipboard.primaryClipDescription ?: return
        if (!description.hasMimeType("text/*") && !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)) return
        val text = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        Links.firstUrl(text)?.let(viewModel::offerClipboard)
    }

    /** Tautan dari luar hanya mengisi formulir. Unduhan tidak pernah mulai tanpa konfirmasi. */
    private fun handle(intent: Intent) {
        val data = intent.data
        when {
            intent.action == Intent.ACTION_SEND ->
                Links.firstUrl(intent.getStringExtra(Intent.EXTRA_TEXT))?.let(viewModel::openAdd)
            intent.action == ACTION_ADD -> viewModel.openAdd()
            data?.scheme == "fluxbox" -> Links.firstUrl(data.getQueryParameter("url"))?.let(viewModel::openAdd)
            intent.action == Intent.ACTION_VIEW -> Links.firstUrl(intent.dataString)?.let(viewModel::openAdd)
        }
    }

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val ACTION_ADD = "com.fluxbox.app.ADD_URL"
    }
}
