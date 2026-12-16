package com.example.daytrack.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.daytrack.DayTrackApp
import com.example.daytrack.R
import com.example.daytrack.ui.components.ConfettiBurst
import com.example.daytrack.ui.components.DayTrackTopBar
import com.example.daytrack.ui.components.PrimaryButton
import com.example.daytrack.ui.components.rememberCelebration
import com.example.daytrack.util.PHOTO_MAX_SIDE
import java.io.File

/**
 * Takes one photo for the plan ([mode] = PLAN) or for a check-in ([mode] = CHECKIN with [checkInId]).
 * Flow: shutter, then a preview of the shot with Retake and Save. Asks for the camera permission if missing.
 */
@Composable
fun CameraScreen(mode: String, checkInId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as DayTrackApp).container
    val viewModel: CameraViewModel = viewModel(
        key = "camera-$mode-$checkInId",
        factory = remember(mode, checkInId) {
            viewModelFactory {
                initializer {
                    CameraViewModel(
                        mode, checkInId, container.repository, container.reminders, container.photoStore,
                        container.clock, container.galleryReader, container.settingsStore,
                    )
                }
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    var granted by remember { mutableStateOf(hasCameraPermission(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    // A saved photo ends with a short confetti burst (none with "Remove animations"), then the screen closes.
    val celebration = rememberCelebration()
    val finish: () -> Unit = { celebration.play(onBack) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        asked = true
    }
    LaunchedEffect(Unit) {
        if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    // The Android Photo Picker: images only, and no storage permission is needed.
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) viewModel.saveFromGallery(uri, onSaved = finish)
    }
    val chooseFromGallery = {
        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // The raw camera file. It survives a rotation of the phone because it lives in the cache folder.
    val captureFile = remember { File(context.cacheDir, "capture.jpg") }
    // How many shots were taken; the preview reloads whenever it changes. 0 means "no shot yet".
    // A fresh visit throws away any leftover file; after a rotation the saved count is restored and the file kept.
    var shots by rememberSaveable {
        captureFile.delete()
        mutableIntStateOf(0)
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(topBar = { DayTrackTopBar(title = state.title, onBack = onBack) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The screens take the space the error line does not need, so a message is never pushed off screen.
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    !granted -> PermissionNeeded(
                        askedBefore = asked,
                        onAllow = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        onOpenSettings = { openAppDetails(context) },
                        onGallery = chooseFromGallery,
                        busy = state.saving,
                    )
                    shots == 0 -> LiveCamera(
                        captureFile = captureFile,
                        onCaptured = { shots += 1 },
                        onError = viewModel::showError,
                        onGallery = chooseFromGallery,
                        galleryBusy = state.saving,
                    )
                    else -> ReviewShot(
                        captureFile = captureFile,
                        shots = shots,
                        saving = state.saving,
                        onRetake = {
                            captureFile.delete()
                            shots = 0
                        },
                        onSave = {
                            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                            viewModel.save(captureFile, onSaved = finish)
                        },
                    )
                }
            }
            state.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                )
            }
        }
    }
    ConfettiBurst(celebration)
    }
}

@Composable
private fun PermissionNeeded(
    askedBefore: Boolean,
    onAllow: () -> Unit,
    onOpenSettings: () -> Unit,
    onGallery: () -> Unit,
    busy: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "DayTrack needs the camera to photograph your diary page. Photos stay on this phone.",
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
        )
        Button(onClick = onAllow) { Text("Allow camera") }
        OutlinedButton(onClick = onGallery, enabled = !busy) { Text("Choose from gallery") }
        if (askedBefore) {
            Text(
                "If nothing happens, Android has blocked the question. Turn the camera on in the app's settings.",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(onClick = onOpenSettings) { Text("Open app settings") }
        }
    }
}

/** CameraX preview with a shutter button. The shot goes to [captureFile]. */
@Composable
private fun LiveCamera(
    captureFile: File,
    onCaptured: () -> Unit,
    onError: (String) -> Unit,
    onGallery: () -> Unit,
    galleryBusy: Boolean,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            // Preview and still capture only; no image analysis is needed.
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }
    LaunchedEffect(controller, lifecycleOwner) { controller.bindToLifecycle(lifecycleOwner) }

    var busy by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    this.controller = controller
                }
            },
        )
        OutlinedButton(
            onClick = onGallery,
            enabled = !galleryBusy && !busy,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp),
        ) {
            Text(if (galleryBusy) "Checking..." else "Choose from gallery")
        }
        PrimaryButton(
            text = if (busy) "Taking photo..." else "Take photo",
            icon = R.drawable.ic_tile_camera,
            onClick = {
                busy = true
                captureFile.delete()
                controller.takePicture(
                    ImageCapture.OutputFileOptions.Builder(captureFile).build(),
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                            busy = false
                            onCaptured()
                        }

                        override fun onError(exception: ImageCaptureException) {
                            busy = false
                            onError("The camera could not take the photo: ${exception.message}")
                        }
                    },
                )
            },
            enabled = !busy,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp),
        )
    }
}

/** Shows the shot upright, with Retake and Save underneath. */
@Composable
private fun ReviewShot(
    captureFile: File,
    shots: Int,
    saving: Boolean,
    onRetake: () -> Unit,
    onSave: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as DayTrackApp).container
    val bitmap: ImageBitmap? by produceState<ImageBitmap?>(initialValue = null, captureFile, shots) {
        value = container.photoStore.load(captureFile.absolutePath, PHOTO_MAX_SIDE)?.asImageBitmap()
    }

    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val shown = bitmap
            if (shown != null) {
                Image(
                    bitmap = shown,
                    contentDescription = "The photo you just took",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                CircularProgressIndicator(modifier = Modifier.size(40.dp))
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(onClick = onRetake, enabled = !saving, modifier = Modifier.weight(1f)) { Text("Retake") }
            PrimaryButton(
                text = if (saving) "Saving..." else "Save",
                onClick = onSave,
                enabled = !saving && bitmap != null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun hasCameraPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun openAppDetails(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
