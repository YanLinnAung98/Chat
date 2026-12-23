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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Outgoing-bubble colors for a stored "chat_color" key, as (background, text).
 * Shared with the chat screen so the settings preview always matches reality.
 * The default ("navy" key, kept for stored preferences) is the mockup
 * accent #2563EB; unknown/legacy keys fall back to it too.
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
    else -> if (darkMode) Color(0xFF3B82F6) to Color(0xFFFFFFFF)
    else Color(0xFF2563EB) to Color(0xFFFFFFFF)
}

/**
 * Gradient for my message bubbles (Task 6). The default blue runs
 * #3B82F6 -> #2563EB -> #1D4ED8 (mockup accent in the middle, white
 * text stays readable on every stop); dark mode deepens it. Other
 * chosen colors keep their hue: the gradient is the same color
 * lightened toward the top-left and deepened toward the bottom-right,
 * so the existing color setting still means what it meant.
 */
internal fun chatBubbleGradient(key: String, darkMode: Boolean): Brush {
    if (key !in listOf("gold", "teal", "blue", "purple", "orange")) {
        return Brush.linearGradient(
            if (darkMode) listOf(
                Color(0xFF2563EB), Color(0xFF1D4ED8), Color(0xFF1E40AF)
            ) else listOf(
                Color(0xFF3B82F6), Color(0xFF2563EB), Color(0xFF1D4ED8)
            )
        )
    }
    val base = chatBubbleColors(key, darkMode).first
    return Brush.linearGradient(
        listOf(
            lerp(base, Color.White, 0.22f),
            base,
            lerp(base, Color.Black, 0.16f)
        )
    )
}

/** Quick-emoji choices for the empty-composer send button (Task 6). */
internal val QuickEmojiChoices = listOf("👍", "❤️", "😂", "😮", "🙏", "🎉")

/** Chat message text size in sp for a stored "message_font_size" key. */
internal fun messageFontSizeSp(key: String): Float = when (key) {
    "small" -> 14f
    "large" -> 18.5f
    else -> 16f
}

