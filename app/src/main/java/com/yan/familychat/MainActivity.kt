package com.yan.familychat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Groups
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
import androidx.compose.ui.text.AnnotatedString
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

// Family Chat identity: deep navy + antique gold on warm ivory (light) /
// deep navy (dark). Every Material token is set explicitly so no default
// purple-grey leaks into either scheme.
private val Navy = Color(0xFF17324D)
private val Gold = Color(0xFFE3B341)
private val DeepNavy = Color(0xFF0C1622)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF17324D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD3E0EE),
    onPrimaryContainer = Color(0xFF0B2239),
    inversePrimary = Color(0xFFA9C6E8),
    secondary = Color(0xFF8A6414),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E2B3),
    onSecondaryContainer = Color(0xFF3D2C05),
    tertiary = Color(0xFF1F6F5B),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCDE8DD),
    onTertiaryContainer = Color(0xFF07392C),
    background = Color(0xFFF6F3EC),
    onBackground = Color(0xFF1C2733),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF1C2733),
    surfaceVariant = Color(0xFFE7E0D2),
    onSurfaceVariant = Color(0xFF4E5A66),
    surfaceTint = Color(0xFF17324D),
    inverseSurface = Color(0xFF24384C),
    inverseOnSurface = Color(0xFFF2EEE3),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    outline = Color(0xFF7A8694),
    outlineVariant = Color(0xFFC9C2B2),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFDF8),
    surfaceDim = Color(0xFFE3DCCB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBF8F0),
    surfaceContainer = Color(0xFFF3EEE1),
    surfaceContainerHigh = Color(0xFFECE4D3),
    surfaceContainerHighest = Color(0xFFE5DCC8)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFA9C6E8),
    onPrimary = Color(0xFF0B2239),
    primaryContainer = Color(0xFF274A6B),
    onPrimaryContainer = Color(0xFFD3E0EE),
    inversePrimary = Color(0xFF17324D),
    secondary = Color(0xFFE3B341),
    onSecondary = Color(0xFF3D2C05),
    secondaryContainer = Color(0xFF5C470E),
    onSecondaryContainer = Color(0xFFF3E2B3),
    tertiary = Color(0xFF8FD0BC),
    onTertiary = Color(0xFF07392C),
    tertiaryContainer = Color(0xFF17503F),
    onTertiaryContainer = Color(0xFFCDE8DD),
    background = Color(0xFF0C1622),
    onBackground = Color(0xFFE4EAF1),
    surface = Color(0xFF12202F),
    onSurface = Color(0xFFE4EAF1),
    surfaceVariant = Color(0xFF2A3A4A),
    onSurfaceVariant = Color(0xFFB9C6D2),
    surfaceTint = Color(0xFFA9C6E8),
    inverseSurface = Color(0xFFE4EAF1),
    inverseOnSurface = Color(0xFF1C2733),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    outline = Color(0xFF7E93A6),
    outlineVariant = Color(0xFF3A4C5E),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF1D3042),
    surfaceDim = Color(0xFF0C1622),
    surfaceContainerLowest = Color(0xFF08101A),
    surfaceContainerLow = Color(0xFF101E2C),
    surfaceContainer = Color(0xFF142635),
    surfaceContainerHigh = Color(0xFF1A2F42),
    surfaceContainerHighest = Color(0xFF21394F)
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
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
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
        applyCallWindowFlags(intent)
        pendingDeepLink.value = deepLinkFrom(intent)
        setContent {
            val prefs = getSharedPreferences("family_chat_settings", MODE_PRIVATE)
            var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", false)) }
            FamilyChatTheme(darkMode) {
                AuthGate(
                    darkMode = darkMode,
                    deepLink = pendingDeepLink.value,
                    onDeepLinkConsumed = { pendingDeepLink.value = null }
                ) { enabled ->
                    darkMode = enabled
                    prefs.edit().putBoolean("dark_mode", enabled).apply()
                }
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
private fun FamilyChatTheme(darkMode: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkMode) DarkScheme else LightScheme,
        typography = FamilyTypography,
        shapes = FamilyShapes,
        content = content
    )
}

