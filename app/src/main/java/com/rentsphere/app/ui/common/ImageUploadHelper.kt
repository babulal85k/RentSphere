package com.rentsphere.app.ui.common

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Creates a temporary image file in cache and returns a content URI via FileProvider.
 */
internal fun createTempImageUri(context: Context): Uri {
    val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val storageDir = File(context.cacheDir, "camera_photos").apply { mkdirs() }
    val file = File.createTempFile("JPEG_${timeStamp}_", ".jpg", storageDir)
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
}

/**
 * Bottom Sheet modal offering clear choices: Take Photo with Camera or Choose from Gallery.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoSourceBottomSheet(
    onDismissRequest: () -> Unit,
    onTakePhoto: () -> Unit,
    onChooseGallery: () -> Unit,
    allowMultiple: Boolean = false
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Select Photo Source".tr(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Camera Option
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismissRequest()
                        onTakePhoto()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Take Photo with Camera".tr(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Capture clear photo using device camera".tr(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Gallery Option
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onDismissRequest()
                        onChooseGallery()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Rounded.PhotoLibrary,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "Choose from Gallery".tr(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (allowMultiple) "Choose multiple photos from device gallery".tr()
                            else "Choose photos from device gallery".tr(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SingleImagePickerButton(
    buttonText: String = "Upload Photo (Camera or Gallery)",
    folder: String = "general",
    onUploadImage: (suspend (Uri, String) -> Result<String>)?,
    onImageUploaded: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isUploading by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val uri = pendingCameraUri
        if (success && uri != null && onUploadImage != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                onUploadImage(uri, folder)
                    .onSuccess { downloadUrl ->
                        onImageUploaded(downloadUrl)
                    }
                    .onFailure {
                        uploadError = it.localizedMessage ?: "Failed to upload photo"
                    }
                isUploading = false
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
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

    if (showSourceSheet) {
        PhotoSourceBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            onTakePhoto = {
                try {
                    val uri = createTempImageUri(context)
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                } catch (e: Exception) {
                    uploadError = "Unable to launch camera: ${e.localizedMessage}"
                }
            },
            onChooseGallery = {
                galleryLauncher.launch("image/*")
            },
            allowMultiple = false
        )
    }

    Column(modifier = modifier) {
        OutlinedButton(
            onClick = { showSourceSheet = true },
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
    buttonText: String = "Add Photos (Camera / Gallery)",
    folder: String = "items",
    onUploadImage: (suspend (Uri, String) -> Result<String>)?,
    onImagesUploaded: (List<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isUploading by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf("") }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var showSourceSheet by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val uri = pendingCameraUri
        if (success && uri != null && onUploadImage != null) {
            scope.launch {
                isUploading = true
                uploadError = null
                uploadStatus = "Uploading camera photo..."
                onUploadImage(uri, folder)
                    .onSuccess { url ->
                        onImagesUploaded(listOf(url))
                    }
                    .onFailure {
                        uploadError = it.localizedMessage ?: "Failed to upload camera photo"
                    }
                isUploading = false
                uploadStatus = ""
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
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

    if (showSourceSheet) {
        PhotoSourceBottomSheet(
            onDismissRequest = { showSourceSheet = false },
            onTakePhoto = {
                try {
                    val uri = createTempImageUri(context)
                    pendingCameraUri = uri
                    cameraLauncher.launch(uri)
                } catch (e: Exception) {
                    uploadError = "Unable to launch camera: ${e.localizedMessage}"
                }
            },
            onChooseGallery = {
                galleryLauncher.launch("image/*")
            },
            allowMultiple = true
        )
    }

    Column(modifier = modifier) {
        OutlinedButton(
            onClick = { showSourceSheet = true },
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
