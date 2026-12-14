package com.yan.familychat

import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.os.Build
import android.content.pm.PackageManager
import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch

private val Navy = Color(0xFF17324D)
private val Teal = Color(0xFF19A7A0)
private val Page = Color(0xFFF5F7FA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FamilyChatTheme { AuthGate() } }
    }
}

@Composable
private fun FamilyChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Navy, secondary = Teal, background = Page, surface = Color.White),
        content = content
    )
}

@Composable
private fun AuthGate() {
    val auth = remember { FirebaseAuth.getInstance() }
    val repository = remember { FirebaseAccountRepository() }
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
        profileState == "ready" -> FamilyChatApp()
        profileState == "incomplete" -> ProfileRecoveryScreen(
            initialUsername = currentUser?.email?.substringBefore("@").orEmpty(),
            onCompleted = { profileState = "ready" },
            onSignOut = { auth.signOut() }
        )
        profileState == "error" -> ProfileCheckErrorScreen(
            message = profileError,
            onRetry = { retryToken++ },
            onSignOut = { auth.signOut() }
        )
        else -> Box(Modifier.fillMaxSize().background(Page), contentAlignment = Alignment.Center) {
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
        Modifier.fillMaxSize().background(Page).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Finish account setup", style = MaterialTheme.typography.headlineSmall, color = Navy, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("Account ဖွင့်ပြီးပါပြီ။ Profile သိမ်းဆည်းမှု မပြီးသေးသောကြောင့် အောက်ပါအချက်အလက်များကို ဖြည့်ပြီး ထပ်မံကြိုးစားပါ။", color = Color.Gray)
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
        Modifier.fillMaxSize().background(Page).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Connection problem", style = MaterialTheme.typography.headlineSmall, color = Navy)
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
        Modifier.fillMaxSize().background(Page).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Family Chat", style = MaterialTheme.typography.headlineLarge, color = Navy, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("မိသားစုနှင့် မိတ်ဆွေများအတွက် Messenger", color = Color.Gray)
        Spacer(Modifier.height(24.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (registerMode) "Create account" else "Sign in", style = MaterialTheme.typography.titleLarge, color = Navy)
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
                Text("Email မလိုပါ။ Username နှင့် Password ဖြင့် Account ဖွင့်နိုင်ပါတယ်။", color = Color.Gray, fontSize = 12.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyChatApp() {
    val auth = remember { FirebaseAuth.getInstance() }
    val uid = auth.currentUser?.uid ?: return
    val appContext = androidx.compose.ui.platform.LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(uid) {
        runCatching { FcmTokenRepository.syncCurrentDevice() }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val repository = remember { FirebaseChatRepository() }
    val chats by repository.observeConversations(uid).collectAsState(initial = emptyList())
    val users by repository.observeUsers().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var selectedChat by remember { mutableStateOf<FamilyChatConversation?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showNewChat by remember { mutableStateOf(false) }
    var peopleSearch by remember { mutableStateOf("") }
    var showNewGroup by remember { mutableStateOf(false) }
    var groupTitle by remember { mutableStateOf("") }
    var selectedGroupMembers by remember { mutableStateOf(setOf<String>()) }
    var groupBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val callRepository = remember { FirebaseCallRepository() }
    val incomingCalls by callRepository.observeIncomingCalls(uid).collectAsState(initial = emptyList())
    var acceptedIncomingCall by remember { mutableStateOf<FamilyCall?>(null) }
    val pendingIncomingCall = incomingCalls.firstOrNull()

    if (pendingIncomingCall != null && acceptedIncomingCall == null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(if (pendingIncomingCall.mode == "video") "Incoming video call" else "Incoming voice call") },
            text = { Text("မိသားစုဝင်တစ်ဦးက သင့်ကို ဖုန်းခေါ်နေပါတယ်။") },
            confirmButton = {
                TextButton(onClick = { acceptedIncomingCall = pendingIncomingCall }) { Text("လက်ခံမည်") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching { callRepository.updateStatus(pendingIncomingCall.id, "rejected", uid) }
                    }
                }) { Text("ငြင်းပယ်မည်") }
            }
        )
    }

    if (acceptedIncomingCall != null) {
        val call = acceptedIncomingCall!!
        NativeCallScreen(
            chatId = call.chatId,
            callerId = uid,
            calleeId = call.callerId,
            mode = call.mode,
            incomingCall = call,
            onClose = { acceptedIncomingCall = null }
        )
        return
    }

    if (selectedChat != null) {
        ChatScreen(chat = selectedChat!!, uid = uid, repository = repository, onBack = { selectedChat = null })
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
                    if (filteredUsers.isEmpty()) Text("No people found. Ask them to create an account first.", color = Color.Gray)
                    else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filteredUsers, key = { it.uid }) { user ->
                            Surface(
                                onClick = {
                                    scope.launch {
                                        try {
                                            val id = repository.createDirectConversation(uid, user.uid)
                                            selectedChat = chats.firstOrNull { it.id == id }
                                                ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                            showNewChat = false
                                            peopleSearch = ""
                                        } catch (e: Exception) { error = e.localizedMessage ?: "Could not create chat." }
                                    }
                                },
                                color = Color.White,
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(44.dp).background(Teal, CircleShape), contentAlignment = Alignment.Center) {
                                        Text(user.displayName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(user.displayName, color = Navy, fontWeight = FontWeight.SemiBold)
                                        Text(user.username, color = Color.Gray, fontSize = 12.sp)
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
                    Text("Select members (up to 9 others)", color = Color.Gray, fontSize = 12.sp)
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
                                    Text(user.displayName, color = Navy)
                                    Text("@${user.username}", color = Color.Gray, fontSize = 12.sp)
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
                                selectedChat = FamilyChatConversation(id, members, "group", groupTitle.trim(), "", "")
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
                        Text("Family Chat", fontWeight = FontWeight.Bold, color = Navy)
                        Text("Connected account", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                actions = {
                    IconButton(onClick = { showNewChat = true }) { Icon(Icons.Default.Add, contentDescription = "New private chat") }
                    IconButton(onClick = { showNewGroup = true }) { Icon(Icons.Default.GroupAdd, contentDescription = "Create group") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Chat, null) }, label = { Text("Chats") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.GroupAdd, null) }, label = { Text("People") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.VideoCall, null) }, label = { Text("Profile") })
            }
        },
        containerColor = Page
    ) { padding ->
        when (selectedTab) {
            0 -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text("CHATS", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                if (chats.isEmpty()) item { EmptyFeature("No conversations yet. Tap + to start a chat.") }
                items(chats, key = { it.id }) { chat ->
                    val other = users.firstOrNull { it.uid != uid && it.uid in chat.memberIds }
                    val title = if (chat.type == "group") chat.title.ifBlank { "Group chat" } else other?.displayName ?: "Private chat"
                    ConversationRow(title, chat.lastMessage.ifBlank { "Start a conversation" }) { selectedChat = chat }
                }
                if (error.isNotBlank()) item { Text(error, color = Color(0xFFB3261E), fontSize = 12.sp) }
            }
            1 -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text("People", style = MaterialTheme.typography.headlineSmall, color = Navy, fontWeight = FontWeight.Bold)
                    Text("Find someone and start a private conversation.", color = Color.Gray, fontSize = 13.sp)
                    Spacer(Modifier.height(10.dp))
                }
                items(users.filter { it.uid != uid }, key = { it.uid }) { user ->
                    Surface(
                        onClick = {
                            scope.launch {
                                try {
                                    val id = repository.createDirectConversation(uid, user.uid)
                                    selectedChat = chats.firstOrNull { it.id == id }
                                        ?: FamilyChatConversation(id, listOf(uid, user.uid), "direct", "", "", "")
                                } catch (e: Exception) { error = e.localizedMessage ?: "Could not open chat." }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        color = Color.White, shadowElevation = 1.dp
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).background(Teal, CircleShape), contentAlignment = Alignment.Center) {
                                Text(user.displayName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(user.displayName, color = Navy, fontWeight = FontWeight.SemiBold)
                                Text(user.username, color = Color.Gray, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.Chat, contentDescription = "Message", tint = Teal)
                        }
                    }
                }
                if (users.none { it.uid != uid }) item { EmptyFeature("No other accounts yet.") }
            }
            else -> {
                val me = users.firstOrNull { it.uid == uid }
                Column(Modifier.fillMaxSize().padding(padding).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Profile", style = MaterialTheme.typography.headlineSmall, color = Navy, fontWeight = FontWeight.Bold)
                    Surface(shape = RoundedCornerShape(22.dp), color = Color.White, modifier = Modifier.fillMaxWidth(), shadowElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(88.dp).background(Teal, CircleShape), contentAlignment = Alignment.Center) {
                                Text(me?.displayName?.take(1)?.uppercase() ?: "U", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(me?.displayName ?: "Your profile", style = MaterialTheme.typography.titleLarge, color = Navy, fontWeight = FontWeight.Bold)
                            Text(me?.username ?: "", color = Color.Gray)
                            Spacer(Modifier.height(12.dp))
                            Text("Family Chat member", color = Teal, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text("ACCOUNT", color = Color.Gray, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Surface(shape = RoundedCornerShape(16.dp), color = Color.White, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Username", color = Color.Gray, fontSize = 12.sp)
                            Text(me?.username ?: "Loading profile…", color = Navy, fontWeight = FontWeight.Medium)
                            Divider(color = Page)
                            Text("Private conversations are visible only to their members.", color = Color.Gray, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { auth.signOut() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Sign out")
                    }
                    Text("Family Chat • Private messaging", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(title: String, preview: String, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Color.White, shadowElevation = 1.dp) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).background(Teal, CircleShape), contentAlignment = Alignment.Center) {
                Text(title.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Navy, fontWeight = FontWeight.SemiBold)
                Text(preview, color = Color.Gray, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(
    chat: FamilyChatConversation,
    uid: String,
    repository: FirebaseChatRepository,
    onBack: () -> Unit
) {
    val messages by repository.observeMessages(chat.id).collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var activeCallMode by remember { mutableStateOf<String?>(null) }

    if (activeCallMode != null) {
        val peerId = chat.memberIds.firstOrNull { it != uid }
        if (chat.type != "direct" || peerId == null) {
            activeCallMode = null
            error = "Voice/Video Call သည် တစ်ဦးချင်း Chat တွင်သာ အသုံးပြုနိုင်ပါတယ်။"
        } else {
            NativeCallScreen(
                chatId = chat.id,
                callerId = uid,
                calleeId = peerId,
                mode = activeCallMode!!,
                onClose = { activeCallMode = null }
            )
            return
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (chat.type == "group") chat.title.ifBlank { "Group chat" } else "Private chat", color = Navy, fontWeight = FontWeight.Bold) },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
                actions = {
                    IconButton(onClick = { if (chat.type == "direct") activeCallMode = "audio" else error = "Voice Call သည် တစ်ဦးချင်း Chat တွင်သာ ရပါတယ်။" }) { Icon(Icons.Default.Call, contentDescription = "Voice call") }
                    IconButton(onClick = { if (chat.type == "direct") activeCallMode = "video" else error = "Video Call သည် တစ်ဦးချင်း Chat တွင်သာ ရပါတယ်။" }) { Icon(Icons.Default.VideoCall, contentDescription = "Video call") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(Color.White).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = draft, onValueChange = { if (it.length <= 4000) draft = it },
                        modifier = Modifier.weight(1f), placeholder = { Text("Write a message…") },
                        shape = RoundedCornerShape(24.dp), maxLines = 4
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                busy = true
                                error = ""
                                try {
                                    repository.sendTextMessage(chat.id, uid, draft)
                                    draft = ""
                                } catch (e: Exception) { error = e.localizedMessage ?: "Message could not be sent." }
                                finally { busy = false }
                            }
                        },
                        enabled = draft.isNotBlank() && !busy
                    ) { Text(if (busy) "…" else "Send") }
                }
                if (error.isNotBlank()) Text(error, color = Color(0xFFB3261E), fontSize = 12.sp)
            }
        },
        containerColor = Page
    ) { padding ->
        if (messages.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(24.dp), contentAlignment = Alignment.Center) {
                Text("No messages yet. Say hello!", color = Color.Gray)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
                contentPadding = PaddingValues(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.senderId == uid) Arrangement.End else Arrangement.Start) {
                        Surface(
                            color = if (message.senderId == uid) Color(0xFFDDF4F0) else Color.White,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) { Text(message.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = Navy) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFeature(message: String) {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Color.Gray)
    }
}