/** Burmese-first mapping for the common account errors users actually hit. */
private fun burmeseAuthError(e: Exception): String {
    val raw = e.localizedMessage.orEmpty()
    val msg = raw.lowercase()
    return when {
        "username must be 3" in msg ->
            "Username သည် အက္ခရာ ၃–၂၄ လုံး ဖြစ်ရမည်ဖြစ်ပြီး a-z, 0-9, _, ., - သာ သုံးနိုင်ပါသည်။"
        "password must be at least 8" in msg ->
            "Password သည် အနည်းဆုံး အက္ခရာ ၈ လုံး ရှိရပါမည်။"
        "display name must" in msg ->
            "အမည်သည် အက္ခရာ ၁–၆၀ လုံး ဖြစ်ရပါမည်။"
        "already linked to another" in msg || "already in use" in msg || "email-already" in msg ->
            "ဒီ Username ကို အခြားသူတစ်ဦး သုံးထားပြီးပါပြီ။ အခြား Username တစ်ခု ရွေးပေးပါ။"
        "password is invalid" in msg || "invalid-credential" in msg ||
            "invalid_login_credentials" in msg || "no user record" in msg ||
            "user-not-found" in msg || "malformed" in msg || "wrong-password" in msg ->
            "Username သို့မဟုတ် Password မှားနေပါသည်။ ပြန်စစ်ပြီး ထပ်ကြိုးစားပါ။"
        "weak password" in msg || "weak-password" in msg ->
            "Password အားနည်းလွန်းပါသည်။ ပိုရှည်ပြီး ခန့်မှန်းရခက်သော Password သုံးပေးပါ။"
        "too many" in msg || "too-many-requests" in msg ->
            "ကြိုးစားမှု များလွန်းသောကြောင့် ခဏစောင့်ပြီးမှ ထပ်ကြိုးစားပါ။"
        "network" in msg || "unavailable" in msg || "timeout" in msg ->
            "အင်တာနက် ချိတ်ဆက်မှု မရပါ။ ချိတ်ဆက်မှုကို စစ်ဆေးပြီး ထပ်ကြိုးစားပါ။"
        "sign in again" in msg || "sign in first" in msg ->
            "ကျေးဇူးပြု၍ အကောင့်သို့ ပြန်ဝင်ပေးပါ။"
        raw.isNotBlank() -> "မအောင်မြင်ပါ။ ထပ်မံကြိုးစားပါ။ ($raw)"
        else -> "မအောင်မြင်ပါ။ ထပ်မံကြိုးစားပါ။"
    }
}

