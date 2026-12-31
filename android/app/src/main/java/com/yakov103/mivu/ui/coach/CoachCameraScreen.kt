package com.yakov103.mivu.ui.coach

import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.ZoomState
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakov103.mivu.R
import com.yakov103.mivu.ui.composer.MealComposerViewModel.Companion.MAX_PHOTOS
import java.io.File
import java.util.UUID

// Port of iOS ios/Mivu/Coach/CoachCameraView.swift (status :156, controls :75) and CoachCameraSession.swift (phases :12),
// in the mockup's "Camera capture" frame. iOS words.

enum class CameraPermission { Granted, Denied, PermanentlyDenied, Unknown }

/**
 * CAMERA as the system holds it, re-read on every resume (after the system prompt or Settings). Unknown asks once; a
 * refusal the system will still ask about again is Denied, one it no longer asks about is PermanentlyDenied.
 */
@Composable
fun rememberCameraPermission(): CameraPermission {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var asked by rememberSaveable { mutableStateOf(false) }
    var reads by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { reads++; onPauseOrDispose {} }
    val prompt = rememberLauncherForActivityResult(RequestPermission()) { asked = true; reads++ }
    val permission = remember(asked, reads) {
        when {
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> CameraPermission.Granted
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true -> CameraPermission.Denied
            asked -> CameraPermission.PermanentlyDenied
            else -> CameraPermission.Unknown
        }
    }
    LaunchedEffect(permission) { if (permission == CameraPermission.Unknown) prompt.launch(Manifest.permission.CAMERA) }
    return permission
}

/**
 * Full-screen CameraX for Coach: ✕, "n of 8 photos", the shutter and Choose photos. A shot or chosen photos join the
 * draft and the camera closes back to Coach, where the next one can be taken (iOS `added`); it never sends. Denied offers
 * Settings and the Photo Picker; the draft is never touched. With [retaking] (a draft photo path), one shot or one
 * chosen photo replaces it.
 */
