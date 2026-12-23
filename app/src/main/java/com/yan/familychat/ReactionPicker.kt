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
