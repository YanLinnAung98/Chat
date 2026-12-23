package com.yan.familychat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private val ProfileNavy = Color(0xFF17324D)
private val ProfileGold = Color(0xFFE3B341)
private val ProfileIvory = Color(0xFFF6F3EC)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    uid: String,
    user: FamilyChatUser?,
    modifier: Modifier = Modifier,
    chatCount: Int = 0,
    peopleCount: Int = 0,
    hideLastSeen: Boolean = false,
    onHideLastSeenChange: (Boolean) -> Unit = {},
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    // Fields re-seed whenever the loaded user changes, but only while
    // the form is untouched: typing before the profile arrives (or
    // while a newer snapshot lands) is never overwritten.
    var displayName by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var seedDisplayName by remember { mutableStateOf("") }
    var seedBio by remember { mutableStateOf("") }
    var seedStatus by remember { mutableStateOf("") }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var removePhoto by remember { mutableStateOf(false) }
    val formDirty = displayName != seedDisplayName || bio != seedBio ||
        status != seedStatus || photoUri != null || removePhoto
    LaunchedEffect(user?.uid, user?.displayName, user?.bio, user?.status) {
        val loaded = user ?: return@LaunchedEffect
        if (!formDirty) {
            displayName = loaded.displayName
            bio = loaded.bio
            status = loaded.status
            seedDisplayName = loaded.displayName
            seedBio = loaded.bio
            seedStatus = loaded.status
        }
    }
    var busy by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        photoUri = it
        if (it != null) removePhoto = false
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            title = { Text("အကောင့်မှ ထွက်ရန်") },
            text = { Text("Family Chat အကောင့်မှ ထွက်မည်မှာ သေချာပါသလား။ ပြန်ဝင်ရန် Username နှင့် Password လိုအပ်ပါမည်။") },
            confirmButton = {
                TextButton(onClick = {
                    showSignOutConfirm = false
                    onSignOut()
                }) { Text("ထွက်ရန်", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutConfirm = false }) { Text("မထွက်တော့ပါ") }
            }
        )
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = Color.Transparent
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "ကိုယ်ရေးအချက်အလက်",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )

            // Identity header card: navy band, gold-ringed avatar with a
            // camera badge, @username always visible, simple counters.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = ProfileNavy
            ) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier.size(104.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) { picker.launch("image/*") }
                            .semantics { contentDescription = "ကိုယ်ရေးဓာတ်ပုံ ပြောင်းရန်" },
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            photoUri != null -> AsyncImage(
                                model = photoUri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(96.dp).clip(CircleShape)
                                    .border(3.dp, ProfileGold, CircleShape)
                            )
                            !removePhoto && !user?.photoUrl.isNullOrBlank() -> AsyncImage(
                                model = user?.photoUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(96.dp).clip(CircleShape)
                                    .border(3.dp, ProfileGold, CircleShape)
                            )
                            else -> Box(
                                Modifier.size(96.dp).clip(CircleShape)
                                    .background(Color(0xFF24415E))
                                    .border(3.dp, ProfileGold, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    displayName.trim().take(1).uppercase().ifBlank { "?" },
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(34.dp)
                                .clip(CircleShape).background(ProfileGold)
                                .border(2.dp, ProfileNavy, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.CameraAlt,
                                contentDescription = null,
                                tint = ProfileNavy,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        displayName.ifBlank { user?.displayName.orEmpty() },
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (!user?.username.isNullOrBlank()) {
                        Text(
                            "@${user?.username}",
                            color = ProfileGold,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (status.isNotBlank()) {
                        Text(
                            status,
                            color = ProfileIvory,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (bio.isNotBlank()) {
                        Text(
                            bio,
                            color = ProfileIvory.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    val joinedMillis = user?.createdAtMillis ?: 0L
                    if (joinedMillis > 0L) {
                        Text(
"စတင်သုံးစွဲသည့်ရက် · " + burmeseDateLabel(joinedMillis, withYear = true),
                            color = ProfileIvory.copy(alpha = 0.7f),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileCounter(burmeseDigits(chatCount.toString()), "စကားဝိုင်းများ")
                        Box(Modifier.width(1.dp).height(36.dp).background(Color.White.copy(alpha = 0.25f)))
                        ProfileCounter(burmeseDigits(peopleCount.toString()), "မိသားစုဝင်များ")
                    }
                }
            }

            if (photoUri != null || removePhoto ||
                !user?.photoUrl.isNullOrBlank()
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    if (removePhoto) {
                        TextButton(onClick = { removePhoto = false }, enabled = !busy) {
                            Text("ဓာတ်ပုံ ပြန်ထားရန်")
                        }
                    } else if (photoUri != null) {
                        TextButton(onClick = { photoUri = null }, enabled = !busy) {
                            Text("ရွေးထားသောပုံ မသုံးတော့ပါ")
                        }
                    } else {
                        TextButton(
                            onClick = { removePhoto = true },
                            enabled = !busy,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) { Text("ဓာတ်ပုံ ဖယ်ရှားရန်") }
                    }
                }
            }
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(60) },
                label = { Text("အမည်") },
                supportingText = { Text("${displayName.length}/60") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = status,
                onValueChange = { status = it.take(80) },
                label = { Text("အခြေအနေ (မထည့်လည်းရသည်)") },
                supportingText = { Text("${status.length}/80") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(160) },
                label = { Text("ကိုယ်ရေးအကျဉ်း (မထည့်လည်းရသည်)") },
                supportingText = { Text("${bio.length}/160") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            require(displayName.trim().isNotEmpty()) { "အမည် ထည့်ပေးပါ။" }
                            val loaded = user
                                ?: error("ကိုယ်ရေးအချက်အလက် မရသေးပါ။ ခဏစောင့်ပြီး ထပ်ကြိုးစားပါ။")
                            // Save only fields that actually changed, so a
                            // stale form can never overwrite a newer value
                            // written from another device.
                            val updates = mutableMapOf<String, Any>()
                            if (displayName.trim() != loaded.displayName) {
                                updates["displayName"] = displayName.trim()
                            }
                            if (bio.trim() != loaded.bio) updates["bio"] = bio.trim()
                            if (status.trim() != loaded.status) {
                                updates["status"] = status.trim()
                            }
                            val pickedPhoto = photoUri
                            if (pickedPhoto != null) {
                                val ref = FirebaseStorage.getInstance().reference.child("users/$uid/profile.jpg")
                                // Downscale/re-encode before upload so a full-size
                                // camera photo cannot exceed the storage limit.
                                val jpeg = compressProfilePhoto(context, pickedPhoto)
                                // Storage rules only allow image/jpeg|png|webp;
                                // bare putBytes may send octet-stream.
                                val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                                    .setContentType("image/jpeg")
                                    .build()
                                ref.putBytes(jpeg, metadata).await()
                                updates["photoUrl"] = ref.downloadUrl.await().toString()
                            } else if (removePhoto && loaded.photoUrl.isNotBlank()) {
                                updates["photoUrl"] = ""
                            }
                            if (updates.isEmpty()) {
                                displayName = displayName.trim()
                                bio = bio.trim()
                                status = status.trim()
                                seedDisplayName = displayName
                                seedBio = bio
                                seedStatus = status
                                photoUri = null
                                removePhoto = false
                                snackbarHostState.showSnackbar("ပြောင်းလဲမှု မရှိပါ။")
                            } else {
                                updates["updatedAt"] = FieldValue.serverTimestamp()
                                FirebaseFirestore.getInstance().collection("users")
                                    .document(uid).update(updates).await()
                                if (removePhoto) {
                                    // Best effort: the profile no longer
                                    // points at the file either way.
                                    runCatching {
                                        FirebaseStorage.getInstance().reference
                                            .child("users/$uid/profile.jpg").delete().await()
                                    }
                                }
                                seedDisplayName = displayName
                                seedBio = bio
                                seedStatus = status
                                photoUri = null
                                removePhoto = false
                                snackbarHostState.showSnackbar("ကိုယ်ရေးအချက်အလက် သိမ်းပြီးပါပြီ။")
                            }
                        } catch (e: Exception) {
                            snackbarHostState.showSnackbar(
                                e.localizedMessage ?: "သိမ်း၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                            )
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && user != null && displayName.isNotBlank(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("သိမ်းနေသည်…")
                } else {
                    Text("သိမ်းရန်")
                }
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "ကိုယ်ရေးလုံခြုံမှု",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "နောက်ဆုံးအွန်လိုင်းအချိန် ဖျောက်ထားရန်",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        "ဖွင့်ထားလျှင် သင့်အွန်လိုင်းအခြေအနေကို အခြားသူများ မမြင်ရပါ။ " +
                            "အပြန်အလှန်အားဖြင့် အခြားသူများ၏ အခြေအနေကိုလည်း သင် မမြင်ရပါ။",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = hideLastSeen,
                    onCheckedChange = onHideLastSeenChange
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "Password ပြောင်းရန်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ChangePasswordSection(snackbarHostState)

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "အကောင့်",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = { showSignOutConfirm = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Icon(Icons.Default.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("အကောင့်မှ ထွက်ရန်")
            }
        }
    }
}

@Composable
private fun ChangePasswordSection(snackbarHostState: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    val repository = remember { FirebaseAccountRepository() }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordsVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val transformation = if (passwordsVisible) VisualTransformation.None
    else PasswordVisualTransformation()
    val visibilityIcon: @Composable () -> Unit = {
        IconButton(onClick = { passwordsVisible = !passwordsVisible }) {
            Icon(
                if (passwordsVisible) Icons.Default.VisibilityOff
                else Icons.Default.Visibility,
                contentDescription = if (passwordsVisible) {
                    "Password ဖျောက်ရန်"
                } else {
                    "Password ပြရန်"
                }
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = currentPassword,
            onValueChange = { currentPassword = it },
            label = { Text("လက်ရှိ Password") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = transformation,
            trailingIcon = visibilityIcon
        )
        OutlinedTextField(
            value = newPassword,
            onValueChange = { newPassword = it },
            label = { Text("Password အသစ်") },
            supportingText = { Text("အနည်းဆုံး အက္ခရာ ၈ လုံး") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = transformation
        )
        OutlinedTextField(
            value = confirmPassword,
            onValueChange = { confirmPassword = it },
            label = { Text("Password အသစ် ထပ်မံရိုက်ထည့်ရန်") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            visualTransformation = transformation
        )
        if (message.isNotBlank()) {
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    message = ""
                    when {
                        currentPassword.isEmpty() ->
                            message = "လက်ရှိ Password ကို ထည့်ပေးပါ။"
                        newPassword.length < 8 ->
                            message = "Password အသစ်သည် အနည်းဆုံး အက္ခရာ ၈ လုံး ရှိရပါမည်။"
                        newPassword != confirmPassword ->
                            message = "Password အသစ် နှစ်ခု မတူပါ။ ပြန်စစ်ပြီး ရိုက်ထည့်ပါ။"
                        newPassword == currentPassword ->
                            message = "Password အသစ်သည် လက်ရှိ Password နှင့် မတူရပါ။"
                        else -> {
                            busy = true
                            try {
                                repository.changePassword(currentPassword, newPassword)
                                currentPassword = ""
                                newPassword = ""
                                confirmPassword = ""
                                snackbarHostState.showSnackbar(
                                    "Password ပြောင်းပြီးပါပြီ။ နောက်တစ်ကြိမ် ဝင်လျှင် Password အသစ်ကို သုံးပါ။"
                                )
                            } catch (e: Exception) {
                                message = burmeseAccountError(e, passwordChange = true)
                            } finally {
                                busy = false
                            }
                        }
                    }
                }
            },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
        ) {
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.width(10.dp))
                Text("ပြောင်းနေသည်…")
            } else {
                Text("Password ပြောင်းရန်")
            }
        }
    }
}

@Composable
private fun ProfileCounter(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(label, color = ProfileIvory, style = MaterialTheme.typography.labelMedium)
    }
}

/** Compressed JPEG bytes plus the final pixel size. */
internal data class CompressedPhoto(val bytes: ByteArray, val width: Int, val height: Int)

/**
 * Decode [uri] downscaled to at most [maxSide]px on the longest side and
 * re-encode as JPEG at [quality]. Shared by profile photos (512px/q80,
 * well under the 5 MB cap) and photo messages (1280px/q75, under 2 MB).
 */
internal suspend fun compressPhotoJpeg(
    context: Context,
    uri: Uri,
    maxSide: Int,
    quality: Int
): CompressedPhoto =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "ဓာတ်ပုံကို ဖတ်၍မရပါ။" }
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= maxSide &&
            bounds.outHeight / (sampleSize * 2) >= maxSide
        ) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawDecoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: error("ဓာတ်ပုံကို ဖတ်၍မရပါ။")
        // Re-encoding drops EXIF, so bake the camera rotation into the pixels.
        val rotation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                when (ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        }.getOrDefault(0f)
        val decoded = if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            Bitmap.createBitmap(rawDecoded, 0, 0, rawDecoded.width, rawDecoded.height, matrix, true)
                .also { if (it !== rawDecoded) rawDecoded.recycle() }
        } else rawDecoded
        val longest = maxOf(decoded.width, decoded.height)
        val scaled = if (longest > maxSide) {
            val ratio = maxSide.toFloat() / longest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else decoded
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
        val result = CompressedPhoto(output.toByteArray(), scaled.width, scaled.height)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        result
    }

private suspend fun compressProfilePhoto(context: Context, uri: Uri): ByteArray =
    compressPhotoJpeg(context, uri, maxSide = 512, quality = 80).bytes
