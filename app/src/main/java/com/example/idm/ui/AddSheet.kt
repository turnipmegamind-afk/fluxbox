@file:OptIn(ExperimentalMaterial3Api::class)

package com.example.idm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.idm.R
import com.example.idm.core.Links
import kotlin.math.roundToInt

@Composable
fun AddSheet(draft: AddDraft, onChange: (AddDraft?) -> Unit, onSubmit: () -> Unit) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    val url = draft.url.trim()
    val validUrl = Links.firstUrl(url) != null && url.none { it.isWhitespace() }
    val hash = draft.sha256.trim()
    val validHash = hash.isEmpty() || (hash.length == 64 && hash.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' })

    ModalBottomSheet(
        onDismissRequest = { onChange(null) },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).imePadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.add_link), style = MaterialTheme.typography.titleMedium)
            Field(draft.url, R.string.field_url, KeyboardType.Uri) { onChange(draft.copy(url = it)) }
            Field(draft.fileName, R.string.field_name) { onChange(draft.copy(fileName = it)) }
            Text(stringResource(R.string.connections_value, draft.connections))
            Slider(
                value = draft.connections.toFloat(),
                onValueChange = { onChange(draft.copy(connections = it.roundToInt())) },
                valueRange = 1f..16f,
                steps = 14,
            )
            TextButton(onClick = { advanced = !advanced }) {
                Text(stringResource(if (advanced) R.string.fewer_options else R.string.more_options))
            }
            if (advanced) {
                Field(draft.limit, R.string.field_limit, KeyboardType.Number) {
                    onChange(draft.copy(limit = it.filter(Char::isDigit).take(7)))
                }
                Field(draft.delayMinutes, R.string.field_delay, KeyboardType.Number) {
                    onChange(draft.copy(delayMinutes = it.filter(Char::isDigit).take(5)))
                }
                Toggle(R.string.only_wifi, draft.wifi) { onChange(draft.copy(wifi = it)) }
                Toggle(R.string.only_charging, draft.charging) { onChange(draft.copy(charging = it)) }
                Field(draft.userAgent, R.string.field_user_agent) { onChange(draft.copy(userAgent = it)) }
                Field(draft.referer, R.string.field_referer, KeyboardType.Uri) { onChange(draft.copy(referer = it)) }
                Field(draft.cookie, R.string.field_cookie) { onChange(draft.copy(cookie = it)) }
                Field(draft.sha256, R.string.field_sha256) { onChange(draft.copy(sha256 = it)) }
                if (!validHash) Text(stringResource(R.string.error_sha_format), color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = onSubmit,
                enabled = validUrl && validHash,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val scheduled = draft.charging || (draft.delayMinutes.toIntOrNull() ?: 0) > 0
                Text(stringResource(if (scheduled) R.string.schedule else R.string.download))
            }
        }
    }
}

@Composable
private fun Field(value: String, label: Int, keyboard: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun Toggle(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onChange)
    }
}
