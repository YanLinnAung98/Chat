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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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

// Mockup tokens come from the theme in MainActivity.kt: incoming bubble
// = surfaceVariant (#F3F4F6 light / #1F2937 dark), outgoing = primary
// (#2563EB light / #3B82F6 dark) unless the user picked another color.

/**
 * One message in the thread: date chip, group sender name, bubble
 * (text/photo/reply-quote/deleted), swipe-to-reply, long-press menu,
 * reaction picker, reaction summary and time/receipt row. State and
 * actions live in ChatScreen. Extracted from MainActivity.kt
 * (Task 1 refactor, no behaviour change).
 */

/**
 * Pop-in for a message that arrived while the chat was open (Task 6).
 * ChatScreen decides which ids are arrivals; history never replays
 * it, and the system reduce-motion setting turns it off entirely.
 * Kept in its own composable so MessageBubble stays small.
 */
@Composable
private fun Modifier.messagePopIn(
    messageId: String,
    animatePopIn: Boolean,
    own: Boolean
): Modifier {
    val context = LocalContext.current
    val popScale = remember(messageId) { Animatable(1f) }
    val popAlpha = remember(messageId) { Animatable(1f) }
    var popPlayed by remember(messageId) { mutableStateOf(false) }
    // Keyed on animatePopIn too: ChatScreen marks arrivals in an
    // effect after first composition, so the flag can turn true a
    // frame later.
    LaunchedEffect(messageId, animatePopIn) {
        if (popPlayed) return@LaunchedEffect
        val reduceMotion = runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
        if (animatePopIn && !reduceMotion) {
            popPlayed = true
            popScale.snapTo(0.75f)
            popAlpha.snapTo(0f)
            launch { popAlpha.animateTo(1f, tween(160)) }
            popScale.animateTo(
                1f, tween(240, easing = FastOutSlowInEasing)
            )
        }
    }
    return graphicsLayer {
        scaleX = popScale.value
        scaleY = popScale.value
        alpha = popAlpha.value
        transformOrigin = TransformOrigin(if (own) 1f else 0f, 1f)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MessageBubble(
    message: FamilyChatMessage,
    uid: String,
    own: Boolean,
    samePrev: Boolean,
    sameNext: Boolean,
    showDateChip: Boolean,
    isGroup: Boolean,
    senderName: String,
    isHighlighted: Boolean,
    outgoingBubbleColor: Color,
    outgoingBubbleGradient: Brush?,
    outgoingTextColor: Color,
    animatePopIn: Boolean,
    messageFontSizeSp: Float,
    lastOwnMessageId: String?,
    menuExpanded: Boolean,
    reactionPickerExpanded: Boolean,
    onSwipeReply: () -> Unit,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onLongClick: () -> Unit,
    onReplyQuoteClick: () -> Unit,
    onPhotoClick: () -> Unit,
    onMenuDismiss: () -> Unit,
    onMenuReply: () -> Unit,
    onMenuCopy: () -> Unit,
    onMenuEdit: () -> Unit,
    onMenuDelete: () -> Unit,
    onMenuReact: () -> Unit,
    onReactionDismiss: () -> Unit,
    onReactionPick: (String) -> Unit
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var horizontalDrag by remember(message.id) { mutableFloatStateOf(0f) }
    var emojiReplayKey by remember(message.id) { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxWidth()
            .messagePopIn(message.id, animatePopIn, own),
        horizontalAlignment = if (own) Alignment.End else Alignment.Start
    ) {
        if (showDateChip && message.createdAtMillis > 0L) {
            // Mockup: plain centered gray date text, no pill background.
            Box(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    formatDateChip(message.createdAtMillis),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (!samePrev) {
            Spacer(Modifier.height(8.dp))
        }
        if (isGroup && !own && !samePrev) {
            Text(
                senderName,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
            )
        }
            val bubbleColor by animateColorAsState(
            targetValue = when {
                isHighlighted -> MaterialTheme.colorScheme.primaryContainer
                message.deleted -> MaterialTheme.colorScheme.surfaceVariant
                own -> outgoingBubbleColor
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            label = "message-highlight"
        )
        // 1-3 emoji and nothing else (no reply quote to show): render
        // large with no bubble, Messenger-style. Gestures, menu,
        // reactions and the time caption below are unchanged.
        val emojiOnly = !message.deleted && !message.isImage &&
            message.replyToText.isBlank() && isEmojiOnlyMessage(message.text)
        // Mockup: radius 18, corners on the joined side of a same-sender
        // group shrink to 6 (grouping computed in ChatScreen).
        val bubbleShape = if (own) {
            RoundedCornerShape(
                topStart = 18.dp,
                topEnd = if (samePrev) 6.dp else 18.dp,
                bottomEnd = if (sameNext) 6.dp else 18.dp,
                bottomStart = 18.dp
            )
        } else {
            RoundedCornerShape(
                topStart = if (samePrev) 6.dp else 18.dp,
                topEnd = 18.dp,
                bottomEnd = 18.dp,
                bottomStart = if (sameNext) 6.dp else 18.dp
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
                                                                onSwipeReply()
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
                                    if (emojiOnly) emojiReplayKey++
                                    onTap()
                                },
                                // Double-tap reacts ❤️ (Task 6). On
                                // emoji-only messages a single tap
                                // still replays the motion emoji; it
                                // just waits out the double-tap window.
                                onDoubleClick = { onDoubleTap() },
                                onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onLongClick() }
                            )
                    }
                    if (emojiOnly) {
                        Box(
                            bubbleModifier.then(
                                if (message.pending) Modifier.alpha(0.65f)
                                else Modifier
                            ).then(
                                if (isHighlighted) {
                                    Modifier.background(
                                        MaterialTheme.colorScheme.primaryContainer,
                                        RoundedCornerShape(18.dp)
                                    )
                                } else Modifier
                            ).padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            AnimatedEmojiMessage(
                                text = message.text,
                                messageId = message.id,
                                createdAtMillis = message.createdAtMillis,
                                replayKey = emojiReplayKey
                            )
                        }
                    } else Surface(
                        // My bubbles get the gradient (Task 6) unless
                        // highlighted/deleted, which stay flat so the
                        // state colour is unmistakable.
                        color = if (own && !isHighlighted && !message.deleted &&
                            outgoingBubbleGradient != null
                        ) Color.Transparent else bubbleColor,
                        shape = bubbleShape,
                        border = if (!own && isGlass() && !message.deleted)
                            BorderStroke(1.dp, glassBorder()) else null,
                        modifier = bubbleModifier.then(
                            if (message.pending) Modifier.alpha(0.65f)
                            else Modifier
                        ).then(
                            if (own && !isHighlighted && !message.deleted &&
                                outgoingBubbleGradient != null
                            ) {
                                Modifier.background(
                                    outgoingBubbleGradient, bubbleShape
                                )
                            } else Modifier
                        )
                    ) {
                        Column(
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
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
                                            .semantics {
                                                contentDescription =
                                                    "မူရင်း message သို့ သွားရန်"
                                            }
                                            .clickable { onReplyQuoteClick() }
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
                                val bubbleTextColor = when {
                                    isHighlighted ->
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    own -> outgoingTextColor
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                                val bubbleTextStyle =
                                    MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = messageFontSizeSp.sp,
                                        lineHeight = (messageFontSizeSp * 1.55f).sp
                                    )
                                if (message.isImage) {
                                    val ratio = if (message.imageWidth > 0 &&
                                        message.imageHeight > 0
                                    ) {
                                        (message.imageWidth.toFloat() /
                                            message.imageHeight.toFloat())
                                            .coerceIn(0.5f, 2f)
                                    } else 4f / 3f
                                    AsyncImage(
                                        model = message.imageUrl,
                                        contentDescription =
                                            message.caption.ifBlank { "ဓာတ်ပုံ" },
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.width(232.dp)
                                            .aspectRatio(ratio)
                                            .clip(MaterialTheme.shapes.medium)
                                            .combinedClickable(
                                                onClick = {
                                                    onPhotoClick()
                                                },
                                                onDoubleClick = { onDoubleTap() },
                                                onLongClick = { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onLongClick() }
                                            )
                                    )
                                    if (message.caption.isNotBlank()) {
                                        Spacer(Modifier.height(6.dp))
                                        LinkifiedText(
                                            text = message.caption,
                                            color = bubbleTextColor,
                                            style = bubbleTextStyle,
                                            onTap = { onTap() },
                                            onDoubleTap = onDoubleTap,
                                            onLongPress = {
                                                haptic.performHapticFeedback(
                                                    androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                                                ); onLongClick()
                                            }
                                        )
                                    }
                                } else {
                                    LinkifiedText(
                                        text = message.text,
                                        color = bubbleTextColor,
                                        style = bubbleTextStyle,
                                        onTap = { onTap() },
                                        onDoubleTap = onDoubleTap,
                                        onLongPress = {
                                            haptic.performHapticFeedback(
                                                androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress
                                            ); onLongClick()
                                        }
                                    )
                                }
                            }
                        }
                    }
                    // Long-press: Messenger-style popup — dimmed
                    // background, lifted message preview, reaction pill
                    // with stagger pop-in, action card (Yan, 2026-12-23).
                    if (menuExpanded) {
                        MessageLongPressPopup(
                            message = message,
                            own = own,
                            selectedEmoji = message.reactions[uid],
                            outgoingBubbleColor = outgoingBubbleColor,
                            outgoingBubbleGradient = outgoingBubbleGradient,
                            outgoingTextColor = outgoingTextColor,
                            onDismiss = onMenuDismiss,
                            onPick = onReactionPick,
                            onReply = onMenuReply,
                            onCopy = onMenuCopy,
                            onEdit = onMenuEdit,
                            onDelete = onMenuDelete
                        )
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
                    .semantics {
                        contentDescription =
                            message.reactions.entries.groupBy { it.value }
                                .entries.joinToString(", ") { (emoji, entries) ->
                                    reactionLabel(emoji) + " " +
                                        burmeseDigits(entries.size.toString())
                                }
                    }
            ) {
                Text(
                    message.reactions.entries.groupBy { it.value }.entries
                        .joinToString("  ") { (emoji, entries) ->
                            "$emoji ${burmeseDigits(entries.size.toString())}"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }
        val showReceipt = own && (message.id == lastOwnMessageId || message.pending)
        if (!sameNext || showReceipt) {
            // One caption under the group, mockup style: "6:40 · ဖတ်ပြီး".
            val parts = mutableListOf<String>()
            val timeLabel = formatMessageTime(message.createdAtMillis)
            if (timeLabel.isNotEmpty()) parts += timeLabel
            if (!message.deleted && message.editedAtMillis > 0L) {
                parts += "ပြင်ထားသည်"
            }
            if (showReceipt) {
                val seenCount = message.seenBy.count { it != uid }
                val delivered = message.deliveredTo.any { it != uid }
                parts += when {
                    message.pending -> "ပို့နေသည်…"
                    isGroup && seenCount > 0 ->
                        "ကြည့်ပြီး ${burmeseDigits(seenCount.toString())} ဦး"
                    seenCount > 0 -> "ဖတ်ပြီး"
                    delivered -> "ရောက်ပြီး"
                    else -> "ပို့ပြီး"
                }
            }
            if (parts.isNotEmpty()) {
                Text(
                    parts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(
                        start = 8.dp, end = 8.dp, top = 3.dp, bottom = 2.dp
                    )
                )
            }
        }
    }
}

/**
 * True only when the trimmed text is 1-3 emoji and nothing else.
 * Variation selectors, ZWJ and skin-tone modifiers attach to the emoji
 * before them and do not count separately; any letter, digit,
 * punctuation or other symbol makes it a normal bubble message, so
 * mixed text is never enlarged. Keycap sequences (digit + U+20E3) stay
 * bubbles because the digit itself is not an emoji codepoint.
 */
internal fun isEmojiOnlyMessage(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return false
    var emojiCount = 0
    var index = 0
    while (index < trimmed.length) {
        val codePoint = Character.codePointAt(trimmed, index)
        index += Character.charCount(codePoint)
        when {
            // Whitespace between emoji ("❤️ ❤️") is fine.
            Character.isWhitespace(codePoint) -> Unit
            // Joiners/modifiers belonging to the previous emoji.
            codePoint == 0xFE0F || codePoint == 0xFE0E ||
                codePoint == 0x200D ||
                codePoint in 0x1F3FB..0x1F3FF -> {
                if (emojiCount == 0) return false
            }
            codePoint in 0x1F000..0x1FAFF ||
                codePoint in 0x2600..0x27BF ||
                codePoint in 0x2300..0x23FF ||
                codePoint in 0x2B00..0x2BFF ||
                codePoint == 0x203C || codePoint == 0x2049 ||
                codePoint == 0x3030 || codePoint == 0x303D ||
                codePoint == 0x3297 || codePoint == 0x3299 -> emojiCount++
            else -> return false
        }
        if (emojiCount > 3) return false
    }
    return emojiCount in 1..3
}

private val LinkPattern = Regex(
    """(?i)\b(?:https?://|www\.)[^\s<>"']+|(?:\+95|0)9[\d\s-]{7,12}\d"""
)

/**
 * Message text with tappable URLs and Myanmar phone numbers. Only
 * http(s)/www links and +95/09 mobiles are linkified; everything else
 * renders as plain text (no HTML, so nothing can inject markup).
 */
@Composable
private fun LinkifiedText(
    text: String,
    color: Color,
    style: TextStyle,
    onTap: () -> Unit = {},
    onDoubleTap: () -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    val context = LocalContext.current
    val annotated = remember(text, color) {
        buildAnnotatedString {
            var last = 0
            for (match in LinkPattern.findAll(text)) {
                var shown = match.value
                // Sentence punctuation after a URL is not part of it.
                while (shown.isNotEmpty() && shown.last() in ".,;:!?)]}") {
                    shown = shown.dropLast(1)
                }
                if (shown.isEmpty()) continue
                val start = match.range.first
                if (start > last) append(text.substring(last, start))
                val isPhone = !shown.contains("://") &&
                    !shown.startsWith("www.", ignoreCase = true)
                val href = when {
                    isPhone -> "tel:" + shown.replace(Regex("[\\s-]"), "")
                    shown.startsWith("www.", ignoreCase = true) -> "https://$shown"
                    else -> shown
                }
                pushStringAnnotation("LINK", href)
                withStyle(
                    SpanStyle(
                        color = color,
                        textDecoration = TextDecoration.Underline
                    )
                ) { append(shown) }
                pop()
                last = start + shown.length
            }
            if (last < text.length) append(text.substring(last))
        }
    }
    // NOT ClickableText: it consumes every press on the text, which
    // covers most of the bubble, so the bubble's long-press reaction
    // popup and double-tap ❤️ never fired on Yan's phone (2026-12-23).
    // Plain Text + one tap detector that forwards tap/double-tap/
    // long-press to the bubble and only opens a link when the tap
    // actually lands on one. Scroll/swipe still cancel it normally.
    var layout by remember(text) {
        mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)
    }
    Text(
        text = annotated,
        style = style.copy(color = color),
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(text) {
            detectTapGestures(
                onTap = { pos ->
                    val offset = layout?.getOffsetForPosition(pos) ?: -1
                    val link = if (offset >= 0) {
                        annotated.getStringAnnotations("LINK", offset, offset)
                            .firstOrNull()
                    } else null
                    if (link != null) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(link.item))
                            )
                        }
                    } else onTap()
                },
                onDoubleTap = { onDoubleTap() },
                onLongPress = { onLongPress() }
            )
        }
    )
}