@Composable
fun CoachCameraScreen(
    model: CoachViewModel,
    retaking: String? = null,
    permission: CameraPermission = rememberCameraPermission(),
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val draft by model.draft.collectAsStateWithLifecycle()
    val importing by model.importing.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val earlier = remember { model.message.value } // a failure from before the camera opened stays in the composer
    val full = retaking == null && draft.photos.size >= MAX_PHOTOS
    // The picker needs at least two slots; the model keeps the cap and names any photo past it.
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(maxOf(2, MAX_PHOTOS - draft.photos.size))) { uris ->
        if (uris.isNotEmpty()) { model.importPhotos(uris); onClose() }
    }
    val replacement = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null && retaking != null) { model.retakePhoto(retaking, uri); onClose() }
    }
    var flash by remember { mutableIntStateOf(savedFlash(context)) }
    val capture = remember { ImageCapture.Builder().setFlashMode(flash).build() }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var zoom by remember { mutableStateOf<ZoomState?>(null) }
    val lenses = remember(zoom?.minZoomRatio, zoom?.maxZoomRatio) {
        zoom?.let { lensZooms(it.minZoomRatio, it.maxZoomRatio) }.orEmpty()
    }
    val hasFlash = remember(camera) { cameraCapability { camera?.cameraInfo?.hasFlashUnit() } == true }
    val setZoom = { ratio: Float ->
        zoom?.let { camera?.cameraControl?.setZoomRatio(ratio.coerceIn(it.minZoomRatio, it.maxZoomRatio)) }
        Unit
    }
    val zoomBy = { scale: Float -> zoom?.let { setZoom(it.zoomRatio * scale) }; Unit }
    val transformer = remember { MutableCoordinateTransformer() }
    var focus by remember { mutableStateOf<Offset?>(null) }
    val focusFade = remember { Animatable(0f) }
    LaunchedEffect(focus) { if (focus != null) { focusFade.snapTo(1f); focusFade.animateTo(0f, tween(1200)) } }
    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var interrupted by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(permission, owner) {
        if (permission != CameraPermission.Granted) return@LaunchedEffect
        val preview = Preview.Builder().build().apply { setSurfaceProvider { request = it } }
        val provider = ProcessCameraProvider.awaitInstance(context)
        val bound = try {
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        } catch (_: Exception) {
            unavailable = true
            return@LaunchedEffect
        }
        camera = bound
        // Both end with the destination: CameraX unbinds and LiveData stops observing when [owner] is destroyed.
        bound.cameraInfo.cameraState.observe(owner) { interrupted = it.error != null }
        cameraCapability { bound.cameraInfo.zoomState }?.observe(owner) { zoom = it }
    }

    val status = when {
        permission == CameraPermission.Denied || permission == CameraPermission.PermanentlyDenied -> R.string.camera_denied
        unavailable -> R.string.camera_unavailable
        interrupted -> R.string.camera_interrupted
        request == null -> R.string.camera_preparing
        else -> null
    }
    val shutter = {
        capturing = true
        failed = false
        // Raw shots wait in the cache only until `addCapturedPhoto` prepares them into the draft folder.
        val file = File(context.cacheDir, "coach-capture").apply { mkdirs() }.resolve("${UUID.randomUUID()}.jpg")
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    capturing = false
                    // Coach shows "Preparing photos", then the photo; a failure appears there too.
                    if (retaking == null) model.addCapturedPhoto(file) else model.retakePhoto(retaking, file)
                    onClose()
                }
                override fun onError(exception: ImageCaptureException) { capturing = false; failed = true; file.delete() }
            })
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        request?.takeIf { status == null }?.let { surface ->
            CameraXViewfinder(surface, Modifier.fillMaxSize().testTag("cameraViewfinder")
                .pointerInput(lenses) { detectTransformGestures { _, _, scale, _ -> zoomBy(scale) } }
                .pointerInput(surface) {
                    detectTapGestures { tap ->
                        val at = with(transformer) { tap.transform() }
                        val point = SurfaceOrientedMeteringPointFactory(surface.resolution.width.toFloat(), surface.resolution.height.toFloat())
                            .createPoint(at.x, at.y)
                        // CameraX returns to automatic focus after its default five seconds.
                        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                        focus = tap
                    }
                }, coordinateTransformer = transformer)
            focus?.let { at ->
                val half = with(LocalDensity.current) { 36.dp.toPx() }
                Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { IntOffset((at.x - half).roundToInt(), (at.y - half).roundToInt()) }.size(72.dp)
                    .alpha(focusFade.value).border(1.5.dp, Color.Yellow).testTag("cameraFocusMark"))
            }
        }
        status?.let { text ->
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null, Modifier.size(40.dp), tint = Color.White)
                Text(stringResource(text), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White,
                    style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                if (text == R.string.camera_denied) TextButton({
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.coach_open_settings), color = Color.White) }
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose, Modifier.size(48.dp).background(Scrim, CircleShape)) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.close), tint = Color.White)
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                    Row(Modifier.background(Scrim, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null, Modifier.size(18.dp), tint = Color.White)
                        Text(pluralStringResource(R.plurals.camera_photo_count, MAX_PHOTOS, draft.photos.size, MAX_PHOTOS), color = Color.White, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (status == null && hasFlash) {
                    Box(Modifier.padding(start = 8.dp)) {
                        CameraFlashButton(flash) { flash = it; capture.flashMode = it; saveFlash(context, it) }
                    }
                }
            }
            Box(Modifier.weight(1f))
            val notice = if (failed) stringResource(R.string.camera_photo_not_taken) else message.takeIf { it != earlier }
            notice?.let {
                Text(it, Modifier.align(Alignment.CenterHorizontally).background(Scrim, RoundedCornerShape(12.dp)).padding(12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, textAlign = TextAlign.Center)
            }
            if (status == null) zoom?.let {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp)) { CameraLensBar(it.zoomRatio, lenses, setZoom, zoomBy) }
            }
            ShutterBar(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)) {
                val choose = !importing && !capturing && !full
                TextButton({ (if (retaking == null) picker else replacement).launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }, Modifier.heightIn(min = 48.dp),
                    enabled = choose) {
                    Column(Modifier.alpha(if (choose) 1f else 0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null,
                            Modifier.size(44.dp).background(Scrim, RoundedCornerShape(12.dp)).padding(10.dp), tint = Color.White)
                        Text(stringResource(R.string.camera_choose_photos), color = Color.White, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    }
                }
                if (status == null) {
                    val ready = !capturing && !importing && !full
                    val take = stringResource(if (retaking == null) R.string.camera_take_photo else R.string.camera_retake_photo)
                    IconButton(shutter, Modifier.size(72.dp).semantics { contentDescription = take }, enabled = ready) {
                        Box(Modifier.size(72.dp).alpha(if (ready) 1f else 0.4f).border(4.dp, Color.White, CircleShape).padding(8.dp)
                            .background(Color.White, CircleShape))
                    }
                }
            }
        }
    }
}

/**
 * Choose photos (first child) at the start, the shutter (optional second child) centred. When Choose photos is too wide
 * for the space beside the shutter, as at large font scales, it moves to its own centred row below it.
 */
@Composable
private fun ShutterBar(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { measurables, constraints ->
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val choose = measurables[0].measure(loose)
    val shutter = measurables.getOrNull(1)?.measure(loose)
    val width = constraints.maxWidth
    val beside = shutter == null || choose.width <= (width - shutter.width) / 2
    val height = if (beside) maxOf(choose.height, shutter?.height ?: 0) else shutter!!.height + choose.height
    layout(width, height) {
        if (beside) {
            choose.place(0, (height - choose.height) / 2)
            shutter?.place((width - shutter.width) / 2, (height - shutter.height) / 2)
        } else {
            shutter!!.place((width - shutter.width) / 2, 0)
            choose.place((width - choose.width) / 2, shutter.height)
        }
    }
}

internal val Scrim = Color.Black.copy(alpha = 0.55f)

private const val FLASH_KEY = "cameraFlash"

/** The flash choice kept between camera openings, as iOS `quickLogFlash`. */
internal fun savedFlash(context: Context) = context.getSharedPreferences("mivu", Context.MODE_PRIVATE).getInt(FLASH_KEY, ImageCapture.FLASH_MODE_AUTO)

internal fun saveFlash(context: Context, mode: Int) = context.getSharedPreferences("mivu", Context.MODE_PRIVATE).edit { putInt(FLASH_KEY, mode) }
