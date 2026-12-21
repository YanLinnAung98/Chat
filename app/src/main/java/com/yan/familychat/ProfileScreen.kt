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
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var displayName by remember(user?.uid) { mutableStateOf(user?.displayName.orEmpty()) }
    var bio by remember(user?.uid) { mutableStateOf(user?.bio.orEmpty()) }
    var status by remember(user?.uid) { mutableStateOf(user?.status.orEmpty()) }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        photoUri = it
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
                            !user?.photoUrl.isNullOrBlank() -> AsyncImage(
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
                    val headerLine = status.ifBlank { bio }
                    if (headerLine.isNotBlank()) {
                        Text(
                            headerLine,
                            color = ProfileIvory,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProfileCounter(chatCount.toString(), "စကားဝိုင်းများ")
                        Box(Modifier.width(1.dp).height(36.dp).background(Color.White.copy(alpha = 0.25f)))
                        ProfileCounter(peopleCount.toString(), "မိသားစုဝင်များ")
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
                            var photoUrl = user?.photoUrl.orEmpty()
                            photoUri?.let { uri ->
                                val ref = FirebaseStorage.getInstance().reference.child("users/$uid/profile.jpg")
                                // Downscale/re-encode before upload so a full-size
                                // camera photo cannot exceed the storage limit.
                                val jpeg = compressProfilePhoto(context, uri)
                                // Storage rules only allow image/jpeg|png|webp;
                                // bare putBytes may send octet-stream.
                                val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                                    .setContentType("image/jpeg")
                                    .build()
                                ref.putBytes(jpeg, metadata).await()
                                photoUrl = ref.downloadUrl.await().toString()
                            }
                            FirebaseFirestore.getInstance().collection("users").document(uid).update(
                                mapOf(
                                    "displayName" to displayName.trim(),
                                    "photoUrl" to photoUrl,
                                    "bio" to bio.trim(),
                                    "status" to status.trim(),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                            photoUri = null
                            snackbarHostState.showSnackbar("ကိုယ်ရေးအချက်အလက် သိမ်းပြီးပါပြီ။")
                        } catch (e: Exception) {
                            snackbarHostState.showSnackbar(
                                e.localizedMessage ?: "သိမ်း၍မရပါ။ ထပ်မံကြိုးစားပါ။"
                            )
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && displayName.isNotBlank(),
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

/**
 * Decode [uri] downscaled to at most 512px on the longest side and re-encode
 * as JPEG (~80 quality), keeping the upload well under the 5 MB storage cap.
 */
private suspend fun compressProfilePhoto(context: Context, uri: Uri): ByteArray =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "ဓာတ်ပုံကို ဖတ်၍မရပါ။" }
        var sampleSize = 1
        while (bounds.outWidth / (sampleSize * 2) >= 512 &&
            bounds.outHeight / (sampleSize * 2) >= 512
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
        val scaled = if (longest > 512) {
            val ratio = 512f / longest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * ratio).toInt().coerceAtLeast(1),
                (decoded.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else decoded
        val output = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, output)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        output.toByteArray()
    }
