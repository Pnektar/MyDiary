package com.pnektar.diary

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DiaryColors = lightColorScheme(
    primary = Color(0xFF0F4C81),
    onPrimary = Color.White,
    secondary = Color(0xFF0088CC),
    background = Color(0xFFF8FAFC),
    surface = Color.White,
    onSurface = Color(0xFF0F172A)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = DiaryColors) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DiaryApp(storageDir = filesDir)
                }
            }
        }
    }
}

@Composable
fun DiaryApp(storageDir: File) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(DiaryStorage.loadEntries(storageDir)) }
    var isEditing by rememberSaveable { mutableStateOf(false) }
    var isCameraOpen by rememberSaveable { mutableStateOf(false) }
    var selectedEntryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var draftTitle by rememberSaveable { mutableStateOf("") }
    var draftBody by rememberSaveable { mutableStateOf("") }
    var draftPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            isCameraOpen = true
        } else {
            Toast.makeText(context, "Camera permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    val closeEditor = {
        val savedPath = entries.find { it.id == selectedEntryId }?.photoPath
        if (draftPhotoPath != null && draftPhotoPath != savedPath) {
            DiaryStorage.deletePhoto(draftPhotoPath)
        }
        isEditing = false
        selectedEntryId = null
        draftTitle = ""
        draftBody = ""
        draftPhotoPath = null
    }

    when {
        isCameraOpen -> {
            CameraScreen(
                storageDir = storageDir,
                onPhotoConfirmed = { newPath ->
                    val savedPath = entries.find { it.id == selectedEntryId }?.photoPath
                    if (draftPhotoPath != null && draftPhotoPath != savedPath) {
                        DiaryStorage.deletePhoto(draftPhotoPath)
                    }
                    draftPhotoPath = newPath
                    isCameraOpen = false
                },
                onCancel = {
                    isCameraOpen = false
                }
            )
        }

        isEditing -> {
            BackHandler {
                closeEditor()
            }

            val activeEntry = entries.find { it.id == selectedEntryId }

            EditorScreen(
                isNewEntry = activeEntry == null,
                titleText = draftTitle,
                bodyText = draftBody,
                photoPath = draftPhotoPath,
                onTitleChange = { draftTitle = it },
                onBodyChange = { draftBody = it },
                onOpenCamera = {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        isCameraOpen = true
                    } else {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                onRemovePhoto = {
                    if (draftPhotoPath != null && draftPhotoPath != activeEntry?.photoPath) {
                        DiaryStorage.deletePhoto(draftPhotoPath)
                    }
                    draftPhotoPath = null
                },
                onSave = {
                    val cleanTitle = draftTitle.trim()
                    val cleanBody = draftBody.trim()
                    val safeTitle = if (cleanTitle.isEmpty()) "Untitled" else cleanTitle
                    val updatedList = if (activeEntry == null) {
                        val formatter = SimpleDateFormat("MMM dd, yyyy - hh:mm a", Locale.getDefault())
                        val newEntry = DiaryEntry(
                            id = System.currentTimeMillis(),
                            timestamp = formatter.format(Date()),
                            title = safeTitle,
                            body = cleanBody,
                            photoPath = draftPhotoPath
                        )
                        listOf(newEntry) + entries
                    } else {
                        if (activeEntry.photoPath != null && activeEntry.photoPath != draftPhotoPath) {
                            DiaryStorage.deletePhoto(activeEntry.photoPath)
                        }
                        entries.map { existing ->
                            if (existing.id == activeEntry.id) {
                                existing.copy(
                                    title = safeTitle,
                                    body = cleanBody,
                                    photoPath = draftPhotoPath
                                )
                            } else {
                                existing
                            }
                        }
                    }
                    entries = updatedList
                    DiaryStorage.saveEntries(storageDir, updatedList)
                    isEditing = false
                    selectedEntryId = null
                    draftTitle = ""
                    draftBody = ""
                    draftPhotoPath = null
                },
                onBack = {
                    closeEditor()
                }
            )
        }

        else -> {
            HomeFeedScreen(
                entries = entries,
                onCreateNew = {
                    selectedEntryId = null
                    draftTitle = ""
                    draftBody = ""
                    draftPhotoPath = null
                    isEditing = true
                },
                onSelectEntry = { entry ->
                    selectedEntryId = entry.id
                    draftTitle = entry.title
                    draftBody = entry.body
                    draftPhotoPath = entry.photoPath
                    isEditing = true
                },
                onDeleteEntry = { entry ->
                    DiaryStorage.deletePhoto(entry.photoPath)
                    val updatedList = entries.filterNot { it.id == entry.id }
                    entries = updatedList
                    DiaryStorage.saveEntries(storageDir, updatedList)
                }
            )
        }
    }
}
