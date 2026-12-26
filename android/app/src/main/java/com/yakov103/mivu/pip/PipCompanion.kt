package com.yakov103.mivu.pip

import android.content.Context
import android.graphics.RectF
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.yakov103.mivu.R
import com.yakov103.mivu.pip.MotionPolicy.Playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The runtime for a screen's Pip: 3D, or flat where animations are off or the phone cannot draw him in 3D. Null while he
 * loads; [PipCompanion] then shows a still picture of him.
 */
@Composable
fun rememberCompanionRuntime(): CompanionRuntime? {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val live = !rememberRemoveAnimations() && PipStage.possible(context)
    val body = produceState<PipBody?>(null, live) {
        val next = if (live) PipStage.load(context)?.let(::LiveBody)
            else runCatching { PipAssets.load(context) }.getOrNull()?.let { (scene, library) -> FlatBody(library, scene, scope, System::nanoTime) }
        if (next != null) value = next // a failed stage turns `live` off, and a missing flat rig keeps the still picture
    }.value
    return body?.let { remember(it) { CompanionRuntime(it, scope, { System.nanoTime() / 1_000_000 }, Random.Default) } }
}

/**
 * Pip on a surface, as iOS `CompanionView`: Coach is [size] wide, elsewhere he is [size] tall, both in the crop's aspect.
 * Frames run only while animated; touches count only then (a long press is a pat). Decorative and hidden from
 * accessibility: native text carries every status. Without a [runtime] or [output] he is a still picture.
 */
@Composable
fun PipCompanion(
    output: CompanionOutput?,
    surface: CompanionSurface,
    size: Dp,
    runtime: CompanionRuntime?,
    onTouch: (CompanionTouch) -> Unit,
    modifier: Modifier = Modifier,
) {
    val crop = surface.stance.frame
    val aspect = crop.width / crop.height
    // Whole dp on Coach, so the composer below lands on pixel boundaries.
    val frame = if (surface == CompanionSurface.Coach) Modifier.size(size, (size.value / aspect).roundToInt().dp) else Modifier.size(size * aspect, size)
    if (runtime == null || output == null) return Still(surface, modifier.then(frame), !rememberRemoveAnimations() && PipStage.possible(LocalContext.current))
    val animated = output.playback == Playback.Animated
    val applied = remember { mutableIntStateOf(0) }
    LaunchedEffect(runtime, output, surface) {
        runtime.apply(output, surface)
        applied.intValue++ // the flat still pose was written outside snapshot state: redraw once
    }
    DisposableEffect(runtime) { onDispose { runtime.stop() } }
    val haptics = LocalHapticFeedback.current
    val touch by rememberUpdatedState(onTouch)
    val input = if (!animated) Modifier else Modifier.pointerInput(Unit) {
        detectTapGestures(
            onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); touch(CompanionTouch.Pat) },
            onTap = { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); touch(CompanionTouch.Tap) },
        )
    }
    val place = modifier.then(frame).then(input).testTag("pipCompanion").clearAndSetSemantics {}
    when (val body = runtime.body) {
        is LiveBody -> LivePip(body, surface, place)
        is FlatBody -> {
            val time = remember { mutableLongStateOf(0L) }
            if (animated) LaunchedEffect(runtime) {
                while (true) withInfiniteAnimationFrameNanos { time.longValue = it; runtime.frames++ }
            }
            PipRig(
                body.motion.scene,
                // A still Pip samples the settled pose: no blink or spring is caught midway.
                { applied.intValue; body.motion.sample(if (animated) time.longValue else Long.MAX_VALUE / 2) },
                isSystemInDarkTheme(),
                if (surface == CompanionSurface.Coach) "coach" else "today",
                place,
            )
        }
    }
}

