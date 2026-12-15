package com.yan.familychat

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE) }
    var chatColor by remember { mutableStateOf(prefs.getString("chat_color", "teal") ?: "teal") }
    var language by remember { mutableStateOf(prefs.getString("language", "my") ?: "my") }
    var notifications by remember { mutableStateOf(prefs.getBoolean("notifications", true)) }
    var callVibration by remember { mutableStateOf(prefs.getBoolean("call_vibration", true)) }
    var callCameraDefault by remember { mutableStateOf(prefs.getBoolean("camera_default", false)) }

    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        SettingsGroup("Appearance") {
            SettingsSwitch("Dark mode", "Use a darker app appearance", darkMode, onDarkModeChange)
            HorizontalDivider()
            Text("Chat bubble color", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("teal" to "Teal", "blue" to "Blue", "purple" to "Purple", "orange" to "Orange").forEach { (key, label) ->
                    FilterChip(
                        selected = chatColor == key,
                        onClick = {
                            chatColor = key
                            prefs.edit().putString("chat_color", key).apply()
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
        SettingsGroup("Language") {
            listOf("my" to "မြန်မာ", "en" to "English").forEach { (key, label) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = language == key, onClick = {
                        language = key
                        prefs.edit().putString("language", key).apply()
                    })
                    Text(label)
                }
            }
            Text("Language preference is saved. Some screens may remain in English until translation is completed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup("Notifications") {
            SettingsSwitch("Notifications", "Allow incoming call alerts", notifications) {
                notifications = it
                prefs.edit().putBoolean("notifications", it).apply()
            }
            SettingsSwitch("Call vibration", "Vibrate for incoming call alerts", callVibration) {
                callVibration = it
                prefs.edit().putBoolean("call_vibration", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
        }
        SettingsGroup("Calls") {
            SettingsSwitch("Open video calls with camera", "Start video calls with camera enabled", callCameraDefault) {
                callCameraDefault = it
                prefs.edit().putBoolean("camera_default", it).apply()
            }
            Text("Voice and video calls use LiveKit. Microphone and camera permissions are requested when needed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup("Privacy & account") {
            Text("Chats are private to their members. Removing a chat hides it from your chat list only; it does not delete the other member's history.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
