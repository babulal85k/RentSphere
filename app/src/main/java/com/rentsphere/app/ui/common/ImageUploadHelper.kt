package com.rentsphere.app.ui.common

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun SingleImagePickerButton(
    buttonText: String = "Upload Photo from Device",
    folder: String = "general",
    onUploadImage: (suspend (Uri, String) -> Result<String>)?,
    onImageUploaded: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var isUploading by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null && onUploadImage != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                onUploadImage(uri, folder)
                    .onSuccess { downloadUrl ->
                        onImageUploaded(downloadUrl)
                    }
                    .onFailure {
                        uploadError = it.localizedMessage ?: "Failed to upload image"
                    }
                isUploading = false
            }
        }
    }

    Column(modifier = modifier) {
        OutlinedButton(
            onClick = { launcher.launch("image/*") },
            enabled = !isUploading && onUploadImage != null,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isUploading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text("Optimizing & uploading photo...", style = MaterialTheme.typography.labelMedium)
            } else {
                Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(buttonText)
            }
        }
        if (uploadError != null) {
            Text(
                text = uploadError ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun MultipleImagePickerButton(
    buttonText: String = "Upload Asset Photos from Device",
    folder: String = "items",
    onUploadImage: (suspend (Uri, String) -> Result<String>)?,
    onImagesUploaded: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var isUploading by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf("") }
    var uploadError by remember { mutableStateOf<String?>(null) }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty() && onUploadImage != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                val uploadedUrls = mutableListOf<String>()
                uris.forEachIndexed { index, uri ->
                    uploadStatus = "Uploading ${index + 1} of ${uris.size} to Firebase..."
                    onUploadImage(uri, folder)
                        .onSuccess { url -> uploadedUrls.add(url) }
                        .onFailure { uploadError = it.localizedMessage ?: "Failed uploading image ${index + 1}" }
                }
                if (uploadedUrls.isNotEmpty()) {
                    onImagesUploaded(uploadedUrls)
                }
                isUploading = false
                uploadStatus = ""
            }
        }
    }

    Column(modifier = modifier) {
        OutlinedButton(
            onClick = { launcher.launch("image/*") },
            enabled = !isUploading && onUploadImage != null,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isUploading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(uploadStatus.ifBlank { "Uploading to Firebase..." }, style = MaterialTheme.typography.labelMedium)
            } else {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(buttonText)
            }
        }
        if (uploadError != null) {
            Text(
                text = uploadError ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
