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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.IconCircleButton
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.StatusPill
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/** The ring around the person's photo, wherever it shows. */
internal val PhotoRing = Brush.linearGradient(listOf(Night.AccentLight, Night.CalmBright, Night.AlertBright))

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

    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(CoreR.drawable.nw_person, "Photo of $who")
        val saved = viewModel.saved
        when (val stage = viewModel.stage) {
            PhotoStage.Idle -> Row(verticalAlignment = Alignment.CenterVertically) {
                if (saved == null) {
                    Box(
                        Modifier.size(96.dp).clip(CircleShape).background(Night.PanelHigher),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painterResource(CoreR.drawable.nw_person),
                            contentDescription = null,
                            tint = Night.TextFaint,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                } else {
                    PhotoFrame(104.dp) { SavedPhotoImage(saved.base64, "Photo of $who", 96.dp) }
                }
                Column(
                    Modifier.padding(start = 18.dp).weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PillButton(
                        if (saved == null) "Take a photo" else "Take a new one",
                        onClick = takePhoto,
                        style = PillStyle.Accent,
                        icon = CoreR.drawable.nw_photo_camera,
                    )
                    if (saved != null) {
                        PillButton("Delete", onClick = viewModel::delete, style = PillStyle.Outline, icon = CoreR.drawable.nw_delete)
                    }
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
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PhotoFrame(172.dp) { JpegImage(stage.jpeg, "New photo of $who", 164.dp) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Save photo", onClick = viewModel::save, style = PillStyle.Accent, icon = CoreR.drawable.nw_check)
                    PillButton("Retake", onClick = takePhoto, style = PillStyle.Tonal, icon = CoreR.drawable.nw_photo_camera)
                    PillButton("Discard", onClick = viewModel::discard, style = PillStyle.Outline)
                }
            }
            PhotoStage.Saving -> Text("Saving…", style = MaterialTheme.typography.bodyMedium, color = Night.TextSoft)
        }
        viewModel.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Night.TextSoft) }
    }
}

@Composable
private fun PhotoFrame(size: Dp, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(size)
            .border(2.dp, PhotoRing, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .background(Night.PanelHigher),
        contentAlignment = Alignment.Center,
    ) { content() }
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

    val capture = {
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
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).clip(RoundedCornerShape(24.dp)).background(Color.Black)) {
            AndroidView(
                factory = {
                    PreviewView(it).apply {
                        // A TextureView, so the preview follows the rounded corners.
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        this.controller = controller
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            if (busy) {
                StatusPill(
                    if (checking) "Looking for the face…" else "Taking…",
                    Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
                    dot = Night.AccentLight,
                    pulse = true,
                    background = Color(0x99000000),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircleButton(CoreR.drawable.nw_close, "Cancel", onClick = onCancel)
            ShutterButton(enabled = !busy, onClick = capture)
            if (canFlip) {
                IconCircleButton(CoreR.drawable.nw_cameraswitch, "Flip", onClick = onFlip, enabled = !busy)
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }
    }
}

@Composable
private fun ShutterButton(enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(3.dp, Color.White.copy(alpha = if (enabled) 1f else 0.35f)),
        modifier = Modifier.size(76.dp).semantics { contentDescription = "Capture" },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(7.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (enabled) 1f else 0.35f)),
        )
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
