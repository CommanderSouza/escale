package de.mm20.launcher2.ui.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.mm20.launcher2.ktx.tryStartActivity
import de.mm20.launcher2.ui.R
import kotlinx.coroutines.awaitCancellation
import local.escale.scan.Code
import local.escale.scan.CodeReader
import java.util.concurrent.Executors

@Composable
internal fun CameraPage(
    reader: CodeReader,
    onCode: (Code) -> Unit,
    onBack: () -> Unit,
    onImage: () -> Unit,
    onHistory: (() -> Unit)?,
    onMake: (() -> Unit)?,
) {
    val context = LocalContext.current
    fun check() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(check()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            ask.launch(Manifest.permission.CAMERA)
        }
    }
    // Allowed in Android's settings meanwhile.
    LifecycleResumeEffect(Unit) {
        allowed = check()
        onPauseOrDispose {}
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var problem by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        when {
            !allowed -> Notice(R.string.scan_permission, R.string.scan_permission_button) {
                context.tryStartActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            }
            problem -> Notice(R.string.scan_no_camera)
            else -> {
                Viewfinder(reader, onCode, { camera = it }, { problem = true })
                Frame()
            }
        }
        CameraControls(
            onBack, onImage, torch,
            onTorch = if (camera?.cameraInfo?.hasFlashUnit() != true) null else { on ->
                torch = on
                camera?.cameraControl?.enableTorch(on)
            },
            onHistory, onMake,
        )
    }
}

/** The buttons over the picture; those that are null are left out. */
@Composable
internal fun CameraControls(
    onBack: () -> Unit,
    onImage: () -> Unit,
    torch: Boolean,
    onTorch: ((Boolean) -> Unit)?,
    onHistory: (() -> Unit)?,
    onMake: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Control(R.drawable.arrow_back_24px, R.string.menu_back, Modifier.align(Alignment.Start), onBack)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (onHistory != null) Control(R.drawable.history_24px, R.string.scan_history, onClick = onHistory)
            Control(R.drawable.photo_library_24px, R.string.scan_from_image, onClick = onImage)
            if (onTorch != null) FilledIconToggleButton(
                checked = torch,
                onCheckedChange = onTorch,
                shapes = IconButtonDefaults.toggleableShapes(MaterialTheme.shapes.medium, MaterialTheme.shapes.small, MaterialTheme.shapes.medium),
                modifier = Modifier.size(56.dp),
            ) {
                Icon(
                    painterResource(if (torch) R.drawable.flashlight_off_24px else R.drawable.flashlight_on_24px),
                    stringResource(R.string.scan_torch),
                )
            }
            if (onMake != null) Control(R.drawable.qr_code_2_24px, R.string.scan_make, onClick = onMake)
        }
    }
}

@Composable
private fun Control(icon: Int, label: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalIconButton(onClick, shapes = IconButtonDefaults.shapes(MaterialTheme.shapes.medium, MaterialTheme.shapes.small), modifier = modifier.size(56.dp)) {
        Icon(painterResource(icon), stringResource(label))
    }
}

@Composable
private fun Notice(text: Int, button: Int? = null, onClick: () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (button != null) Button(onClick, Modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.medium) { Text(stringResource(button)) }
    }
}

/** Where to hold the code. The whole picture is read all the same. */
@Composable
private fun Frame() {
    val scrim = MaterialTheme.colorScheme.scrim.copy(alpha = 0.4f)
    val line = MaterialTheme.colorScheme.primary
    val shape = MaterialTheme.shapes.extraLarge
    Canvas(Modifier.fillMaxSize()) {
        val side = minOf(size.width, size.height) * 0.7f
        val area = Rect(Offset((size.width - side) / 2, (size.height - side) / 2), androidx.compose.ui.geometry.Size(side, side))
        val path = Path().apply {
            addOutline(shape.createOutline(area.size, layoutDirection, this@Canvas))
            translate(area.topLeft)
        }
        clipPath(path, ClipOp.Difference) { drawRect(scrim) }
        drawPath(path, line, style = Stroke(3.dp.toPx()))
    }
}

@Composable
private fun Viewfinder(reader: CodeReader, onCode: (Code) -> Unit, onCamera: (Camera?) -> Unit, onProblem: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val report by rememberUpdatedState(onCode)
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val transformer = remember { MutableCoordinateTransformer() }

    LaunchedEffect(owner) {
        val main = ContextCompat.getMainExecutor(context)
        val worker = Executors.newSingleThreadExecutor()
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector.Builder().setResolutionStrategy(
                    ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                ).build(),
            ).build()
        var done = false
        analysis.setAnalyzer(worker) { frame ->
            val code = frame.use(reader::read)
            if (code != null) main.execute {
                if (!done) report(code)
            }
        }
        var provider: ProcessCameraProvider? = null
        try {
            provider = ProcessCameraProvider.awaitInstance(context)
            val lens = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull(provider::hasCamera)
            if (lens == null) onProblem()
            else {
                camera = provider.bindToLifecycle(owner, lens, preview, analysis).also(onCamera)
                awaitCancellation()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) { // another app holds it, or the device policy forbids it
            onProblem()
        } finally {
            done = true
            onCamera(null)
            provider?.unbind(preview, analysis)
            worker.shutdown()
        }
    }

    request?.let { surface ->
        CameraXViewfinder(
            surfaceRequest = surface,
            coordinateTransformer = transformer,
            modifier = Modifier.fillMaxSize()
                .pointerInput(camera) {
                    detectTapGestures { tap ->
                        val point = with(transformer) { tap.transform() }
                        val factory = SurfaceOrientedMeteringPointFactory(
                            surface.resolution.width.toFloat(), surface.resolution.height.toFloat(),
                        )
                        camera?.cameraControl?.startFocusAndMetering(
                            FocusMeteringAction.Builder(factory.createPoint(point.x, point.y)).build(),
                        )
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    }
                }
                .pointerInput(camera) {
                    detectTransformGestures { _, _, zoom, _ ->
                        val state = camera?.cameraInfo?.zoomState?.value ?: return@detectTransformGestures
                        camera?.cameraControl?.setZoomRatio((state.zoomRatio * zoom).coerceIn(state.minZoomRatio, state.maxZoomRatio))
                    }
                },
        )
    }
}
