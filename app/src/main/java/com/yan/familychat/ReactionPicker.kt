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

// Family Chat identity: deep navy + antique gold on warm ivory (light) /
// deep navy (dark). Every Material token is set explicitly so no default
// purple-grey leaks into either scheme.

/**
 * Quick reaction picker (8 emoji) shown from the long-press menu.
 * Extracted from MainActivity.kt (Task 1 refactor, no behaviour change).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReactionPickerMenu(
    expanded: Boolean,
    selectedEmoji: String?,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    var fullPickerOpen by remember { mutableStateOf(false) }
    if (fullPickerOpen) {
        // Task 7: any emoji from the full picker as a reaction.
        Dialog(onDismissRequest = { fullPickerOpen = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "တုံ့ပြန်မှု emoji ရွေးရန်",
                        style = MaterialTheme.typography.titleMedium
                    )
                    FullEmojiPicker(onPick = { emoji ->
                        fullPickerOpen = false
                        onPick(emoji)
                    })
                }
            }
        }
    }
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        val emojis = listOf("👍", "❤️", "😂", "😮", "😢", "😡", "🙏", "🔥")
        emojis.chunked(4).forEach { rowEmojis ->
            Row(Modifier.padding(horizontal = 6.dp)) {
                rowEmojis.forEach { emoji ->
                    TextButton(
                        modifier = Modifier.semantics {
                            contentDescription =
                                reactionLabel(emoji) +
                                    if (selectedEmoji == emoji) {
                                        " (ရွေးထားသည်)"
                                    } else ""
                        },
                        contentPadding = PaddingValues(
                            horizontal = 6.dp, vertical = 2.dp
                        ),
                        onClick = { onPick(emoji) }
                    ) {
                        Text(emoji, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        DropdownMenuItem(
            text = { Text("အခြား emoji…") },
            leadingIcon = {
                Icon(Icons.Default.Add, contentDescription = null)
            },
            onClick = { fullPickerOpen = true }
        )
    }
}

/** Burmese screen-reader label for a reaction emoji. */
internal fun reactionLabel(emoji: String): String = when (emoji) {
    "👍" -> "သဘောကျသည်"
    "❤️" -> "ချစ်သည်"
    "😂" -> "ရယ်စရာ"
    "😮" -> "အံ့သြသည်"
    "😢" -> "ဝမ်းနည်းသည်"
    "😡" -> "စိတ်ဆိုးသည်"
    "🙏" -> "ကျေးဇူးတင်သည်"
    "🔥" -> "အရမ်းမိုက်သည်"
    else -> "တုံ့ပြန်မှု"
}

