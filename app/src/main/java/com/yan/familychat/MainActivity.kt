package com.yan.familychat

import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.content.pm.PackageManager
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

private val Navy = Color(0xFF17324D)
private val Teal = Color(0xFF19A7A0)
private val Page = Color(0xFFF5F7FA)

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
    val scheme = if (darkMode) {
        darkColorScheme(
            primary = Color(0xFF8AB4F8),
            secondary = Color(0xFF80CBC4),
            background = Color(0xFF101418),
            surface = Color(0xFF1B222A)
        )
    } else {
        lightColorScheme(primary = Navy, secondary = Teal, background = Page, surface = Color.White)
    }
    MaterialTheme(colorScheme = scheme, content = content)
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
    val scope = rememberCoroutineScope()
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
                profileError = e.localizedMessage ?: "Could not check account profile."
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
        else -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Teal)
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
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Finish account setup", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Account ဖွင့်ပြီးပါပြီ။ Profile သိမ်းဆည်းမှု မပြီးသေးသောကြောင့် အောက်ပါအချက်အလက်များကို ဖြည့်ပြီး ထပ်မံကြိုးစားပါ။", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(username, { username = it.trimStart() }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(displayName, { displayName = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (message.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(message, color = Color(0xFFB3261E), fontSize = 13.sp)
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
                        message = e.localizedMessage ?: "Profile setup failed. Please try again."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && username.isNotBlank() && displayName.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Please wait…" else "Retry profile setup") }
        TextButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}

@Composable
private fun ProfileCheckErrorScreen(message: String, onRetry: () -> Unit, onSignOut: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Connection problem", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(8.dp))
        Text(message, color = Color(0xFFB3261E))
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Retry") }
        TextButton(onClick = onSignOut) { Text("Sign out") }
    }
}

@Composable
private fun AuthScreen() {
    val repository = remember { FirebaseAccountRepository() }
    val scope = rememberCoroutineScope()
    var registerMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Family Chat", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("မိသားစုနှင့် မိတ်ဆွေများအတွက် Messenger", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (registerMode) "Create account" else "Sign in", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                OutlinedTextField(username, { username = it.trimStart() }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation())
                if (registerMode) OutlinedTextField(displayName, { displayName = it }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                if (message.isNotBlank()) Text(message, color = Color(0xFFB3261E), fontSize = 13.sp)
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            message = ""
                            try {
                                if (registerMode) repository.register(username, password, displayName)
                                else repository.signIn(username, password)
                            } catch (e: Exception) {
                                message = e.localizedMessage ?: "Something went wrong. Please try again."
                            } finally { busy = false }
                        }
                    },
                    enabled = !busy && username.isNotBlank() && password.isNotBlank() && (!registerMode || displayName.isNotBlank()),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Please wait…" else if (registerMode) "Register" else "Sign in") }
                TextButton(onClick = { registerMode = !registerMode; message = ""; password = "" }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (registerMode) "Already have an account? Sign in" else "Create a new account")
                }
                Text("Email မလိုပါ။ Username နှင့် Password ဖြင့် Account ဖွင့်နိုင်ပါတယ်။", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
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
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val appPrefs = remember {
        appContext.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE)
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
    val scope = rememberCoroutineScope()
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
    var showNewGroup by remember { mutableStateOf(false) }
    var groupTitle by remember { mutableStateOf("") }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var groupBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val usersById = users.associateBy { it.uid }
    fun titleFor(chat: FamilyChatConversation): String =
        if (chat.type == "group") chat.title.ifBlank { "Group chat" }
        else usersById[chat.memberIds.firstOrNull { it != uid }]?.displayName ?: "Private chat"
    fun photoFor(chat: FamilyChatConversation): String =
        if (chat.type == "group") ""
        else usersById[chat.memberIds.firstOrNull { it != uid }]?.photoUrl.orEmpty()

    val callRepository = remember { FirebaseCallRepository() }
    // Startup sweep: end own stale ringing calls left by a killed app.
    LaunchedEffect(uid) {
        runCatching { callRepository.endStaleOutgoingCalls(uid) }
    }
    val incomingCalls by callRepository.observeIncomingCalls(uid).collectAsState(initial = emptyList())
    var acceptedIncomingCall by remember { mutableStateOf<FamilyCall?>(null) }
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
    val busyInCall = acceptedIncomingCall != null || AppForegroundState.inCall
    // Busy: auto-reject a new incoming call instead of overlaying a dialog
    // on the active call.
    LaunchedEffect(pendingIncomingCall?.id, busyInCall) {
        val pending = pendingIncomingCall ?: return@LaunchedEffect
        if (busyInCall && pending.id != acceptedIncomingCall?.id) {
            markHandled(pending.id)
            callRepository.updateStatusFireAndForget(pending.id, "rejected", uid)
            CallNotifications.cancelIncoming(appContext, pending.id)
        }
    }

    // Notification tap: open the chat once the conversation list has loaded.
    // A call tap surfaces the ringing dialog; the Answer action auto-accepts.
    LaunchedEffect(deepLink, chats, incomingCalls, handledCallIds) {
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
                        call != null && busyInCall && call.id != acceptedIncomingCall?.id -> {
                            // Answer tapped while already in a call: busy-reject.
                            markHandled(call.id)
                            callRepository.updateStatusFireAndForget(call.id, "rejected", uid)
                            onDeepLinkConsumed()
                        }
                        call != null && call.id !in handledCallIds && acceptedIncomingCall == null -> {
                            markHandled(call.id)
                            acceptedIncomingCall = call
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

    if (pendingIncomingCall != null && acceptedIncomingCall == null && !busyInCall) {
        val caller = usersById[pendingIncomingCall.callerId]
        val callerName = caller?.displayName?.takeIf { it.isNotBlank() } ?: "မိသားစုဝင်"
        // Ringtone + vibration while the dialog shows, per sound settings.
        DisposableEffect(pendingIncomingCall.id) {
            var ringtone: Ringtone? = null
            var vibrator: Vibrator? = null
            if (appPrefs.getBoolean("notifications", true)) {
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
        AlertDialog(
            onDismissRequest = { },
            title = {
                Text(
                    if (pendingIncomingCall.mode == "video") "Video call ခေါ်ဆိုနေသည်"
                    else "ဖုန်းခေါ်ဆိုနေသည်"
                )
            },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarImage(
                        photoUrl = caller?.photoUrl.orEmpty(),
                        name = callerName,
                        size = 48.dp
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("$callerName က သင့်ကို ခေါ်ဆိုနေပါတယ်။")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    markHandled(pendingIncomingCall.id)
                    CallNotifications.cancelIncoming(appContext, pendingIncomingCall.id)
                    acceptedIncomingCall = pendingIncomingCall
                }) { Text("လက်ခံမည်") }
            },
            dismissButton = {
                TextButton(onClick = {
                    // Non-blocking decline: dialog closes now, Firestore
                    // queues the write even offline.
                    markHandled(pendingIncomingCall.id)
                    CallNotifications.cancelIncoming(appContext, pendingIncomingCall.id)
                    callRepository.updateStatusFireAndForget(pendingIncomingCall.id, "rejected", uid)
                }) { Text("ငြင်းပယ်မည်") }
            }
        )
    }

    if (acceptedIncomingCall != null) {
        val call = acceptedIncomingCall!!
        val caller = usersById[call.callerId]
        NativeCallScreen(
            chatId = call.chatId,
            callerId = uid,
            calleeId = call.calleeId,
            mode = call.mode,
            incomingCall = call,
            peerName = caller?.displayName.orEmpty(),
            peerPhotoUrl = caller?.photoUrl.orEmpty(),
            callSessionKey = call.id,
            onClose = { acceptedIncomingCall = null }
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
            onBack = { selectChat(null) }
        )
        return
    }

    if (showNewChat) {
        AlertDialog(
            onDismissRequest = { showNewChat = false },
            title = { Text("Find people") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = peopleSearch,
                        onValueChange = { peopleSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("Search by name or username") },
                        leadingIcon = { Icon(Icons.Default.Chat, contentDescription = null) }
                    )
                    val filteredUsers = users.filter { user ->
                        user.uid != uid && (user.displayName.contains(peopleSearch, true) || user.username.contains(peopleSearch.removePrefix("@"), true))
                    }
                    if (filteredUsers.isEmpty()) Text("No people found. Ask them to create an account first.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filteredUsers, key = { it.uid }) { user ->
                            Surface(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val id = repository.createDirectConversation(uid, user.uid)
                                            selectChat(
                                                chats.firstOrNull { it.id == id }
                                                    ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                            )
                                            showNewChat = false
                                            peopleSearch = ""
                                        } catch (e: Exception) { error = e.localizedMessage ?: "Could not create chat." }
                                    }
                                },
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AvatarImage(photoUrl = user.photoUrl, name = user.displayName, size = 44.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(user.displayName, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                                        Text(user.username, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showNewChat = false }) { Text("Close") } }
        )
    }

    if (showNewGroup) {
        AlertDialog(
            onDismissRequest = { if (!groupBusy) showNewGroup = false },
            title = { Text("Create a group") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = groupTitle,
                        onValueChange = { if (it.length <= 60) groupTitle = it },
                        label = { Text("Group name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text("Select members (up to 9 others)", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                    LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(users.filter { it.uid != uid }, key = { it.uid }) { user ->
                            Row(
                                Modifier.fillMaxWidth(),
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
                                Column(Modifier.weight(1f)) {
                                    Text(user.displayName, color = MaterialTheme.colorScheme.onSurface)
                                    Text("@${user.username}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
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
                                error = e.localizedMessage ?: "Could not create group."
                            } finally {
                                groupBusy = false
                            }
                        }
                    }
                ) { Text(if (groupBusy) "Creating…" else "Create") }
            },
            dismissButton = {
                TextButton(onClick = { if (!groupBusy) showNewGroup = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Family Chat", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Connected account", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(onClick = { showNewChat = true }) { Icon(Icons.Default.Add, contentDescription = "New private chat") }
                    IconButton(onClick = { showNewGroup = true }) { Icon(Icons.Default.GroupAdd, contentDescription = "Create group") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Chat, null) }, label = { Text("Chats") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.GroupAdd, null) }, label = { Text("People") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Person, null) }, label = { Text("Profile") })
                NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        when (selectedTab) {
            0 -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text("CHATS", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                when (val result = chatsResult) {
                    is LoadResult.Loading -> item {
                        Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Teal)
                        }
                    }
                    is LoadResult.Failed -> item {
                        LoadErrorFeature(result.message) { chatsRetry++ }
                    }
                    is LoadResult.Ready -> if (chats.isEmpty()) item {
                        EmptyFeature("No conversations yet. Tap + to start a chat.")
                    }
                }
                items(chats, key = { it.id }) { chat ->
                    ConversationRow(
                        title = titleFor(chat),
                        photoUrl = photoFor(chat),
                        preview = chat.lastMessage.ifBlank { "Start a conversation" },
                        unreadCount = unreadCounts[chat.id] ?: 0,
                        onClick = { selectChat(chat) },
                        onRemove = {
                            scope.launch {
                                runCatching { repository.removeConversationForMe(uid, chat.id) }
                                    .onFailure { error = it.localizedMessage ?: "Could not remove chat." }
                            }
                        }
                    )
                }
                if (error.isNotBlank()) item { Text(error, color = Color(0xFFB3261E), fontSize = 12.sp) }
            }
            1 -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text("People", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                    Text("Find someone and start a private conversation.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                }
                items(users.filter { it.uid != uid }, key = { it.uid }) { user ->
                    Surface(
                        onClick = {
                            scope.launch {
                                try {
                                    val id = repository.createDirectConversation(uid, user.uid)
                                    selectChat(
                                        chats.firstOrNull { it.id == id }
                                            ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                    )
                                } catch (e: Exception) { error = e.localizedMessage ?: "Could not open chat." }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarImage(photoUrl = user.photoUrl, name = user.displayName, size = 48.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(user.displayName, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                                Text(user.username, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.Chat, contentDescription = "Message", tint = Teal)
                        }
                    }
                }
                when (val result = usersResult) {
                    is LoadResult.Loading -> item {
                        Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Teal)
                        }
                    }
                    is LoadResult.Failed -> item { LoadErrorFeature(result.message) { usersRetry++ } }
                    is LoadResult.Ready -> if (users.none { it.uid != uid }) item {
                        EmptyFeature("No other accounts yet.")
                    }
                }
            }
            2 -> ProfileScreen(
                uid,
                users.firstOrNull { it.uid == uid },
                modifier = Modifier.padding(padding)
            ) {
                FcmTokenRepository.clearCurrentDeviceTokenInBackground()
                auth.signOut()
            }
            else -> SettingsScreen(darkMode, onDarkModeChange, modifier = Modifier.padding(padding))
        }
    }
}

@Composable
private fun ConversationRow(title: String, photoUrl: String, preview: String, unreadCount: Int, onClick: () -> Unit, onRemove: () -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(onClick = onClick, color = Color.Transparent, modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AvatarImage(photoUrl = photoUrl, name = title, size = 48.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
                        Text(
                            preview,
                            color = if (unreadCount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 1,
                            fontWeight = if (unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                    if (unreadCount > 0) {
                        Box(
                            Modifier.background(Teal, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (unreadCount >= 40) "40+" else unreadCount.toString(),
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Chat options") }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Remove from my chats") }, onClick = {
                        menuExpanded = false
                        onRemove()
                    })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(
    chat: FamilyChatConversation,
    uid: String,
    repository: FirebaseChatRepository,
    title: String,
    peerPhotoUrl: String = "",
    usersById: Map<String, FamilyChatUser>,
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
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE) }
    val darkMode = prefs.getBoolean("dark_mode", false)
    val chatColor = when (prefs.getString("chat_color", "teal")) {
        "blue" -> if (darkMode) Color(0xFF1D3D60) else Color(0xFFDCEBFF)
        "purple" -> if (darkMode) Color(0xFF42305B) else Color(0xFFEBDDFF)
        "orange" -> if (darkMode) Color(0xFF5B3A1D) else Color(0xFFFFE7D2)
        else -> if (darkMode) Color(0xFF174E49) else Color(0xFFDDF4F0)
    }
    val outgoingMessageTextColor = if (darkMode) Color(0xFFF4F7FA) else Color(0xFF17212B)
    var draft by rememberSaveable(chat.id) { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<FamilyChatMessage?>(null) }
    var typingJob by remember { mutableStateOf<Job?>(null) }
    val sendMutex = remember(chat.id) { kotlinx.coroutines.sync.Mutex() }
    var error by remember { mutableStateOf("") }
    // mode + unique session key per call attempt (see NativeCallScreen).
    var activeCall by remember { mutableStateOf<Pair<String, String>?>(null) }
    var reactionPickerMessageId by remember { mutableStateOf<String?>(null) }
    val messageListState = rememberLazyListState()
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            val lastVisibleIndex = messageListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            val indexOffset = if (messages.size >= messageLimit) 1 else 0
            val wasNearBottom = lastVisibleIndex == null || lastVisibleIndex >= messages.lastIndex + indexOffset - 1
            if (wasNearBottom) messageListState.animateScrollToItem(messages.lastIndex + indexOffset)
        }
    }
    var pendingAnchorId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(messages) {
        val anchor = pendingAnchorId ?: return@LaunchedEffect
        val index = messages.indexOfFirst { it.id == anchor }
        if (index >= 0) {
            messageListState.scrollToItem(index + if (messages.size >= messageLimit) 1 else 0)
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

    if (activeCall != null) {
        val peerId = chat.memberIds.firstOrNull { it != uid }
        if (chat.type != "direct" || peerId == null) {
            activeCall = null
            error = "Voice/Video Call သည် တစ်ဦးချင်း Chat တွင်သာ အသုံးပြုနိုင်ပါတယ်။"
        } else {
            NativeCallScreen(
                chatId = chat.id,
                callerId = uid,
                calleeId = peerId,
                mode = activeCall!!.first,
                peerName = usersById[peerId]?.displayName ?: title,
                peerPhotoUrl = peerPhotoUrl,
                callSessionKey = activeCall!!.second,
                onClose = { activeCall = null }
            )
            return
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AvatarImage(photoUrl = peerPhotoUrl, name = title, size = 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(title, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
                actions = {
                    // Calls are 1-to-1 only; hide the buttons in group chats
                    // instead of erroring after a tap.
                    if (chat.type == "direct") {
                        IconButton(onClick = {
                            activeCall = "audio" to java.util.UUID.randomUUID().toString()
                        }) { Icon(Icons.Default.Call, contentDescription = "Voice call") }
                        IconButton(onClick = {
                            activeCall = "video" to java.util.UUID.randomUUID().toString()
                        }) { Icon(Icons.Default.VideoCall, contentDescription = "Video call") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(10.dp)) {
                if (replyTarget != null) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Replying: ${replyTarget!!.text.take(70)}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { replyTarget = null }) { Text("Cancel") }
                    }
                }
                if (typingUsers.any { it != uid }) Text("Typing…", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft, onValueChange = {
                            if (it.length <= 4000) {
                                draft = it
                                typingJob?.cancel()
                                typingJob = scope.launch {
                                    delay(250)
                                    runCatching { repository.setTyping(chat.id, uid, it.isNotBlank()) }
                                    if (it.isNotBlank()) {
                                        delay(5_000)
                                        if (draft.isNotBlank()) runCatching { repository.setTyping(chat.id, uid, false) }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f), placeholder = { Text("Write a message…") },
                        shape = RoundedCornerShape(24.dp), maxLines = 4
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val textToSend = draft.trim()
                            val replyToSend = replyTarget
                            if (textToSend.isNotEmpty()) {
                                // Clear immediately, but keep Send available for the next
                                // draft even while this message is still being uploaded.
                                draft = ""
                                replyTarget = null
                                typingJob?.cancel()
                                typingJob = null
                                scope.launch {
                                    try {
                                        sendMutex.withLock {
                                            error = ""
                                            runCatching { repository.setTyping(chat.id, uid, false) }
                                            repository.sendTextMessage(
                                                chat.id, uid, textToSend,
                                                replyToSend?.id.orEmpty(),
                                                replyToSend?.text.orEmpty()
                                            )
                                            if (prefs.getBoolean("send_sound", true)) toneGenerator.startTone(ToneGenerator.TONE_PROP_ACK, 90)
                                        }
                                    } catch (e: Exception) {
                                        // Do not overwrite a newer draft typed while this
                                        // send was in flight.
                                        if (draft.isBlank()) {
                                            draft = textToSend
                                            replyTarget = replyToSend
                                        }
                                        error = e.localizedMessage ?: "Message could not be sent."
                                    }
                                }
                            }
                        },
                        enabled = draft.isNotBlank()
                    ) { Text("Send") }
                }
                if (error.isNotBlank()) Text(error, color = Color(0xFFB3261E), fontSize = 12.sp)
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (messages.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                when (val result = messagesResult) {
                    is LoadResult.Loading -> CircularProgressIndicator(color = Teal)
                    is LoadResult.Failed -> LoadErrorFeature(result.message) { messagesRetry++ }
                    is LoadResult.Ready -> Text(
                        "No messages yet. Say hello!",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
                state = messageListState,
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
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
                items(messages, key = { it.id }) { message ->
                    var horizontalDrag by remember(message.id) { mutableFloatStateOf(0f) }
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.senderId == uid) Alignment.End else Alignment.Start) {
                        if (chat.type == "group" && message.senderId != uid) {
                            Text(
                                usersById[message.senderId]?.displayName ?: "Family member",
                                style = MaterialTheme.typography.labelMedium,
                                color = Teal,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
                            )
                        }
                        AnimatedVisibility(
                            visible = reactionPickerMessageId == message.id,
                            enter = fadeIn() + scaleIn(),
                            exit = fadeOut() + scaleOut()
                        ) {
                            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceVariant, shadowElevation = 5.dp) {
                                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    listOf("👍", "❤️", "😂", "😮", "😢", "😡", "🙏", "🔥").forEach { emoji ->
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                                            onClick = {
                                                scope.launch {
                                                    val selected = message.reactions[uid] == emoji
                                                    runCatching { repository.setReaction(chat.id, message.id, uid, if (selected) null else emoji) }
                                                    reactionPickerMessageId = null
                                                }
                                            }
                                        ) { Text(emoji, style = MaterialTheme.typography.titleMedium) }
                                    }
                                }
                            }
                        }
                        val isHighlighted = highlightedMessageId == message.id
                        val bubbleColor by androidx.compose.animation.animateColorAsState(
                            targetValue = if (isHighlighted) Color(0xFFFFD66B) else if (message.senderId == uid) chatColor else MaterialTheme.colorScheme.surface,
                            label = "message-highlight"
                        )
                        Surface(
                            color = bubbleColor,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 300.dp)
                                .pointerInput(message.id) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { change, amount ->
                                            horizontalDrag += amount
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            if (abs(horizontalDrag) >= 64f) {
                                                replyTarget = message
                                                reactionPickerMessageId = null
                                            }
                                            horizontalDrag = 0f
                                        },
                                        onDragCancel = { horizontalDrag = 0f }
                                    )
                                }
                                .combinedClickable(
                                    onClick = { replyTarget = message; reactionPickerMessageId = null },
                                    onLongClick = { reactionPickerMessageId = if (reactionPickerMessageId == message.id) null else message.id }
                                )
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                if (message.replyToText.isNotBlank()) {
                                    Text(
                                        "↪ ${message.replyToText.take(90)}",
                                        modifier = Modifier.clickable {
                                            val originalIndex = messages.indexOfFirst { it.id == message.replyToMessageId }
                                            if (originalIndex >= 0) {
                                                val indexOffset = if (messages.size >= messageLimit) 1 else 0
                                                scope.launch { messageListState.animateScrollToItem(originalIndex + indexOffset) }
                                                highlightedMessageId = message.replyToMessageId
                                            }
                                        },
                                        color = MaterialTheme.colorScheme.primary,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Spacer(Modifier.height(4.dp))
                                }
                                Text(message.text, color = if (isHighlighted) Color(0xFF202020) else if (message.senderId == uid) outgoingMessageTextColor else MaterialTheme.colorScheme.onSurface)
                                if (message.reactions.isNotEmpty()) {
                                    Text(message.reactions.entries.groupBy { it.value }.entries.joinToString("  ") { (emoji, entries) -> "$emoji ${entries.size}" },
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            val timeLabel = formatMessageTime(message.createdAtMillis)
                            if (timeLabel.isNotEmpty()) {
                                Text(
                                    timeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (message.senderId == uid) {
                                val peerSeen = message.seenBy.any { it != uid }
                                val peerDelivered = message.deliveredTo.any { it != uid }
                                Text(
                                    when { peerSeen -> "Seen"; peerDelivered -> "Delivered"; else -> "Sent" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AvatarImage(photoUrl: String, name: String, size: androidx.compose.ui.unit.Dp) {
    if (photoUrl.isNotBlank()) {
        AsyncImage(
            model = photoUrl,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape)
        )
    } else {
        Box(Modifier.size(size).background(Teal, CircleShape), contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase().ifBlank { "?" }, color = Color.White, fontWeight = FontWeight.Bold)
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
        Text(message, color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text("ထပ်မံကြိုးစားရန်") }
    }
}

@Composable
private fun EmptyFeature(message: String) {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatMessageTime(millis: Long): String {
    if (millis <= 0L) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "d MMM HH:mm"
    return java.text.SimpleDateFormat(pattern, java.util.Locale.getDefault())
        .format(java.util.Date(millis))
}
