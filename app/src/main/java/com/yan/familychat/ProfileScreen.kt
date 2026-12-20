package com.yan.familychat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
fun ProfileScreen(
    uid: String,
    user: FamilyChatUser?,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var displayName by remember(user?.uid) { mutableStateOf(user?.displayName.orEmpty()) }
    var bio by remember(user?.uid) { mutableStateOf(user?.bio.orEmpty()) }
    var status by remember(user?.uid) { mutableStateOf(user?.status.orEmpty()) }
    var photoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) {
        photoUri = it
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("My Profile", style = MaterialTheme.typography.headlineSmall)
        if (photoUri != null) {
            AsyncImage(model = photoUri, contentDescription = "Selected profile photo", modifier = Modifier.size(104.dp).clip(CircleShape))
        } else if (!user?.photoUrl.isNullOrBlank()) {
            AsyncImage(model = user?.photoUrl, contentDescription = "Profile photo", modifier = Modifier.size(104.dp).clip(CircleShape))
        } else {
            Surface(Modifier.size(104.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                Box(contentAlignment = Alignment.Center) {
                    Text(displayName.take(1).uppercase().ifBlank { "U" }, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.headlineLarge)
                }
            }
        }
        OutlinedButton(onClick = { picker.launch("image/*") }, enabled = !busy) { Text("Change profile photo") }
        OutlinedTextField(displayName, { displayName = it.take(60) }, label = { Text("Display name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(bio, { bio = it.take(160) }, label = { Text("Bio (optional)") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(status, { status = it.take(80) }, label = { Text("Status (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("@${user?.username.orEmpty()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    message = ""
                    try {
                        require(displayName.trim().isNotEmpty()) { "Name cannot be empty." }
                        var photoUrl = user?.photoUrl.orEmpty()
                        photoUri?.let { uri ->
                            val ref = FirebaseStorage.getInstance().reference.child("users/$uid/profile.jpg")
                            ref.putFile(uri).await()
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
                        message = "Profile saved."
                    } catch (e: Exception) {
                        message = e.localizedMessage ?: "Could not save profile."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && displayName.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Saving…" else "Save profile") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Sign out") }
    }
}
