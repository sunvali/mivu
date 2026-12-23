package com.yakov103.mivu.ui.meal

import android.app.Activity
import android.content.ContextWrapper
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.MealPhoto
import com.yakov103.mivu.diary.PhotoRole
import com.yakov103.mivu.ui.today.decode
import com.yakov103.mivu.ui.today.tabular
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Decoded photos by ID, up to an eighth of the heap (bytes are loaded by ID, never held in screen state); a stored photo
// never changes under its ID.
private val photos = object : LruCache<UUID, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: UUID, value: ImageBitmap) = value.asAndroidBitmap().byteCount
}

/**
 * Loads [photo] decoded once at screen size, shared by the hero, the attached cards and the viewer; null while loading or
 * when it cannot be shown.
 */
@Composable
internal fun rememberPhoto(photo: MealPhoto, load: suspend (UUID) -> ByteArray?): Pair<ImageBitmap?, Boolean> {
    val screen = LocalWindowInfo.current.containerSize
    var failed by remember(photo.id) { mutableStateOf(false) }
    val bitmap by produceState(photos.get(photo.id), photo.id) {
        if (value == null) {
            val bytes = load(photo.id)
            value = bytes?.let { withContext(Dispatchers.Default) { decode(it, maxOf(screen.width, screen.height)) } }?.also { photos.put(photo.id, it) }
            failed = value == null
        }
    }
    return bitmap to failed
}

private const val MAX_ZOOM = 5f

/**
 * The zoom (100-500%) and pan after asking for [next], keeping the photo point under [focus] (from the viewer's centre)
 * where it was and the photo inside the viewer.
 */
internal fun photoZoom(zoom: Float, offset: Offset, focus: Offset, next: Float, size: IntSize): Pair<Float, Offset> {
    val scale = next.coerceIn(1f, MAX_ZOOM)
    val moved = focus - (focus - offset) * (scale / zoom)
    val maxX = size.width * (scale - 1) / 2
    val maxY = size.height * (scale - 1) / 2
    return scale to Offset(moved.x.coerceIn(-maxX, maxX), moved.y.coerceIn(-maxY, maxY))
}

/** Shown only when the owner chose before or after; most photos come from Coach or a shortcut with no timing. */
@get:StringRes internal val PhotoRole.timing: Int? get() = when (this) {
    PhotoRole.before -> R.string.photo_before_eating
    PhotoRole.after -> R.string.photo_after_eating
    PhotoRole.unspecified -> null
}

/** iOS MealPhotoViewer: full screen, pinch or double-tap zoom, zoom buttons, and delete with a confirmation. */
@Composable
internal fun MealPhotoViewer(photo: MealPhoto, busy: Boolean, load: suspend (UUID) -> ByteArray?, onDelete: () -> Unit, onClose: () -> Unit) {
    var zoom by rememberSaveable(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val (image, failed) = rememberPhoto(photo, load)

    fun zoomTo(next: Float, focus: Offset = Offset.Zero) = photoZoom(zoom, offset, focus, next, size).let { zoom = it.first; offset = it.second }
    val percent = stringResource(R.string.photo_zoom_percent, (zoom * 100).toInt())
    val timing = photo.role.timing?.let { stringResource(it) }
    val spoken = stringResource(R.string.photo_meal_photo)
    val zoomState = stringResource(R.string.photo_zoom_state, (zoom * 100).toInt())
    val onPhoto = Color.White
    val buttonColors = IconButtonDefaults.iconButtonColors(contentColor = onPhoto, disabledContentColor = onPhoto.copy(alpha = 0.38f))

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        StatusIconsOverPhoto(true)
        Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = onPhoto) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose, Modifier.testTag("closeMealPhoto"), colors = buttonColors) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.close))
                    }
                    Text(stringResource(R.string.photo_meal_photo), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    IconButton({ confirmDelete = true }, Modifier.testTag("deleteViewedPhoto"), enabled = !busy, colors = buttonColors) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.photo_delete))
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { size = it }, contentAlignment = Alignment.Center) {
                    when {
                        image != null -> Image(
                            image, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                                .testTag("mealPhotoZoom")
                                .semantics { contentDescription = spoken; stateDescription = zoomState }
                                // Taps and pinches arrive in the viewer's own space; the zoom is measured from its centre.
                                .pointerInput(Unit) {
                                    detectTapGestures(onDoubleTap = { tap -> zoomTo(if (zoom > 1f) 1f else 2f, tap - size.center.toOffset()) })
                                }
                                .pointerInput(Unit) {
                                    detectTransformGestures { centroid, pan, change, _ ->
                                        zoomTo(zoom * change, centroid - size.center.toOffset())
                                        offset = photoZoom(zoom, offset + pan, Offset.Zero, zoom, size).second
                                    }
                                }
                                .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = offset.x; translationY = offset.y },
                        )
                        failed -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.photo_unavailable), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.photo_unavailable_detail), style = MaterialTheme.typography.bodyMedium,
                                color = onPhoto.copy(alpha = 0.72f))
                        }
                        else -> CircularProgressIndicator(color = onPhoto)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (timing != null) Text(stringResource(R.string.photo_timing, timing), style = MaterialTheme.typography.bodyMedium, color = onPhoto.copy(alpha = 0.72f))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        IconButton({ zoomTo(zoom - 1) }, Modifier.testTag("zoomOutPhoto"), enabled = zoom > 1f, colors = buttonColors) {
                            Icon(painterResource(R.drawable.ic_zoom_out), contentDescription = stringResource(R.string.photo_zoom_out))
                        }
                        Text(percent, Modifier.widthIn(min = 56.dp).testTag("photoZoomLevel"), style = MaterialTheme.typography.titleMedium.tabular(),
                            textAlign = TextAlign.Center)
                        IconButton({ zoomTo(zoom + 1) }, Modifier.testTag("zoomInPhoto"), enabled = zoom < MAX_ZOOM, colors = buttonColors) {
                            Icon(painterResource(R.drawable.ic_zoom_in), contentDescription = stringResource(R.string.photo_zoom_in))
                        }
                    }
                }
            }
        }
        if (confirmDelete) ConfirmDelete(
            title = stringResource(R.string.photo_delete_title),
            message = stringResource(R.string.photo_delete_message),
            action = stringResource(R.string.photo_delete),
            tag = "confirmDeletePhoto",
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** Light status-bar icons over a photo while [over] holds; the theme's own icons otherwise and when this leaves. */
@Composable
internal fun StatusIconsOverPhoto(over: Boolean) {
    val view = LocalView.current
    val dark = isSystemInDarkTheme()
    DisposableEffect(view, over, dark) {
        val window = (view.parent as? DialogWindowProvider)?.window
            ?: generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.isAppearanceLightStatusBars = !dark && !over
        onDispose { controller?.isAppearanceLightStatusBars = !dark }
    }
}

/** iOS destructive alert: the action in the error colour beside Cancel. */
@Composable
internal fun ConfirmDelete(title: String, message: String, action: String, tag: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onConfirm, Modifier.testTag(tag), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(action)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
