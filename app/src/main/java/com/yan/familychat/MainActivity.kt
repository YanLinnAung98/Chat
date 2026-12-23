package com.yan.familychat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CallMade
import androidx.compose.material.icons.filled.CallMissed
import androidx.compose.material.icons.filled.CallReceived
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.ClickableText
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.roundToInt

// Family Chat identity (Yan mockup): white + #2563EB blue in light mode,
// dark blue-grey + #3B82F6 in dark mode. Navy/gold below remain only for
// mockup-silent surfaces (app icon, auth header, call screens). Every
// Material token is set explicitly so no default purple-grey leaks in.
internal val Navy = Color(0xFF17324D)
internal val Gold = Color(0xFFE3B341)
private val DeepNavy = Color(0xFF0C1622)

private val LightScheme = lightColorScheme(
    // Yan mockup tokens: white background, #2563EB accent, #F3F4F6
    // incoming bubbles/inputs, #111827 text, #4B5563 secondary text.
    primary = Color(0xFF2563EB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1D4ED8),
    inversePrimary = Color(0xFF93C5FD),
    secondary = Color(0xFF4B5563),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE5E7EB),
    onSecondaryContainer = Color(0xFF111827),
    tertiary = Color(0xFF15803D),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDCFCE7),
    onTertiaryContainer = Color(0xFF14532D),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFF3F4F6),
    onSurfaceVariant = Color(0xFF4B5563),
    surfaceTint = Color(0xFF2563EB),
    inverseSurface = Color(0xFF111827),
    inverseOnSurface = Color(0xFFF9FAFB),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF9CA3AF),
    outlineVariant = Color(0xFFE5E7EB),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFF3F4F6),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9FAFB),
    surfaceContainer = Color(0xFFF3F4F6),
    surfaceContainerHigh = Color(0xFFE5E7EB),
    surfaceContainerHighest = Color(0xFFD1D5DB)
)

private val DarkScheme = darkColorScheme(
    // Dark equivalents of the mockup tokens: near-black blue-grey
    // background, #1F2937 incoming bubbles/inputs, #3B82F6 accent.
    primary = Color(0xFF3B82F6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFBFDBFE),
    inversePrimary = Color(0xFF2563EB),
    secondary = Color(0xFF9CA3AF),
    onSecondary = Color(0xFF111827),
    secondaryContainer = Color(0xFF1F2937),
    onSecondaryContainer = Color(0xFFF9FAFB),
    tertiary = Color(0xFF4ADE80),
    onTertiary = Color(0xFF052E16),
    tertiaryContainer = Color(0xFF14532D),
    onTertiaryContainer = Color(0xFFDCFCE7),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFF9FAFB),
    surface = Color(0xFF111827),
    onSurface = Color(0xFFF9FAFB),
    surfaceVariant = Color(0xFF1F2937),
    onSurfaceVariant = Color(0xFF9CA3AF),
    surfaceTint = Color(0xFF3B82F6),
    inverseSurface = Color(0xFFF9FAFB),
    inverseOnSurface = Color(0xFF111827),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF6B7280),
    outlineVariant = Color(0xFF374151),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF1F2937),
    surfaceDim = Color(0xFF0B1220),
    surfaceContainerLowest = Color(0xFF070D18),
    surfaceContainerLow = Color(0xFF0F172A),
    surfaceContainer = Color(0xFF111827),
    surfaceContainerHigh = Color(0xFF1F2937),
    surfaceContainerHighest = Color(0xFF374151)
)

// Burmese script needs taller line boxes than Latin defaults (~1.55x).
private val FamilyTypography = Typography(
    displayLarge = TextStyle(fontSize = 57.sp, lineHeight = 74.sp),
    displayMedium = TextStyle(fontSize = 45.sp, lineHeight = 60.sp),
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 50.sp),
    headlineLarge = TextStyle(fontSize = 32.sp, lineHeight = 50.sp),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 44.sp),
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 38.sp),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
)

private val FamilyShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/** Notification tap target: open this chat, or surface this incoming call. */
data class FamilyChatDeepLink(
    val chatId: String? = null,
    val callId: String? = null,
    val autoAnswer: Boolean = false
)

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<FamilyChatDeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Edge-to-edge on every API level: with decorFitsSystemWindows
        // true, adjustResize and IME insets fight each other (composer
        // either floats a keyboard-height above the keyboard or hides
        // behind it, targetSdk 35 enforces edge-to-edge anyway).
        // Screens pad for status/nav/IME insets themselves.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        // Re-apply the launcher alias matching the stored style: after
        // an update/reinstall the manifest default (Classic) is enabled
        // again even when Liquid Glass is selected (Yan, 2026-12-23).
        applyLauncherIcon(
            getSharedPreferences("family_chat_settings", MODE_PRIVATE)
                .getString("app_style", "classic") ?: "classic"
        )
        applyCallWindowFlags(intent)
        pendingDeepLink.value = deepLinkFrom(intent)
        AppSounds.preload(this)
        setContent {
            val prefs = getSharedPreferences("family_chat_settings", MODE_PRIVATE)
            // Theme: "system" / "light" / "dark". Existing installs keep
            // their old dark_mode choice until they change it in Settings.
            var themeMode by remember {
                mutableStateOf(
                    prefs.getString("theme_mode", null)
                        ?: if (prefs.getBoolean("dark_mode", false)) "dark" else "light"
                )
            }
            var appStyle by remember {
                mutableStateOf(prefs.getString("app_style", "classic") ?: "classic")
            }
            val darkMode = when (themeMode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            FamilyChatTheme(darkMode, appStyle) {
                AuthGate(
                    darkMode = darkMode,
                    themeMode = themeMode,
                    appStyle = appStyle,
                    onAppStyleChange = { style ->
                        appStyle = style
                        prefs.edit().putString("app_style", style).apply()
                        applyLauncherIcon(style)
                    },
                    deepLink = pendingDeepLink.value,
                    onDeepLinkConsumed = { pendingDeepLink.value = null }
                ) { mode ->
                    themeMode = mode
                    prefs.edit()
                        .putString("theme_mode", mode)
                        .putBoolean("dark_mode", mode == "dark")
                        .apply()
                }
            }
        }
    }

    /**
     * Swap launcher icon with the theme: enable the matching
     * activity-alias, disable the other. DONT_KILL_APP keeps this
     * process (and any call) alive; the launcher may take a few
     * seconds to redraw and some launchers need a restart to notice.
     */
    private fun applyLauncherIcon(style: String) {
        runCatching {
            val pm = packageManager
            fun set(alias: String, enabled: Boolean) {
                pm.setComponentEnabledSetting(
                    android.content.ComponentName(this, alias),
                    if (enabled) android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    android.content.pm.PackageManager.DONT_KILL_APP
                )
            }
            // Enable the new one first so the app never has no launcher entry.
            if (style == "glass") {
                set("com.yan.familychat.MainActivityGlass", true)
                set("com.yan.familychat.MainActivityClassic", false)
            } else {
                set("com.yan.familychat.MainActivityClassic", true)
                set("com.yan.familychat.MainActivityGlass", false)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyCallWindowFlags(intent)
        deepLinkFrom(intent)?.let { pendingDeepLink.value = it }
    }

    override fun onResume() {
        super.onResume()
        AppForegroundState.isForeground = true
    }

    override fun onPause() {
        AppForegroundState.isForeground = false
        super.onPause()
    }

    /**
     * Incoming-call intents (full-screen intent / Answer action) may show
     * over the lock screen and turn the screen on. The flags are only set
     * for call intents, not for normal launches.
     */
    private fun applyCallWindowFlags(intent: Intent?) {
        if (intent?.getStringExtra("incoming_call_id").isNullOrBlank()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
    }

    private fun deepLinkFrom(intent: Intent?): FamilyChatDeepLink? {
        val chatId = intent?.getStringExtra("open_chat_id")?.takeIf { it.isNotBlank() }
        val callId = intent?.getStringExtra("incoming_call_id")?.takeIf { it.isNotBlank() }
        val autoAnswer = intent?.getBooleanExtra("incoming_call_auto_answer", false) == true
        return if (chatId == null && callId == null) null
        else FamilyChatDeepLink(chatId = chatId, callId = callId, autoAnswer = autoAnswer)
    }
}

@Composable
private fun FamilyChatTheme(
    darkMode: Boolean,
    appStyle: String = "classic",
    content: @Composable () -> Unit
) {
    val base = if (darkMode) DarkScheme else LightScheme
    MaterialTheme(
        colorScheme = if (appStyle == "glass") glassScheme(base, darkMode) else base,
        typography = FamilyTypography,
        shapes = FamilyShapes
    ) {
        CompositionLocalProvider(LocalAppStyle provides appStyle, LocalGlassDark provides darkMode) {
            GlassBackground(darkMode, enabled = appStyle == "glass", content = content)
        }
    }
}

/** Burmese-first mapping for the common account errors users actually hit. */
private fun burmeseAuthError(e: Exception): String = burmeseAccountError(e)

@Composable
private fun AuthGate(
    darkMode: Boolean,
    themeMode: String,
    appStyle: String = "classic",
    onAppStyleChange: (String) -> Unit = {},
    deepLink: FamilyChatDeepLink?,
    onDeepLinkConsumed: () -> Unit,
    onThemeModeChange: (String) -> Unit
) {
    val auth = remember { FirebaseAuth.getInstance() }
    val repository = remember { FirebaseAccountRepository() }
    val signOut: () -> Unit = {
        // Sign out immediately; token cleanup runs in the background and
        // must never hang the UI offline.
        FcmTokenRepository.clearCurrentDeviceTokenInBackground()
        auth.signOut()
    }
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    var profileState by remember { mutableStateOf("checking") }
    var profileError by remember { mutableStateOf("") }
    var retryToken by remember { mutableIntStateOf(0) }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { currentUser = it.currentUser }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(currentUser?.uid, retryToken) {
        if (currentUser == null) {
            profileState = "signed_out"
            profileError = ""
        } else {
            profileState = "checking"
            profileError = ""
            try {
                profileState = if (repository.hasCurrentUserProfile()) "ready" else "incomplete"
            } catch (e: Exception) {
                profileState = "error"
                profileError = burmeseAuthError(e)
            }
        }
    }

    when {
        currentUser == null -> AuthScreen()
        profileState == "ready" -> FamilyChatApp(darkMode, themeMode, onThemeModeChange, deepLink, onDeepLinkConsumed, appStyle, onAppStyleChange)
        profileState == "incomplete" -> ProfileRecoveryScreen(
            initialUsername = currentUser?.email?.substringBefore("@").orEmpty(),
            onCompleted = { profileState = "ready" },
            onSignOut = signOut
        )
        profileState == "error" -> ProfileCheckErrorScreen(
            message = profileError,
            onRetry = { retryToken++ },
            onSignOut = signOut
        )
        else -> Box(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ProfileRecoveryScreen(
    initialUsername: String,
    onCompleted: () -> Unit,
    onSignOut: () -> Unit
) {
    val repository = remember { FirebaseAccountRepository() }
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf(initialUsername) }
    var displayName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "အကောင့် ပြီးဆုံးအောင် ဖြည့်ရန်",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Account ဖွင့်ပြီးပါပြီ။ Profile သိမ်းဆည်းမှု မပြီးသေးသောကြောင့် အောက်ပါအချက်အလက်များကို ဖြည့်ပြီး ထပ်မံကြိုးစားပါ။",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            username, { username = it.trimStart() },
            label = { Text("Username") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            displayName, { displayName = it },
            label = { Text("အမည်") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    message = ""
                    try {
                        repository.completeRegistrationProfile(username, displayName)
                        onCompleted()
                    } catch (e: Exception) {
                        message = burmeseAuthError(e)
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && username.isNotBlank() && displayName.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(10.dp))
                Text("ခဏစောင့်ပါ…")
            } else {
                Text("Profile သိမ်းရန် ထပ်ကြိုးစားမည်")
            }
        }
        TextButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("အကောင့်မှ ထွက်ရန်")
        }
    }
}

@Composable
private fun ProfileCheckErrorScreen(message: String, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "ချိတ်ဆက်မှု ပြဿနာ",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("ထပ်မံကြိုးစားရန်") }
        TextButton(onClick = onSignOut, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("အကောင့်မှ ထွက်ရန်")
        }
    }
}

