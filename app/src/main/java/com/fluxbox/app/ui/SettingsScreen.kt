@file:OptIn(ExperimentalMaterial3Api::class)

package com.fluxbox.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fluxbox.app.R
import com.fluxbox.app.data.ThemeMode
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(viewModel: MainViewModel, onRequestNotifications: () -> Unit, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            viewModel.update(settings.copy(treeUri = uri.toString()))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Heading(R.string.setting_folder)
            Text(
                settings.treeUri?.let { Uri.parse(it).lastPathSegment } ?: stringResource(R.string.folder_default),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row {
                TextButton(onClick = { folderPicker.launch(null) }) { Text(stringResource(R.string.choose_folder)) }
                if (settings.treeUri != null) {
                    TextButton(onClick = { viewModel.update(settings.copy(treeUri = null)) }) {
                        Text(stringResource(R.string.use_default))
                    }
                }
            }
            Divider()

            Heading(R.string.setting_speed)
            Text(stringResource(R.string.connections_value, settings.connections))
            Slider(
                value = settings.connections.toFloat(),
                onValueChange = { viewModel.update(settings.copy(connections = it.roundToInt())) },
                valueRange = 1f..16f,
                steps = 14,
            )
            Text(stringResource(R.string.parallel_value, settings.maxParallel))
            Slider(
                value = settings.maxParallel.toFloat(),
                onValueChange = { viewModel.update(settings.copy(maxParallel = it.roundToInt())) },
                valueRange = 1f..6f,
                steps = 4,
            )
            var limit by rememberSaveable { mutableStateOf<String?>(null) }
            OutlinedTextField(
                value = limit ?: settings.globalLimitKbps.takeIf { it > 0 }?.toString().orEmpty(),
                onValueChange = { text ->
                    val digits = text.filter(Char::isDigit).take(7)
                    limit = digits
                    viewModel.update(settings.copy(globalLimitKbps = digits.toIntOrNull() ?: 0))
                },
                label = { Text(stringResource(R.string.field_global_limit)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            Divider()

            Heading(R.string.setting_network)
            Toggle(R.string.only_wifi, settings.wifiOnly) { viewModel.update(settings.copy(wifiOnly = it)) }
            TextButton(onClick = onRequestNotifications) { Text(stringResource(R.string.allow_notifications)) }
            Divider()

            Heading(R.string.setting_theme)
            ThemeMode.entries.forEach { mode ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(settings.theme == mode, { viewModel.update(settings.copy(theme = mode)) })
                    Text(
                        stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.theme_system
                                ThemeMode.LIGHT -> R.string.theme_light
                                ThemeMode.DARK -> R.string.theme_dark
                            },
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun Heading(label: Int) {
    Text(stringResource(label), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 8.dp))
}

@Composable
private fun Divider() {
    Spacer(Modifier.height(16.dp))
    HorizontalDivider()
    Spacer(Modifier.height(16.dp))
}