private fun directorySize(file: File?): Long {
    if (file == null || !file.exists()) return 0L
    if (file.isFile) return file.length()
    return file.listFiles()?.sumOf { directorySize(it) } ?: 0L
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 0 -> "…"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    darkMode: Boolean,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    appStyle: String = "classic",
    onAppStyleChange: (String) -> Unit = {},
    // Own presence state (v0.7.2): hidden via the Profile toggle, or
    // unavailable because Firestore denied presence read/write (rules
    // not published). Shown live in the privacy group below.
    ownPresenceHidden: Boolean = false,
    presenceDenied: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("family_chat_settings", Context.MODE_PRIVATE) }
    var chatColor by remember { mutableStateOf(prefs.getString("chat_color", "navy") ?: "navy") }
    var messageFontSize by remember {
        mutableStateOf(prefs.getString("message_font_size", "normal") ?: "normal")
    }
    // "notifications" now means message notifications only; incoming-call
    // ringing has its own switch so muting messages can never silence calls.
    var messageNotifications by remember { mutableStateOf(prefs.getBoolean("notifications", true)) }
    var callNotifications by remember { mutableStateOf(prefs.getBoolean("call_notifications", true)) }
    var notificationPreview by remember {
        mutableStateOf(prefs.getBoolean("notification_preview", true))
    }
    var callSound by remember { mutableStateOf(prefs.getBoolean("call_sound", true)) }
    var messageSound by remember { mutableStateOf(prefs.getBoolean("message_sound", true)) }
    var sendSound by remember { mutableStateOf(prefs.getBoolean("send_sound", true)) }
    var inAppSounds by remember { mutableStateOf(prefs.getBoolean("in_app_sounds", true)) }
    var ringtoneChoice by remember {
        mutableStateOf(prefs.getString("ringtone_choice", "burmese") ?: "burmese")
    }
    var messageToneChoice by remember {
        mutableStateOf(prefs.getString("message_tone_choice", "chime") ?: "chime")
    }
    var callVibration by remember { mutableStateOf(prefs.getBoolean("call_vibration", true)) }
    var messageVibration by remember { mutableStateOf(prefs.getBoolean("message_vibration", true)) }
    var vibrationPattern by remember {
        mutableStateOf(prefs.getString("vibration_pattern", "standard") ?: "standard")
    }
    // Video calls start with the camera on unless the user turned this off.
    var callCameraDefault by remember { mutableStateOf(prefs.getBoolean("camera_default", true)) }
    var speakerDefault by remember {
        mutableStateOf(prefs.getString("speaker_default", "auto") ?: "auto")
    }
    var keepScreenOnCall by remember {
        mutableStateOf(prefs.getBoolean("keep_screen_on_call", false))
    }
    var noiseCancel by remember {
        mutableStateOf(prefs.getBoolean("noise_cancel", true))
    }
    // Screen effects (Task 5): ❤️🎉😂🔥🎂 single-emoji arrivals.
    var quickEmoji by remember {
        mutableStateOf(prefs.getString("quick_emoji", "👍") ?: "👍")
    }
    var screenEffects by remember {
        mutableStateOf(prefs.getBoolean("screen_effects", true))
    }
    // Which tone the preview button is currently playing ("ring:<key>" /
    // "msg:<key>"), so the button can offer Stop.
    var previewingKey by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        onDispose { AppSounds.stopPreview() }
    }
    fun togglePreview(previewKey: String, resId: Int) {
        if (previewingKey == previewKey) {
            AppSounds.stopPreview()
            previewingKey = null
        } else {
            previewingKey = previewKey
            AppSounds.playPreview(context, resId) {
                if (previewingKey == previewKey) previewingKey = null
            }
        }
    }

    // Cache size + clear (app cache only; chats/account are untouched).
    var cacheSizeBytes by remember { mutableLongStateOf(-1L) }
    var cacheCleared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        cacheSizeBytes = withContext(Dispatchers.IO) {
            directorySize(context.cacheDir) + directorySize(context.externalCacheDir)
        }
    }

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
    // A channel blocked in Android settings silently swallows its alerts
    // and no in-app toggle can override it; surface which ones are blocked.
    // Recomputed on resume and whenever a sound/vibration/tone choice
    // switches the selected channel combination.
    val blockedChannels = remember(
        resumeTick, callSound, messageSound, callVibration, messageVibration,
        ringtoneChoice, messageToneChoice, vibrationPattern
    ) {
        runCatching { CallNotificationChannels.blockedChannelLabels(context) }
            .getOrDefault(emptyList())
    }
    val versionLabel = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "ဗားရှင်း ${info.versionName} ($code)"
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
        if (!notificationsDenied && blockedChannels.isNotEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Notification channel ပိတ်ထားပါသည်",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Android Settings တွင် ${blockedChannels.joinToString(", ")} channel ကို ပိတ်ထားသောကြောင့် ထိုအကြောင်းကြားချက်များ မရောက်နိုင်ပါ။ app အတွင်းရှိ ခလုတ်များဖြင့် ပြန်ဖွင့်၍ မရပါ။",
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
            Text(
                "Theme ပုံစံ",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsChoiceRow(
                options = listOf(
                    "classic" to "Classic (ပုံမှန်)",
                    "glass" to "Liquid Glass 🫧"
                ),
                selectedKey = appStyle,
                onSelect = onAppStyleChange
            )
            Text(
                "Liquid Glass က ဖန်သားအကြည် ကတ်များနှင့် အရောင်ပျော့ နောက်ခံပုံစံ ဖြစ်သည်။ အလင်း/အမှောင် မုဒ်နှင့် တွဲသုံးနိုင်ပြီး app icon ပါ Liquid Glass ပုံစံ ပြောင်းသွားမည် (launcher မှာ ပေါ်ဖို့ စက္ကန့်အနည်းငယ် ကြာနိုင်သည်)။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "အရောင်မုဒ်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsChoiceRow(
                options = listOf(
                    "system" to "စနစ်အတိုင်း",
                    "light" to "အလင်း",
                    "dark" to "အမှောင်"
                ),
                selectedKey = themeMode,
                onSelect = onThemeModeChange
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "message စာလုံးအရွယ်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsChoiceRow(
                options = listOf(
                    "small" to "သေး",
                    "normal" to "ပုံမှန်",
                    "large" to "ကြီး"
                ),
                selectedKey = messageFontSize
            ) { key ->
                messageFontSize = key
                prefs.edit().putString("message_font_size", key).apply()
            }
            Text(
                "မင်္ဂလာပါ၊ နေကောင်းလား 🙏",
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = messageFontSizeSp(messageFontSize).sp,
                    lineHeight = (messageFontSizeSp(messageFontSize) * 1.55f).sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
                    "navy" to "အပြာ", "gold" to "ရွှေ", "teal" to "စိမ်း",
                    "blue" to "အပြာနု", "purple" to "ခရမ်း", "orange" to "လိမ္မော်"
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
            val (_, previewFg) = chatBubbleColors(chatColor, darkMode)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    color = Color.Transparent,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.background(
                        chatBubbleGradient(chatColor, darkMode),
                        RoundedCornerShape(18.dp)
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
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSwitch(
                "မျက်နှာပြင် effect များ",
                "❤️ 🎉 😂 🔥 🎂 တစ်လုံးတည်း ရောက်လာလျှင် effect ပြရန်",
                screenEffects
            ) {
                screenEffects = it
                prefs.edit().putBoolean("screen_effects", it).apply()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "အမြန် emoji ခလုတ်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                "စာမရိုက်ထားလျှင် ပို့ခလုတ်နေရာမှာ ဒီ emoji ပြမည်။ " +
                    "နှိပ်လျှင် တစ်လုံး၊ ကြာကြာဖိလျှင် သုံးလုံး ပို့မည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                QuickEmojiChoices.forEach { emoji ->
                    val selected = quickEmoji == emoji
                    Box(
                        modifier = Modifier.size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .then(
                                if (selected) Modifier.border(
                                    2.dp, MaterialTheme.colorScheme.primary, CircleShape
                                ) else Modifier
                            )
                            .clickable {
                                quickEmoji = emoji
                                prefs.edit().putString("quick_emoji", emoji).apply()
                            }
                            .semantics {
                                contentDescription = "အမြန် emoji $emoji"
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(emoji, fontSize = 24.sp, lineHeight = 30.sp)
                    }
                }
            }
        }

        SettingsGroup("အသံများ") {
            Text(
                "ဖုန်းခေါ်ဆိုမှု မြည်သံ",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            AppSounds.ringtoneOptions.forEach { option ->
                ToneOptionRow(
                    label = option.label,
                    selected = ringtoneChoice == option.key,
                    previewing = previewingKey == "ring:${option.key}",
                    canPreview = option.resId != 0,
                    onSelect = {
                        ringtoneChoice = option.key
                        prefs.edit().putString("ringtone_choice", option.key).apply()
                        // Channel sound is fixed at creation, so the new
                        // choice posts to its own versioned channel.
                        CallNotificationChannels.refreshIncoming(context)
                        if (option.resId != 0) {
                            togglePreview("ring:${option.key}", option.resId)
                        } else {
                            AppSounds.stopPreview()
                            previewingKey = null
                        }
                    },
                    onPreviewToggle = { togglePreview("ring:${option.key}", option.resId) }
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "Message မြည်သံ",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            AppSounds.messageToneOptions.forEach { option ->
                ToneOptionRow(
                    label = option.label,
                    selected = messageToneChoice == option.key,
                    previewing = previewingKey == "msg:${option.key}",
                    canPreview = true,
                    onSelect = {
                        messageToneChoice = option.key
                        prefs.edit().putString("message_tone_choice", option.key).apply()
                        CallNotificationChannels.refreshMessages(context)
                        togglePreview("msg:${option.key}", option.resId)
                    },
                    onPreviewToggle = { togglePreview("msg:${option.key}", option.resId) }
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSwitch(
                "ခေါ်ဆိုမှု အသံ",
                "ခေါ်ဆိုမှု ရောက်လာချိန်၊ ခေါ်နေချိန်၊ ချိတ်ဆက်ချိန်နှင့် ပြီးဆုံးချိန် အသံများ",
                callSound
            ) {
                callSound = it; prefs.edit().putBoolean("call_sound", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch(
                "Message အသံ",
                "message အကြောင်းကြားချက်နှင့် App အတွင်း message အသစ် မြည်သံ",
                messageSound
            ) {
                messageSound = it; prefs.edit().putBoolean("message_sound", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
            SettingsSwitch("ပို့ပြီး အသံ", "message ပို့ပြီးလျှင် အသံတိုလေး မြည်ရန်", sendSound) {
                sendSound = it; prefs.edit().putBoolean("send_sound", it).apply()
            }
            SettingsSwitch(
                "App အတွင်း အသံများ",
                "တုံ့ပြန်မှု၊ နှိပ်သံနှင့် App ဖွင့်ထားချိန် message မြည်သံများ",
                inAppSounds
            ) {
                inAppSounds = it; prefs.edit().putBoolean("in_app_sounds", it).apply()
            }
            Text(
                "Android ၏ silent / vibrate mode တွင် ခေါ်ဆိုမှုနှင့် message မြည်သံများ မမြည်ပါ။ အသံအားလုံးသည် Family Chat အတွက် သီးသန့်ဖန်တီးထားသော မူရင်းသံများဖြစ်သည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
            SettingsSwitch(
                "အကြောင်းကြားချက်တွင် အကြောင်းအရာ ပြရန်",
                "ပိတ်ထားလျှင် ပို့သူနာမည်နှင့် message စာသား မပြပါ",
                notificationPreview
            ) {
                notificationPreview = it
                prefs.edit().putBoolean("notification_preview", it).apply()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "တုန်ခါမှု ပုံစံ",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsChoiceRow(
                options = listOf(
                    "gentle" to "နူးညံ့",
                    "standard" to "ပုံမှန်",
                    "strong" to "ပြင်းထန်"
                ),
                selectedKey = vibrationPattern
            ) { key ->
                vibrationPattern = key
                prefs.edit().putString("vibration_pattern", key).apply()
                CallNotificationChannels.refreshIncoming(context)
                CallNotificationChannels.refreshMessages(context)
            }
            SettingsSwitch("ခေါ်ဆိုမှု တုန်ခါမှု", "ဖုန်းခေါ်ဆိုမှုအတွက် တုန်ခါရန်", callVibration) {
                callVibration = it; prefs.edit().putBoolean("call_vibration", it).apply()
                CallNotificationChannels.refreshIncoming(context)
            }
            SettingsSwitch("Message တုန်ခါမှု", "message အကြောင်းကြားချက်အတွက် တုန်ခါရန်", messageVibration) {
                messageVibration = it; prefs.edit().putBoolean("message_vibration", it).apply()
                CallNotificationChannels.refreshMessages(context)
            }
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
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "ခေါ်ဆိုမှု စတင်ချိန် အသံထွက်ရန်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            SettingsChoiceRow(
                options = listOf(
                    "auto" to "အလိုအလျောက်",
                    "speaker" to "စပီကာ",
                    "earpiece" to "နားကပ်သံ"
                ),
                selectedKey = speakerDefault
            ) { key ->
                speakerDefault = key
                prefs.edit().putString("speaker_default", key).apply()
            }
            Text(
                "အလိုအလျောက် ဆိုသည်မှာ Video call တွင် စပီကာ၊ အသံ call တွင် နားကပ်သံ ဖြစ်သည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SettingsSwitch(
                "Noise cancel (ဆူညံသံ လျှော့ချခြင်း)",
                "ပန်ကာ၊ TV စသည့် နောက်ခံဆူညံသံများကို လျှော့ချပြီး အသံကို ရှင်းလင်းစေသည်။ " +
                    "သီချင်း မျှဝေလိုလျှင် ပိတ်ထားပါ။ Echo cancel က အမြဲ ဖွင့်ထားသည်။",
                noiseCancel
            ) {
                noiseCancel = it
                prefs.edit().putBoolean("noise_cancel", it).apply()
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SettingsSwitch(
                "အသံ call တွင်လည်း screen မပိတ်ရန်",
                "Video call တွင် screen အမြဲဖွင့်ထားသည်။ အသံ call အတွက်ပါ ဖွင့်ထားရန်",
                keepScreenOnCall
            ) {
                keepScreenOnCall = it
                prefs.edit().putBoolean("keep_screen_on_call", it).apply()
            }
            Text(
                "Microphone နှင့် Camera ခွင့်ပြုချက်များကို လိုအပ်ချိန်မှသာ တောင်းခံပါမည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsGroup("သိုလှောင်မှု") {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "Cache အရွယ်အစား",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        if (cacheCleared) "ရှင်းပြီးပါပြီ · ${formatBytes(cacheSizeBytes)}"
                        else formatBytes(cacheSizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                context.externalCacheDir?.listFiles()
                                    ?.forEach { it.deleteRecursively() }
                            }
                            cacheSizeBytes = withContext(Dispatchers.IO) {
                                directorySize(context.cacheDir) +
                                    directorySize(context.externalCacheDir)
                            }
                            cacheCleared = true
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cache ရှင်းရန်") }
            }
            Text(
                "Cache ရှင်းခြင်းသည် Chat များနှင့် အကောင့်ကို မထိခိုက်ပါ။ ပုံများကို လိုအပ်လျှင် ပြန်ဒေါင်းလုပ်ဆွဲပါမည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsGroup("ကိုယ်ရေးလုံခြုံမှု") {
            // Own online status at a glance (v0.7.2), matching web.
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(12.dp).clip(CircleShape).background(
                        when {
                            presenceDenied -> MaterialTheme.colorScheme.error
                            ownPresenceHidden -> MaterialTheme.colorScheme.outline
                            else -> Color(0xFF1F9D66)
                        }
                    )
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "ကျွန်ုပ်၏ အခြေအနေ",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        when {
                            presenceDenied ->
                                "အွန်လိုင်း အခြေအနေ ပြလို့မရပါ — Firestore rules publish လုပ်ရန် လိုအပ်နိုင်သည်။"
                            ownPresenceHidden -> "ဖျောက်ထားသည်"
                            else -> "အွန်လိုင်း ပြနေသည်"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            presenceDenied -> MaterialTheme.colorScheme.error
                            ownPresenceHidden -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> Color(0xFF1F9D66)
                        }
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "Chat များကို အဖွဲ့ဝင်များသာ မြင်နိုင်ပါသည်။ Chat တစ်ခုကို ဖျောက်ထားခြင်းသည် သင့်စာရင်းထဲမှသာ ဖျောက်ခြင်းဖြစ်ပြီး တစ်ဖက်လူ၏ မှတ်တမ်းကို မဖျက်ပါ။ message အသစ်ရောက်လာလျှင် ထို Chat ပြန်ပေါ်လာပါမည်။",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        SettingsGroup("အကြောင်း") {
            Text(
                "Family Chat",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (versionLabel.isNotBlank()) {
                Text(
                    versionLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                "မိသားစုအတွက် သီးသန့် message နှင့် ဖုန်း/Video ခေါ်ဆိုမှု App ဖြစ်သည်။ အသံများ — floraphonic / universfield / soundreality။ လှုပ်ရှားသော emoji များ — Noto Emoji Animation, CC BY 4.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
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

/** Segmented single-choice row (theme, font size, vibration, speaker). */
@Composable
private fun SettingsChoiceRow(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (key, label) ->
            val selected = key == selectedKey
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSelect(key) }
                    .semantics { contentDescription = label },
                shape = MaterialTheme.shapes.medium,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** One selectable tone with a preview play/stop button. */
@Composable
private fun ToneOptionRow(
    label: String,
    selected: Boolean,
    previewing: Boolean,
    canPreview: Boolean,
    onSelect: () -> Unit,
    onPreviewToggle: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onSelect() }
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f).padding(start = 4.dp)
        )
        if (canPreview) {
            IconButton(onClick = onPreviewToggle) {
                Icon(
                    if (previewing) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (previewing) "ရပ်ရန်" else "နားထောင်ရန်",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}
