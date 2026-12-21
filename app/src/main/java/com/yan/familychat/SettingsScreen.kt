package com.yan.familychat

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Outgoing-bubble colors for a stored "chat_color" key, as (background, text).
 * Shared with the chat screen so the settings preview always matches reality.
 * Unknown/legacy keys fall back to the navy identity color.
 */
internal fun chatBubbleColors(key: String, darkMode: Boolean): Pair<Color, Color> = when (key) {
    "gold" -> if (darkMode) Color(0xFFD9A62E) to Color(0xFF1C2733)
    else Color(0xFFE3B341) to Color(0xFF17324D)
    "teal" -> if (darkMode) Color(0xFF174E49) to Color(0xFFE6F4F1)
    else Color(0xFFDDF4F0) to Color(0xFF173B38)
    "blue" -> if (darkMode) Color(0xFF1D3D60) to Color(0xFFE4EEFA)
    else Color(0xFFDCEBFF) to Color(0xFF17324D)
    "purple" -> if (darkMode) Color(0xFF42305B) to Color(0xFFF0E8FA)
    else Color(0xFFEBDDFF) to Color(0xFF35224D)
    "orange" -> if (darkMode) Color(0xFF5B3A1D) to Color(0xFFFBEEDD)
    else Color(0xFFFFE7D2) to Color(0xFF4D2E12)
    else -> if (darkMode) Color(0xFF2C537A) to Color(0xFFEAF2FA)
    else Color(0xFF17324D) to Color(0xFFFFFFFF)
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(darkMode: Boolean, onDarkModeChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE) }
    var chatColor by remember { mutableStateOf(prefs.getString("chat_color", "navy") ?: "navy") }
    // "notifications" now means message notifications only; incoming-call
    // ringing has its own switch so muting messages can never silence calls.
    var messageNotifications by remember { mutableStateOf(prefs.getBoolean("notifications", true)) }
    var callNotifications by remember { mutableStateOf(prefs.getBoolean("call_notifications", true)) }
    var callSound by remember { mutableStateOf(prefs.getBoolean("call_sound", true)) }
    var messageSound by remember { mutableStateOf(prefs.getBoolean("message_sound", true)) }
    var sendSound by remember { mutableStateOf(prefs.getBoolean("send_sound", true)) }
    var callVibration by remember { mutableStateOf(prefs.getBoolean("call_vibration", true)) }
    var messageVibration by remember { mutableStateOf(prefs.getBoolean("message_vibration", true)) }
    // Video calls start with the camera on unless the user turned this off.
    var callCameraDefault by remember { mutableStateOf(prefs.getBoolean("camera_default", true)) }

    // Re-check the system notification permission whenever the user returns
    // from Android settings so the recovery banner clears itself.
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    val notificationsDenied = remember(resumeTick) {
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
    }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            "ဆက်တင်များ",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
        if (notificationsDenied) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Notification များ ပိတ်ထားပါသည်",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Android Settings တွင် Family Chat အတွက် Notification ခွင့်ပြုမှ ဖုန်းခေါ်ဆိုမှုနှင့် message အကြောင်းကြားချက်များ ရရှိပါမည်။",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Button(
                        onClick = {
                            val intent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Notification Settings ဖွင့်ရန်") }
                }
            }
        }

        SettingsGroup("အသွင်အပြင်") {
            SettingsSwitch("အမှောင်မုဒ်", "App ကို အမှောင်အရောင်ဖြင့် ပြသရန်", darkMode, onDarkModeChange)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "ကိုယ်ပို့ message အရောင်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(
                    "navy" to "နက်ပြာ", "gold" to "ရွှေ", "teal" to "စိမ်း",
                    "blue" to "အပြာ", "purple" to "ခရမ်း", "orange" to "လိမ္မော်"
                ).forEach { (key, label) ->
                    val (bubbleBg, bubbleFg) = chatBubbleColors(key, darkMode)
                    val selected = chatColor == key
                    Box(
                        modifier = Modifier.size(48.dp)
                            .clip(CircleShape)
                            .background(bubbleBg)
                            .then(
                                if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.secondary, CircleShape)
                                else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            )
                            .clickable {
                                chatColor = key
                                prefs.edit().putString("chat_color", key).apply()
                            }
                            .semantics { contentDescription = "message အရောင် $label" },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = bubbleFg)
                        }
                    }
                }
            }
            // Live preview in the chosen color, exactly as it will appear.
            val (previewBg, previewFg) = chatBubbleColors(chatColor, darkMode)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    color = previewBg,
                    shape = RoundedCornerShape(
                        topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 4.dp
                    )
                ) {
                    Text(
                        "မင်္ဂလာပါ 🙏",
                        color = previewFg,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }

        SettingsGroup("အကြောင်းကြားချက်များ") {
            SettingsSwitch(
                "Message အကြောင်းကြားချက်",
                "message အသစ်ရောက်လျှင် အကြောင်းကြားရန်",
                messageNotifications
            ) {
                messageNotifications = it
                prefs.edit().putBoolean("notifications", it).apply()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSwitch(
                "ဖုန်းခေါ်ဆိုမှု မြည်ရန်",
                "ပိတ်ထားလျှင် ဖုန်းခေါ်ဆိုမှု ရောက်လာသော်လည်း မမြည်ပါ",
                callNotifications
            ) {
                callNotifications = it
                prefs.edit().putBoolean("call_notifications", it).apply()
            }
            Text(
                "အသံနှင့် တုန်ခါမှု ရွေးချယ်ချက်များ။ Android ၏ silent mode သည်လည်း အသံများကို သက်ရောက်နိုင်ပါသည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SettingsSwitch("ခေါ်ဆိုမှု အသံ", "ဖုန်း/Video ခေါ်ဆိုမှု ရောက်လာလျှင် အသံမြည်ရန်", callSound) {
                callSound = it; prefs.edit().putBoolean("call_sound", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch("Message အသံ", "message အကြောင်းကြားချက်အတွက် အသံမြည်ရန်", messageSound) {
                messageSound = it; prefs.edit().putBoolean("message_sound", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
            SettingsSwitch("ပို့ပြီး အသံ", "message ပို့ပြီးလျှင် အသံတိုလေး မြည်ရန်", sendSound) {
                sendSound = it; prefs.edit().putBoolean("send_sound", it).apply()
            }
            SettingsSwitch("ခေါ်ဆိုမှု တုန်ခါမှု", "ဖုန်းခေါ်ဆိုမှုအတွက် တုန်ခါရန်", callVibration) {
                callVibration = it; prefs.edit().putBoolean("call_vibration", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch("Message တုန်ခါမှု", "message အကြောင်းကြားချက်အတွက် တုန်ခါရန်", messageVibration) {
                messageVibration = it; prefs.edit().putBoolean("message_vibration", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
            Text(
                "Ringtone နှင့် notification အသံ အတိအကျကို Android notification settings တွင် ရွေးချယ်နိုင်ပါသည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = {
                    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                    } else {
                        Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    }
                    runCatching { context.startActivity(intent) }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Android အသံ Settings ဖွင့်ရန်") }
        }

        SettingsGroup("ဖုန်းခေါ်ဆိုမှုများ") {
            SettingsSwitch(
                "Video call ကို ကင်မရာဖွင့်ပြီး စရန်",
                "Video call စတင်ချိန် ကင်မရာကို အလိုအလျောက် ဖွင့်ထားရန်",
                callCameraDefault
            ) {
                callCameraDefault = it
                prefs.edit().putBoolean("camera_default", it).apply()
            }
            Text(
                "Microphone နှင့် Camera ခွင့်ပြုချက်များကို လိုအပ်ချိန်မှသာ တောင်းခံပါမည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsGroup("ကိုယ်ရေးလုံခြုံမှု") {
            Text(
                "Chat များကို အဖွဲ့ဝင်များသာ မြင်နိုင်ပါသည်။ Chat တစ်ခုကို ဖျောက်ထားခြင်းသည် သင့်စာရင်းထဲမှသာ ဖျောက်ခြင်းဖြစ်ပြီး တစ်ဖက်လူ၏ မှတ်တမ်းကို မဖျက်ပါ။ message အသစ်ရောက်လာလျှင် ထို Chat ပြန်ပေါ်လာပါမည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            if (versionName.isNotBlank()) "Family Chat · ဗားရှင်း $versionName" else "Family Chat",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    // Whole row is the tap target (min 56dp), not just the switch itself.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
