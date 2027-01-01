package app.absentmotion.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.library.AppSettings
import app.absentmotion.mcp.McpHost
import app.absentmotion.mcp.McpRelay
import app.absentmotion.platform.startMcpHost
import app.absentmotion.platform.stopMcpHost
import app.absentmotion.ui.theme.Am
@Composable
internal fun McpMobileRows(settings: AppSettings) {
    val context = LocalContext.current
    @Suppress("DEPRECATION") val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf("") }
    LaunchedEffect(copied) { if (copied.isNotEmpty()) { kotlinx.coroutines.delay(2000); copied = "" } }
    SwitchRow(stringResource(R.string.desk_mcp_switch), settings.mcpEnabled, enabled = true) { on ->
        settings.mcpEnabled = on
        if (on) startMcpHost(context) else stopMcpHost(context)
    }
    Column(Modifier.padding(horizontal = 15.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.mcp_mobile_note), color = Am.HomeMid, fontSize = 12.sp, lineHeight = 16.sp)
        if (!settings.mcpEnabled) {
            Text(stringResource(R.string.mcp_off), color = Am.HomeMid, fontSize = 12.sp)
            return@Column
        }
        val error = McpHost.error
        when {
            error != null -> Text(stringResource(R.string.mcp_error, error), color = Am.Accent, fontSize = 12.sp)
            McpHost.listening -> {
                Text(stringResource(R.string.mcp_running, McpHost.port), color = Am.HomeInk, fontSize = 13.sp)
                val url = McpHost.urls(context).firstOrNull().orEmpty()
                Text(stringResource(R.string.mcp_address), color = Am.HomeMid, fontSize = 12.sp)
                Text(url, color = Am.HomeInk, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogPill(stringResource(if (copied == "url") R.string.desk_mcp_copied else R.string.mcp_copy_url), primary = false) { clipboard.setText(AnnotatedString(url)); copied = "url" }
                    DialogPill(stringResource(if (copied == "json") R.string.desk_mcp_copied else R.string.mcp_copy_json), primary = false) { clipboard.setText(AnnotatedString(McpHost.jsonSetup(url))); copied = "json" }
                }
            }
            else -> Text(stringResource(R.string.mcp_starting), color = Am.HomeMid, fontSize = 12.sp)
        }
        ActionRow(stringResource(R.string.mcp_new_token), chevron = false) {
            settings.regenerateMcpToken()
            startMcpHost(context)
        }
        Divider(10.dp)
        SwitchRow(stringResource(R.string.mcp_relay_switch), settings.mcpRelayEnabled, enabled = true) { on ->
            settings.mcpRelayEnabled = on
            startMcpHost(context)
        }
        Text(stringResource(R.string.mcp_relay_note), color = Am.HomeMid, fontSize = 12.sp, lineHeight = 16.sp)
        if (settings.mcpRelayEnabled) {
            var urlText by remember { mutableStateOf(settings.mcpRelayUrl) }
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it; settings.mcpRelayUrl = it },
                label = { Text(stringResource(R.string.mcp_relay_url)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { startMcpHost(context) }),
            )
            val relayAddress = if (settings.mcpRelayUrl.isBlank()) "" else McpHost.relayUrl(settings.mcpRelayUrl)
            if (relayAddress.isNotEmpty()) {
                Text(stringResource(R.string.mcp_relay_address), color = Am.HomeMid, fontSize = 12.sp)
                Text(relayAddress, color = Am.HomeInk, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                DialogPill(stringResource(if (copied == "relay") R.string.desk_mcp_copied else R.string.mcp_copy_url), primary = false) { clipboard.setText(AnnotatedString(relayAddress)); copied = "relay" }
            }
            McpRelay.error?.let { Text(stringResource(R.string.mcp_error, it), color = Am.Accent, fontSize = 12.sp) }
        }
    }
}
