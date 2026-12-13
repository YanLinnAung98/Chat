package com.yan.familychat

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        colorScheme = lightColorScheme(
            primary = Navy,
            secondary = Teal,
            background = Page,
            surface = Color.White
        ),
        content = content
    )
}


@Composable
private fun AuthGate() {
    val auth = remember { FirebaseAuth.getInstance() }
    var currentUser by remember { mutableStateOf(auth.currentUser) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { currentUser = it.currentUser }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    if (currentUser == null) AuthScreen() else FamilyChatApp()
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
        modifier = Modifier.fillMaxSize().background(Page).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Family Chat", style = MaterialTheme.typography.headlineLarge,
            color = Navy, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("မိသားစုဝင်များအတွက် သီးသန့် Messenger", color = Color.Gray)
        Spacer(Modifier.height(24.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = Color.White, shadowElevation = 2.dp) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (registerMode) "Create family account" else "Sign in",
                    style = MaterialTheme.typography.titleLarge, color = Navy)
                OutlinedTextField(username, { username = it }, label = { Text("Username") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(password, { password = it }, label = { Text("Password") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
                if (registerMode) {
                    OutlinedTextField(displayName, { displayName = it }, label = { Text("Your name") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(inviteCode, { inviteCode = it }, label = { Text("Admin invite code") },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                }
                if (message.isNotBlank()) Text(message, color = Color(0xFFB3261E))
                Button(onClick = {
                    scope.launch {
                        busy = true
                        message = ""
                        try {
                            if (registerMode) {
                                repository.register(username, password, displayName)
                                message = "Account created. Please sign in."
                                registerMode = false
                                password = ""
                            } else {
                                repository.signIn(username, password)
                            }
                        } catch (e: Exception) {
                            message = e.message ?: "Something went wrong."
                        } finally {
                            busy = false
                        }
                    }
                }, enabled = !busy && username.isNotBlank() && password.isNotBlank() &&
                    (!registerMode || displayName.isNotBlank()),
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "Please wait…" else if (registerMode) "Register" else "Sign in")
                }
                TextButton(
                    onClick = { registerMode = !registerMode; message = ""; password = "" },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (registerMode) "Already have an account? Sign in"
                        else "Create a new account")
                }
                Text(
                    if (registerMode) "အကောင့်ဖွင့်ရန် Email မလိုပါ။ Username၊ Password နှင့် အမည်သာ လိုအပ်ပါတယ်။"
                    else "မိသားစု Messenger သို့ ဝင်ရောက်ရန် သင့်အကောင့်ကို အသုံးပြုပါ။",
                    color = Color.Gray,
                    fontSize = 12.sp
                )
            }
        }
    }
}

private data class ChatPreview(
    val name: String,
    val message: String,
    val time: String,
    val initials: String,
    val unread: Int = 0,
    val online: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FamilyChatApp() {
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedChat by remember { mutableStateOf<ChatPreview?>(null) }
    val chats = listOf(
        ChatPreview("Family Group", "မိသားစု Group မှ ကြိုဆိုပါတယ်", "Now", "FC", 0, true),
        ChatPreview("Mum", "Private chat", "—", "M"),
        ChatPreview("Dad", "Private chat", "—", "D"),
        ChatPreview("Sister", "Private chat", "—", "S")
    )

    if (selectedChat != null) {
        ChatScreen(chat = selectedChat!!, onBack = { selectedChat = null })
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Family Chat", fontWeight = FontWeight.Bold, color = Navy)
                        Text("Your private family space", fontSize = 12.sp, color = Color.Gray)
                    }
                },
                actions = {
                    IconButton(onClick = { }) { Icon(Icons.Default.Add, contentDescription = "New chat") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Chat, contentDescription = null) },
                    label = { Text("Chats") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.Call, contentDescription = null) },
                    label = { Text("Calls") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.VideoCall, contentDescription = null) },
                    label = { Text("Profile") }
                )
            }
        },
        containerColor = Page
    ) { padding ->
        when (selectedTab) {
            0 -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Text(
                        "FAMILY MESSAGES",
                        color = Color.Gray,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(chats) { chat ->
                    ChatRow(chat = chat, onClick = { selectedChat = chat })
                }
                item {
                    Text(
                        "Private by invitation • Family members only",
                        modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                        color = Color.Gray,
                        fontSize = 12.sp
                    )
                }
            }
            1 -> EmptyFeature("Voice and video call history will appear here.")
            else -> EmptyFeature("Your family profile and app settings will appear here.")
        }
    }
}

@Composable
private fun ChatRow(chat: ChatPreview, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        shadowElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                Box(
                    modifier = Modifier.size(52.dp).background(
                        if (chat.name == "Family Group") Teal else Color(0xFFE4EBF2),
                        CircleShape
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        chat.initials,
                        color = if (chat.name == "Family Group") Color.White else Navy,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (chat.online) {
                    Box(
                        Modifier.size(12.dp)
                            .background(Color(0xFF31B76A), CircleShape)
                            .align(Alignment.BottomEnd)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(chat.name, color = Navy, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(chat.message, color = Color.Gray, fontSize = 13.sp, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(chat.time, color = Color.Gray, fontSize = 11.sp)
                if (chat.unread > 0) {
                    Spacer(Modifier.height(7.dp))
                    Box(
                        Modifier.size(21.dp).background(Teal, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(chat.unread.toString(), color = Color.White, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(chat: ChatPreview, onBack: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(chat.name, color = Navy, fontWeight = FontWeight.Bold)
                        Text("Family chat", color = Color.Gray, fontSize = 11.sp)
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("Back") }
                },
                actions = {
                    IconButton(onClick = { }) { Icon(Icons.Default.Call, contentDescription = "Voice call") }
                    IconButton(onClick = { }) { Icon(Icons.Default.VideoCall, contentDescription = "Video call") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(Color.White).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Write a message…") },
                    shape = RoundedCornerShape(24.dp),
                    singleLine = true
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = { draft = "" }, enabled = draft.isNotBlank()) { Text("Send") }
            }
        },
        containerColor = Page
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                "Firebase messaging will be connected in the next implementation stage.",
                modifier = Modifier.fillMaxWidth(),
                color = Color.Gray,
                fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun EmptyFeature(message: String) {
    Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
        Text(message, color = Color.Gray)
    }
}