@Composable
private fun AuthScreen() {
    val repository = remember { FirebaseAccountRepository() }
    val scope = rememberCoroutineScope()
    var registerMode by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by rememberSaveable { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
    ) {
        // Navy header band with the gold mark.
        Column(
            Modifier.fillMaxWidth().background(Navy).statusBarsPadding()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Gold),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Chat,
                    contentDescription = null,
                    tint = Navy,
                    modifier = Modifier.size(36.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                "Family Chat",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "မိသားစုနှင့် မိတ်ဆွေများအတွက်",
                color = Color(0xFFF6F3EC),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Segmented sign-in / register switch.
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.padding(4.dp)) {
                    listOf(false to "အကောင့်ဝင်ရန်", true to "အကောင့်ဖွင့်ရန်").forEach { (mode, label) ->
                        val selected = registerMode == mode
                        Box(
                            Modifier.weight(1f).heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (selected) Navy else Color.Transparent)
                                .clickable {
                                    registerMode = mode
                                    message = ""
                                    confirmPassword = ""
                                    password = ""
                                }
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                color = if (selected) Color.White
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.trimStart() },
                label = { Text("Username") },
                supportingText = if (registerMode) {
                    { Text("a-z, 0-9, _, ., - ဖြင့် အက္ခရာ ၃–၂၄ လုံး") }
                } else null,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                supportingText = if (registerMode) {
                    { Text("အနည်းဆုံး အက္ခရာ ၈ လုံး") }
                } else null,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = if (passwordVisible) VisualTransformation.None
                else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "Password ဖျောက်ရန်" else "Password ပြရန်"
                        )
                    }
                }
            )
            if (registerMode) {
                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    label = { Text("Password ထပ်မံရိုက်ထည့်ရန်") },
                    supportingText = {
                        if (confirmPassword.isNotEmpty() && confirmPassword != password) {
                            Text(
                                "Password နှစ်ခု မတူပါ။",
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            Text("အပေါ်က Password ကို ထပ်ရိုက်ထည့်ပါ")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None
                    else PasswordVisualTransformation()
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("အမည်") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "⚠ Password မေ့သွားလျှင် ပြန်လည်ရယူ၍ မရပါ။ Email မသုံးသောကြောင့် Password ကို သေချာစွာ မှတ်သားထားပါ။",
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            if (message.isNotBlank()) {
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(
                onClick = {
                    if (registerMode && password != confirmPassword) {
                        message = "Password နှစ်ခု မတူပါ။ ပြန်စစ်ပြီး ရိုက်ထည့်ပါ။"
                    } else scope.launch {
                        busy = true
                        message = ""
                        try {
                            if (registerMode) repository.register(username, password, displayName)
                            else repository.signIn(username, password)
                        } catch (e: Exception) {
                            message = burmeseAuthError(e)
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && username.isNotBlank() && password.isNotBlank() &&
                    (!registerMode || (displayName.isNotBlank() &&
                        confirmPassword.isNotBlank() && confirmPassword == password)),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("ခဏစောင့်ပါ…")
                } else {
                    Text(if (registerMode) "အကောင့်ဖွင့်ရန်" else "အကောင့်ဝင်ရန်")
                }
            }
            Text(
                "Email မလိုပါ။ Username နှင့် Password ဖြင့်သာ အကောင့်ဖွင့်/ဝင်နိုင်ပါသည်။",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
private fun FamilyChatApp(
    darkMode: Boolean,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    deepLink: FamilyChatDeepLink?,
    onDeepLinkConsumed: () -> Unit,
    appStyle: String = "classic",
    onAppStyleChange: (String) -> Unit = {}
) {
    val auth = remember { FirebaseAuth.getInstance() }
    val uid = auth.currentUser?.uid ?: return
    val appContext = LocalContext.current
    val appPrefs = remember {
        appContext.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE)
    }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var error by remember { mutableStateOf("") }
    // Errors are never invisible: every failure surfaces as a snackbar.
    LaunchedEffect(error) {
        val msg = error
        if (msg.isNotBlank()) {
            error = ""
            snackbarHostState.showSnackbar(msg)
        }
    }
    var showNotificationRationale by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { showNotificationRationale = false }
    // Re-check system settings (full-screen intent) after returning from them.
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(appContext) {
        val activity = appContext as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(uid) {
        runCatching { FcmTokenRepository.syncCurrentDevice() }
        // Explain first, then ask: only prompt once, and only if not granted.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !appPrefs.getBoolean("notification_permission_asked", false)
        ) {
            showNotificationRationale = true
        }
    }
    var fsiPromptDismissed by rememberSaveable {
        mutableStateOf(appPrefs.getBoolean("fsi_prompt_dismissed", false))
    }
    val showFullScreenIntentPrompt = remember(resumeTick, fsiPromptDismissed, showNotificationRationale) {
        !fsiPromptDismissed && !showNotificationRationale &&
            !CallNotifications.canUseFullScreenIntent(appContext)
    }
    val repository = remember { FirebaseChatRepository() }
    var chatsRetry by remember { mutableIntStateOf(0) }
    val chatsResult by remember(uid, chatsRetry) {
        repository.observeConversationsResult(uid)
    }.collectAsState(initial = LoadResult.Loading)
    val chats = (chatsResult as? LoadResult.Ready)?.value ?: emptyList()
    var usersRetry by remember { mutableIntStateOf(0) }
    val usersResult by remember(usersRetry) {
        repository.observeUsersResult()
    }.collectAsState(initial = LoadResult.Loading)
    val users = (usersResult as? LoadResult.Ready)?.value ?: emptyList()
    val pinnedChatIds by remember(uid) {
        repository.observePinnedChatIds(uid)
    }.collectAsState(initial = emptySet())
    val mutedChatIds by remember(uid) {
        repository.observeMutedChatIds(uid)
    }.collectAsState(initial = emptySet())
    // Presence (v0.5.0, hardened v0.7.2): uid -> lastSeenAt server
    // millis. A permission-denied read (Firestore rules with the
    // presence match not published yet) used to fail silently and
    // nobody ever appeared online; it is now surfaced once per session
    // (see presenceErrorShown below) and in Settings.
    val presenceSnapshot by remember(uid) {
        repository.observePresence()
    }.collectAsState(initial = PresenceSnapshot(emptyMap(), denied = false))
    val presenceByUid = presenceSnapshot.byUid
    var hideLastSeen by remember {
        mutableStateOf(appPrefs.getBoolean("hide_last_seen", false))
    }
    // Set when the presence write is permission-denied (rules not
    // published): stop retrying for the rest of this session instead of
    // hammering Firestore every minute. Core chat is unaffected.
    var presenceDenied by remember { mutableStateOf(false) }
    val presenceUnavailable = presenceDenied || presenceSnapshot.denied
    // Estimated serverNow - deviceNow from heartbeat read-backs (see
    // PresenceLogic.kt); 0 until the first estimate. While last-seen
    // is hidden it keeps its last known value and presence is hidden
    // anyway. All online/last-seen judgements use deviceNow + offset.
    var serverOffsetMillis by remember { mutableLongStateOf(0L) }
    // Visible once per session (not spam): reset on success or when
    // hide-last-seen is toggled off, so a still-broken setup re-warns.
    var presenceErrorShown by remember { mutableStateOf(false) }
    LaunchedEffect(presenceUnavailable, hideLastSeen) {
        if (!presenceUnavailable) {
            presenceErrorShown = false
        } else if (!hideLastSeen && !presenceErrorShown) {
            presenceErrorShown = true
            error = "အွန်လိုင်း အခြေအနေ ပြလို့မရပါ — Firestore rules publish လုပ်ရန် လိုအပ်နိုင်သည်။ [stage: presence_permission]"
        }
    }
    LaunchedEffect(uid, hideLastSeen, resumeTick, presenceDenied) {
        if (hideLastSeen || presenceDenied) return@LaunchedEffect
        while (true) {
            if (AppForegroundState.isForeground) {
                try {
                    repository.writePresence(uid)?.let { serverOffsetMillis = it }
                } catch (e: Exception) {
                    if (isPermissionDenied(e)) {
                        presenceDenied = true
                        return@LaunchedEffect
                    }
                    // Transient failure: retry on the next heartbeat.
                }
            }
            delay(60_000)
        }
    }
    fun setHideLastSeen(hide: Boolean) {
        hideLastSeen = hide
        if (!hide) {
            presenceDenied = false
            presenceErrorShown = false
        }
        appPrefs.edit().putBoolean("hide_last_seen", hide).apply()
        if (hide) {
            // Stop publishing immediately and remove the stored doc so
            // nobody keeps seeing a stale last-seen time.
            scope.launch {
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(3_000) {
                        repository.deletePresence(uid)
                    }
                }
            }
        }
    }
    val chatIds = chats.map { it.id }
    // Unread counts from the same recent-message window used for delivery
    // receipts; no schema change needed (capped at the 40-message window).
    val unreadCounts = remember { mutableStateMapOf<String, Int>() }
    LaunchedEffect(chatIds, uid) {
        chatIds.forEach { chatId ->
            launch {
                repository.observeRecentMessages(chatId).collect { recent ->
                    unreadCounts[chatId] = recent.count { it.senderId != uid && uid !in it.seenBy }
                    val undelivered = recent.filter { it.senderId != uid && uid !in it.deliveredTo }.map { it.id }
                    if (undelivered.isNotEmpty()) {
                        runCatching { repository.markDelivered(chatId, undelivered, uid) }
                    }
                }
            }
        }
    }
    // Saveable tab + chat id so rotation/process recreation restores place.
    var selectedChatId by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedChatOverride by remember { mutableStateOf<FamilyChatConversation?>(null) }
    var retainedChat by remember { mutableStateOf<FamilyChatConversation?>(null) }
    val selectedChat = chats.firstOrNull { it.id == selectedChatId }
        ?: selectedChatOverride?.takeIf { it.id == selectedChatId }
    fun selectChat(chat: FamilyChatConversation?) {
        selectedChatId = chat?.id
        selectedChatOverride = chat
    }
    // Never auto-close the open chat from list snapshots: duplicate
    // direct-chat dedupe / pending timestamps can make the open chat
    // vanish from the list transiently (or permanently, when the open
    // doc is the duplicate), and evicting kicked Yan out mid-send
    // (2026-12-23). Only the user's Back closes the chat; the override
    // keeps the room rendered meanwhile.
    var personSheetUser by remember { mutableStateOf<FamilyChatUser?>(null) }
    var personSheetBusy by remember { mutableStateOf(false) }
    // In-app received-message chime for chats that are not open (the open
    // chat chimes more quietly from ChatScreen). Seeded from the first
    // snapshot so existing messages never chime; muted chats stay silent;
    // AppSounds throttles bursts and respects the sound toggles.
    var lastSeenMessageAt by remember { mutableStateOf<Map<String, Long>?>(null) }
    LaunchedEffect(chats, selectedChatId, mutedChatIds) {
        val current = chats.associate { it.id to it.lastMessageAtMillis }
        val previous = lastSeenMessageAt
        lastSeenMessageAt = current
        if (previous == null || !AppForegroundState.isForeground || AppForegroundState.inCall) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val hasNewIncoming = chats.any { chat ->
            chat.id != selectedChatId &&
                chat.id !in mutedChatIds &&
                chat.lastMessageSenderId.isNotBlank() &&
                chat.lastMessageSenderId != uid &&
                // Call-log previews (📞/📹) are not messages; no chime.
                !chat.lastMessage.startsWith("📞") &&
                !chat.lastMessage.startsWith("📹") &&
                chat.lastMessageAtMillis > (previous[chat.id] ?: 0L) &&
                now - chat.lastMessageAtMillis in -60_000..120_000
        }
        if (hasNewIncoming) AppSounds.playMessageReceived(appContext, inThatChat = false)
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showNewChat by remember { mutableStateOf(false) }
    var peopleSearch by remember { mutableStateOf("") }
    var chatSearch by rememberSaveable { mutableStateOf("") }
    var peopleTabSearch by rememberSaveable { mutableStateOf("") }
    var showNewGroup by remember { mutableStateOf(false) }
    var groupTitle by remember { mutableStateOf("") }
    var groupSearch by remember { mutableStateOf("") }
    var groupCapMessage by remember { mutableStateOf("") }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var groupBusy by remember { mutableStateOf(false) }
    var hideTarget by remember { mutableStateOf<FamilyChatConversation?>(null) }
    // Optimistically hidden while the undo snackbar is up; the Firestore
    // hide is only committed when the snackbar times out un-undone.
    var locallyHiddenIds by remember { mutableStateOf(setOf<String>()) }
    val usersById = users.associateBy { it.uid }
    fun titleFor(chat: FamilyChatConversation): String =
        if (chat.type == "group") chat.title.ifBlank { "အဖွဲ့ Chat" }
        else usersById[chat.memberIds.firstOrNull { it != uid }]?.displayName ?: "တစ်ဦးချင်း Chat"
    fun photoFor(chat: FamilyChatConversation): String =
        if (chat.type == "group") ""
        else usersById[chat.memberIds.firstOrNull { it != uid }]?.photoUrl.orEmpty()
    fun peerIdFor(chat: FamilyChatConversation): String? =
        chat.memberIds.firstOrNull { it != uid }

    fun hideChat(chat: FamilyChatConversation) {
        locallyHiddenIds = locallyHiddenIds + chat.id
        scope.launch {
            val result = snackbarHostState.showSnackbar(
                message = "Chat ကို ဖျောက်ထားလိုက်ပါပြီ။ message အသစ်ရောက်လျှင် ပြန်ပေါ်လာပါမည်။",
                actionLabel = "ပြန်ဖော်ရန်",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                locallyHiddenIds = locallyHiddenIds - chat.id
            } else {
                runCatching { repository.removeConversationForMe(uid, chat.id) }
                    .onFailure {
                        locallyHiddenIds = locallyHiddenIds - chat.id
                        error = "Chat ကို ဖျောက်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                    }
            }
        }
    }

    val callRepository = remember { FirebaseCallRepository() }
    // Startup sweep: end own stale ringing calls left by a killed app.
    LaunchedEffect(uid) {
        runCatching { callRepository.endStaleOutgoingCalls(uid) }
    }
    val incomingCalls by callRepository.observeIncomingCalls(uid).collectAsState(initial = emptyList())
    // Accepted incoming call as saveable fields (not a FamilyCall object) so
    // rotation/process recreation restores the live call screen instead of
    // abandoning the call. The ringing query no longer contains an accepted
    // call, so the fields themselves must survive.
    var acceptedCallId by rememberSaveable { mutableStateOf<String?>(null) }
    var acceptedCallChatId by rememberSaveable { mutableStateOf("") }
    var acceptedCallerId by rememberSaveable { mutableStateOf("") }
    var acceptedCalleeId by rememberSaveable { mutableStateOf("") }
    var acceptedCallMode by rememberSaveable { mutableStateOf("audio") }
    var acceptedCallCreatedAt by rememberSaveable { mutableLongStateOf(0L) }
    var acceptedCallTransport by rememberSaveable { mutableStateOf("") }
    fun acceptCall(call: FamilyCall) {
        acceptedCallId = call.id
        acceptedCallChatId = call.chatId
        acceptedCallerId = call.callerId
        acceptedCalleeId = call.calleeId
        acceptedCallMode = call.mode
        acceptedCallCreatedAt = call.createdAtMillis
        acceptedCallTransport = call.transport
    }
    fun clearAcceptedCall() {
        acceptedCallId = null
        acceptedCallChatId = ""
        acceptedCallerId = ""
        acceptedCalleeId = ""
        acceptedCallCreatedAt = 0L
        acceptedCallTransport = ""
    }
    // Outgoing call likewise hoisted + saveable, keyed by a per-attempt
    // session id, so rotation mid-call restores the same call screen.
    var outgoingChatId by rememberSaveable { mutableStateOf<String?>(null) }
    var outgoingPeerId by rememberSaveable { mutableStateOf("") }
    var outgoingMode by rememberSaveable { mutableStateOf("audio") }
    var outgoingSessionKey by rememberSaveable { mutableStateOf("") }
    fun startOutgoingCall(chat: FamilyChatConversation, mode: String) {
        val peerId = peerIdFor(chat) ?: return
        outgoingChatId = chat.id
        outgoingPeerId = peerId
        outgoingMode = mode
        outgoingSessionKey = java.util.UUID.randomUUID().toString()
    }
    fun clearOutgoingCall() {
        outgoingChatId = null
        outgoingPeerId = ""
        outgoingSessionKey = ""
    }
    // Opens (creating first if needed) the direct chat with [user];
    // with [callMode] set, the call starts as soon as the chat exists.
    fun openDirect(user: FamilyChatUser, callMode: String? = null) {
        scope.launch {
            personSheetBusy = true
            try {
                val id = repository.createDirectConversation(uid, user.uid)
                val conversation = chats.firstOrNull { it.id == id }
                    ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                personSheetUser = null
                showNewChat = false
                peopleSearch = ""
                if (callMode != null) {
                    startOutgoingCall(conversation, callMode)
                } else {
                    selectChat(conversation)
                }
            } catch (e: Exception) {
                error = "Chat ဖွင့်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
            } finally {
                personSheetBusy = false
            }
        }
    }
    // Calls already accepted/declined/busy-rejected on this device; guards
    // against re-accepting the same call after recreation.
    // Stored as CSV so rememberSaveable can persist it in a Bundle safely.
    var handledCallIdsCsv by rememberSaveable { mutableStateOf("") }
    val handledCallIds = handledCallIdsCsv.split(",").filter { it.isNotBlank() }.toSet()
    fun markHandled(callId: String) {
        // Read the CSV directly so back-to-back calls in one ticker pass
        // cannot overwrite each other via a stale captured set.
        val current = handledCallIdsCsv.split(",").filter { it.isNotBlank() }
        if (callId !in current) {
            handledCallIdsCsv = (current + callId).joinToString(",")
        }
    }
    var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Server-adjusted "now" for every presence judgement (v0.7.2).
    val serverNowMillis = nowTick + serverOffsetMillis
    // 1-second ticker: expire ringing dialogs older than 120 seconds even
    // when Firestore sends no further updates.
    LaunchedEffect(incomingCalls) {
        while (true) {
            delay(1_000)
            nowTick = System.currentTimeMillis()
            incomingCalls
                .filter { it.createdAtMillis > 0L && nowTick - it.createdAtMillis > 120_000 }
                .forEach { stale ->
                    markHandled(stale.id)
                    callRepository.updateStatusFireAndForget(stale.id, "rejected", uid)
                    CallNotifications.cancelIncoming(appContext, stale.id)
                }
        }
    }
    val pendingIncomingCall = incomingCalls.firstOrNull { call ->
        call.id !in handledCallIds &&
            call.createdAtMillis > 0L &&
            nowTick - call.createdAtMillis in 0..120_000
    }
    val busyInCall = acceptedCallId != null || outgoingChatId != null || AppForegroundState.inCall
    // Busy: auto-reject a new incoming call instead of overlaying a dialog
    // on the active call.
    LaunchedEffect(pendingIncomingCall?.id, busyInCall) {
        val pending = pendingIncomingCall ?: return@LaunchedEffect
        if (busyInCall && pending.id != acceptedCallId) {
            markHandled(pending.id)
            callRepository.updateStatusFireAndForget(pending.id, "rejected", uid)
            CallNotifications.cancelIncoming(appContext, pending.id)
        }
    }

    // Notification tap: open the chat once the conversation list has loaded.
    // A call tap surfaces the ringing screen; the Answer action auto-accepts.
    LaunchedEffect(deepLink, chats, incomingCalls, handledCallIds, acceptedCallId, busyInCall) {
        val link = deepLink ?: return@LaunchedEffect
        when {
            link.chatId != null -> {
                val target = chats.firstOrNull { it.id == link.chatId }
                if (target != null) {
                    selectChat(target)
                    onDeepLinkConsumed()
                } else if (chatsResult is LoadResult.Ready) {
                    // Loaded list has no such chat (hidden or removed); drop the
                    // link instead of opening it unexpectedly much later.
                    onDeepLinkConsumed()
                }
            }
            link.callId != null -> {
                CallNotifications.cancelIncoming(appContext, link.callId)
                if (link.autoAnswer) {
                    val call = incomingCalls.firstOrNull { it.id == link.callId }
                    when {
                        call != null && busyInCall && call.id != acceptedCallId -> {
                            // Answer tapped while already in a call: busy-reject.
                            markHandled(call.id)
                            callRepository.updateStatusFireAndForget(call.id, "rejected", uid)
                            onDeepLinkConsumed()
                        }
                        call != null && call.id !in handledCallIds && acceptedCallId == null &&
                            outgoingChatId == null -> {
                            markHandled(call.id)
                            acceptCall(call)
                            onDeepLinkConsumed()
                        }
                        link.callId in handledCallIds -> onDeepLinkConsumed()
                        // else: call document not loaded yet; keep waiting.
                    }
                } else {
                    onDeepLinkConsumed()
                }
            }
        }
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = {
                appPrefs.edit().putBoolean("notification_permission_asked", true).apply()
                showNotificationRationale = false
            },
            title = { Text("Notification ခွင့်ပြုချက်") },
            text = {
                Text("ဖုန်းခေါ်ဆိုမှုနှင့် message အသစ်များ ရောက်လာလျှင် အကြောင်းကြားနိုင်ရန် Notification ခွင့်ပြုပေးပါ။")
            },
            confirmButton = {
                TextButton(onClick = {
                    appPrefs.edit().putBoolean("notification_permission_asked", true).apply()
                    if (Build.VERSION.SDK_INT >= 33) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        showNotificationRationale = false
                    }
                }) { Text("ခွင့်ပြုမည်") }
            },
            dismissButton = {
                TextButton(onClick = {
                    appPrefs.edit().putBoolean("notification_permission_asked", true).apply()
                    showNotificationRationale = false
                }) { Text("နောက်မှ") }
            }
        )
    }

    if (showFullScreenIntentPrompt) {
        AlertDialog(
            onDismissRequest = {
                fsiPromptDismissed = true
                appPrefs.edit().putBoolean("fsi_prompt_dismissed", true).apply()
            },
            title = { Text("ဖုန်းခေါ်ဆိုမှု မျက်နှာပြင်အပြည့် ပြသရန်") },
            text = {
                Text("Screen ပိတ်ထားချိန် ဖုန်းခေါ်ဆိုမှု ရောက်လာလျှင် မျက်နှာပြင်အပြည့် ပြသနိုင်ရန် Android Settings တွင် Family Chat အတွက် \"Full-screen notifications\" ကို ခွင့်ပြုပေးပါ။ မခွင့်ပြုလျှင် အပေါ်မှ အကြောင်းကြားချက်အဖြစ်သာ ပြပါမည်။")
            },
            confirmButton = {
                TextButton(onClick = {
                    fsiPromptDismissed = true
                    appPrefs.edit().putBoolean("fsi_prompt_dismissed", true).apply()
                    val intent = Intent(
                        "android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT",
                        Uri.parse("package:${appContext.packageName}")
                    )
                    runCatching { appContext.startActivity(intent) }
                }) { Text("Settings ဖွင့်ရန်") }
            },
            dismissButton = {
                TextButton(onClick = {
                    fsiPromptDismissed = true
                    appPrefs.edit().putBoolean("fsi_prompt_dismissed", true).apply()
                }) { Text("နောက်မှ") }
            }
        )
    }

    if (hideTarget != null) {
        val target = hideTarget!!
        AlertDialog(
            onDismissRequest = { hideTarget = null },
            title = { Text("Chat ဖျောက်ထားရန်") },
            text = {
                Text(
                    "\"${titleFor(target)}\" ကို သင့်စာရင်းထဲမှ ဖျောက်ထားမည်လား။ " +
                        "တစ်ဖက်လူ၏ မှတ်တမ်းကို မဖျက်ပါ။ message အသစ်ရောက်လာလျှင် ဒီ Chat ပြန်ပေါ်လာပါမည်။"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    hideTarget = null
                    hideChat(target)
                }) { Text("ဖျောက်ထားရန်") }
            },
            dismissButton = {
                TextButton(onClick = { hideTarget = null }) { Text("မလုပ်တော့ပါ") }
            }
        )
    }

    // Live call screens first: they must survive rotation and sit above
    // everything else, including an open chat.
    if (acceptedCallId != null) {
        val caller = usersById[acceptedCallerId]
        NativeCallScreen(
            chatId = acceptedCallChatId,
            callerId = uid,
            calleeId = acceptedCalleeId,
            mode = acceptedCallMode,
            incomingCall = FamilyCall(
                id = acceptedCallId!!,
                chatId = acceptedCallChatId,
                callerId = acceptedCallerId,
                calleeId = acceptedCalleeId,
                mode = acceptedCallMode,
                status = "active",
                createdAtMillis = acceptedCallCreatedAt,
                transport = acceptedCallTransport
            ),
            peerName = caller?.displayName.orEmpty(),
            peerPhotoUrl = caller?.photoUrl.orEmpty(),
            callSessionKey = acceptedCallId!!,
            onClose = { clearAcceptedCall() }
        )
        return
    }

    if (outgoingChatId != null) {
        val peer = usersById[outgoingPeerId]
        NativeCallScreen(
            chatId = outgoingChatId!!,
            callerId = uid,
            calleeId = outgoingPeerId,
            mode = outgoingMode,
            peerName = peer?.displayName.orEmpty(),
            peerPhotoUrl = peer?.photoUrl.orEmpty(),
            callSessionKey = outgoingSessionKey,
            onClose = { clearOutgoingCall() }
        )
        return
    }

    if (pendingIncomingCall != null && !busyInCall) {
        val caller = usersById[pendingIncomingCall.callerId]
        val callerName = caller?.displayName?.takeIf { it.isNotBlank() } ?: "မိသားစုဝင်"
        // Ringtone + vibration while the ringing screen shows. Gated by the
        // call-ringing switch only: muting message alerts must not silence
        // incoming calls.
        DisposableEffect(pendingIncomingCall.id) {
            var vibrator: Vibrator? = null
            if (appPrefs.getBoolean("call_notifications", true)) {
                // Selected original ringtone, looping; AppSounds checks the
                // call-sound toggle, silent choice, and ringer mode itself.
                AppSounds.startRingtone(appContext, pendingIncomingCall.id)
                if (appPrefs.getBoolean("call_vibration", true)) {
                    vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        appContext.getSystemService(Vibrator::class.java)
                    }
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            vibrator?.vibrate(
                                VibrationEffect.createWaveform(
                                    AppSounds.inAppVibrationWaveform(appContext), 0
                                )
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            vibrator?.vibrate(AppSounds.inAppVibrationWaveform(appContext), 0)
                        }
                    }
                }
            }
            onDispose {
                // Answer, decline, caller-cancelled, or timeout: ring stops.
                AppSounds.stopLoopForCall(appContext, pendingIncomingCall.id)
                runCatching { vibrator?.cancel() }
            }
        }
        IncomingCallScreen(
            callerName = callerName,
            callerPhotoUrl = caller?.photoUrl.orEmpty(),
            callerSeed = pendingIncomingCall.callerId,
            mode = pendingIncomingCall.mode,
            onAccept = {
                markHandled(pendingIncomingCall.id)
                CallNotifications.cancelIncoming(appContext, pendingIncomingCall.id)
                acceptCall(pendingIncomingCall)
            },
            onDecline = {
                // Non-blocking decline: screen closes now, Firestore queues
                // the write even offline.
                markHandled(pendingIncomingCall.id)
                CallNotifications.cancelIncoming(appContext, pendingIncomingCall.id)
                callRepository.updateStatusFireAndForget(pendingIncomingCall.id, "rejected", uid)
            }
        )
        return
    }

    if (personSheetUser != null) {
        val person = usersById[personSheetUser!!.uid] ?: personSheetUser!!
        PersonDetailSheet(
            user = person,
            presenceMillis = presenceByUid[person.uid] ?: 0L,
            hideLastSeen = hideLastSeen,
            presenceNowMillis = serverNowMillis,
            busy = personSheetBusy,
            onDismiss = { if (!personSheetBusy) personSheetUser = null },
            onMessage = { openDirect(person) },
            onVoiceCall = { openDirect(person, "audio") },
            onVideoCall = { openDirect(person, "video") }
        )
    }

    // Chat opens as a sliding overlay over the list (motion, Yan
    // 2026-12-23); retained copy keeps it composed during slide-out.
    if (selectedChat != null) retainedChat = selectedChat

    if (showNewChat) {
        AlertDialog(
            onDismissRequest = { showNewChat = false },
            title = { Text("လူရှာရန်") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = peopleSearch,
                        onValueChange = { peopleSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("အမည် သို့မဟုတ် Username ဖြင့် ရှာရန်") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                    )
                    val filteredUsers = users.filter { user ->
                        user.uid != uid && (user.displayName.contains(peopleSearch, true) ||
                            user.username.contains(peopleSearch.removePrefix("@"), true))
                    }
                    when (val result = usersResult) {
                        is LoadResult.Loading -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Text(
                                "မိသားစုဝင်စာရင်း ဖွင့်နေသည်…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is LoadResult.Failed -> Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                result.message,
                                color = MaterialTheme.colorScheme.error
                            )
                            Button(onClick = { usersRetry++ }) {
                                Text("ထပ်မံကြိုးစားရန်")
                            }
                        }
                        is LoadResult.Ready -> if (filteredUsers.isEmpty()) {
                            Text(
                                if (peopleSearch.isNotBlank()) {
                                    "ရှာဖွေမှုနှင့် ကိုက်ညီသူ မရှိပါ။"
                                } else {
                                    "အခြား အကောင့်များ မရှိသေးပါ။ အရင်ဆုံး အကောင့်ဖွင့်ခိုင်းပါ။"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                                items(filteredUsers, key = { it.uid }) { user ->
                                    PersonRow(
                                        user = user,
                                        showChatIcon = false,
                                        presenceMillis = presenceByUid[user.uid] ?: 0L,
                                        hideLastSeen = hideLastSeen,
                                        presenceNowMillis = serverNowMillis
                                    ) { openDirect(user) }
                                    HorizontalDivider(
                                        modifier = Modifier.padding(start = 76.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showNewChat = false }) { Text("ပိတ်ရန်") }
            }
        )
    }

    if (showNewGroup) {
        AlertDialog(
            onDismissRequest = { if (!groupBusy) showNewGroup = false },
            title = { Text("အဖွဲ့အသစ် ဖွဲ့ရန်") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = groupTitle,
                        onValueChange = { if (it.length <= 60) groupTitle = it },
                        label = { Text("အဖွဲ့အမည်") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = groupSearch,
                        onValueChange = { groupSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("အမည် သို့မဟုတ် Username ဖြင့် ရှာရန်") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) }
                    )
                    Text(
                        "အဖွဲ့ဝင်များ ရွေးပါ — ရွေးထားသူ " +
                            burmeseDigits(selectedGroupMembers.size.toString()) +
                            " / ၉ ဦး (ကိုယ်အပါအဝင် အများဆုံး ၁၀ ဦး)",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (groupCapMessage.isNotBlank()) {
                        Text(
                            groupCapMessage,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    fun toggleGroupMember(user: FamilyChatUser) {
                        if (user.uid in selectedGroupMembers) {
                            selectedGroupMembers = selectedGroupMembers - user.uid
                            groupCapMessage = ""
                        } else if (selectedGroupMembers.size < 9) {
                            selectedGroupMembers = selectedGroupMembers + user.uid
                            groupCapMessage = ""
                        } else {
                            groupCapMessage =
                                "အဖွဲ့ဝင် အများဆုံး ၁၀ ဦး (အခြား ၉ ဦး) သာ ရွေးနိုင်ပါသည်။"
                        }
                    }
                    val groupCandidates = users.filter { user ->
                        user.uid != uid &&
                            (user.displayName.contains(groupSearch, true) ||
                                user.username.contains(
                                    groupSearch.removePrefix("@"), true
                                ))
                    }
                    when (val result = usersResult) {
                        is LoadResult.Loading -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Text(
                                "မိသားစုဝင်စာရင်း ဖွင့်နေသည်…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        is LoadResult.Failed -> Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(result.message, color = MaterialTheme.colorScheme.error)
                            Button(onClick = { usersRetry++ }) {
                                Text("ထပ်မံကြိုးစားရန်")
                            }
                        }
                        is LoadResult.Ready -> if (groupCandidates.isEmpty()) {
                            Text(
                                if (groupSearch.isNotBlank()) {
                                    "ရှာဖွေမှုနှင့် ကိုက်ညီသူ မရှိပါ။"
                                } else {
                                    "အခြား အကောင့်များ မရှိသေးပါ။"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            LazyColumn(Modifier.heightIn(max = 280.dp)) {
                                items(groupCandidates, key = { it.uid }) { user ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                            .clip(MaterialTheme.shapes.medium)
                                            .clickable { toggleGroupMember(user) }
                                            .padding(horizontal = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = user.uid in selectedGroupMembers,
                                            onCheckedChange = { toggleGroupMember(user) }
                                        )
                                        AvatarImage(
                                            photoUrl = user.photoUrl,
                                            name = user.displayName,
                                            seed = user.uid,
                                            size = 40.dp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                user.displayName,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                "@${user.username}",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !groupBusy && groupTitle.isNotBlank() && selectedGroupMembers.isNotEmpty(),
                    onClick = {
                        scope.launch {
                            groupBusy = true
                            try {
                                val members = selectedGroupMembers.toList() + uid
                                val id = repository.createGroupConversation(uid, groupTitle, selectedGroupMembers.toList())
                                selectChat(FamilyChatConversation(id, members, "group", groupTitle.trim(), "", "", createdBy = uid))
                                showNewGroup = false
                                groupTitle = ""
                                groupSearch = ""
                                groupCapMessage = ""
                                selectedGroupMembers = emptySet()
                            } catch (e: Exception) {
                                error = "အဖွဲ့ ဖွဲ့၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                            } finally {
                                groupBusy = false
                            }
                        }
                    }
                ) { Text(if (groupBusy) "ဖွဲ့နေသည်…" else "ဖွဲ့ရန်") }
            },
            dismissButton = {
                TextButton(onClick = { if (!groupBusy) showNewGroup = false }) { Text("မလုပ်တော့ပါ") }
            }
        )
    }

    val visibleChats = chats.filterNot { it.id in locallyHiddenIds }
    val sortedChats = visibleChats.sortedWith(
        compareByDescending<FamilyChatConversation> { it.id in pinnedChatIds }
            .thenByDescending { it.lastMessageAtMillis }
    )
    val filteredChats = if (chatSearch.isBlank()) sortedChats else sortedChats.filter { chat ->
        val peer = peerIdFor(chat)?.let { usersById[it] }
        titleFor(chat).contains(chatSearch, true) ||
            chat.lastMessage.contains(chatSearch, true) ||
            (peer?.username?.contains(chatSearch.removePrefix("@"), true) == true)
    }
    val totalUnread = visibleChats.sumOf { unreadCounts[it.id] ?: 0 }
    val ownUser = usersById[uid]
    var showCreateMenu by remember { mutableStateOf(false) }
    val ownConnection = rememberOwnConnection()
    var showConnectionLabel by remember { mutableStateOf(false) }

    Scaffold(
        // Bars pad for system insets themselves (edge-to-edge).
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    // Mockup title + own-connection dot (Yan: green =
                    // my line is up). Tap the dot for its label.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Family Chat",
                            fontWeight = FontWeight.Bold,
                            fontSize = 28.sp,
                            lineHeight = 36.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        val dotColor = when (ownConnection) {
                            OwnConnection.ONLINE -> Color(0xFF22C55E)
                            OwnConnection.CONNECTING -> Color(0xFFF59E0B)
                            OwnConnection.OFFLINE -> Color(0xFF9CA3AF)
                        }
                        val dotLabel = when (ownConnection) {
                            OwnConnection.ONLINE -> "အွန်လိုင်း"
                            OwnConnection.CONNECTING -> "ချိတ်ဆက်နေသည်…"
                            OwnConnection.OFFLINE -> "လိုင်းမရ"
                        }
                        Box(
                            Modifier.padding(start = 10.dp).size(28.dp)
                                .clip(CircleShape)
                                .clickable { showConnectionLabel = !showConnectionLabel }
                                .semantics { contentDescription = dotLabel },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier.size(12.dp).clip(CircleShape)
                                    .background(dotColor)
                                    .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                            )
                        }
                        AnimatedVisibility(visible = showConnectionLabel) {
                            Text(
                                dotLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                actions = {
                    // Mockup: one circular light-blue + button. It opens
                    // the existing new-chat / new-group flows.
                    Box(Modifier.padding(end = 12.dp)) {
                        val fabSource = remember { MutableInteractionSource() }
                        FilledIconButton(
                            onClick = { showCreateMenu = true },
                            interactionSource = fabSource,
                            modifier = Modifier.size(48.dp).pressScale(fabSource),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (isGlass()) glassFill(strong = true) else MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                Icons.Default.Add,
                                contentDescription = "အသစ် စတင်ရန်",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showCreateMenu,
                            onDismissRequest = { showCreateMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Chat အသစ် စတင်ရန်") },
                                leadingIcon = {
                                    Icon(Icons.Default.Chat, contentDescription = null)
                                },
                                onClick = {
                                    showCreateMenu = false
                                    showNewChat = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("အဖွဲ့အသစ် ဖွဲ့ရန်") },
                                leadingIcon = {
                                    Icon(Icons.Default.GroupAdd, contentDescription = null)
                                },
                                onClick = {
                                    showCreateMenu = false
                                    showNewGroup = true
                                }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isGlass()) Color.Transparent
                    else MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Box(
                Modifier.fillMaxWidth()
                    .padding(
                        horizontal = if (isGlass()) 14.dp else 0.dp,
                        vertical = if (isGlass()) 10.dp else 0.dp
                    )
                    .glassSurface(RoundedCornerShape(32.dp), strong = true)
            ) {
            NavigationBar(
                containerColor = if (isGlass()) Color.Transparent
                else MaterialTheme.colorScheme.surface
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = {
                        BadgedBox(badge = {
                            if (totalUnread > 0) {
                                Badge(
                                    modifier = Modifier.badgePop(totalUnread),
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ) {
                                    Text(if (totalUnread >= 40) "၄၀+" else burmeseDigits(totalUnread.toString()))
                                }
                            }
                        }) {
                            Icon(Icons.Default.Chat, contentDescription = null)
                        }
                    },
                    label = { Text("စကားဝိုင်းများ") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Groups, contentDescription = null) },
                    label = { Text("မိသားစုဝင်များ") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text("ကိုယ်ရေးအချက်အလက်") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("ဆက်တင်များ") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        val reduceMotion = rememberReduceMotion()
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                if (reduceMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(260)) { it / 6 * dir } +
                        fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(260)) { -it / 6 * dir } +
                            fadeOut(tween(200)))
                }
            },
            label = "tab-switch"
        ) { tab ->
        when (tab) {
            0 -> Column(Modifier.fillMaxSize().padding(padding)) {
                SearchField(
                    value = chatSearch,
                    onValueChange = { chatSearch = it },
                    placeholder = "ရှာဖွေရန်",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    when (val result = chatsResult) {
                        is LoadResult.Loading -> item { SkeletonRows() }
                        is LoadResult.Failed -> item {
                            LoadErrorFeature(result.message) { chatsRetry++ }
                        }
                        is LoadResult.Ready -> if (filteredChats.isEmpty()) item {
                            if (chatSearch.isNotBlank()) {
                                EmptyFeature("ရှာဖွေမှုနှင့် ကိုက်ညီသော Chat မရှိပါ။")
                            } else {
                                EmptyChatsFeature { showNewChat = true }
                            }
                        }
                    }
                    itemsIndexed(filteredChats, key = { _, it -> it.id }) { index, chat ->
                        val draftPreview = appPrefs.getString("draft_" + chat.id, "")
                            .orEmpty().trim()
                        ConversationRow(
                            modifier = Modifier.rowEntrance(chat.id, index),
                            title = titleFor(chat),
                            photoUrl = photoFor(chat),
                            seed = peerIdFor(chat) ?: chat.id,
                            isGroup = chat.type == "group",
                            preview = when {
                                draftPreview.isNotBlank() -> "အကြမ်း: $draftPreview"
                                chat.lastMessage.isBlank() -> "စကားစတင်ရန်"
                                chat.lastMessageSenderId == uid ->
                                    "သင်: ${chat.lastMessage}"
                                chat.type == "group" &&
                                    !chat.lastMessage.startsWith("📞") &&
                                    !chat.lastMessage.startsWith("📹") -> {
                                    val senderName = usersById[chat.lastMessageSenderId]
                                        ?.displayName ?: "မိသားစုဝင်"
                                    "$senderName: ${chat.lastMessage}"
                                }
                                else -> chat.lastMessage
                            },
                            isDraft = draftPreview.isNotBlank(),
                            timestamp = formatChatListTime(chat.lastMessageAtMillis),
                            unreadCount = unreadCounts[chat.id] ?: 0,
                            online = !hideLastSeen && chat.type == "direct" &&
                                isOnlineNow(presenceByUid[peerIdFor(chat)] ?: 0L, serverNowMillis),
                            pinned = chat.id in pinnedChatIds,
                            muted = chat.id in mutedChatIds,
                            onClick = { selectChat(chat) },
                            onTogglePin = {
                                scope.launch {
                                    runCatching {
                                        repository.setPinned(uid, chat.id, chat.id !in pinnedChatIds)
                                    }.onFailure { error = "ထိပ်တွင် ထားခြင်း မအောင်မြင်ပါ။" }
                                }
                            },
                            onToggleMute = {
                                scope.launch {
                                    runCatching {
                                        repository.setMuted(uid, chat.id, chat.id !in mutedChatIds)
                                    }.onFailure { error = "အသံပိတ်ခြင်း မအောင်မြင်ပါ။" }
                                }
                            },
                            onHide = { hideTarget = chat },
                            onMarkRead = {
                                scope.launch {
                                    runCatching { repository.markChatRead(chat.id, uid) }
                                        .onFailure {
                                            error = "ဖတ်ပြီးအဖြစ် မှတ်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                                        }
                                }
                            }
                        )
                    }
                }
            }
            1 -> Column(Modifier.fillMaxSize().padding(padding)) {
                SearchField(
                    value = peopleTabSearch,
                    onValueChange = { peopleTabSearch = it },
                    placeholder = "အမည် သို့မဟုတ် Username ဖြင့် ရှာရန်",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
                val otherUsers = users.filter { it.uid != uid }
                val filteredPeople = if (peopleTabSearch.isBlank()) otherUsers else otherUsers.filter { user ->
                    user.displayName.contains(peopleTabSearch, true) ||
                        user.username.contains(peopleTabSearch.removePrefix("@"), true) ||
                        user.status.contains(peopleTabSearch, true)
                }
                LazyColumn(Modifier.fillMaxSize()) {
                    items(filteredPeople, key = { it.uid }) { user ->
                        PersonRow(
                            user = user,
                            showChatIcon = true,
                            presenceMillis = presenceByUid[user.uid] ?: 0L,
                            hideLastSeen = hideLastSeen,
                            presenceNowMillis = serverNowMillis
                        ) { personSheetUser = user }
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 84.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    }
                    when (val result = usersResult) {
                        is LoadResult.Loading -> item { SkeletonRows() }
                        is LoadResult.Failed -> item { LoadErrorFeature(result.message) { usersRetry++ } }
                        is LoadResult.Ready -> if (filteredPeople.isEmpty()) item {
                            EmptyFeature(
                                if (peopleTabSearch.isNotBlank()) "ရှာဖွေမှုနှင့် ကိုက်ညီသူ မရှိပါ။"
                                else "အခြား အကောင့်များ မရှိသေးပါ။"
                            )
                        }
                    }
                }
            }
            2 -> ProfileScreen(
                uid = uid,
                user = ownUser,
                modifier = Modifier.padding(padding),
                chatCount = visibleChats.size,
                peopleCount = users.count { it.uid != uid },
                hideLastSeen = hideLastSeen,
                onHideLastSeenChange = { setHideLastSeen(it) }
            ) {
                scope.launch {
                    // Remove presence while still authenticated, but never
                    // hang sign-out on a slow/offline delete.
                    runCatching {
                        kotlinx.coroutines.withTimeoutOrNull(2_000) {
                            repository.deletePresence(uid)
                        }
                    }
                    FcmTokenRepository.clearCurrentDeviceTokenInBackground()
                    auth.signOut()
                }
            }
            else -> SettingsScreen(
                darkMode, themeMode, onThemeModeChange,
                appStyle = appStyle,
                onAppStyleChange = onAppStyleChange,
                ownPresenceHidden = hideLastSeen,
                presenceDenied = presenceUnavailable,
                modifier = Modifier.padding(padding)
            )
        }
        }
    }
    // Sliding chat overlay (enter from right, back slides out).
    val chatReduceMotion = rememberReduceMotion()
    AnimatedVisibility(
        visible = selectedChat != null,
        enter = if (chatReduceMotion) fadeIn(tween(0))
            else slideInHorizontally(tween(300)) { it } + fadeIn(tween(200)),
        exit = if (chatReduceMotion) fadeOut(tween(0))
            else slideOutHorizontally(tween(280)) { it } + fadeOut(tween(180))
    ) {
        val chat = retainedChat
        if (chat != null) {
            Box(
                Modifier.fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                GlassBackground(darkMode, enabled = isGlass()) {
                    ChatScreen(
                        chat = chat,
                        uid = uid,
                        repository = repository,
                        title = titleFor(chat),
                        peerPhotoUrl = photoFor(chat),
                        usersById = usersById,
                        allUsers = users,
                        presenceByUid = presenceByUid,
                        hideLastSeen = hideLastSeen,
                        serverOffsetMillis = serverOffsetMillis,
                        darkMode = darkMode,
                        onStartCall = { mode -> startOutgoingCall(chat, mode) },
                        onBack = { selectChat(null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingCallScreen(
    callerName: String,
    callerPhotoUrl: String,
    callerSeed: String,
    mode: String,
    onAccept: () -> Unit,
    onDecline: () -> Unit
) {
    // Ringing is not dismissible with Back; answer or decline explicitly.
    BackHandler { }
    val pulse = rememberInfiniteTransition(label = "incoming-pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Restart),
        label = "pulse-scale"
    )
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Restart),
        label = "pulse-alpha"
    )
    // Second ring, half a cycle behind the first.
    val pulseScale2 by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.45f,
        animationSpec = infiniteRepeatable(
            tween(1100), RepeatMode.Restart, StartOffset(550)
        ),
        label = "pulse-scale-2"
    )
    val pulseAlpha2 by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            tween(1100), RepeatMode.Restart, StartOffset(550)
        ),
        label = "pulse-alpha-2"
    )
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize(), color = DeepNavy) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (mode == "video") "Video ခေါ်ဆိုမှု ရောက်လာသည်" else "ဖုန်းခေါ်ဆိုမှု ရောက်လာသည်",
                    color = Gold,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    callerName,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text("သင့်ကို ခေါ်ဆိုနေပါသည်…", color = Color(0xFFB7C7D9))
            }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(148.dp)
                        .graphicsLayer(scaleX = pulseScale, scaleY = pulseScale)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(Gold)
                )
                Box(
                    Modifier.size(148.dp)
                        .graphicsLayer(scaleX = pulseScale2, scaleY = pulseScale2)
                        .alpha(pulseAlpha2)
                        .clip(CircleShape)
                        .background(Gold)
                )
                Box(
                    Modifier.size(148.dp).clip(CircleShape)
                        .border(3.dp, Gold, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AvatarImage(
                        photoUrl = callerPhotoUrl,
                        name = callerName,
                        seed = callerSeed,
                        size = 148.dp,
                        mockupStyle = false
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = {
                            AppSounds.playCallEnded(context)
                            onDecline()
                        },
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFFCC3344),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            Icons.Default.CallEnd,
                            contentDescription = "ငြင်းပယ်ရန်",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("ငြင်းပယ်ရန်", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FilledIconButton(
                        onClick = {
                            AppSounds.playTap(context)
                            onAccept()
                        },
                        modifier = Modifier.size(72.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color(0xFF1F7A4D),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            if (mode == "video") Icons.Default.VideoCall else Icons.Default.Call,
                            contentDescription = "လက်ခံရန်",
                            modifier = Modifier.size(32.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("လက်ခံရန်", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    // Mockup: plain pill field on #F3F4F6 (surfaceVariant), no outline,
    // no leading icon; the clear button stays once text is typed.
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().glassSurface(RoundedCornerShape(50)).heightIn(min = 52.dp),
        singleLine = true,
        shape = RoundedCornerShape(50),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = {
            Text(
                placeholder,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "ရှာဖွေမှု ရှင်းရန်")
                }
            }
        } else null,
        colors = TextFieldDefaults.colors(
            unfocusedContainerColor = if (isGlass()) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant,
            focusedContainerColor = if (isGlass()) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant,
            disabledContainerColor = if (isGlass()) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface
        )
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    modifier: Modifier = Modifier,
    title: String,
    photoUrl: String,
    seed: String,
    isGroup: Boolean,
    preview: String,
    timestamp: String,
    unreadCount: Int,
    online: Boolean = false,
    pinned: Boolean,
    muted: Boolean,
    isDraft: Boolean = false,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onHide: () -> Unit,
    onMarkRead: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().padding(horizontal = if (isGlass()) 12.dp else 0.dp, vertical = if (isGlass()) 5.dp else 0.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp))
                .combinedClickable(onClick = onClick, onLongClick = { menuExpanded = true })
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                AvatarImage(photoUrl = photoUrl, name = title, seed = seed, size = 56.dp, isGroup = isGroup)
                if (online) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(14.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF1F9D66))
                            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                            .semantics { contentDescription = "အွန်လိုင်း ရှိနေသည်" }
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pinned) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "ထိပ်တွင် ထားထားသည်",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    preview,
                    color = if (isDraft) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 15.sp, lineHeight = 23.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (isDraft || (unreadCount > 0 && !muted)) {
                        FontWeight.SemiBold
                    } else FontWeight.Normal
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (timestamp.isNotEmpty()) {
                    Text(
                        timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (muted) {
                        Icon(
                            Icons.Default.NotificationsOff,
                            contentDescription = "အသံပိတ်ထားသည်",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (unreadCount > 0) {
                        Box(
                            Modifier.badgePop(unreadCount)
                                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                                .clip(CircleShape)
                                .background(
                                    if (muted) MaterialTheme.colorScheme.surfaceVariant
                                    else MaterialTheme.colorScheme.primary
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (unreadCount >= 40) "၄၀+" else burmeseDigits(unreadCount.toString()),
                                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "Chat ရွေးချယ်စရာများ",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text(if (pinned) "ထိပ်မှ ဖယ်ရန်" else "ထိပ်တွင် ထားရန်") },
                        leadingIcon = { Icon(Icons.Default.PushPin, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onTogglePin()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (muted) "အသံပြန်ဖွင့်ရန်" else "အသံပိတ်ထားရန်") },
                        leadingIcon = { Icon(Icons.Default.NotificationsOff, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onToggleMute()
                        }
                    )
                    if (unreadCount > 0) {
                        DropdownMenuItem(
                            text = { Text("ဖတ်ပြီးအဖြစ် မှတ်ရန်") },
                            leadingIcon = {
                                Icon(Icons.Default.Check, contentDescription = null)
                            },
                            onClick = {
                                menuExpanded = false
                                onMarkRead()
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("ဖျောက်ထားရန်") },
                        leadingIcon = { Icon(Icons.Default.Block, contentDescription = null) },
                        onClick = {
                            menuExpanded = false
                            onHide()
                        }
                    )
                }
            }
        }
    }
}

/**
 * Burmese presence line, or "" when unknown/hidden by the viewer.
 * [nowMillis] must be server-adjusted (deviceNow + server offset, see
 * PresenceLogic.kt) so a skewed device clock cannot distort it.
 */
internal fun presenceLabel(
    lastSeenMillis: Long,
    hideLastSeen: Boolean,
    nowMillis: Long
): String {
    if (hideLastSeen || lastSeenMillis <= 0L) return ""
    if (isOnlineNow(lastSeenMillis, nowMillis)) return "အွန်လိုင်း ရှိနေသည်"
    val diffMinutes = (nowMillis - lastSeenMillis) / 60_000
    return when {
        diffMinutes < 1 -> "ခုနက အွန်လိုင်း ရှိခဲ့သည်"
        diffMinutes < 60 ->
            "လွန်ခဲ့သော ${burmeseDigits(diffMinutes.toString())} မိနစ်က အွန်လိုင်း ရှိခဲ့သည်"
        diffMinutes < 24 * 60 -> {
            val hours = diffMinutes / 60
            "လွန်ခဲ့သော ${burmeseDigits(hours.toString())} နာရီက အွန်လိုင်း ရှိခဲ့သည်"
        }
        isYesterday(lastSeenMillis) -> "မနေ့က " + formatMessageTime(lastSeenMillis) + " က အွန်လိုင်း ရှိခဲ့သည်"
        else -> burmeseDateLabel(lastSeenMillis) + " က အွန်လိုင်း ရှိခဲ့သည်"
    }
}

@Composable
internal fun PresenceDot(lastSeenMillis: Long, hideLastSeen: Boolean, nowMillis: Long) {
    if (hideLastSeen || !isOnlineNow(lastSeenMillis, nowMillis)) return
    Box(
        Modifier.size(14.dp).clip(CircleShape)
            .background(Color(0xFF1F9D66))
            .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            .semantics { contentDescription = "အွန်လိုင်း ရှိနေသည်" }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PersonDetailSheet(
    user: FamilyChatUser,
    presenceMillis: Long,
    hideLastSeen: Boolean,
    presenceNowMillis: Long,
    busy: Boolean,
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                AvatarImage(
                    photoUrl = user.photoUrl,
                    name = user.displayName,
                    seed = user.uid,
                    size = 96.dp
                )
                Box(Modifier.align(Alignment.BottomEnd)) {
                    PresenceDot(presenceMillis, hideLastSeen, presenceNowMillis)
                }
            }
            Text(
                user.displayName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (user.username.isNotBlank()) {
                Text(
                    "@${user.username}",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            val presence = presenceLabel(presenceMillis, hideLastSeen, presenceNowMillis)
            if (presence.isNotBlank()) {
                Text(
                    presence,
                    color = if (isOnlineNow(presenceMillis, presenceNowMillis)) {
                        Color(0xFF1F9D66)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (user.status.isNotBlank()) {
                Text(
                    user.status,
                    color = MaterialTheme.colorScheme.tertiary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
            if (user.bio.isNotBlank()) {
                Text(
                    user.bio,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
            if (user.createdAtMillis > 0L) {
                Text(
                    "စတင်သုံးစွဲသည့်ရက် · " +
                        burmeseDateLabel(user.createdAtMillis, withYear = true),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onMessage,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Icon(Icons.Default.Chat, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (busy) "ဖွင့်နေသည်…" else "Message ပို့ရန်")
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onVoiceCall,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                ) {
                    Icon(Icons.Default.Call, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("အသံ ခေါ်ရန်")
                }
                OutlinedButton(
                    onClick = onVideoCall,
                    enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp)
                ) {
                    Icon(Icons.Default.VideoCall, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Video ခေါ်ရန်")
                }
            }
        }
    }
}

@Composable
private fun PersonRow(
    user: FamilyChatUser,
    showChatIcon: Boolean,
    presenceMillis: Long = 0L,
    hideLastSeen: Boolean = false,
    presenceNowMillis: Long = System.currentTimeMillis(),
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = if (isGlass()) 12.dp else 0.dp, vertical = if (isGlass()) 5.dp else 0.dp)
            .glassSurface(RoundedCornerShape(24.dp))
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box {
            AvatarImage(photoUrl = user.photoUrl, name = user.displayName, seed = user.uid, size = 52.dp)
            Box(Modifier.align(Alignment.BottomEnd)) {
                PresenceDot(presenceMillis, hideLastSeen, presenceNowMillis)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                user.displayName,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val presence = presenceLabel(presenceMillis, hideLastSeen, presenceNowMillis)
            Text(
                when {
                    user.status.isNotBlank() -> "@${user.username} · ${user.status}"
                    presence.isNotBlank() -> "@${user.username} · $presence"
                    else -> "@${user.username}"
                },
                color = if (user.status.isNotBlank()) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showChatIcon) {
            Icon(
                Icons.Default.Chat,
                contentDescription = "${user.displayName} နှင့် စကားပြောရန်",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun SkeletonRows() {
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "skeleton-alpha"
    )
    Column(Modifier.fillMaxWidth().alpha(alpha)) {
        repeat(6) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
                Spacer(Modifier.width(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.width(140.dp).height(14.dp).clip(RoundedCornerShape(7.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                    Box(
                        Modifier.width(200.dp).height(12.dp).clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
            }
            HorizontalDivider(
                modifier = Modifier.padding(start = 84.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        }
    }
}

@Composable
private fun EmptyChatsFeature(onNewChat: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(84.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.ChatBubbleOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            "စကားဝိုင်းများ မရှိသေးပါ",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            "မိသားစုဝင်တစ်ဦးနှင့် စကားစတင်ပြောဆိုပါ။",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Button(onClick = onNewChat, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Chat အသစ် စတင်ရန်")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
/** One row of the merged chat timeline: a message or a call-log entry. */
/** A text send that failed outright; shown as a retryable bubble. */

// Stable per-person avatar colors (hash of uid), all readable with white text.
private val AvatarPalette = listOf(
    Color(0xFF17324D), Color(0xFF1F6F5B), Color(0xFF6B3A5B), Color(0xFF8A4B14),
    Color(0xFF375623), Color(0xFF4A3B78), Color(0xFF7A2E2E), Color(0xFF205E73)
)

internal fun avatarColorFor(seed: String): Color =
    AvatarPalette[(seed.hashCode() and Int.MAX_VALUE) % AvatarPalette.size]

@Composable
internal fun AvatarImage(
    photoUrl: String,
    name: String,
    seed: String = name,
    size: androidx.compose.ui.unit.Dp,
    isGroup: Boolean = false,
    // Mockup style: light-blue circle, blue initial (groups included).
    // Call screens pass false to keep their navy/gold identity.
    mockupStyle: Boolean = true
) {
    when {
        photoUrl.isNotBlank() -> AsyncImage(
            model = photoUrl,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape)
        )
        isGroup && !mockupStyle -> Box(
            Modifier.size(size).clip(CircleShape).background(Navy),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Groups,
                contentDescription = name,
                tint = Gold,
                modifier = Modifier.size(size * 0.52f)
            )
        }
        else -> Box(
            Modifier.size(size).clip(CircleShape).background(
                if (mockupStyle) MaterialTheme.colorScheme.primaryContainer
                else avatarColorFor(seed)
            ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                name.trim().take(1).uppercase().ifBlank { "?" },
                color = if (mockupStyle) MaterialTheme.colorScheme.primary
                else Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.38f).sp,
                // Generous line box so tall Burmese initials never clip.
                lineHeight = (size.value * 0.62f).sp
            )
        }
    }
}

@Composable
internal fun LoadErrorFeature(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("ထပ်မံကြိုးစားရန်")
        }
    }
}

@Composable
private fun EmptyFeature(message: String) {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(
            message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

internal fun sameDay(aMillis: Long, bMillis: Long): Boolean {
    if (aMillis <= 0L || bMillis <= 0L) return aMillis == bMillis
    val a = java.util.Calendar.getInstance().apply { timeInMillis = aMillis }
    val b = java.util.Calendar.getInstance().apply { timeInMillis = bMillis }
    return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) &&
        a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
}

private fun isYesterday(millis: Long): Boolean {
    val yesterday = java.util.Calendar.getInstance().apply {
        add(java.util.Calendar.DAY_OF_YEAR, -1)
    }
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    return yesterday.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        yesterday.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
}

internal fun formatMessageTime(millis: Long): String {
    if (millis <= 0L) return ""
    return burmeseDigits(
        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(millis))
    )
}

private fun formatChatListTime(millis: Long): String {
    if (millis <= 0L) return ""
    val now = System.currentTimeMillis()
    return when {
        sameDay(millis, now) -> formatMessageTime(millis)
        isYesterday(millis) -> "မနေ့က"
        else -> burmeseDateLabel(millis)
    }
}

internal fun formatDateChip(millis: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(millis, now) -> "ယနေ့"
        isYesterday(millis) -> "မနေ့က"
        else -> burmeseDateLabel(millis, withYear = true)
    }
}
