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
import androidx.compose.material.icons.filled.EmojiEmotions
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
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

// Mockup composer: emoji button, compact attach button, pill input on
// surfaceVariant (#F3F4F6 light / #1F2937 dark), blue circular send.

/**
 * Message composer: editing/reply/pending-photo banners, text field,
 * attach and send buttons. State lives in ChatScreen; this only renders
 * and reports events. Extracted from MainActivity.kt (Task 1 refactor,
 * no behaviour change).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MessageComposer(
    draft: String,
    editingMessage: FamilyChatMessage?,
    replyTarget: FamilyChatMessage?,
    replySenderName: String,
    pendingPhoto: PendingPhoto?,
    photoUploadPercent: Int?,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onPickPhoto: () -> Unit,
    onCancelEditing: () -> Unit,
    onCancelReply: () -> Unit,
    onRemovePendingPhoto: () -> Unit
) {
    // Cursor-aware copy of the draft so emoji insert at the cursor.
    // ChatScreen still owns the draft string (drafts, typing, send and
    // edit logic untouched); external changes (send clears it, edit
    // fills it, cancel restores it) resync here with cursor at the end.
    var fieldValue by remember { mutableStateOf(TextFieldValue(draft)) }
    LaunchedEffect(draft) {
        if (fieldValue.text != draft) {
            fieldValue = TextFieldValue(draft, selection = TextRange(draft.length))
        }
    }
    var emojiOpen by remember { mutableStateOf(false) }
    fun insertEmoji(emoji: String) {
        val start = fieldValue.selection.start.coerceIn(0, fieldValue.text.length)
        val end = fieldValue.selection.end.coerceIn(start, fieldValue.text.length)
        val newText = fieldValue.text.replaceRange(start, end, emoji)
        if (newText.length > 4000) return
        fieldValue = TextFieldValue(
            newText,
            selection = TextRange(start + emoji.length)
        )
        onDraftChange(newText)
    }
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding().imePadding()
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
        if (editingMessage != null) {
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
                        if (editingMessage?.type == "image") {
                            "ဓာတ်ပုံ caption ပြင်နေသည်"
                        } else "message ပြင်နေသည်",
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        style = MaterialTheme.typography.bodySmall
                    )
                    IconButton(onClick = { onCancelEditing() }) {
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
                            replySenderName,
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
                    IconButton(onClick = { onCancelReply() }) {
                        Icon(Icons.Default.Close, contentDescription = "ပြန်ဖြေခြင်း မလုပ်တော့ပါ")
                    }
                }
            }
        }
        if (pendingPhoto != null && editingMessage == null) {
            val photo = pendingPhoto!!
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (photo.failed) {
                    MaterialTheme.colorScheme.errorContainer
                } else MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            ) {
                Row(
                    Modifier.padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = photo.uri,
                        contentDescription = "ပို့မည့် ဓာတ်ပုံ",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(52.dp)
                            .clip(MaterialTheme.shapes.small)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                photoUploadPercent != null ->
                                    "ဓာတ်ပုံ ပို့နေသည်… " + burmeseDigits(
                                        (photoUploadPercent ?: 0).toString()
                                    ) + "%"
                                photo.failed ->
                                    "ဓာတ်ပုံ ပို့မရပါ။ ထပ်ပို့ရန် ပို့ရန် နှိပ်ပါ။"
                                else -> "ဓာတ်ပုံ အဆင်သင့် — caption ရေးပြီး ပို့ပါ။"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (photo.failed) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        if (photoUploadPercent != null) {
                            LinearProgressIndicator(
                                progress = { (photoUploadPercent ?: 0) / 100f },
                                modifier = Modifier.fillMaxWidth()
                                    .padding(top = 6.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { onRemovePendingPhoto() },
                        enabled = photoUploadPercent == null
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "ဓာတ်ပုံ မပို့တော့ပါ"
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            IconButton(
                onClick = { emojiOpen = !emojiOpen },
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    Icons.Default.EmojiEmotions,
                    contentDescription = "Emoji ထည့်ရန်",
                    tint = if (emojiOpen) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }
            if (editingMessage == null) {
                IconButton(
                    onClick = { onPickPhoto() },
                    enabled = photoUploadPercent == null,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = "ဓာတ်ပုံ ရွေးရန်",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                TextField(
                    value = fieldValue,
                    onValueChange = { newValue ->
                        // Same 4000-char cap ChatScreen enforces, so the
                        // field never shows text the draft rejected.
                        if (newValue.text.length <= 4000) {
                            fieldValue = newValue
                            if (newValue.text != draft) {
                                onDraftChange(newValue.text)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    placeholder = {
                        Text(
                            when {
                                editingMessage?.type == "image" ->
                                    "caption ရေးရန်… (မရေးလည်းရသည်)"
                                pendingPhoto != null ->
                                    "caption ရေးရန်… (မရေးလည်းရသည်)"
                                else -> "စာရိုက်ပါ"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    maxLines = 4,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            }
            Spacer(Modifier.width(8.dp))
            val sendEnabled = photoUploadPercent == null &&
                (draft.isNotBlank() || pendingPhoto != null ||
                    editingMessage?.type == "image")
            FilledIconButton(
                onClick = { onSend() },
                enabled = sendEnabled,
                modifier = Modifier.size(52.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(
                    if (editingMessage != null) Icons.Default.Check else Icons.Default.Send,
                    contentDescription = if (editingMessage != null) "သိမ်းရန်" else "ပို့ရန်",
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        if (emojiOpen) {
            // Simple emoji panel (full picker is a later task): tapping
            // inserts at the cursor and keeps the panel open.
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                ComposerEmojis.chunked(8).forEach { rowEmojis ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        rowEmojis.forEach { emoji ->
                            Box(
                                Modifier.size(44.dp)
                                    .clip(CircleShape)
                                    .clickable { insertEmoji(emoji) }
                                    .semantics {
                                        contentDescription = "Emoji $emoji ထည့်ရန်"
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(emoji, fontSize = 24.sp, lineHeight = 30.sp)
                            }
                        }
                    }
                }
            }
        }
        if (draft.length > 3500) {
            Text(
                burmeseDigits("${draft.length}/4000"),
                style = MaterialTheme.typography.labelSmall,
                color = if (draft.length >= 4000) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 60.dp)
            )
        }
        }
    }
}

private val ComposerEmojis = listOf(
    "😀", "😂", "🥰", "😍", "😊", "🙏", "👍", "❤️",
    "🔥", "🎉", "😢", "😮", "😡", "🤔", "👏", "💪",
    "🌸", "☀️", "🌙", "⭐", "🍚", "☕", "🎂", "🎁",
    "📸", "🎵", "⚽", "🚗", "🏠", "💡", "✅", "🙂"
)
