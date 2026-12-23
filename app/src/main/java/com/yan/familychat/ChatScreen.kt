package com.yan.familychat

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Videocam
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
import androidx.compose.runtime.snapshotFlow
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

// Mockup chat screen: white surface, chevron back, avatar + bold name +
// green online status, dark-grey call icons, hairline divider.

// Chat screen and its thread helpers, extracted from MainActivity.kt
// (Task 1 refactor, no behaviour change). Message bubble, composer and
// reaction picker live in MessageBubble.kt / MessageComposer.kt /
// ReactionPicker.kt.

internal data class FailedSend(
    val key: String,
    val text: String,
    val replyToMessageId: String,
    val replyToText: String
)

internal sealed interface ChatTimelineItem {
    data class Message(val message: FamilyChatMessage, val index: Int) : ChatTimelineItem
    data class Call(val call: FamilyCall) : ChatTimelineItem
}

/** Centered system entry for a finished/missed/declined call. */
@Composable
private fun CallLogEntryRow(call: FamilyCall, uid: String) {
    val label = callLogLabel(call, uid) ?: return
    val outgoing = call.callerId == uid
    val icon = when {
        label.missed -> Icons.Default.CallMissed
        call.mode == "video" -> Icons.Default.VideoCall
        outgoing -> Icons.Default.CallMade
        else -> Icons.Default.CallReceived
    }
    val tint = if (label.missed) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
                Text(
                    label.text,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (label.missed) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
                val time = formatMessageTime(call.createdAtMillis)
                if (time.isNotEmpty()) {
                    Text(
                        "· $time",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupInfoSheet(
    chat: FamilyChatConversation,
    uid: String,
    repository: FirebaseChatRepository,
    allUsers: List<FamilyChatUser>,
    usersById: Map<String, FamilyChatUser>,
    presenceByUid: Map<String, Long>,
    hideLastSeen: Boolean,
    presenceNowMillis: Long,
    onDismiss: () -> Unit,
    onLeftGroup: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var renameText by remember(chat.id) { mutableStateOf(chat.title) }
    var renameSeed by remember(chat.id) { mutableStateOf(chat.title) }
    LaunchedEffect(chat.title) {
        if (renameText == renameSeed) {
            renameText = chat.title
            renameSeed = chat.title
        }
    }
    var addSearch by remember(chat.id) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sheetError by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<FamilyChatUser?>(null) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    val isCreator = chat.createdBy.isNotBlank() && chat.createdBy == uid
    val members = chat.memberIds
        .map { memberId -> usersById[memberId] }
        .sortedWith(
            compareBy<FamilyChatUser?> { it?.displayName?.lowercase() ?: "￿" }
        )
    val memberIdsSet = chat.memberIds.toSet()
    val candidates = allUsers.filter { user ->
        user.uid !in memberIdsSet &&
            (user.displayName.contains(addSearch, true) ||
                user.username.contains(addSearch.removePrefix("@"), true))
    }

    fun runGroupAction(action: suspend () -> Unit, successMessage: String) {
        scope.launch {
            busy = true
            sheetError = ""
            try {
                action()
                sheetError = successMessage
            } catch (e: Exception) {
                sheetError = burmeseGroupError(e)
            } finally {
                busy = false
            }
        }
    }

    if (removeTarget != null) {
        val target = removeTarget!!
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("အဖွဲ့ဝင် ဖယ်ရှားရန်") },
            text = {
                Text(
                    "${target.displayName} ကို ဒီအဖွဲ့မှ ဖယ်ရှားမည်လား။ " +
                        "ဖယ်ရှားခံရသူသည် ဒီ Chat ကို ဆက်ဖွင့်၍မရတော့ပါ။"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    runGroupAction(
                        { repository.removeGroupMember(chat, target.uid) },
                        "${target.displayName} ကို ဖယ်ရှားပြီးပါပြီ။"
                    )
                }) { Text("ဖယ်ရှားရန်", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) { Text("မလုပ်တော့ပါ") }
            }
        )
    }
    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("အဖွဲ့မှ ထွက်ရန်") },
            text = {
                Text(
                    if (isCreator) {
                        "သင်သည် အဖွဲ့ခေါင်းဆောင်ဖြစ်သောကြောင့် ထွက်လိုက်လျှင် " +
                            "ခေါင်းဆောင်တာဝန်ကို ကျန်အဖွဲ့ဝင်တစ်ဦးထံ လွှဲပေးပါမည်။ " +
                            "ဒီအဖွဲ့မှ ထွက်မည်မှာ သေချာပါသလား။"
                    } else {
                        "ဒီအဖွဲ့မှ ထွက်မည်မှာ သေချာပါသလား။ " +
                            "ထွက်ပြီးလျှင် ဒီ Chat ကို ဆက်ဖွင့်၍မရတော့ပါ။"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showLeaveConfirm = false
                    scope.launch {
                        busy = true
                        sheetError = ""
                        try {
                            repository.leaveGroup(chat, uid)
                            onLeftGroup()
                        } catch (e: Exception) {
                            sheetError = burmeseGroupError(e)
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("ထွက်ရန်", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveConfirm = false }) {
                    Text("မထွက်တော့ပါ")
                }
            }
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AvatarImage(
                    photoUrl = "",
                    name = chat.title,
                    seed = chat.id,
                    size = 56.dp,
                    isGroup = true
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        chat.title.ifBlank { "အဖွဲ့ Chat" },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "အဖွဲ့ဝင် ${burmeseDigits(chat.memberIds.size.toString())} ဦး",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (sheetError.isNotBlank()) {
                Text(
                    sheetError,
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { if (it.length <= 60) renameText = it },
                    label = { Text("အဖွဲ့အမည်") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(
                    onClick = {
                        runGroupAction(
                            { repository.renameGroup(chat.id, renameText) },
                            "အဖွဲ့အမည် ပြောင်းပြီးပါပြီ။"
                        )
                    },
                    enabled = !busy && renameText.isNotBlank() &&
                        renameText.trim() != chat.title,
                    modifier = Modifier.heightIn(min = 52.dp)
                ) { Text("ပြောင်းရန်") }
            }
            Text(
                "အဖွဲ့ဝင်များ",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            members.forEach { member ->
                if (member == null) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AvatarImage(photoUrl = "", name = "?", seed = chat.id, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "အကောင့် မတွေ့တော့သော အဖွဲ့ဝင်",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            AvatarImage(
                                photoUrl = member.photoUrl,
                                name = member.displayName,
                                seed = member.uid,
                                size = 44.dp
                            )
                            Box(Modifier.align(Alignment.BottomEnd)) {
                                PresenceDot(
                                    presenceByUid[member.uid] ?: 0L,
                                    hideLastSeen,
                                    presenceNowMillis
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    member.displayName +
                                        if (member.uid == uid) " (သင်)" else "",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (member.uid == chat.createdBy) {
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer
                                    ) {
                                        Text(
                                            "အဖွဲ့ခေါင်းဆောင်",
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(
                                                horizontal = 8.dp, vertical = 2.dp
                                            )
                                        )
                                    }
                                }
                            }
                            val presence = presenceLabel(
                                presenceByUid[member.uid] ?: 0L, hideLastSeen,
                                presenceNowMillis
                            )
                            Text(
                                if (presence.isNotBlank()) {
                                    "@${member.username} · $presence"
                                } else {
                                    "@${member.username}"
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isCreator && member.uid != uid) {
                            TextButton(
                                onClick = { removeTarget = member },
                                enabled = !busy,
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) { Text("ဖယ်ရှားရန်") }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "အဖွဲ့ဝင် ထပ်ထည့်ရန်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (chat.memberIds.size >= 10) {
                Text(
                    "အဖွဲ့ဝင် ၁၀ ဦး ပြည့်နေပါပြီ။ ထပ်ထည့်၍မရပါ။",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            } else {
                OutlinedTextField(
                    value = addSearch,
                    onValueChange = { addSearch = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("အမည် သို့မဟုတ် Username ဖြင့် ရှာရန်") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    }
                )
                if (candidates.isEmpty()) {
                    Text(
                        if (addSearch.isNotBlank()) {
                            "ရှာဖွေမှုနှင့် ကိုက်ညီသူ မရှိပါ။"
                        } else {
                            "ထည့်စရာ အခြားမိသားစုဝင် မရှိတော့ပါ။"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    candidates.forEach { candidate ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarImage(
                                photoUrl = candidate.photoUrl,
                                name = candidate.displayName,
                                seed = candidate.uid,
                                size = 44.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    candidate.displayName,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "@${candidate.username}",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    runGroupAction(
                                        {
                                            repository.addGroupMember(
                                                chat, candidate.uid
                                            )
                                        },
                                        "${candidate.displayName} ကို ထည့်ပြီးပါပြီ။"
                                    )
                                },
                                enabled = !busy
                            ) { Text("ထည့်ရန်") }
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (chat.memberIds.size <= 1) {
                Text(
                    "သင်တစ်ဦးတည်းသာ ကျန်သောကြောင့် အဖွဲ့မှ ထွက်၍မရပါ။",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            OutlinedButton(
                onClick = { showLeaveConfirm = true },
                enabled = !busy && chat.memberIds.size > 1,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("အဖွဲ့မှ ထွက်ရန်")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ChatScreen(
    chat: FamilyChatConversation,
    uid: String,
    repository: FirebaseChatRepository,
    title: String,
    peerPhotoUrl: String = "",
    usersById: Map<String, FamilyChatUser>,
    allUsers: List<FamilyChatUser> = emptyList(),
    presenceByUid: Map<String, Long> = emptyMap(),
    hideLastSeen: Boolean = false,
    // Estimated serverNow - deviceNow (v0.7.2, see PresenceLogic.kt):
    // presence is judged against server time, not the device clock.
    serverOffsetMillis: Long = 0L,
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
    // Call-log entries derived from the calls collection (direct chats
    // only), merged into the thread by time. No message documents are
    // created for calls, so older clients and the web client are safe.
    val peerId = chat.memberIds.firstOrNull { it != uid }
    val callLogRepository = remember { FirebaseCallRepository() }
    val callEntries by remember(chat.id, peerId) {
        if (chat.type == "direct" && peerId != null) {
            callLogRepository.observeCallLog(uid, peerId)
        } else {
            kotlinx.coroutines.flow.flowOf(emptyList())
        }
    }.collectAsState(initial = emptyList())
    val visibleCallEntries = remember(callEntries, messages, messageLimit) {
        val labelled = callEntries.filter { callLogLabel(it, uid) != null }
        // While older messages are still paged out, don't float call
        // entries from before the loaded window at the top.
        if (messages.size >= messageLimit && messages.isNotEmpty()) {
            labelled.filter { it.createdAtMillis >= messages.first().createdAtMillis }
        } else labelled
    }
    val timeline = remember(messages, visibleCallEntries) {
        buildList<ChatTimelineItem> {
            var callIndex = 0
            messages.forEachIndexed { index, message ->
                while (callIndex < visibleCallEntries.size &&
                    (message.createdAtMillis == 0L ||
                        visibleCallEntries[callIndex].createdAtMillis <= message.createdAtMillis)
                ) {
                    add(ChatTimelineItem.Call(visibleCallEntries[callIndex]))
                    callIndex++
                }
                add(ChatTimelineItem.Message(message, index))
            }
            while (callIndex < visibleCallEntries.size) {
                add(ChatTimelineItem.Call(visibleCallEntries[callIndex]))
                callIndex++
            }
        }
    }
    val typingUsers by repository.observeTyping(chat.id).collectAsState(initial = emptyList())
    val othersTyping = typingUsers.filter { it != uid }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val prefs = remember { context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE) }
    val chatColorKey = prefs.getString("chat_color", "navy") ?: "navy"
    val (outgoingBubbleColor, outgoingTextColor) =
        chatBubbleColors(chatColorKey, darkMode)
    val outgoingBubbleGradient = chatBubbleGradient(chatColorKey, darkMode)
    // Draft persists per chat (chat-list "အကြမ်း:" indicator reads the
    // same preference); editing text is never saved as a draft.
    var draft by rememberSaveable(chat.id) {
        mutableStateOf(prefs.getString("draft_" + chat.id, "") ?: "")
    }
    var replyTarget by remember { mutableStateOf<FamilyChatMessage?>(null) }
    var editingMessageId by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    var editingMessage by remember(chat.id) { mutableStateOf<FamilyChatMessage?>(null) }
    fun saveDraftPreference(value: String) {
        prefs.edit().putString("draft_" + chat.id, value).apply()
    }
    fun cancelEditing() {
        editingMessageId = null
        editingMessage = null
        draft = prefs.getString("draft_" + chat.id, "") ?: ""
    }
    // Failed text sends.
    var failedSends by remember(chat.id) { mutableStateOf(listOf<FailedSend>()) }
    var fullPhotoMessage by remember(chat.id) { mutableStateOf<FamilyChatMessage?>(null) }
    // Search-in-chat (loaded window only; the label says so honestly).
    var searchOpen by remember(chat.id) { mutableStateOf(false) }
    var searchQuery by remember(chat.id) { mutableStateOf("") }
    var searchMatchIndex by remember(chat.id) { mutableIntStateOf(0) }
    var deleteTarget by remember { mutableStateOf<FamilyChatMessage?>(null) }
    var showGroupInfo by remember(chat.id) { mutableStateOf(false) }
    // Re-evaluate presence labels each minute while the room is open.
    // presenceNowMillis is server-adjusted (device tick + offset).
    var presenceTick by remember(chat.id) { mutableLongStateOf(System.currentTimeMillis()) }
    val presenceNowMillis = presenceTick + serverOffsetMillis
    LaunchedEffect(chat.id) {
        while (true) {
            delay(30_000)
            presenceTick = System.currentTimeMillis()
        }
    }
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
    // Pop-in (Task 6): only arrivals while the chat is open animate.
    val popInMessageIds = rememberPopInMessageIds(chat.id, messages)
    val loadOlderOffset = if (messages.size >= messageLimit) 1 else 0
    // Opening phase: call-log entries and cached messages can arrive
    // before the full message window, so a single first scroll landed
    // mid-history (Yan, 2026-12-23). Keep snapping to the latest
    // message while the chat settles (2.5s) unless the user scrolls.
    var openingPhase by remember(chat.id) { mutableStateOf(true) }
    var userScrolledDuringOpen by remember(chat.id) { mutableStateOf(false) }
    var previousMessageCount by remember(chat.id) { mutableIntStateOf(0) }
    LaunchedEffect(chat.id) {
        delay(2_500)
        openingPhase = false
    }
    LaunchedEffect(messageListState) {
        snapshotFlow { messageListState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling && openingPhase) userScrolledDuringOpen = true
            }
    }
    LaunchedEffect(messages.size, visibleCallEntries.size, othersTyping.isNotEmpty()) {
        if (timeline.isNotEmpty()) {
            val typingOffset = if (othersTyping.isNotEmpty()) 1 else 0
            val lastIndex = timeline.lastIndex + loadOlderOffset + typingOffset
            if (openingPhase && !userScrolledDuringOpen &&
                messagesResult is LoadResult.Ready
            ) {
                messageListState.scrollToItem(lastIndex, Int.MAX_VALUE / 2)
            } else if (!openingPhase) {
                val lastVisibleIndex =
                    messageListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                val wasNearBottom =
                    lastVisibleIndex == null || lastVisibleIndex >= lastIndex - 2
                val ownNewMessage = messages.size > previousMessageCount &&
                    messages.lastOrNull()?.senderId == uid
                if (wasNearBottom || ownNewMessage) {
                    messageListState.animateScrollToItem(lastIndex, Int.MAX_VALUE / 2)
                }
            }
            previousMessageCount = messages.size
        }
    }
    var pendingAnchorId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(timeline) {
        val anchor = pendingAnchorId ?: return@LaunchedEffect
        val index = timeline.indexOfFirst {
            it is ChatTimelineItem.Message && it.message.id == anchor
        }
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
    val searchMatches = remember(messages, searchQuery, searchOpen) {
        val q = searchQuery.trim()
        if (!searchOpen || q.isEmpty()) emptyList()
        else messages.filter { !it.deleted && it.text.contains(q, ignoreCase = true) }
    }
    val currentSearchMatch = searchMatches.getOrNull(
        searchMatchIndex.coerceIn(0, maxOf(0, searchMatches.lastIndex))
    )
    fun jumpToMessage(messageId: String) {
        val index = timeline.indexOfFirst {
            it is ChatTimelineItem.Message && it.message.id == messageId
        }
        if (index >= 0) {
            highlightedMessageId = messageId
            scope.launch {
                messageListState.animateScrollToItem(index + loadOlderOffset)
            }
        }
    }
    fun jumpToSearchMatch(index: Int) {
        if (searchMatches.isEmpty()) return
        val wrapped = ((index % searchMatches.size) + searchMatches.size) %
            searchMatches.size
        searchMatchIndex = wrapped
        jumpToMessage(searchMatches[wrapped].id)
    }
    // New query: land on the most recent match.
    LaunchedEffect(searchQuery, searchOpen) {
        if (searchOpen && searchQuery.isNotBlank() && searchMatches.isNotEmpty()) {
            searchMatchIndex = searchMatches.lastIndex
            jumpToMessage(searchMatches.last().id)
        }
    }
    // Message text size from Settings (small / normal / large).
    val messageFontSizeSp = messageFontSizeSp(prefs.getString("message_font_size", "normal") ?: "normal")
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
    // Subtle chime when a new message lands in the chat being read. The
    // first loaded snapshot only seeds the known IDs, and "load older"
    // messages are older than everything known, so neither chimes.
    var knownMessageIds by remember(chat.id) { mutableStateOf<Set<String>?>(null) }
    var knownMaxCreatedAt by remember(chat.id) { mutableLongStateOf(0L) }
    // Screen effect (Task 5) currently playing, keyed by message id so
    // the same emoji arriving again replays; cleared when it finishes.
    var activeEffect by remember(chat.id) { mutableStateOf<ScreenEffect?>(null) }
    var activeEffectKey by remember(chat.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(messages, chat.id) {
        val known = knownMessageIds
        if (known == null) {
            if (messagesResult is LoadResult.Ready) {
                knownMessageIds = messages.map { it.id }.toSet()
                knownMaxCreatedAt = messages.maxOfOrNull { it.createdAtMillis } ?: 0L
            }
            return@LaunchedEffect
        }
        val newIncoming = messages.filter {
            it.id !in known && it.senderId != uid && !it.deleted &&
                it.createdAtMillis > knownMaxCreatedAt
        }
        knownMessageIds = known + messages.map { it.id }
        knownMaxCreatedAt = maxOf(
            knownMaxCreatedAt,
            messages.maxOfOrNull { it.createdAtMillis } ?: 0L
        )
        if (newIncoming.isNotEmpty() && AppForegroundState.isForeground) {
            AppSounds.playMessageReceived(context, inThatChat = true)
            // Screen effect (Task 5): newest incoming single-emoji
            // message only; history/initial load never reaches here
            // because of the known-ids + createdAt guard above.
            val effectMessage = newIncoming.lastOrNull {
                it.type == "text" && screenEffectFor(it.text) != null
            }
            if (effectMessage != null && screenEffectsEnabled(context)) {
                activeEffect = screenEffectFor(effectMessage.text)
                activeEffectKey = effectMessage.id
            }
        }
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
                    if (editingMessageId == target.id) cancelEditing()
                    scope.launch {
                        runCatching { repository.deleteMessage(chat.id, target) }
                            .onFailure { error = "message ဖျက်၍မရပါ။ ထပ်မံကြိုးစားပါ။" }
                    }
                }) { Text("ဖျက်ရန်", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("မဖျက်တော့ပါ") }
            }
        )
    }

    if (fullPhotoMessage != null) {
        val photo = fullPhotoMessage!!
        Dialog(onDismissRequest = { fullPhotoMessage = null }) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ဓာတ်ပုံ",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { fullPhotoMessage = null }) {
                            Icon(Icons.Default.Close, contentDescription = "ပိတ်ရန်")
                        }
                    }
                    AsyncImage(
                        model = photo.imageUrl,
                        contentDescription = photo.caption.ifBlank { "ဓာတ်ပုံ" },
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(max = 520.dp)
                            .clip(MaterialTheme.shapes.medium)
                    )
                    if (photo.caption.isNotBlank()) {
                        Text(
                            photo.caption,
                            modifier = Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }

    val peerUser = usersById[chat.memberIds.firstOrNull { it != uid }]
    val peerPresenceMillis = peerUser?.let { presenceByUid[it.uid] } ?: 0L
    val peerPresence = presenceLabel(peerPresenceMillis, hideLastSeen, presenceNowMillis)
    val peerOnline = chat.type == "direct" &&
        isOnlineNow(peerPresenceMillis, presenceNowMillis) && !hideLastSeen
    val headerSubtitle = when {
        othersTyping.isNotEmpty() -> "ရိုက်နေသည်…"
        chat.type == "group" ->
            "အဖွဲ့ဝင် ${burmeseDigits(chat.memberIds.size.toString())} ဦး · အချက်အလက် ကြည့်ရန် နှိပ်ပါ"
        peerOnline -> "အွန်လိုင်း"
        peerPresence.isNotBlank() -> peerPresence
        else -> ""
    }
    if (showGroupInfo && chat.type == "group") {
        GroupInfoSheet(
            chat = chat,
            uid = uid,
            repository = repository,
            allUsers = allUsers,
            usersById = usersById,
            presenceByUid = presenceByUid,
            hideLastSeen = hideLastSeen,
            presenceNowMillis = presenceNowMillis,
            onDismiss = { showGroupInfo = false },
            onLeftGroup = {
                showGroupInfo = false
                onBack()
            }
        )
    }
    // Receipts only under the last own message, not every bubble.
    val lastOwnMessageId = messages.lastOrNull { it.senderId == uid && !it.deleted }?.id

    fun sendTextNow(
        text: String,
        replyToMessageId: String,
        replyToText: String,
        failedKey: String? = null
    ) {
        if (failedKey != null) {
            failedSends = failedSends.filterNot { it.key == failedKey }
        }
        // Bubble pop instantly on send, not after the network write.
        if (failedKey == null) AppSounds.playMessageSent(context)
        scope.launch {
            try {
                sendMutex.withLock {
                    runCatching { repository.setTyping(chat.id, uid, false) }
                    repository.sendTextMessage(
                        chat.id, uid, text, replyToMessageId, replyToText
                    )
                }
            } catch (e: Exception) {
                // Failed bubble with retry, instead of silently restoring
                // text into a composer the user may have moved on from.
                failedSends = failedSends + FailedSend(
                    key = failedKey ?: java.util.UUID.randomUUID().toString(),
                    text = text,
                    replyToMessageId = replyToMessageId,
                    replyToText = replyToText
                )
                AppSounds.playError(context)
                error = "message ပို့၍မရပါ။ အောက်တွင် ထပ်ပို့နိုင်ပါသည်။"
            }
        }
    }

    fun toggleReaction(message: FamilyChatMessage, emoji: String) {
        scope.launch {
            val selected = message.reactions[uid] == emoji
            runCatching {
                repository.setReaction(
                    chat.id, message.id, uid,
                    if (selected) null else emoji
                )
            }.onSuccess {
                if (!selected) AppSounds.playReactionPop(context)
            }.onFailure {
                AppSounds.playError(context)
                error = "တုံ့ပြန်မှု မအောင်မြင်ပါ။"
            }
        }
    }

    fun handleDraftChange(it: String) {
        if (it.length <= 4000) {
            draft = it
            if (editingMessageId == null) {
                saveDraftPreference(it)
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
    }

    fun handleSend() {
        val textToSend = draft.trim()
        val editing = editingMessage
        val editingId = editingMessageId
        if (editingId != null && editing != null) {
            if (textToSend.isEmpty() && editing.type != "image") {
                return
            }
            scope.launch {
                runCatching {
                    repository.editMessage(chat.id, editing, textToSend)
                }.onSuccess {
                    if (editingMessageId == editingId) cancelEditing()
                }.onFailure {
                    error = "message ပြင်၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                }
            }
        } else {
            if (textToSend.isEmpty()) return
            val replyToSend = replyTarget
            // Clear immediately, but keep Send available for the
            // next draft even while this message is uploading.
            draft = ""
            saveDraftPreference("")
            replyTarget = null
            typingJob?.cancel()
            typingJob = null
            sendTextNow(
                textToSend,
                replyToSend?.id.orEmpty(),
                replyToSend?.text.orEmpty()
            )
        }
    }
    ScreenEffectHost(
        effect = activeEffect,
        effectKey = activeEffectKey,
        onFinished = { activeEffect = null; activeEffectKey = null }
    ) {
    Scaffold(
        // Bars pad for system insets themselves (edge-to-edge).
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
          // Compact floating pill below the status bar (both themes).
          // Material TopAppBar added its own status-bar inset inside
          // the glass pill, making it overlap the clock and look tall
          // and cramped (Yan, 2026-12-23) — custom row instead.
          Column(
            Modifier.statusBarsPadding()
                .padding(
                    horizontal = if (isGlass()) 12.dp else 0.dp,
                    vertical = if (isGlass()) 6.dp else 0.dp
                )
                .glassSurface(RoundedCornerShape(30.dp), strong = true)
                .background(
                    if (isGlass()) Color.Transparent
                    else MaterialTheme.colorScheme.surface
                )
        ) {
            Row(
                Modifier.fillMaxWidth().height(60.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val backSource = remember {
                    androidx.compose.foundation.interaction.MutableInteractionSource()
                }
                IconButton(
                    onClick = onBack,
                    interactionSource = backSource,
                    modifier = Modifier.pressScale(backSource)
                ) {
                    Icon(
                        Icons.Default.KeyboardArrowLeft,
                        contentDescription = "နောက်သို့ ပြန်ရန်",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).then(
                        if (chat.type == "group") {
                            Modifier.clip(MaterialTheme.shapes.medium)
                                .clickable { showGroupInfo = true }
                                .semantics {
                                    contentDescription = "အဖွဲ့ အချက်အလက် ကြည့်ရန်"
                                }
                                .padding(end = 8.dp)
                        } else Modifier
                    )
                ) {
                    Box {
                        AvatarImage(
                            photoUrl = peerPhotoUrl,
                            name = title,
                            seed = peerUser?.uid ?: chat.id,
                            size = 40.dp,
                            isGroup = chat.type == "group"
                        )
                        if (chat.type == "direct") {
                            Box(Modifier.align(Alignment.BottomEnd)) {
                                PresenceDot(peerPresenceMillis, hideLastSeen, presenceNowMillis)
                            }
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            lineHeight = 21.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (headerSubtitle.isNotEmpty()) {
                            Text(
                                headerSubtitle,
                                color = if (othersTyping.isNotEmpty() || peerOnline) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = "ဒီ Chat ထဲတွင် ရှာရန်",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                // Calls are 1-to-1 only; hide the buttons in group chats.
                if (chat.type == "direct") {
                    IconButton(onClick = { onStartCall("audio") }) {
                        Icon(
                            Icons.Outlined.Call,
                            contentDescription = "အသံ ခေါ်ဆိုရန်",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onStartCall("video") }) {
                        Icon(
                            Icons.Outlined.Videocam,
                            contentDescription = "Video ခေါ်ဆိုရန်",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (searchOpen) {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            singleLine = true,
                            shape = RoundedCornerShape(50),
                            textStyle = MaterialTheme.typography.bodyLarge,
                            placeholder = {
                                Text(
                                    "ရှာဖွေရန်",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor =
                                    MaterialTheme.colorScheme.surfaceVariant,
                                unfocusedContainerColor =
                                    MaterialTheme.colorScheme.surfaceVariant,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                cursorColor = MaterialTheme.colorScheme.primary,
                                focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                            )
                        )
                        IconButton(
                            onClick = { jumpToSearchMatch(searchMatchIndex - 1) },
                            enabled = searchMatches.isNotEmpty()
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowUp,
                                contentDescription = "အရင် ကိုက်ညီမှု"
                            )
                        }
                        IconButton(
                            onClick = { jumpToSearchMatch(searchMatchIndex + 1) },
                            enabled = searchMatches.isNotEmpty()
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = "နောက် ကိုက်ညီမှု"
                            )
                        }
                        IconButton(onClick = {
                            searchOpen = false
                            searchQuery = ""
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "ရှာဖွေမှု ပိတ်ရန်")
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Text(
                            when {
                                searchQuery.isBlank() ->
                                    "ဖွင့်ထားသော message ${burmeseDigits(messages.size.toString())} ခုထဲတွင်သာ ရှာပါသည်။"
                                searchMatches.isEmpty() ->
                                    "ဖွင့်ထားသော message များထဲတွင် ကိုက်ညီမှု မရှိပါ။"
                                else -> burmeseDigits(
                                    "${searchMatchIndex.coerceIn(0, searchMatches.lastIndex) + 1}" +
                                        " / ${searchMatches.size}"
                                ) + " ကိုက်ညီမှု (ဖွင့်ထားသည်များထဲတွင်သာ)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (messages.size >= messageLimit) {
                            TextButton(onClick = {
                                pendingAnchorId = messages.firstOrNull()?.id
                                messageLimit += 100L
                            }) { Text("အရင် message များ ထပ်ဖွင့်ရန်") }
                        }
                    }
                }
            }
            if (!isGlass()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          }
        },
        bottomBar = {
            MessageComposer(
                draft = draft,
                editingMessage = editingMessage,
                replyTarget = replyTarget,
                replySenderName = replyTarget?.let { target ->
                    usersById[target.senderId]?.displayName
                        ?: if (target.senderId == uid) "သင်" else "မိသားစုဝင်"
                } ?: "",
                onDraftChange = { handleDraftChange(it) },
                onSend = { handleSend() },
                onQuickEmoji = { emoji ->
                    // Same path as a typed send, reply quote included;
                    // the draft is empty by definition here.
                    val replyToSend = replyTarget
                    replyTarget = null
                    sendTextNow(
                        emoji,
                        replyToSend?.id.orEmpty(),
                        replyToSend?.text.orEmpty()
                    )
                },
                onCancelEditing = { cancelEditing() },
                onCancelReply = { replyTarget = null }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        if (messages.isEmpty() && visibleCallEntries.isEmpty() && failedSends.isEmpty()) {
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
                items(
                    timeline,
                    key = { item ->
                        when (item) {
                            is ChatTimelineItem.Call -> "call:${item.call.id}"
                            is ChatTimelineItem.Message -> item.message.id
                        }
                    }
                ) { item ->
                    when (item) {
                        is ChatTimelineItem.Call -> CallLogEntryRow(item.call, uid)
                        is ChatTimelineItem.Message -> {
                            val index = item.index
                            val message = item.message
                            val own = message.senderId == uid
                            val prev = messages.getOrNull(index - 1)
                            val next = messages.getOrNull(index + 1)
                            fun groupedWith(other: FamilyChatMessage?): Boolean =
                                other != null && other.senderId == message.senderId &&
                                    sameDay(other.createdAtMillis, message.createdAtMillis) &&
                                    abs(other.createdAtMillis - message.createdAtMillis) < 5 * 60_000L
                            MessageBubble(
                                message = message,
                                uid = uid,
                                own = own,
                                samePrev = groupedWith(prev),
                                sameNext = groupedWith(next),
                                showDateChip = prev == null ||
                                    !sameDay(prev.createdAtMillis, message.createdAtMillis),
                                isGroup = chat.type == "group",
                                senderName = usersById[message.senderId]?.displayName
                                    ?: "မိသားစုဝင်",
                                isHighlighted = highlightedMessageId == message.id ||
                                    currentSearchMatch?.id == message.id,
                                outgoingBubbleColor = outgoingBubbleColor,
                                outgoingBubbleGradient = outgoingBubbleGradient,
                                outgoingTextColor = outgoingTextColor,
                                animatePopIn = message.id in popInMessageIds,
                                messageFontSizeSp = messageFontSizeSp,
                                lastOwnMessageId = lastOwnMessageId,
                                menuExpanded = menuMessageId == message.id,
                                reactionPickerExpanded =
                                    reactionPickerMessageId == message.id,
                                onSwipeReply = {
                                    replyTarget = message
                                    if (editingMessageId != null) {
                                        cancelEditing()
                                    }
                                    menuMessageId = null
                                    reactionPickerMessageId = null
                                },
                                onTap = {
                                    menuMessageId = null
                                    reactionPickerMessageId = null
                                },
                                onDoubleTap = {
                                    // Double-tap = ❤️, tap again to undo.
                                    menuMessageId = null
                                    reactionPickerMessageId = null
                                    if (!message.deleted) {
                                        toggleReaction(message, "❤️")
                                    }
                                },
                                onLongClick = { menuMessageId = message.id },
                                onReplyQuoteClick = {
                                    if (messages.any {
                                            it.id == message.replyToMessageId
                                        }
                                    ) {
                                        jumpToMessage(
                                            message.replyToMessageId
                                        )
                                    } else {
                                        error = "မူရင်း message ကို " +
                                            "ဖွင့်ထားသည်များထဲတွင် မတွေ့ပါ။ " +
                                            "အရင် message များ ထပ်ဖွင့်ပါ။"
                                    }
                                },
                                onPhotoClick = { fullPhotoMessage = message },
                                onMenuDismiss = { menuMessageId = null },
                                onMenuReply = {
                                    menuMessageId = null
                                    if (editingMessageId != null) cancelEditing()
                                    replyTarget = message
                                },
                                onMenuCopy = {
                                    menuMessageId = null
                                    clipboard.setText(AnnotatedString(message.text))
                                    scope.launch {
                                        snackbarHostState.showSnackbar("ကူးယူပြီးပါပြီ။")
                                    }
                                },
                                onMenuEdit = {
                                    menuMessageId = null
                                    replyTarget = null
                                    editingMessageId = message.id
                                    editingMessage = message
                                    draft = if (message.type == "image") {
                                        message.caption
                                    } else message.text
                                },
                                onMenuDelete = {
                                    menuMessageId = null
                                    deleteTarget = message
                                },
                                onMenuReact = {
                                    menuMessageId = null
                                    reactionPickerMessageId = message.id
                                },
                                onReactionDismiss = {
                                    reactionPickerMessageId = null
                                },
                                onReactionPick = { emoji ->
                                    menuMessageId = null
                                    reactionPickerMessageId = null
                                    toggleReaction(message, emoji)
                                }
                            )
                        }
                    }
                }
                items(failedSends, key = { "failed:" + it.key }) { failed ->
                    Column(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                                Text(
                                    failed.text,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = messageFontSizeSp.sp,
                                        lineHeight = (messageFontSizeSp * 1.55f).sp
                                    )
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    Text(
                                        "ပို့မရပါ",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = {
                                        sendTextNow(
                                            failed.text,
                                            failed.replyToMessageId,
                                            failed.replyToText,
                                            failedKey = failed.key
                                        )
                                    }) { Text("ထပ်ပို့ရန်") }
                                    TextButton(onClick = {
                                        failedSends = failedSends.filterNot {
                                            it.key == failed.key
                                        }
                                    }) { Text("ဖျက်ရန်") }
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
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(18.dp)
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

/**
 * Ids of messages that arrived after the first load of this chat, so
 * only they pop in (Task 6) — never history on first load, paging
 * older messages, or scrolling. Kept out of ChatScreen so that
 * composable stays small.
 */
@Composable
private fun rememberPopInMessageIds(
    chatId: String,
    messages: List<FamilyChatMessage>
): Set<String> {
    var knownMessageIds by remember(chatId) {
        mutableStateOf<Set<String>?>(null)
    }
    var popInMessageIds by remember(chatId) {
        mutableStateOf<Set<String>>(emptySet())
    }
    LaunchedEffect(messages) {
        val ids = messages.map { it.id }.toSet()
        val known = knownMessageIds
        if (known == null) {
            if (ids.isNotEmpty()) knownMessageIds = ids
        } else {
            val fresh = ids - known
            if (fresh.isNotEmpty()) {
                popInMessageIds = fresh
                knownMessageIds = known + ids
            }
        }
    }
    return popInMessageIds
}
