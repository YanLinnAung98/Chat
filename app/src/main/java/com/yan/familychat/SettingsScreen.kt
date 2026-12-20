package com.yan.familychat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE) }
    var chatColor by remember { mutableStateOf(prefs.getString("chat_color", "teal") ?: "teal") }
    var language by remember { mutableStateOf(prefs.getString("language", "my") ?: "my") }
    var notifications by remember { mutableStateOf(prefs.getBoolean("notifications", true)) }
    var callSound by remember { mutableStateOf(prefs.getBoolean("call_sound", true)) }
    var messageSound by remember { mutableStateOf(prefs.getBoolean("message_sound", true)) }
    var sendSound by remember { mutableStateOf(prefs.getBoolean("send_sound", true)) }
    var callVibration by remember { mutableStateOf(prefs.getBoolean("call_vibration", true)) }
    var messageVibration by remember { mutableStateOf(prefs.getBoolean("message_vibration", true)) }
    var callCameraDefault by remember { mutableStateOf(prefs.getBoolean("camera_default", false)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        SettingsGroup("Appearance") {
            SettingsSwitch("Dark mode", "Use a darker app appearance", darkMode, onDarkModeChange)
            HorizontalDivider()
            Text("Chat bubble color", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("teal" to "Teal", "blue" to "Blue", "purple" to "Purple", "orange" to "Orange").forEach { (key, label) ->
                    FilterChip(selected = chatColor == key, onClick = {
                        chatColor = key; prefs.edit().putString("chat_color", key).apply()
                    }, label = { Text(label) })
                }
            }
        }
        SettingsGroup("Sounds & vibration") {
            SettingsSwitch("Notifications", "Allow incoming call and message alerts", notifications) {
                notifications = it; prefs.edit().putBoolean("notifications", it).apply()
            }
            Text("Control sounds played by Family Chat. Android notification and silent-mode settings may also affect alerts.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsSwitch("Incoming call sound", "Play a sound when a voice or video call arrives", callSound) {
                callSound = it; prefs.edit().putBoolean("call_sound", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch("Message notification sound", "Play a sound for incoming message alerts", messageSound) {
                messageSound = it; prefs.edit().putBoolean("message_sound", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
            SettingsSwitch("Message sent sound", "Play a short sound after your message is sent", sendSound) {
                sendSound = it; prefs.edit().putBoolean("send_sound", it).apply()
            }
            SettingsSwitch("Call vibration", "Vibrate for incoming calls", callVibration) {
                callVibration = it; prefs.edit().putBoolean("call_vibration", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch("Message vibration", "Vibrate for incoming message alerts", messageVibration) {
                messageVibration = it; prefs.edit().putBoolean("message_vibration", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
            Text("Choose the exact ringtone and notification tone from Android's notification settings.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                } else {
                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                }
                context.startActivity(intent)
            }, modifier = Modifier.fillMaxWidth()) { Text("Open Android sound settings") }
        }
        SettingsGroup("Language") {
            listOf("my" to "မြန်မာ", "en" to "English").forEach { (key, label) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected = language == key, onClick = {
                        language = key; prefs.edit().putString("language", key).apply()
                    })
                    Text(label)
                }
            }
            Text("Language preference is saved. Some screens may remain in English until translation is completed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup("Calls") {
            SettingsSwitch("Open video calls with camera", "Start video calls with camera enabled", callCameraDefault) {
                callCameraDefault = it; prefs.edit().putBoolean("camera_default", it).apply()
            }
            Text("Voice and video calls use LiveKit. Microphone and camera permissions are requested when needed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsGroup("Privacy & account") {
            Text("Chats are private to their members. Removing a chat hides it from your chat list only; it does not delete the other member's history.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium); content()
        }
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}