@Composable
private fun AuthGate(
    darkMode: Boolean,
    deepLink: FamilyChatDeepLink?,
    onDeepLinkConsumed: () -> Unit,
    onDarkModeChange: (Boolean) -> Unit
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
        profileState == "ready" -> FamilyChatApp(darkMode, onDarkModeChange, deepLink, onDeepLinkConsumed)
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
                    scope.launch {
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
                    (!registerMode || displayName.isNotBlank()),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyChatApp(
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
    deepLink: FamilyChatDeepLink?,
    onDeepLinkConsumed: () -> Unit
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
    val selectedChat = chats.firstOrNull { it.id == selectedChatId }
        ?: selectedChatOverride?.takeIf { it.id == selectedChatId }
    fun selectChat(chat: FamilyChatConversation?) {
        selectedChatId = chat?.id
        selectedChatOverride = chat
    }
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var showNewChat by remember { mutableStateOf(false) }
    var peopleSearch by remember { mutableStateOf("") }
    var chatSearch by rememberSaveable { mutableStateOf("") }
    var peopleTabSearch by rememberSaveable { mutableStateOf("") }
    var showNewGroup by remember { mutableStateOf(false) }
    var groupTitle by remember { mutableStateOf("") }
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
    fun acceptCall(call: FamilyCall) {
        acceptedCallId = call.id
        acceptedCallChatId = call.chatId
        acceptedCallerId = call.callerId
        acceptedCalleeId = call.calleeId
        acceptedCallMode = call.mode
        acceptedCallCreatedAt = call.createdAtMillis
    }
    fun clearAcceptedCall() {
        acceptedCallId = null
        acceptedCallChatId = ""
        acceptedCallerId = ""
        acceptedCalleeId = ""
        acceptedCallCreatedAt = 0L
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
                createdAtMillis = acceptedCallCreatedAt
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
            var ringtone: Ringtone? = null
            var vibrator: Vibrator? = null
            if (appPrefs.getBoolean("call_notifications", true)) {
                if (appPrefs.getBoolean("call_sound", true)) {
                    ringtone = runCatching {
                        RingtoneManager.getRingtone(
                            appContext,
                            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                        )?.apply {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
                            play()
                        }
                    }.getOrNull()
                }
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
                                VibrationEffect.createWaveform(longArrayOf(0, 400, 600), 0)
                            )
                        } else {
                            @Suppress("DEPRECATION")
                            vibrator?.vibrate(longArrayOf(0, 400, 600), 0)
                        }
                    }
                }
            }
            onDispose {
                runCatching { ringtone?.stop() }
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

    if (selectedChat != null) {
        ChatScreen(
            chat = selectedChat,
            uid = uid,
            repository = repository,
            title = titleFor(selectedChat),
            peerPhotoUrl = photoFor(selectedChat),
            usersById = usersById,
            darkMode = darkMode,
            onStartCall = { mode -> startOutgoingCall(selectedChat, mode) },
            onBack = { selectChat(null) }
        )
        return
    }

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
                    if (filteredUsers.isEmpty()) {
                        Text(
                            "လူမတွေ့ပါ။ အရင်ဆုံး အကောင့်ဖွင့်ခိုင်းပါ။",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(filteredUsers, key = { it.uid }) { user ->
                                PersonRow(user = user, showChatIcon = false) {
                                    scope.launch {
                                        try {
                                            val id = repository.createDirectConversation(uid, user.uid)
                                            selectChat(
                                                chats.firstOrNull { it.id == id }
                                                    ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                            )
                                            showNewChat = false
                                            peopleSearch = ""
                                        } catch (e: Exception) {
                                            error = "Chat ဖွင့်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 76.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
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
                    Text(
                        "အဖွဲ့ဝင်များ ရွေးပါ (အခြား ၉ ဦးအထိ)",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(users.filter { it.uid != uid }, key = { it.uid }) { user ->
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable {
                                        selectedGroupMembers = if (user.uid in selectedGroupMembers) {
                                            selectedGroupMembers - user.uid
                                        } else if (selectedGroupMembers.size < 9) {
                                            selectedGroupMembers + user.uid
                                        } else selectedGroupMembers
                                    }
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = user.uid in selectedGroupMembers,
                                    onCheckedChange = { checked ->
                                        selectedGroupMembers = if (checked) {
                                            if (selectedGroupMembers.size < 9) selectedGroupMembers + user.uid
                                            else selectedGroupMembers
                                        } else selectedGroupMembers - user.uid
                                    }
                                )
                                AvatarImage(photoUrl = user.photoUrl, name = user.displayName, seed = user.uid, size = 40.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(user.displayName, color = MaterialTheme.colorScheme.onSurface)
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
                                selectChat(FamilyChatConversation(id, members, "group", groupTitle.trim(), "", ""))
                                showNewGroup = false
                                groupTitle = ""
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "Family Chat",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            ownUser?.let { "${it.displayName} · @${it.username}" } ?: "မိသားစုအတွက်",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showNewChat = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Chat အသစ် စတင်ရန်")
                    }
                    IconButton(onClick = { showNewGroup = true }) {
                        Icon(Icons.Default.GroupAdd, contentDescription = "အဖွဲ့အသစ် ဖွဲ့ရန်")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = {
                        BadgedBox(badge = {
                            if (totalUnread > 0) {
                                Badge(containerColor = Gold, contentColor = Navy) {
                                    Text(if (totalUnread >= 40) "40+" else totalUnread.toString())
                                }
                            }
                        }) {
                            Icon(Icons.Default.Chat, contentDescription = null)
                        }
                    },
                    label = { Text("စကားဝိုင်းများ") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Groups, contentDescription = null) },
                    label = { Text("မိသားစုဝင်များ") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Person, contentDescription = null) },
                    label = { Text("ကိုယ်ရေးအချက်အလက်") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("ဆက်တင်များ") }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when (selectedTab) {
            0 -> Column(Modifier.fillMaxSize().padding(padding)) {
                SearchField(
                    value = chatSearch,
                    onValueChange = { chatSearch = it },
                    placeholder = "Chat ရှာရန်",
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
                    items(filteredChats, key = { it.id }) { chat ->
                        ConversationRow(
                            title = titleFor(chat),
                            photoUrl = photoFor(chat),
                            seed = peerIdFor(chat) ?: chat.id,
                            isGroup = chat.type == "group",
                            preview = when {
                                chat.lastMessage.isBlank() -> "စကားစတင်ရန်"
                                chat.lastMessageSenderId == uid -> "သင်: ${chat.lastMessage}"
                                else -> chat.lastMessage
                            },
                            timestamp = formatChatListTime(chat.lastMessageAtMillis),
                            unreadCount = unreadCounts[chat.id] ?: 0,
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
                            onHide = { hideTarget = chat }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 84.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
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
                        PersonRow(user = user, showChatIcon = true) {
                            scope.launch {
                                try {
                                    val id = repository.createDirectConversation(uid, user.uid)
                                    selectChat(
                                        chats.firstOrNull { it.id == id }
                                            ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                    )
                                } catch (e: Exception) {
                                    error = "Chat ဖွင့်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                                }
                            }
                        }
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
                peopleCount = users.count { it.uid != uid }
            ) {
                FcmTokenRepository.clearCurrentDeviceTokenInBackground()
                auth.signOut()
            }
            else -> SettingsScreen(darkMode, onDarkModeChange, modifier = Modifier.padding(padding))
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
                    Modifier.size(148.dp).clip(CircleShape)
                        .border(3.dp, Gold, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    AvatarImage(
                        photoUrl = callerPhotoUrl,
                        name = callerName,
                        seed = callerSeed,
                        size = 148.dp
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
                        onClick = onDecline,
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
                        onClick = onAccept,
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
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = RoundedCornerShape(28.dp),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (value.isNotEmpty()) {
            {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "ရှာဖွေမှု ရှင်းရန်")
                }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    title: String,
    photoUrl: String,
    seed: String,
    isGroup: Boolean,
    preview: String,
    timestamp: String,
    unreadCount: Int,
    pinned: Boolean,
    muted: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleMute: () -> Unit,
    onHide: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = { menuExpanded = true })
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarImage(photoUrl = photoUrl, name = title, seed = seed, size = 52.dp, isGroup = isGroup)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (pinned) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "ထိပ်တွင် ထားထားသည်",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    preview,
                    color = if (unreadCount > 0 && !muted) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = if (unreadCount > 0 && !muted) FontWeight.SemiBold else FontWeight.Normal
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (timestamp.isNotEmpty()) {
                    Text(
                        timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unreadCount > 0 && !muted) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (unreadCount > 0 && !muted) FontWeight.Bold else FontWeight.Normal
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
                            Modifier.clip(CircleShape)
                                .background(
                                    if (muted) MaterialTheme.colorScheme.surfaceVariant else Gold
                                )
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (unreadCount >= 40) "40+" else unreadCount.toString(),
                                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else Navy,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Chat ရွေးချယ်စရာများ")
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

@Composable
private fun PersonRow(user: FamilyChatUser, showChatIcon: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarImage(photoUrl = user.photoUrl, name = user.displayName, seed = user.uid, size = 52.dp)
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
            Text(
                if (user.status.isNotBlank()) "@${user.username} · ${user.status}"
                else "@${user.username}",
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
@Composable
private fun ChatScreen(
    chat: FamilyChatConversation,
    uid: String,
    repository: FirebaseChatRepository,
    title: String,
    peerPhotoUrl: String = "",
    usersById: Map<String, FamilyChatUser>,
    darkMode: Boolean,
    onStartCall: (String) -> Unit,
    onBack: () -> Unit
) {
    // System Back returns to the chat list instead of leaving the app.
    BackHandler { onBack() }
    // Load the latest 100 messages; "load older" raises the window.
    var messageLimit by rememberSaveable(chat.id) { mutableLongStateOf(100L) }
    var messagesRetry by remember(chat.id) { mutableIntStateOf(0) }
    val messagesResult by remember(chat.id, messageLimit, messagesRetry) {
        repository.observeMessagesResult(chat.id, messageLimit)
    }.collectAsState(initial = LoadResult.Loading)
    val messages = (messagesResult as? LoadResult.Ready)?.value ?: emptyList()
    val typingUsers by repository.observeTyping(chat.id).collectAsState(initial = emptyList())
    val othersTyping = typingUsers.filter { it != uid }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val prefs = remember { context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE) }
    val (outgoingBubbleColor, outgoingTextColor) =
        chatBubbleColors(prefs.getString("chat_color", "navy") ?: "navy", darkMode)
    var draft by rememberSaveable(chat.id) { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<FamilyChatMessage?>(null) }
    var editingMessageId by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<FamilyChatMessage?>(null) }
    var menuMessageId by remember { mutableStateOf<String?>(null) }
    var reactionPickerMessageId by remember { mutableStateOf<String?>(null) }
    var typingJob by remember { mutableStateOf<Job?>(null) }
    val sendMutex = remember(chat.id) { kotlinx.coroutines.sync.Mutex() }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(error) {
        val msg = error
        if (msg.isNotBlank()) {
            error = ""
            snackbarHostState.showSnackbar(msg)
        }
    }
    val messageListState = rememberLazyListState()
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    val loadOlderOffset = if (messages.size >= messageLimit) 1 else 0
    LaunchedEffect(messages.size, othersTyping.isNotEmpty()) {
        if (messages.isNotEmpty()) {
            val lastVisibleIndex = messageListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            val typingOffset = if (othersTyping.isNotEmpty()) 1 else 0
            val lastIndex = messages.lastIndex + loadOlderOffset + typingOffset
            val wasNearBottom = lastVisibleIndex == null || lastVisibleIndex >= lastIndex - 2
            if (wasNearBottom) messageListState.animateScrollToItem(lastIndex)
        }
    }
    var pendingAnchorId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(messages) {
        val anchor = pendingAnchorId ?: return@LaunchedEffect
        val index = messages.indexOfFirst { it.id == anchor }
        if (index >= 0) {
            messageListState.scrollToItem(index + loadOlderOffset)
            pendingAnchorId = null
        }
    }
    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            delay(1600)
            highlightedMessageId = null
        }
    }
    val toneGenerator = remember { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65) }
    DisposableEffect(Unit) { onDispose { toneGenerator.release() } }
    // Track the open chat so the FCM service can suppress its notification.
    DisposableEffect(chat.id) {
        AppForegroundState.activeChatId = chat.id
        onDispose {
            if (AppForegroundState.activeChatId == chat.id) {
                AppForegroundState.activeChatId = null
            }
        }
    }
    // Seen receipts only while the app is actually in the foreground.
    var isForeground by remember { mutableStateOf(AppForegroundState.isForeground) }
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> isForeground = true
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> isForeground = false
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(messages, chat.id, isForeground) {
        if (!isForeground) return@LaunchedEffect
        val unread = messages.filter { it.senderId != uid && uid !in it.seenBy }.map { it.id }
        if (unread.isNotEmpty()) runCatching { repository.markSeen(chat.id, unread, uid) }
    }
    DisposableEffect(chat.id) {
        onDispose {
            typingJob?.cancel()
            scope.launch { runCatching { repository.setTyping(chat.id, uid, false) } }
        }
    }

    if (deleteTarget != null) {
        val target = deleteTarget!!
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("message ဖျက်ရန်") },
            text = { Text("ဒီ message ကို အားလုံးအတွက် ဖျက်မည်လား။ ပြန်လည်ရယူ၍ မရပါ။") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    if (replyTarget?.id == target.id) replyTarget = null
                    if (editingMessageId == target.id) {
                        editingMessageId = null
                        draft = ""
                    }
                    scope.launch {
                        runCatching { repository.deleteMessage(chat.id, target.id) }
                            .onFailure { error = "message ဖျက်၍မရပါ။ ထပ်မံကြိုးစားပါ။" }
                    }
                }) { Text("ဖျက်ရန်", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("မဖျက်တော့ပါ") }
            }
        )
    }

    val peerUser = usersById[chat.memberIds.firstOrNull { it != uid }]
    val headerSubtitle = when {
        othersTyping.isNotEmpty() -> "ရိုက်နေသည်…"
        chat.type == "group" -> "အဖွဲ့ဝင် ${chat.memberIds.size} ဦး"
        !peerUser?.username.isNullOrBlank() -> "@${peerUser?.username}"
        else -> ""
    }
    // Receipts only under the last own message, not every bubble.
    val lastOwnMessageId = messages.lastOrNull { it.senderId == uid && !it.deleted }?.id

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarImage(
                            photoUrl = peerPhotoUrl,
                            name = title,
                            seed = peerUser?.uid ?: chat.id,
                            size = 40.dp,
                            isGroup = chat.type == "group"
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (headerSubtitle.isNotEmpty()) {
                                Text(
                                    headerSubtitle,
                                    color = if (othersTyping.isNotEmpty()) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "နောက်သို့ ပြန်ရန်")
                    }
                },
                actions = {
                    // Calls are 1-to-1 only; hide the buttons in group chats
                    // instead of erroring after a tap.
                    if (chat.type == "direct") {
                        IconButton(onClick = { onStartCall("audio") }) {
                            Icon(Icons.Default.Call, contentDescription = "အသံ ခေါ်ဆိုရန်")
                        }
                        IconButton(onClick = { onStartCall("video") }) {
                            Icon(Icons.Default.VideoCall, contentDescription = "Video ခေါ်ဆိုရန်")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .navigationBarsPadding().imePadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (editingMessageId != null) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Row(
                            Modifier.padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "message ပြင်နေသည်",
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                style = MaterialTheme.typography.bodySmall
                            )
                            IconButton(onClick = {
                                editingMessageId = null
                                draft = ""
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "ပြင်ခြင်း မလုပ်တော့ပါ")
                            }
                        }
                    }
                } else if (replyTarget != null) {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        Row(
                            Modifier.padding(start = 14.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(
                                    usersById[replyTarget!!.senderId]?.displayName
                                        ?: if (replyTarget!!.senderId == uid) "သင်" else "မိသားစုဝင်",
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    replyTarget!!.text.take(90),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { replyTarget = null }) {
                                Icon(Icons.Default.Close, contentDescription = "ပြန်ဖြေခြင်း မလုပ်တော့ပါ")
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        TextField(
                            value = draft,
                            onValueChange = {
                                if (it.length <= 4000) {
                                    draft = it
                                    if (editingMessageId == null) {
                                        typingJob?.cancel()
                                        typingJob = scope.launch {
                                            delay(250)
                                            runCatching { repository.setTyping(chat.id, uid, it.isNotBlank()) }
                                            if (it.isNotBlank()) {
                                                delay(5_000)
                                                if (draft.isNotBlank()) {
                                                    runCatching { repository.setTyping(chat.id, uid, false) }
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("message ရေးရန်…") },
                            maxLines = 4,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                disabledIndicatorColor = Color.Transparent
                            )
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    val sendEnabled = draft.isNotBlank()
                    FilledIconButton(
                        onClick = {
                            val textToSend = draft.trim()
                            if (textToSend.isEmpty()) return@FilledIconButton
                            val editingId = editingMessageId
                            if (editingId != null) {
                                scope.launch {
                                    runCatching { repository.editMessage(chat.id, editingId, textToSend) }
                                        .onSuccess {
                                            if (editingMessageId == editingId) {
                                                editingMessageId = null
                                                draft = ""
                                            }
                                        }
                                        .onFailure { error = "message ပြင်၍မရပါ။ ထပ်မံကြိုးစားပါ။" }
                                }
                            } else {
                                val replyToSend = replyTarget
                                // Clear immediately, but keep Send available for the
                                // next draft even while this message is uploading.
                                draft = ""
                                replyTarget = null
                                typingJob?.cancel()
                                typingJob = null
                                scope.launch {
                                    try {
                                        sendMutex.withLock {
                                            runCatching { repository.setTyping(chat.id, uid, false) }
                                            repository.sendTextMessage(
                                                chat.id, uid, textToSend,
                                                replyToSend?.id.orEmpty(),
                                                replyToSend?.text.orEmpty()
                                            )
                                            if (prefs.getBoolean("send_sound", true)) {
                                                toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 90)
                                            }
                                        }
                                    } catch (e: Exception) {
                                        // Do not overwrite a newer draft typed while
                                        // this send was in flight.
                                        if (draft.isBlank()) {
                                            draft = textToSend
                                            replyTarget = replyToSend
                                        }
                                        error = "message ပို့၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                                    }
                                }
                            }
                        },
                        enabled = sendEnabled,
                        modifier = Modifier.size(52.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = Gold,
                            contentColor = Navy,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(
                            if (editingMessageId != null) Icons.Default.Check else Icons.Default.Send,
                            contentDescription = if (editingMessageId != null) "သိမ်းရန်" else "ပို့ရန်",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                if (draft.length > 3500) {
                    Text(
                        "${draft.length}/4000",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (draft.length >= 4000) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 60.dp)
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (messages.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                when (val result = messagesResult) {
                    is LoadResult.Loading -> CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary
                    )
                    is LoadResult.Failed -> LoadErrorFeature(result.message) { messagesRetry++ }
                    is LoadResult.Ready -> Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Default.ChatBubbleOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            "message မရှိသေးပါ။ နှုတ်ဆက်လိုက်ပါ။",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
                state = messageListState,
                contentPadding = PaddingValues(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (messages.size >= messageLimit) {
                    item(key = "load-older") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = {
                                pendingAnchorId = messages.firstOrNull()?.id
                                messageLimit += 100L
                            }) { Text("အရင် message များ ထပ်ကြည့်ရန်") }
                        }
                    }
                }
                itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                    val own = message.senderId == uid
                    val prev = messages.getOrNull(index - 1)
                    val next = messages.getOrNull(index + 1)
                    fun groupedWith(other: FamilyChatMessage?): Boolean =
                        other != null && other.senderId == message.senderId &&
                            sameDay(other.createdAtMillis, message.createdAtMillis) &&
                            abs(other.createdAtMillis - message.createdAtMillis) < 5 * 60_000L
                    val samePrev = groupedWith(prev)
                    val sameNext = groupedWith(next)
                    val showDateChip = prev == null ||
                        !sameDay(prev.createdAtMillis, message.createdAtMillis)
                    var horizontalDrag by remember(message.id) { mutableFloatStateOf(0f) }
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = if (own) Alignment.End else Alignment.Start
                    ) {
                        if (showDateChip && message.createdAtMillis > 0L) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        formatDateChip(message.createdAtMillis),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        } else if (!samePrev) {
                            Spacer(Modifier.height(8.dp))
                        }
                        if (chat.type == "group" && !own && !samePrev) {
                            Text(
                                usersById[message.senderId]?.displayName ?: "မိသားစုဝင်",
                                style = MaterialTheme.typography.labelMedium,
                                color = avatarColorFor(message.senderId),
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                            )
                        }
                        val isHighlighted = highlightedMessageId == message.id
                        val bubbleColor by animateColorAsState(
                            targetValue = when {
                                isHighlighted -> Gold
                                message.deleted -> MaterialTheme.colorScheme.surfaceVariant
                                own -> outgoingBubbleColor
                                else -> MaterialTheme.colorScheme.surface
                            },
                            label = "message-highlight"
                        )
                        val bubbleShape = if (own) {
                            RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = if (samePrev) 6.dp else 18.dp,
                                bottomEnd = if (sameNext) 6.dp else 4.dp,
                                bottomStart = 18.dp
                            )
                        } else {
                            RoundedCornerShape(
                                topStart = if (samePrev) 6.dp else 18.dp,
                                topEnd = 18.dp,
                                bottomEnd = 18.dp,
                                bottomStart = if (sameNext) 6.dp else 4.dp
                            )
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val maxBubbleWidth = maxWidth * 0.75f
                            Box(Modifier.fillMaxWidth()) {
                                // Swipe-to-reply affordance behind the bubble.
                                if (!message.deleted && horizontalDrag > 4f) {
                                    Icon(
                                        Icons.Default.Reply,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.align(Alignment.CenterStart)
                                            .alpha((horizontalDrag / 64f).coerceIn(0f, 1f))
                                    )
                                }
                                Box(
                                    Modifier.align(if (own) Alignment.CenterEnd else Alignment.CenterStart)
                                        .widthIn(max = maxBubbleWidth)
                                        .offset { IntOffset(horizontalDrag.roundToInt(), 0) }
                                ) {
                                    val bubbleModifier = if (message.deleted) {
                                        Modifier
                                    } else {
                                        Modifier
                                            .pointerInput(message.id) {
                                                detectHorizontalDragGestures(
                                                    onHorizontalDrag = { change, amount ->
                                                        horizontalDrag =
                                                            (horizontalDrag + amount).coerceIn(0f, 96f)
                                                        change.consume()
                                                    },
                                                    onDragEnd = {
                                                        if (horizontalDrag >= 64f) {
                                                            replyTarget = message
                                                            editingMessageId = null
                                                            menuMessageId = null
                                                            reactionPickerMessageId = null
                                                        }
                                                        horizontalDrag = 0f
                                                    },
                                                    onDragCancel = { horizontalDrag = 0f }
                                                )
                                            }
                                            .combinedClickable(
                                                // Tap no longer replies; it only
                                                // dismisses open overlays.
                                                onClick = {
                                                    menuMessageId = null
                                                    reactionPickerMessageId = null
                                                },
                                                onLongClick = { menuMessageId = message.id }
                                            )
                                    }
                                    Surface(
                                        color = bubbleColor,
                                        shape = bubbleShape,
                                        border = if (!own && !isHighlighted) {
                                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                        } else null,
                                        modifier = bubbleModifier
                                    ) {
                                        Column(
                                            Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                        ) {
                                            if (message.deleted) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        Icons.Default.Block,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        "ဖျက်ထားသော message",
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        fontStyle = FontStyle.Italic,
                                                        style = MaterialTheme.typography.bodyMedium
                                                    )
                                                }
                                            } else {
                                                if (message.replyToText.isNotBlank()) {
                                                    Surface(
                                                        shape = MaterialTheme.shapes.small,
                                                        color = if (own) {
                                                            Color.White.copy(alpha = 0.18f)
                                                        } else {
                                                            MaterialTheme.colorScheme.primaryContainer
                                                        },
                                                        modifier = Modifier.padding(bottom = 6.dp)
                                                            .clickable {
                                                                val originalIndex = messages.indexOfFirst {
                                                                    it.id == message.replyToMessageId
                                                                }
                                                                if (originalIndex >= 0) {
                                                                    scope.launch {
                                                                        messageListState.animateScrollToItem(
                                                                            originalIndex + loadOlderOffset
                                                                        )
                                                                    }
                                                                    highlightedMessageId = message.replyToMessageId
                                                                }
                                                            }
                                                    ) {
                                                        Text(
                                                            "↪ ${message.replyToText.take(90)}",
                                                            color = if (own) outgoingTextColor
                                                            else MaterialTheme.colorScheme.onPrimaryContainer,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(
                                                                horizontal = 10.dp, vertical = 6.dp
                                                            )
                                                        )
                                                    }
                                                }
                                                Text(
                                                    message.text,
                                                    color = when {
                                                        isHighlighted -> Navy
                                                        own -> outgoingTextColor
                                                        else -> MaterialTheme.colorScheme.onSurface
                                                    },
                                                    style = MaterialTheme.typography.bodyLarge
                                                )
                                            }
                                        }
                                    }
                                    // Long-press menu overlays the bubble; it
                                    // never pushes messages around in-flow.
                                    DropdownMenu(
                                        expanded = menuMessageId == message.id,
                                        onDismissRequest = { menuMessageId = null }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("ပြန်ဖြေရန်") },
                                            leadingIcon = { Icon(Icons.Default.Reply, contentDescription = null) },
                                            onClick = {
                                                menuMessageId = null
                                                editingMessageId = null
                                                replyTarget = message
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("ကူးယူရန်") },
                                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                            onClick = {
                                                menuMessageId = null
                                                clipboard.setText(AnnotatedString(message.text))
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("ကူးယူပြီးပါပြီ။")
                                                }
                                            }
                                        )
                                        if (own) {
                                            DropdownMenuItem(
                                                text = { Text("ပြင်ရန်") },
                                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                                onClick = {
                                                    menuMessageId = null
                                                    replyTarget = null
                                                    editingMessageId = message.id
                                                    draft = message.text
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "ဖျက်ရန်",
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Default.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                onClick = {
                                                    menuMessageId = null
                                                    deleteTarget = message
                                                }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("တုံ့ပြန်ရန်") },
                                            leadingIcon = { Icon(Icons.Default.AddReaction, contentDescription = null) },
                                            onClick = {
                                                menuMessageId = null
                                                reactionPickerMessageId = message.id
                                            }
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = reactionPickerMessageId == message.id,
                                        onDismissRequest = { reactionPickerMessageId = null }
                                    ) {
                                        val emojis = listOf("👍", "❤️", "😂", "😮", "😢", "😡", "🙏", "🔥")
                                        emojis.chunked(4).forEach { rowEmojis ->
                                            Row(Modifier.padding(horizontal = 6.dp)) {
                                                rowEmojis.forEach { emoji ->
                                                    TextButton(
                                                        contentPadding = PaddingValues(
                                                            horizontal = 6.dp, vertical = 2.dp
                                                        ),
                                                        onClick = {
                                                            reactionPickerMessageId = null
                                                            scope.launch {
                                                                val selected = message.reactions[uid] == emoji
                                                                runCatching {
                                                                    repository.setReaction(
                                                                        chat.id, message.id, uid,
                                                                        if (selected) null else emoji
                                                                    )
                                                                }.onFailure {
                                                                    error = "တုံ့ပြန်မှု မအောင်မြင်ပါ။"
                                                                }
                                                            }
                                                        }
                                                    ) {
                                                        Text(emoji, style = MaterialTheme.typography.titleMedium)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (!message.deleted && message.reactions.isNotEmpty()) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.offset(y = (-6).dp)
                                    .padding(start = if (own) 0.dp else 8.dp, end = if (own) 8.dp else 0.dp)
                            ) {
                                Text(
                                    message.reactions.entries.groupBy { it.value }.entries
                                        .joinToString("  ") { (emoji, entries) -> "$emoji ${entries.size}" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                        val showReceipt = own && message.id == lastOwnMessageId
                        if (!sameNext || showReceipt) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(
                                    start = 8.dp, end = 8.dp, top = 2.dp, bottom = 2.dp
                                )
                            ) {
                                val timeLabel = formatMessageTime(message.createdAtMillis)
                                if (timeLabel.isNotEmpty()) {
                                    Text(
                                        timeLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!message.deleted && message.editedAtMillis > 0L) {
                                    Text(
                                        "ပြင်ထားသည်",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontStyle = FontStyle.Italic
                                    )
                                }
                                if (showReceipt) {
                                    val seenCount = message.seenBy.count { it != uid }
                                    val delivered = message.deliveredTo.any { it != uid }
                                    Text(
                                        when {
                                            chat.type == "group" && seenCount > 0 ->
                                                "ကြည့်ပြီး $seenCount ဦး"
                                            seenCount > 0 -> "ကြည့်ပြီး"
                                            delivered -> "ရောက်ပြီး"
                                            else -> "ပို့ပြီး"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (seenCount > 0) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        fontWeight = if (seenCount > 0) FontWeight.SemiBold
                                        else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
                if (othersTyping.isNotEmpty()) {
                    item(key = "typing") {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                            Spacer(Modifier.height(8.dp))
                            if (chat.type == "group") {
                                Text(
                                    othersTyping.mapNotNull { usersById[it]?.displayName }
                                        .joinToString(", ")
                                        .ifBlank { "မိသားစုဝင်" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(
                                    topStart = 6.dp, topEnd = 18.dp,
                                    bottomEnd = 18.dp, bottomStart = 4.dp
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                TypingDots()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
            .semantics { contentDescription = "ရိုက်နေသည်" },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(450, delayMillis = index * 150),
                    RepeatMode.Reverse
                ),
                label = "typing-dot-$index"
            )
            Box(
                Modifier.size(8.dp).alpha(alpha).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
}

// Stable per-person avatar colors (hash of uid), all readable with white text.
private val AvatarPalette = listOf(
    Color(0xFF17324D), Color(0xFF1F6F5B), Color(0xFF6B3A5B), Color(0xFF8A4B14),
    Color(0xFF375623), Color(0xFF4A3B78), Color(0xFF7A2E2E), Color(0xFF205E73)
)

private fun avatarColorFor(seed: String): Color =
    AvatarPalette[(seed.hashCode() and Int.MAX_VALUE) % AvatarPalette.size]

@Composable
private fun AvatarImage(
    photoUrl: String,
    name: String,
    seed: String = name,
    size: androidx.compose.ui.unit.Dp,
    isGroup: Boolean = false
) {
    when {
        isGroup -> Box(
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
        photoUrl.isNotBlank() -> AsyncImage(
            model = photoUrl,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape)
        )
        else -> Box(
            Modifier.size(size).clip(CircleShape).background(avatarColorFor(seed)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                name.trim().take(1).uppercase().ifBlank { "?" },
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.4f).sp
            )
        }
    }
}

@Composable
private fun LoadErrorFeature(message: String, onRetry: () -> Unit) {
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

private fun sameDay(aMillis: Long, bMillis: Long): Boolean {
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

private fun formatMessageTime(millis: Long): String {
    if (millis <= 0L) return ""
    return java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(millis))
}

private fun formatChatListTime(millis: Long): String {
    if (millis <= 0L) return ""
    val now = System.currentTimeMillis()
    val pattern = when {
        sameDay(millis, now) -> "HH:mm"
        isYesterday(millis) -> return "မနေ့က"
        else -> "d MMM"
    }
    return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
        .format(java.util.Date(millis))
}

private fun formatDateChip(millis: Long): String {
    val now = System.currentTimeMillis()
    return when {
        sameDay(millis, now) -> "ယနေ့"
        isYesterday(millis) -> "မနေ့က"
        else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault())
            .format(java.util.Date(millis))
    }
}
