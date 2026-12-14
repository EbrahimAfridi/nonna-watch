package app.nonnawatch.family

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** Take, check, save or delete the family's photo of the person. */
@Composable
fun PhotoSection(viewModel: PhotoViewModel) {
    val context = LocalContext.current
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.openCamera() else viewModel.cameraDenied()
    }
    val takePhoto = {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) viewModel.openCamera() else askCamera.launch(Manifest.permission.CAMERA)
    }
    val who = viewModel.name.ifBlank { "the person" }
    var front by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Photo of $who", style = MaterialTheme.typography.titleMedium)
        Text(
            "Shown at the top of the app for the whole family. The phone checks that the photo shows one " +
                "face, and keeps a square around it.",
            style = MaterialTheme.typography.bodySmall,
        )
        val saved = viewModel.saved
        when (val stage = viewModel.stage) {
            PhotoStage.Idle -> {
                if (saved == null) Text("No photo yet.") else SavedPhotoImage(saved.base64, "Photo of $who", 120.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = takePhoto) { Text(if (saved == null) "Take a photo" else "Take a new one") }
                    if (saved != null) TextButton(onClick = viewModel::delete) { Text("Delete") }
                }
            }
            // One branch for both, so the preview and the chosen camera stay while ML Kit looks.
            PhotoStage.Camera, PhotoStage.Checking -> CameraCapture(
                checking = stage is PhotoStage.Checking,
                front = front,
                onFlip = { front = !front },
                onPicture = viewModel::check,
                onFailed = viewModel::captureFailed,
                onCancel = viewModel::closeCamera,
            )
            is PhotoStage.Review -> {
                Text("Cropped around the face. Save it if it looks right.")
                JpegImage(stage.jpeg, "New photo of $who", 160.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = viewModel::save) { Text("Save photo") }
                    OutlinedButton(onClick = takePhoto) { Text("Retake") }
                    TextButton(onClick = viewModel::discard) { Text("Discard") }
                }
            }
            PhotoStage.Saving -> Text("Saving…")
        }
        viewModel.notice?.let { Text(it) }
    }
}

/** CameraX's preview with Capture, Flip and Cancel; the picture goes to [onPicture]. */
@Composable
private fun CameraCapture(
    checking: Boolean,
    front: Boolean,
    onFlip: () -> Unit,
    onPicture: (Picture) -> Unit,
    onFailed: (String) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            // About 1 MP is plenty for a 320 px face, and quick to turn and check.
            imageCaptureResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                )
                .build()
        }
    }
    // CameraX hands the picture over off the main thread, so turning it upright does not stall the
    // screen. A shared pool, never shut down: a picture can still arrive after Cancel.
    val worker = remember { Dispatchers.Default.asExecutor() }
    val main = remember { ContextCompat.getMainExecutor(context) }
    val frontNow by rememberUpdatedState(front)
    var canFlip by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        controller.initializationFuture.addListener(
            {
                canFlip = controller.hasCamera(BACK) && controller.hasCamera(FRONT)
                // Some tablets have only a front camera: start on the one the device has.
                if (!controller.hasCamera(lens(frontNow))) onFlip()
            },
            main,
        )
        onDispose { controller.unbind() }
    }
    LaunchedEffect(front) { controller.cameraSelector = lens(front) }
    var taking by remember { mutableStateOf(false) }
    val busy = taking || checking

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AndroidView(
            factory = { PreviewView(it).apply { this.controller = controller } },
            modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                enabled = !busy,
                onClick = {
                    taking = true
                    controller.takePicture(
                        worker,
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                val picture = runCatching { image.use { CameraPicture.from(it) } }
                                main.execute {
                                    taking = false
                                    picture.fold(onPicture) { onFailed(it.message ?: "the picture could not be read") }
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                main.execute {
                                    taking = false
                                    onFailed(exception.message ?: "unknown error")
                                }
                            }
                        },
                    )
                },
            ) {
                Text(
                    when {
                        checking -> "Looking for the face…"
                        taking -> "Taking…"
                        else -> "Capture"
                    },
                )
            }
            if (canFlip) OutlinedButton(onClick = onFlip, enabled = !busy) { Text("Flip") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

private val BACK = CameraSelector.DEFAULT_BACK_CAMERA
private val FRONT = CameraSelector.DEFAULT_FRONT_CAMERA

private fun lens(front: Boolean) = if (front) FRONT else BACK

/** The saved photo, round; nothing if it cannot be read. */
@Composable
fun SavedPhotoImage(base64: String, description: String, size: Dp) {
    val jpeg = remember(base64) { runCatching { Base64.getDecoder().decode(base64) }.getOrNull() } ?: return
    JpegImage(jpeg, description, size)
}

@Composable
private fun JpegImage(jpeg: ByteArray, description: String, size: Dp) {
    val image = remember(jpeg) { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() } ?: return
    Image(image, description, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
}