/**
 * Long-press message popup (Yan, 2026-12-23): dimmed background,
 * lifted message preview with spring motion, reaction pill (8 quick
 * emoji + "+" for any emoji) with stagger pop-in, and an action card
 * (reply / copy / edit / delete). Glass surfaces in Liquid Glass,
 * clean cards in Classic. Tap outside or Back closes.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun MessageLongPressPopup(
    message: FamilyChatMessage,
    own: Boolean,
    selectedEmoji: String?,
    outgoingBubbleColor: Color,
    outgoingBubbleGradient: androidx.compose.ui.graphics.Brush?,
    outgoingTextColor: Color,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        runCatching {
            android.provider.Settings.Global.getFloat(
                context.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
    }
    var fullPickerOpen by remember { mutableStateOf(false) }
    BackHandler { onDismiss() }
    if (fullPickerOpen) {
        Dialog(onDismissRequest = { fullPickerOpen = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth().padding(8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "တုံ့ပြန်မှု emoji ရွေးရန်",
                        style = MaterialTheme.typography.titleMedium
                    )
                    FullEmojiPicker(onPick = { emoji ->
                        fullPickerOpen = false
                        onPick(emoji)
                    })
                }
            }
        }
    }
    val dimAlpha = remember {
        androidx.compose.animation.core.Animatable(if (reduceMotion) 1f else 0f)
    }
    val liftScale = remember {
        androidx.compose.animation.core.Animatable(if (reduceMotion) 1f else 0.92f)
    }
    LaunchedEffect(Unit) {
        if (!reduceMotion) {
            launch {
                dimAlpha.animateTo(
                    1f,
                    androidx.compose.animation.core.tween(180)
                )
            }
            liftScale.animateTo(
                1.03f,
                androidx.compose.animation.core.spring(
                    dampingRatio = 0.55f, stiffness = 420f
                )
            )
        }
    }
    androidx.compose.ui.window.Popup(
        alignment = Alignment.Center,
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(
            focusable = true, dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f * dimAlpha.value))
                .clickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null
                ) { onDismiss() }
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = if (own) Alignment.End else Alignment.Start,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
                    .clickable(
                        interactionSource = remember {
                            androidx.compose.foundation.interaction.MutableInteractionSource()
                        },
                        indication = null
                    ) { }
            ) {
                ReactionPill(
                    selectedEmoji = selectedEmoji,
                    reduceMotion = reduceMotion,
                    onPick = onPick,
                    onMore = { fullPickerOpen = true }
                )
                // Lifted copy of the message.
                Surface(
                    color = if (own && outgoingBubbleGradient != null) {
                        Color.Transparent
                    } else if (own) outgoingBubbleColor
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 16.dp,
                    border = if (!own && isGlass()) {
                        BorderStroke(1.dp, glassBorder())
                    } else null,
                    modifier = Modifier.widthIn(max = 300.dp)
                        .graphicsLayer {
                            scaleX = liftScale.value
                            scaleY = liftScale.value
                            transformOrigin = TransformOrigin(
                                if (own) 1f else 0f, 0.5f
                            )
                        }
                        .then(
                            if (own && outgoingBubbleGradient != null) {
                                Modifier.background(
                                    outgoingBubbleGradient,
                                    RoundedCornerShape(20.dp)
                                )
                            } else Modifier
                        )
                ) {
                    Text(
                        when {
                            message.isImage && message.caption.isBlank() ->
                                "ဓာတ်ပုံ"
                            message.isImage -> message.caption
                            else -> message.text
                        },
                        color = if (own) outgoingTextColor
                        else MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(
                            horizontal = 16.dp, vertical = 11.dp
                        )
                    )
                }
                // Action card.
                Column(
                    Modifier.width(248.dp)
                        .glassSurface(RoundedCornerShape(22.dp), strong = true)
                        .background(
                            if (isGlass()) Color.Transparent
                            else MaterialTheme.colorScheme.surface,
                            RoundedCornerShape(22.dp)
                        )
                        .padding(vertical = 6.dp)
                ) {
                    PopupActionRow("ပြန်ဖြေရန်", Icons.Default.Reply, onReply)
                    PopupActionRow(
                        "ကူးယူရန်", Icons.Default.ContentCopy, onCopy
                    )
                    if (own) {
                        PopupActionRow(
                            if (message.type == "image") "caption ပြင်ရန်"
                            else "ပြင်ရန်",
                            Icons.Default.Edit, onEdit
                        )
                        PopupActionRow(
                            "ဖျက်ရန်", Icons.Default.Delete, onDelete,
                            danger = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionPill(
    selectedEmoji: String?,
    reduceMotion: Boolean,
    onPick: (String) -> Unit,
    onMore: () -> Unit
) {
    val emojis = listOf("👍", "❤️", "😂", "😮", "😢", "😡", "🙏", "🔥")
    Row(
        Modifier.glassSurface(RoundedCornerShape(50), strong = true)
            .background(
                if (isGlass()) Color.Transparent
                else MaterialTheme.colorScheme.surface,
                RoundedCornerShape(50)
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        emojis.forEachIndexed { index, emoji ->
            val scale = remember(emoji) {
                androidx.compose.animation.core.Animatable(
                    if (reduceMotion) 1f else 0f
                )
            }
            LaunchedEffect(emoji) {
                if (!reduceMotion) {
                    delay(index * 35L)
                    scale.animateTo(
                        1f,
                        androidx.compose.animation.core.spring(
                            dampingRatio = 0.45f, stiffness = 500f
                        )
                    )
                }
            }
            Box(
                Modifier.size(40.dp)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .clip(CircleShape)
                    .background(
                        if (selectedEmoji == emoji) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else Color.Transparent
                    )
                    .clickable { onPick(emoji) }
                    .semantics {
                        contentDescription = reactionLabel(emoji) +
                            if (selectedEmoji == emoji) " (ရွေးထားသည်)" else ""
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(emoji, fontSize = 24.sp)
            }
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { onMore() }
                .semantics {
                    contentDescription = "အခြား emoji ရွေးရန်"
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
        }
    }
}

@Composable
private fun PopupActionRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false
) {
    val color = if (danger) MaterialTheme.colorScheme.error
    else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp)
            .clickable { onClick() }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, color = color,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Icon(icon, contentDescription = null, tint = color)
    }
}