/** The 3D Pip in his view, over a still picture of his resting frame until his first one is on screen. */
@Composable
private fun LivePip(body: LiveBody, surface: CompanionSurface, modifier: Modifier) {
    val dark = isSystemInDarkTheme()
    val calm = rememberCalm()
    LaunchedEffect(body, dark, calm) { body.setDark(dark); body.setCalm(calm) }
    val crop = surface.stance.frame
    val stage = surface.stance.stage
    var shown by remember(body, surface) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Box(modifier) {
        if (!shown) Still(surface, Modifier.fillMaxSize(), live = true)
        key(body, surface) {
            AndroidView({ context ->
                Overflow(context, crop, stage).apply {
                    addView(TextureView(context).apply {
                        isOpaque = false
                        surfaceTextureListener = body.listener(stage) {
                            // The still picture leaves with the next frame.
                            if (it && !shown) scope.launch { withFrameNanos {}; body.seen() }
                            shown = it
                        }
                    })
                }
            }, Modifier.fillMaxSize())
        }
    }
}

/**
 * As big as his frame, around a view that covers his whole stage: raised paws, hops and hearts reach past his frame, while
 * touches there still belong to whatever is beside him.
 */
private class Overflow(context: Context, private val crop: PipFrameBox, private val stage: PipFrameBox) : ViewGroup(context) {
    init { clipChildren = false }

    override fun onMeasure(width: Int, height: Int) {
        setMeasuredDimension(MeasureSpec.getSize(width), MeasureSpec.getSize(height))
        fun exactly(size: Float) = MeasureSpec.makeMeasureSpec(size.roundToInt(), MeasureSpec.EXACTLY)
        getChildAt(0).measure(exactly(stage.width * measuredWidth / crop.width), exactly(stage.height * measuredHeight / crop.height))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val x = ((stage.x - crop.x) * width / crop.width).roundToInt()
        val y = ((crop.y + crop.height - stage.y - stage.height) * height / crop.height).roundToInt()
        getChildAt(0).run { layout(x, y, x + measuredWidth, y + measuredHeight) }
    }
}

/** He is loading: his resting frame as a picture. The live one starts from the same frame, so nothing moves when it takes over. */
@Composable
private fun Still(surface: CompanionSurface, modifier: Modifier, live: Boolean) {
    val picture = when {
        !live && surface == CompanionSurface.Coach -> return Spacer(modifier) // no flat picture leans on the field
        !live -> R.drawable.pip_preview
        surface == CompanionSurface.Coach -> R.drawable.pip_live_coach
        surface == CompanionSurface.Progress -> R.drawable.pip_live_progress
        else -> R.drawable.pip_live_today
    }
    // The flat picture is square: it is as tall as he is and its empty sides reach past him.
    Image(painterResource(picture), contentDescription = null, modifier.wrapContentWidth(unbounded = true).fillMaxHeight(), contentScale = ContentScale.FillHeight)
}

/**
 * Pip's rig and gestures, read once per process off the main thread. The read outlives the screen that started it, so
 * leaving a tab mid-read does not throw the work away; a failed read is tried again next time.
 */
object PipAssets {
    private var loading: Deferred<Pair<PipRigScene, PipGestureLibrary>>? = null

    suspend fun load(context: Context): Pair<PipRigScene, PipGestureLibrary> = synchronized(this) {
        loading?.takeUnless { it.isCompleted && it.getCompletionExceptionOrNull() != null }
            ?: CoroutineScope(Dispatchers.IO).async { read(context.applicationContext) }.also { loading = it }
    }.await()

    private fun read(context: Context): Pair<PipRigScene, PipGestureLibrary> {
        val assets = context.assets
        val asset = PipRigAsset.load(assets.open("pip/pip-rig.json").use { it.readBytes() })
        val library = PipGestureLibrary.load(assets.open("gestures.json").use { it.readBytes().decodeToString() })
        val rect = RectF()
        val byID = asset.parts.associateBy { it.id }
        val scene = PipRigScene(asset) { id ->
            @Suppress("DEPRECATION") // computeBounds(RectF) is API 34; minSdk is 31
            path(parsePath(byID.getValue(id).path)).computeBounds(rect, true)
            floatArrayOf(rect.left, rect.top, rect.right, rect.bottom)
        }
        return scene to library
    }
}
