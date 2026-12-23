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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.roundToInt

// Mockup composer: emoji button, pill input on
// surfaceVariant (#F3F4F6 light / #1F2937 dark), blue circular send.

/**
 * Message composer: editing/reply banners, text field and send button. State lives in ChatScreen; this only renders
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
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onQuickEmoji: (String) -> Unit,
    onCancelEditing: () -> Unit,
    onCancelReply: () -> Unit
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
        Modifier.fillMaxWidth().background(if (isGlass()) Color.Transparent else MaterialTheme.colorScheme.surface)
            // Sit directly above the keyboard (or nav bar when closed):
            // edge-to-edge window, so IME insets are ours to apply.
            // Union = max(ime, nav), never both stacked.
            .windowInsetsPadding(
                WindowInsets.ime.union(WindowInsets.navigationBars)
            )
    ) {
        if (!isGlass()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
        Row(verticalAlignment = Alignment.Bottom) {
            IconButton(
                onClick = { emojiOpen = !emojiOpen },
                modifier = Modifier.size(46.dp).glassSurface(CircleShape, strong = true)
            ) {
                Icon(
                    Icons.Default.EmojiEmotions,
                    contentDescription = "Emoji ထည့်ရန်",
                    tint = if (emojiOpen) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(26.dp)
                )
            }
            Surface(
                modifier = Modifier.weight(1f).glassSurface(RoundedCornerShape(28.dp), strong = true),
                shape = RoundedCornerShape(28.dp),
                color = if (isGlass()) Color.Transparent
                else MaterialTheme.colorScheme.surfaceVariant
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
            val sendEnabled = draft.isNotBlank() ||
                editingMessage?.type == "image"
            // Quick emoji (Task 6): empty input (and not editing) turns
            // the send button into one big emoji. Tap sends one,
            // press-and-hold sends three, which the emoji-only rule
            // renders large — no schema change, old versions read it
            // as a normal text message. Default 👍, changeable in
            // Settings ("quick_emoji").
            val composerContext = LocalContext.current
            val quickEmoji = remember {
                composerContext.getSharedPreferences(
                    "family_chat_settings", android.content.Context.MODE_PRIVATE
                ).getString("quick_emoji", "👍") ?: "👍"
            }
            val sendSource = remember {
                androidx.compose.foundation.interaction.MutableInteractionSource()
            }
            if (draft.isBlank() && editingMessage == null) {
                Box(
                    modifier = Modifier.size(52.dp).pressScale(sendSource)
                        .clip(CircleShape)
                        .glassSurface(CircleShape, strong = true)
                        .background(if (isGlass()) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant)
                        .combinedClickable(
                            interactionSource = sendSource,
                            indication = androidx.compose.foundation.LocalIndication.current,
                            onClick = { onQuickEmoji(quickEmoji) },
                            onLongClick = {
                                onQuickEmoji(quickEmoji + quickEmoji + quickEmoji)
                            }
                        )
                        .semantics {
                            contentDescription =
                                "အမြန် emoji $quickEmoji ပို့ရန်၊ " +
                                    "ကြီးကြီးပို့ရန် ကြာကြာဖိထားပါ"
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(quickEmoji, fontSize = 26.sp, lineHeight = 32.sp)
                }
            } else FilledIconButton(
                onClick = { onSend() },
                enabled = sendEnabled,
                interactionSource = sendSource,
                modifier = Modifier.size(52.dp).pressScale(sendSource),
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
            FullEmojiPicker(onPick = { insertEmoji(it) })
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

/**
 * Full emoji picker (Task 3): AndroidX EmojiPickerView provides
 * categories, recents (per-app, persisted by the library) and skin-tone
 * / gender variants via long-press, rendered with the device emoji
 * font. The library has no search, so a search field above it filters
 * emoji by Unicode name (English, e.g. "heart", "fire") plus common
 * Burmese keywords; while searching, results replace the picker grid.
 */
@Composable
internal fun FullEmojiPicker(onPick: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextField(
                value = query,
                onValueChange = { query = it.take(40) },
                singleLine = true,
                placeholder = {
                    Text(
                        "Emoji ရှာရန် (heart, fire, အသည်း…)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "ရှာဖွေမှု ရှင်းရန်")
                        }
                    }
                } else null,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (query.trim().length >= 2) {
            val results = remember(query) { searchEmoji(query) }
            if (results.isEmpty()) {
                Text(
                    "မတွေ့ပါ — English နာမည်နဲ့ ရှာကြည့်ပါ (ဥပမာ heart, cat, food)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(8),
                    modifier = Modifier.fillMaxWidth().height(264.dp)
                ) {
                    gridItems(results) { emoji ->
                        Box(
                            Modifier.size(44.dp)
                                .clip(CircleShape)
                                .clickable { onPick(emoji) }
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
        } else {
            AndroidView(
                factory = { context ->
                    EmojiPickerView(context).apply {
                        setOnEmojiPickedListener { onPick(it.emoji) }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(320.dp)
            )
            Text(
                "အသားအရောင် ပြောင်းရန် emoji ကို ကြာကြာ ဖိထားပါ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

/** Common Burmese search words mapped to Unicode-name keywords. */
private val EmojiSearchAliases = mapOf(
    "အသည်း" to "heart", "နှလုံး" to "heart", "မီး" to "fire",
    "ကြောင်" to "cat", "ခွေး" to "dog", "ပန်း" to "flower",
    "နေ" to "sun", "လ" to "moon", "ကြယ်" to "star",
    "အစားအစာ" to "food", "ထမင်း" to "rice", "ကော်ဖီ" to "coffee",
    "ကိတ်" to "cake", "မွေးနေ့" to "birthday", "လက်ဆောင်" to "gift",
    "ကား" to "car", "အိမ်" to "house", "ဘောလုံး" to "ball",
    "ဂီတ" to "music", "သီချင်း" to "music", "ရယ်" to "laugh",
    "ငို" to "cry", "ချစ်" to "love", "လက်" to "hand",
    "မျက်နှာ" to "face", "ဆုတောင်း" to "pray", "ကျေးဇူး" to "thanks"
)

/**
 * Search emoji by Unicode name without bundling a dataset: scan the
 * pictographic codepoint ranges, match every query token against
 * Character.getName, and keep only glyphs this device can render
 * (Paint.hasGlyph), so results never show tofu boxes.
 */
private fun searchEmoji(rawQuery: String): List<String> {
    var query = rawQuery.trim().lowercase()
    EmojiSearchAliases.forEach { (burmese, english) ->
        if (query.contains(burmese)) query = query.replace(burmese, english)
    }
    val tokens = query.split(Regex("\\s+")).filter { it.length >= 2 }
    if (tokens.isEmpty()) return emptyList()
    val paint = android.graphics.Paint()
    val ranges = listOf(
        0x1F300..0x1F5FF, 0x1F600..0x1F64F, 0x1F680..0x1F6FF,
        0x1F900..0x1F9FF, 0x1FA70..0x1FAFF, 0x2600..0x27BF, 0x2B00..0x2BFF
    )
    val results = mutableListOf<String>()
    for (range in ranges) {
        for (codePoint in range) {
            val name = Character.getName(codePoint)?.lowercase() ?: continue
            if (!tokens.all { name.contains(it) }) continue
            val emoji = String(Character.toChars(codePoint))
            if (!paint.hasGlyph(emoji)) continue
            results.add(emoji)
            if (results.size >= 160) return results
        }
    }
    return results
}
