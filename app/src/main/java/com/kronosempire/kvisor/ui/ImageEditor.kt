package com.kronosempire.kvisor.ui

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

private data class EditorStroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float, val shape: String = "freehand")
private data class EditorEffectStroke(val points: List<Pair<Float, Float>>, val mode: String, val width: Float)
private data class EditorCloneStroke(val source: Pair<Float, Float>, val points: List<Pair<Float, Float>>, val width: Float)
private data class OcrTextRegion(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

private data class EditorSnapshot(
    val rotation: Int,
    val straighten: Float,
    val cropRatio: Float?,
    val cropBounds: Rect?,
    val brightness: Float,
    val contrast: Float,
    val saturation: Float,
    val overlayText: String,
    val overlayScale: Float,
    val overlayX: Float,
    val overlayY: Float,
    val overlayColor: Int,
    val strokes: List<EditorStroke>,
    val effects: List<EditorEffectStroke>,
    val cloneStrokes: List<EditorCloneStroke>,
    val replacementRegion: OcrTextRegion?
)


private fun distanceSquaredToSegment(
    point: Pair<Float, Float>,
    start: Pair<Float, Float>,
    end: Pair<Float, Float>
): Float {
    val dx = end.first - start.first
    val dy = end.second - start.second
    val lengthSquared = dx * dx + dy * dy
    if (lengthSquared <= 0.0000001f) {
        val px = point.first - start.first
        val py = point.second - start.second
        return px * px + py * py
    }
    val t = (((point.first - start.first) * dx + (point.second - start.second) * dy) / lengthSquared).coerceIn(0f, 1f)
    val px = point.first - (start.first + t * dx)
    val py = point.second - (start.second + t * dy)
    return px * px + py * py
}

private fun segmentsIntersect(
    a: Pair<Float, Float>, b: Pair<Float, Float>,
    c: Pair<Float, Float>, d: Pair<Float, Float>
): Boolean {
    fun orientation(p: Pair<Float, Float>, q: Pair<Float, Float>, r: Pair<Float, Float>): Float =
        (q.first - p.first) * (r.second - p.second) - (q.second - p.second) * (r.first - p.first)
    fun onSegment(p: Pair<Float, Float>, q: Pair<Float, Float>, r: Pair<Float, Float>): Boolean =
        q.first <= maxOf(p.first, r.first) + 0.000001f &&
            q.first + 0.000001f >= minOf(p.first, r.first) &&
            q.second <= maxOf(p.second, r.second) + 0.000001f &&
            q.second + 0.000001f >= minOf(p.second, r.second)
    val o1 = orientation(a, b, c)
    val o2 = orientation(a, b, d)
    val o3 = orientation(c, d, a)
    val o4 = orientation(c, d, b)
    if (((o1 > 0f && o2 < 0f) || (o1 < 0f && o2 > 0f)) &&
        ((o3 > 0f && o4 < 0f) || (o3 < 0f && o4 > 0f))) return true
    return (kotlin.math.abs(o1) <= 0.000001f && onSegment(a, c, b)) ||
        (kotlin.math.abs(o2) <= 0.000001f && onSegment(a, d, b)) ||
        (kotlin.math.abs(o3) <= 0.000001f && onSegment(c, a, d)) ||
        (kotlin.math.abs(o4) <= 0.000001f && onSegment(c, b, d))
}

private fun strokeGeometryPoints(stroke: EditorStroke): List<Pair<Float, Float>> {
    val points = stroke.points
    if (stroke.shape == "freehand" || points.size < 2) return points
    val a = points.first()
    val b = points.last()
    return when (stroke.shape) {
        "rectangle", "highlight" -> {
            val left = minOf(a.first, b.first); val right = maxOf(a.first, b.first)
            val top = minOf(a.second, b.second); val bottom = maxOf(a.second, b.second)
            listOf(left to top, right to top, right to bottom, left to bottom, left to top)
        }
        "ellipse" -> {
            val cx = (a.first + b.first) / 2f; val cy = (a.second + b.second) / 2f
            val rx = kotlin.math.abs(b.first - a.first) / 2f; val ry = kotlin.math.abs(b.second - a.second) / 2f
            (0..48).map { index ->
                val angle = index * (2.0 * Math.PI / 48.0)
                (cx + rx * kotlin.math.cos(angle)).toFloat() to (cy + ry * kotlin.math.sin(angle)).toFloat()
            }
        }
        "arrow" -> {
            val dx = b.first - a.first; val dy = b.second - a.second
            val angle = kotlin.math.atan2(dy, dx)
            val head = 0.035f
            val left = (b.first - head * kotlin.math.cos(angle - 0.5f)).toFloat() to (b.second - head * kotlin.math.sin(angle - 0.5f)).toFloat()
            val right = (b.first - head * kotlin.math.cos(angle + 0.5f)).toFloat() to (b.second - head * kotlin.math.sin(angle + 0.5f)).toFloat()
            listOf(a, b, left, b, right)
        }
        else -> points
    }
}

private fun strokeTouchesEraser(
    stroke: EditorStroke,
    eraserPoints: List<Pair<Float, Float>>,
    radius: Float,
    imageWidth: Int,
    imageHeight: Int
): Boolean {
    if (stroke.points.isEmpty() || eraserPoints.isEmpty()) return false
    val scale = minOf(imageWidth, imageHeight).toFloat().coerceAtLeast(1f)
    fun metric(point: Pair<Float, Float>) =
        (point.first * imageWidth / scale) to (point.second * imageHeight / scale)
    val strokePoints = strokeGeometryPoints(stroke).map(::metric)
    val eraser = eraserPoints.map(::metric)
    val radiusSquared = radius * radius

    if (strokePoints.size == 1) {
        val point = strokePoints.first()
        if (eraser.size == 1) {
            val dx = point.first - eraser[0].first
            val dy = point.second - eraser[0].second
            return dx * dx + dy * dy <= radiusSquared
        }
        return eraser.zipWithNext().any { (a, b) -> distanceSquaredToSegment(point, a, b) <= radiusSquared }
    }

    val eraserSegments = if (eraser.size == 1) listOf(eraser.first() to eraser.first()) else eraser.zipWithNext()
    return strokePoints.zipWithNext().any { (a, b) ->
        eraserSegments.any { (c, d) ->
            segmentsIntersect(a, b, c, d) ||
                distanceSquaredToSegment(a, c, d) <= radiusSquared ||
                distanceSquaredToSegment(b, c, d) <= radiusSquared ||
                distanceSquaredToSegment(c, a, b) <= radiusSquared ||
                distanceSquaredToSegment(d, a, b) <= radiusSquared
        }
    }
}

@Composable
internal fun ImageEditorDialog(
    source: Uri,
    onDismiss: () -> Unit,
    onSaved: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var original by remember(source) { mutableStateOf<Bitmap?>(null) }
    var preview by remember(source) { mutableStateOf<Bitmap?>(null) }
    var rotation by remember(source) { mutableStateOf(0) }
    var straighten by remember(source) { mutableStateOf(0f) }
    var cropRatio by remember(source) { mutableStateOf<Float?>(null) }
    var cropBounds by remember(source) { mutableStateOf<Rect?>(null) }
    var cropMode by remember(source) { mutableStateOf(false) }
    var cropDragBase by remember(source) { mutableStateOf<Rect?>(null) }
    var brightness by remember(source) { mutableStateOf(0f) }
    var contrast by remember(source) { mutableStateOf(1f) }
    var saturation by remember(source) { mutableStateOf(1f) }
    var overlayText by remember(source) { mutableStateOf("") }
    var overlayScale by remember(source) { mutableStateOf(0.075f) }
    var overlayX by remember(source) { mutableStateOf(0.5f) }
    var overlayY by remember(source) { mutableStateOf(0.5f) }
    var overlayColor by remember(source) { mutableStateOf(android.graphics.Color.WHITE) }
    var drawingMode by remember(source) { mutableStateOf(false) }
    var shapeMode by remember(source) { mutableStateOf<String?>(null) }
    var eraserMode by remember(source) { mutableStateOf(false) }
    var showOriginalPreview by remember(source) { mutableStateOf(false) }
    var activeEraserPoints by remember(source) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var brushColor by remember(source) { mutableStateOf(android.graphics.Color.RED) }
    var brushWidth by remember(source) { mutableStateOf(0.012f) }
    var strokes by remember(source) { mutableStateOf<List<EditorStroke>>(emptyList()) }
    var activeStroke by remember(source) { mutableStateOf<EditorStroke?>(null) }
    var effects by remember(source) { mutableStateOf<List<EditorEffectStroke>>(emptyList()) }
    var activeEffectPoints by remember(source) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var effectMode by remember(source) { mutableStateOf<String?>(null) }
    var cloneStrokes by remember(source) { mutableStateOf<List<EditorCloneStroke>>(emptyList()) }
    var activeClonePoints by remember(source) { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var cloneMode by remember(source) { mutableStateOf(false) }
    var cloneSourceMode by remember(source) { mutableStateOf(false) }
    var cloneSource by remember(source) { mutableStateOf<Pair<Float, Float>?>(null) }
    var ocrRegions by remember(source) { mutableStateOf<List<OcrTextRegion>>(emptyList()) }
    var selectedOcrRegion by remember(source) { mutableStateOf<OcrTextRegion?>(null) }
    var ocrRunning by remember(source) { mutableStateOf(false) }
    var undoHistory by remember(source) { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    var redoHistory by remember(source) { mutableStateOf<List<EditorSnapshot>>(emptyList()) }
    var lastSnapshot by remember(source) { mutableStateOf<EditorSnapshot?>(null) }
    var preserveOcrSelectionOnRestore by remember(source) { mutableStateOf(false) }

    // Discard only unfinished pointer gestures when switching tools. Committed
    // edits remain in their lists and therefore stay available to undo/redo.
    fun clearPendingGesture() {
        activeStroke = null
        activeEraserPoints = emptyList()
        activeEffectPoints = emptyList()
        activeClonePoints = emptyList()
        cropDragBase = null
    }
    fun currentSnapshot() = EditorSnapshot(
        rotation, straighten, cropRatio, cropBounds?.let { Rect(it.left, it.top, it.right, it.bottom) }, brightness, contrast, saturation,
        overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes.toList(), effects.toList(), cloneStrokes.toList(), selectedOcrRegion
    )
    fun applySnapshot(snapshot: EditorSnapshot) {
        val geometryChanged = rotation != snapshot.rotation ||
            straighten != snapshot.straighten ||
            cropRatio != snapshot.cropRatio ||
            cropBounds != snapshot.cropBounds
        preserveOcrSelectionOnRestore = geometryChanged
        rotation = snapshot.rotation
        straighten = snapshot.straighten
        cropRatio = snapshot.cropRatio
        cropBounds = snapshot.cropBounds?.let { Rect(it.left, it.top, it.right, it.bottom) }
        brightness = snapshot.brightness
        contrast = snapshot.contrast
        saturation = snapshot.saturation
        overlayText = snapshot.overlayText
        overlayScale = snapshot.overlayScale
        overlayX = snapshot.overlayX
        overlayY = snapshot.overlayY
        overlayColor = snapshot.overlayColor
        strokes = snapshot.strokes
        effects = snapshot.effects
        cloneStrokes = snapshot.cloneStrokes
        selectedOcrRegion = snapshot.replacementRegion
        activeEffectPoints = emptyList()
        effectMode = null
        cloneMode = false
        cloneSourceMode = false
        activeClonePoints = emptyList()
        activeStroke = null
        activeEraserPoints = emptyList()
        cropMode = false
        drawingMode = false
        shapeMode = null
        eraserMode = false
    }

    fun hasPendingHistoryChange(): Boolean =
        lastSnapshot?.let { currentSnapshot() != it } == true

    fun undoEdit() {
        val current = currentSnapshot()
        val baseline = lastSnapshot
        if (baseline != null && current != baseline) {
            // Include a still-debouncing edit so Undo works immediately.
            undoHistory = (undoHistory + baseline).takeLast(50)
            lastSnapshot = current
        }
        val target = undoHistory.lastOrNull() ?: return
        redoHistory = (redoHistory + current).takeLast(50)
        undoHistory = undoHistory.dropLast(1)
        lastSnapshot = target
        applySnapshot(target)
    }

    fun redoEdit() {
        // A fresh edit after Undo invalidates the redo branch immediately.
        if (hasPendingHistoryChange()) {
            val current = currentSnapshot()
            lastSnapshot?.let { undoHistory = (undoHistory + it).takeLast(50) }
            lastSnapshot = current
            redoHistory = emptyList()
            return
        }
        val current = currentSnapshot()
        val target = redoHistory.lastOrNull() ?: return
        undoHistory = (undoHistory + current).takeLast(50)
        redoHistory = redoHistory.dropLast(1)
        lastSnapshot = target
        applySnapshot(target)
    }
    var loading by remember(source) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val currentOriginal = rememberUpdatedState(original)
    val currentPreview = rememberUpdatedState(preview)
    // Saving temporarily owns the source bitmap. Disposal must not recycle it
    // until the IO operation has finished using it.
    val editorDisposed = remember(source) { AtomicBoolean(false) }
    val activeSave = remember(source) { AtomicBoolean(false) }
    // Preview rendering and saving both read the same source bitmap. Defer
    // recycling until every background operation has released its lease.
    val activeBitmapTasks = remember(source) { AtomicInteger(0) }
    // Serialize full-resolution renders so rapid edits cannot allocate several
    // large output bitmaps at the same time or race a save against a preview.
    val bitmapRenderMutex = remember(source) { Mutex() }

    DisposableEffect(source) {
        onDispose {
            editorDisposed.set(true)
            currentPreview.value?.takeIf { !it.isRecycled }?.recycle()
            if (activeBitmapTasks.get() == 0) {
                currentOriginal.value?.takeIf { !it.isRecycled }?.recycle()
            }
        }
    }

    fun releaseBitmapTask(bitmap: Bitmap) {
        if (activeBitmapTasks.decrementAndGet() == 0 && editorDisposed.get() && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    fun persistEditedOriginal() {
        val bitmap = original ?: return
        if (!activeSave.compareAndSet(false, true)) return
        activeBitmapTasks.incrementAndGet()
        saving = true
        error = null
        // Detach the save from composition cancellation: synchronous bitmap rendering
        // must finish before the source can be recycled by editor disposal.
        scope.launch(NonCancellable) {
            val result = try {
                withContext(Dispatchers.IO) {
                    bitmapRenderMutex.lock()
                    try {
                        runCatching { saveEditedOverOriginal(context, source, bitmap, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, selectedOcrRegion) }
                    } finally {
                        bitmapRenderMutex.unlock()
                    }
                }
            } finally {
                activeSave.set(false)
                releaseBitmapTask(bitmap)
            }
            if (!editorDisposed.get()) {
                saving = false
                result.onSuccess { onSaved(source) }
                    .onFailure { error = it.message ?: "No se pudo guardar sobre el original." }
            }
        }
    }

    val writeAccessLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            persistEditedOriginal()
        } else {
            error = "No se concedió permiso para modificar la imagen. El original permanece intacto; puedes usar «Guardar copia»."
        }
    }

    LaunchedEffect(source) {
        loading = true
        val loadJob = currentCoroutineContext()[Job]

        // Decode may execute non-interruptible native bitmap work. Keep its
        // result inside a non-cancellable owner until it is published or recycled.
        withContext(NonCancellable) {
            val loadedBitmap = withContext(Dispatchers.IO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(source)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }

                val maxDimension = maxOf(bounds.outWidth, bounds.outHeight)
                if (maxDimension <= 0) {
                    null
                } else {
                    // BitmapFactory expects a power-of-two sample. Round up so
                    // the decoded image stays within the 4096 px working bound.
                    val sample = calculateEditorSampleSize(maxDimension)
                    val decoded = context.contentResolver.openInputStream(source)?.use { input ->
                        BitmapFactory.decodeStream(
                            input,
                            null,
                            BitmapFactory.Options().apply { inSampleSize = sample }
                        )
                    }

                    if (decoded == null) {
                        null
                    } else {
                        try {
                            // Normalize camera orientation before showing or editing pixels.
                            val exif = context.contentResolver.openInputStream(source)?.use { input ->
                                androidx.exifinterface.media.ExifInterface(input)
                            }
                            val degrees = exif?.rotationDegrees ?: 0
                            val flipped = exif?.isFlipped ?: false
                            if (degrees == 0 && !flipped) {
                                decoded
                            } else {
                                val matrix = Matrix().apply {
                                    if (degrees != 0) postRotate(degrees.toFloat())
                                    if (flipped) postScale(-1f, 1f)
                                }
                                Bitmap.createBitmap(
                                    decoded,
                                    0,
                                    0,
                                    decoded.width,
                                    decoded.height,
                                    matrix,
                                    true
                                ).also { if (it !== decoded) decoded.recycle() }
                            }
                        } catch (failure: Throwable) {
                            if (!decoded.isRecycled) decoded.recycle()
                            throw failure
                        }
                    }
                }
            }

            if (loadJob?.isActive == true && !editorDisposed.get()) {
                original = loadedBitmap
                loading = false
                if (loadedBitmap == null) {
                    error = "No se pudo abrir esta imagen para editarla."
                }
            } else {
                loadedBitmap?.takeIf { !it.isRecycled }?.recycle()
            }
        }
    }

    // Establish the baseline immediately; only subsequent edits are debounced.
    // This keeps the first edit undoable even when the image loads quickly.
    LaunchedEffect(rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, selectedOcrRegion) {
        val previous = lastSnapshot
        if (previous == null) {
            lastSnapshot = currentSnapshot()
            return@LaunchedEffect
        }
        delay(350)
        val current = currentSnapshot()
        if (current != previous) {
            undoHistory = (undoHistory + previous).takeLast(50)
            redoHistory = emptyList()
            lastSnapshot = current
        }
    }

    // OCR bounds belong to the exact geometry that was analyzed. Invalidate them
    // when crop/rotation changes so a stale box can never erase or replace the wrong area.
    LaunchedEffect(original, rotation, straighten, cropRatio, cropBounds) {
        // OCR rectangles are tied to the analyzed geometry. Undo/redo may restore
        // a matching saved replacement region; ordinary geometry edits may not.
        ocrRegions = emptyList()
        if (preserveOcrSelectionOnRestore) {
            preserveOcrSelectionOnRestore = false
        } else {
            selectedOcrRegion = null
        }
    }

    LaunchedEffect(original, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, selectedOcrRegion) {
        val bitmap = original ?: return@LaunchedEffect
        val previewJob = currentCoroutineContext()[Job]
        activeBitmapTasks.incrementAndGet()
        var nextPreview: Bitmap? = null
        try {
            // Do not interrupt synchronous bitmap work midway. If this effect is
            // superseded, discard the completed bitmap instead of publishing it.
            bitmapRenderMutex.lock()
            try {
                if (previewJob?.isActive == true && !editorDisposed.get()) {
                    withContext(NonCancellable + Dispatchers.Default) {
                        // The preview is displayed in a small viewport. Render it
                        // from a bounded source instead of allocating a full-size
                        // 4096px output for every slider or drawing update.
                        val previewSize = calculateEditorPreviewSize(bitmap.width, bitmap.height)
                        val previewSource = if (previewSize.first == bitmap.width && previewSize.second == bitmap.height) {
                            bitmap
                        } else {
                            Bitmap.createScaledBitmap(bitmap, previewSize.first, previewSize.second, true)
                        }
                        try {
                            // Assign inside this block so cancellation cannot orphan
                            // a completed native bitmap before finally takes ownership.
                            nextPreview = renderEditedBitmap(previewSource, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, emptyList(), effects, cloneStrokes, selectedOcrRegion)
                        } finally {
                            if (previewSource !== bitmap && !previewSource.isRecycled) previewSource.recycle()
                        }
                    }
                }
            } finally {
                bitmapRenderMutex.unlock()
            }
            if (previewJob?.isActive == true && !editorDisposed.get()) {
                val previousPreview = preview
                preview = nextPreview
                if (previousPreview != null && previousPreview !== nextPreview && !previousPreview.isRecycled) {
                    previousPreview.recycle()
                }
                nextPreview = null // ownership transferred to Compose state
            }
        } finally {
            nextPreview?.takeIf { !it.isRecycled }?.recycle()
            releaseBitmapTask(bitmap)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("Editar imagen") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    loading || saving -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                    preview != null -> Box(Modifier.fillMaxWidth().height(220.dp)) {
                        val displayedBitmap = if (showOriginalPreview) original ?: preview!! else preview!!
                        Image(bitmap = displayedBitmap.asImageBitmap(), contentDescription = if (showOriginalPreview) "Imagen original" else "Vista previa de la edición", modifier = Modifier.fillMaxWidth().height(220.dp))
                        Canvas(
                            modifier = Modifier.fillMaxWidth().height(220.dp).then(
                                if (!showOriginalPreview && !loading && !saving && (drawingMode || shapeMode != null || cropMode || effectMode != null || cloneMode)) Modifier.pointerInput(drawingMode, shapeMode, eraserMode, cropMode, effectMode, cloneMode, cloneSourceMode, brushColor, brushWidth, cropBounds) {
                                    val image = preview ?: return@pointerInput
                                    val fitScale = minOf(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
                                    val fitWidth = image.width * fitScale
                                    val fitHeight = image.height * fitScale
                                    val offsetX = (size.width - fitWidth) / 2f
                                    val offsetY = (size.height - fitHeight) / 2f
                                    fun normalized(point: Offset): Pair<Float, Float> =
                                        ((point.x - offsetX) / fitWidth).coerceIn(0f, 1f) to
                                            ((point.y - offsetY) / fitHeight).coerceIn(0f, 1f)
                                    if (cloneMode && cloneSourceMode) {
                                        detectTapGestures(onTap = { point ->
                                            if (point.x in offsetX..(offsetX + fitWidth) && point.y in offsetY..(offsetY + fitHeight)) {
                                                cloneSource = normalized(point)
                                                cloneSourceMode = false
                                            }
                                        })
                                    } else if (cloneMode && cloneSource == null) {
                                        // Do not let an unset clone source fall through to the freehand tool.
                                        detectTapGestures { }
                                    } else if (cropMode) {
                                        detectDragGestures(
                                            onDragStart = { point -> cropDragBase = cropBounds ?: Rect(0f, 0f, 1f, 1f); activeEraserPoints = listOf(normalized(point)) },
                                            onDrag = { change, _ -> change.consume(); activeEraserPoints = activeEraserPoints + normalized(change.position) },
                                            onDragEnd = {
                                                val points = activeEraserPoints
                                                val base = cropDragBase ?: Rect(0f, 0f, 1f, 1f)
                                                if (points.size > 1) {
                                                    val left = points.minOf { it.first }.coerceIn(0f, 0.98f)
                                                    val top = points.minOf { it.second }.coerceIn(0f, 0.98f)
                                                    val right = points.maxOf { it.first }.coerceIn(left + 0.02f, 1f)
                                                    val bottom = points.maxOf { it.second }.coerceIn(top + 0.02f, 1f)
                                                    cropBounds = Rect(base.left + left * base.width, base.top + top * base.height, base.left + right * base.width, base.top + bottom * base.height)
                                                    cropRatio = null
                                                }
                                                activeEraserPoints = emptyList(); cropDragBase = null; cropMode = false
                                            },
                                            onDragCancel = { activeEraserPoints = emptyList(); cropDragBase = null }
                                        )
                                    } else detectDragGestures(
                                        onDragStart = { point ->
                                            if (cloneMode && cloneSource != null) {
                                                activeClonePoints = if (
                                                    point.x in offsetX..(offsetX + fitWidth) &&
                                                    point.y in offsetY..(offsetY + fitHeight)
                                                ) listOf(normalized(point)) else emptyList()
                                                activeStroke = null
                                                activeEraserPoints = emptyList()
                                                activeEffectPoints = emptyList()
                                            } else if (effectMode != null) {
                                                activeEffectPoints = listOf(normalized(point))
                                                activeStroke = null
                                                activeEraserPoints = emptyList()
                                            } else if (eraserMode) {
                                                activeEraserPoints = listOf(normalized(point))
                                                activeStroke = null
                                            } else {
                                                activeStroke = EditorStroke(listOf(normalized(point)), brushColor, brushWidth, shapeMode ?: "freehand")
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            if (cloneMode && cloneSource != null) {
                                                if (
                                                    change.position.x in offsetX..(offsetX + fitWidth) &&
                                                    change.position.y in offsetY..(offsetY + fitHeight)
                                                ) {
                                                    activeClonePoints = activeClonePoints + normalized(change.position)
                                                }
                                            } else if (effectMode != null) {
                                                activeEffectPoints = activeEffectPoints + normalized(change.position)
                                            } else if (eraserMode) {
                                                activeEraserPoints = activeEraserPoints + normalized(change.position)
                                            } else {
                                                activeStroke = activeStroke?.let { stroke ->
                                                    val next = normalized(change.position)
                                                    stroke.copy(points = if (stroke.shape == "freehand") stroke.points + next else listOf(stroke.points.first(), next))
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            if (cloneMode && cloneSource != null && activeClonePoints.isNotEmpty()) {
                                                cloneStrokes = cloneStrokes + EditorCloneStroke(cloneSource!!, activeClonePoints, brushWidth)
                                            } else if (effectMode != null && activeEffectPoints.isNotEmpty()) {
                                                effects = effects + EditorEffectStroke(activeEffectPoints, effectMode!!, brushWidth)
                                            } else if (eraserMode && activeEraserPoints.isNotEmpty()) {
                                                val image = preview
                                                val erased = if (image == null) emptyList() else strokes.filter { stroke ->
                                                    strokeTouchesEraser(
                                                        stroke = stroke,
                                                        eraserPoints = activeEraserPoints,
                                                        radius = brushWidth * 2f,
                                                        imageWidth = image.width,
                                                        imageHeight = image.height
                                                    )
                                                }
                                                if (erased.isNotEmpty()) {
                                                    strokes = strokes.filterNot { it in erased }
                                                }
                                                val erasedEffects = if (image == null) emptyList() else effects.filter { effect ->
                                                    strokeTouchesEraser(
                                                        stroke = EditorStroke(effect.points, android.graphics.Color.WHITE, effect.width),
                                                        eraserPoints = activeEraserPoints,
                                                        radius = brushWidth * 2f,
                                                        imageWidth = image.width,
                                                        imageHeight = image.height
                                                    )
                                                }
                                                if (erasedEffects.isNotEmpty()) effects = effects.filterNot { it in erasedEffects }
                                                val erasedCloneStrokes = if (image == null) emptyList() else cloneStrokes.filter { clone ->
                                                    strokeTouchesEraser(
                                                        stroke = EditorStroke(clone.points, android.graphics.Color.WHITE, clone.width),
                                                        eraserPoints = activeEraserPoints,
                                                        radius = brushWidth * 2f,
                                                        imageWidth = image.width,
                                                        imageHeight = image.height
                                                    )
                                                }
                                                if (erasedCloneStrokes.isNotEmpty()) cloneStrokes = cloneStrokes.filterNot { it in erasedCloneStrokes }
                                            } else {
                                                activeStroke?.let { strokes = strokes + it }
                                            }
                                            activeStroke = null
                                            activeEraserPoints = emptyList()
                                            activeEffectPoints = emptyList()
                                            activeClonePoints = emptyList()
                                        },
                                        onDragCancel = { activeStroke = null; activeEraserPoints = emptyList(); activeEffectPoints = emptyList(); activeClonePoints = emptyList() }
                                    )
                                } else Modifier
                            )
                        ) {
                            val image = preview
                            if (image != null) {
                                val fitScale = minOf(size.width / image.width, size.height / image.height)
                                val fitWidth = image.width * fitScale
                                val fitHeight = image.height * fitScale
                                val offsetX = (size.width - fitWidth) / 2f
                                val offsetY = (size.height - fitHeight) / 2f
                                if (!showOriginalPreview) {
                                    if (cloneMode) cloneSource?.let { sourcePoint ->
                                        drawCircle(androidx.compose.ui.graphics.Color.Magenta, 7.dp.toPx(), Offset(offsetX + sourcePoint.first * fitWidth, offsetY + sourcePoint.second * fitHeight))
                                        drawCircle(androidx.compose.ui.graphics.Color.White, 9.dp.toPx(), Offset(offsetX + sourcePoint.first * fitWidth, offsetY + sourcePoint.second * fitHeight), style = Stroke(width = 1.5.dp.toPx()))
                                    }
                                    ocrRegions.forEach { region ->
                                        val selected = region == selectedOcrRegion
                                        drawRect(
                                            if (selected) androidx.compose.ui.graphics.Color.Yellow else androidx.compose.ui.graphics.Color.Cyan,
                                            Offset(offsetX + region.left * fitWidth, offsetY + region.top * fitHeight),
                                            androidx.compose.ui.geometry.Size((region.right - region.left) * fitWidth, (region.bottom - region.top) * fitHeight),
                                            style = Stroke(width = if (selected) 3.dp.toPx() else 1.5.dp.toPx())
                                        )
                                    }
                                    if (cropMode && activeEraserPoints.isNotEmpty()) {
                                        val left = activeEraserPoints.minOf { it.first }; val top = activeEraserPoints.minOf { it.second }
                                        val right = activeEraserPoints.maxOf { it.first }; val bottom = activeEraserPoints.maxOf { it.second }
                                        drawRect(androidx.compose.ui.graphics.Color.White, Offset(offsetX + left * fitWidth, offsetY + top * fitHeight), androidx.compose.ui.geometry.Size((right-left)*fitWidth, (bottom-top)*fitHeight), style = Stroke(width = 2.dp.toPx()))
                                    }
                                    (strokes + listOfNotNull(activeStroke)).forEach { stroke ->
                                        if (stroke.shape == "freehand") stroke.points.zipWithNext().forEach { (start, end) ->
                                            drawLine(androidx.compose.ui.graphics.Color(stroke.color), Offset(offsetX + start.first * fitWidth, offsetY + start.second * fitHeight), Offset(offsetX + end.first * fitWidth, offsetY + end.second * fitHeight), stroke.width * minOf(fitWidth, fitHeight), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                        }
                                        if (stroke.shape != "freehand" && stroke.points.size >= 2) {
                                            val a = stroke.points.first(); val b = stroke.points.last()
                                            val left = offsetX + minOf(a.first, b.first) * fitWidth
                                            val top = offsetY + minOf(a.second, b.second) * fitHeight
                                            val width = kotlin.math.abs(b.first - a.first) * fitWidth
                                            val height = kotlin.math.abs(b.second - a.second) * fitHeight
                                            val color = androidx.compose.ui.graphics.Color(stroke.color)
                                            val strokeStyle = Stroke(width = stroke.width * minOf(fitWidth, fitHeight))
                                            when (stroke.shape) {
                                                "rectangle" -> drawRect(color, Offset(left, top), androidx.compose.ui.geometry.Size(width, height), style = strokeStyle)
                                                "ellipse" -> drawOval(color, Offset(left, top), androidx.compose.ui.geometry.Size(width, height), style = strokeStyle)
                                                "highlight" -> drawRect(color.copy(alpha = 0.28f), Offset(left, top), androidx.compose.ui.geometry.Size(width, height))
                                                "arrow" -> {
                                                    val start = Offset(offsetX + a.first * fitWidth, offsetY + a.second * fitHeight)
                                                    val end = Offset(offsetX + b.first * fitWidth, offsetY + b.second * fitHeight)
                                                    drawLine(color, start, end, strokeStyle.width)
                                                    val angle = kotlin.math.atan2(end.y - start.y, end.x - start.x)
                                                    val head = strokeStyle.width * 4f
                                                    val leftHead = Offset(end.x - head * kotlin.math.cos(angle - 0.5f), end.y - head * kotlin.math.sin(angle - 0.5f))
                                                    val rightHead = Offset(end.x - head * kotlin.math.cos(angle + 0.5f), end.y - head * kotlin.math.sin(angle + 0.5f))
                                                    drawLine(color, end, leftHead, strokeStyle.width)
                                                    drawLine(color, end, rightHead, strokeStyle.width)
                                                }
                                            }
                                        } else if (stroke.points.size == 1) {
                                            val point = stroke.points.first()
                                            drawCircle(androidx.compose.ui.graphics.Color(stroke.color), stroke.width * minOf(fitWidth, fitHeight) / 2f, Offset(offsetX + point.first * fitWidth, offsetY + point.second * fitHeight))
                                        }
                                    }
                                    (effects + listOfNotNull(
                                        activeEffectPoints.takeIf { it.isNotEmpty() && effectMode != null }
                                            ?.let { EditorEffectStroke(it, effectMode!!, brushWidth) }
                                    )).forEach { effect ->
                                        val maskColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f)
                                        val width = effect.width * minOf(fitWidth, fitHeight)
                                        effect.points.zipWithNext().forEach { (start, end) ->
                                            drawLine(
                                                maskColor,
                                                Offset(offsetX + start.first * fitWidth, offsetY + start.second * fitHeight),
                                                Offset(offsetX + end.first * fitWidth, offsetY + end.second * fitHeight),
                                                width,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                                            )
                                        }
                                        if (effect.points.size == 1) {
                                            val point = effect.points.first()
                                            drawCircle(maskColor, width / 2f, Offset(offsetX + point.first * fitWidth, offsetY + point.second * fitHeight))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    error != null -> Text(error!!)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 1.dp
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        TextButton(
                            onClick = { undoEdit() },
                            enabled = !loading && !saving &&
                                (undoHistory.isNotEmpty() || hasPendingHistoryChange())
                        ) { Text("Deshacer") }
                        TextButton(
                            onClick = { redoEdit() },
                            enabled = !loading && !saving &&
                                redoHistory.isNotEmpty() && !hasPendingHistoryChange()
                        ) { Text("Rehacer") }
                        Spacer(Modifier.weight(1f))
                        Text("Historial: ${(undoHistory.size + if (hasPendingHistoryChange()) 1 else 0).coerceAtMost(50)}/50", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(
                        onClick = { showOriginalPreview = !showOriginalPreview },
                        enabled = !loading && !saving && original != null
                    ) { Text(if (showOriginalPreview) "Volver a la edición" else "Comparar con original") }
                }
                Text("Recorte", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = cropMode,
                        onClick = { clearPendingGesture(); cropMode = !cropMode; drawingMode = false; shapeMode = null; eraserMode = false; effectMode = null; cloneMode = false; cloneSourceMode = false },
                        enabled = !loading && !saving && rotation == 0 && straighten == 0f && cropRatio == null,
                        label = { Text(if (cropMode) "Marca el área…" else "Recorte libre") }
                    )
                    TextButton(onClick = { cropBounds = null; cropRatio = null; cropMode = false }, enabled = !loading && !saving && (cropBounds != null || cropRatio != null)) { Text("Restablecer") }
                }
                if (cropMode) Text("Arrastra el dedo para marcar el área que deseas conservar.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    listOf("Original" to null, "1:1" to 1f, "4:5" to 0.8f, "16:9" to (16f / 9f)).forEach { (label, ratio) ->
                        FilterChip(
                            selected = cropRatio == ratio,
                            onClick = { cropRatio = ratio; cropBounds = null; cropMode = false },
                            enabled = !loading && !saving,
                            label = { Text(label) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Rotación: ${rotation}°")
                    TextButton(onClick = { rotation = (rotation + 90) % 360 }, enabled = !loading && !saving) { Text("Girar 90°") }
                }
                EditorSlider("Enderezar", straighten, -12f..12f, { straighten = it }, !loading && !saving, defaultValue = 0f)
                EditorSlider("Brillo", brightness, -0.35f..0.35f, { brightness = it }, !loading && !saving, defaultValue = 0f)
                EditorSlider("Contraste", contrast, 0.5f..1.8f, { contrast = it }, !loading && !saving, defaultValue = 1f)
                EditorSlider("Saturación", saturation, 0f..2f, { saturation = it }, !loading && !saving, defaultValue = 1f)
                Text("Dibujo libre", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = drawingMode && !eraserMode,
                        onClick = { clearPendingGesture(); drawingMode = !drawingMode; shapeMode = null; eraserMode = false; cropMode = false; effectMode = null; cloneMode = false; cloneSourceMode = false; activeEraserPoints = emptyList() },
                        enabled = !loading && !saving,
                        label = { Text(if (drawingMode && !eraserMode) "Dibujando" else "Dibujar") }
                    )
                    FilterChip(
                        selected = eraserMode,
                        onClick = { clearPendingGesture(); drawingMode = true; eraserMode = !eraserMode; shapeMode = null; cropMode = false; effectMode = null; cloneMode = false; cloneSourceMode = false; activeStroke = null; activeEraserPoints = emptyList() },
                        enabled = !loading && !saving,
                        label = { Text(if (eraserMode) "Borrador activo" else "Borrador") }
                    )
                }
                Text("Formas y anotaciones", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    listOf("arrow" to "Flecha", "rectangle" to "Rectángulo", "ellipse" to "Óvalo", "highlight" to "Resaltar").forEach { (mode, label) ->
                        FilterChip(
                            selected = shapeMode == mode,
                            onClick = {
                                clearPendingGesture()
                                shapeMode = if (shapeMode == mode) null else mode
                                drawingMode = false; eraserMode = false; cropMode = false; effectMode = null; cloneMode = false; cloneSourceMode = false
                            },
                            enabled = !loading && !saving,
                            label = { Text(label) }
                        )
                    }
                }
                if (shapeMode != null) Text("Arrastra sobre la imagen para colocar la forma. Usa el grosor y color seleccionados.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                EditorSlider("Grosor del trazo", brushWidth, 0.003f..0.04f, { brushWidth = it }, !loading && !saving, defaultValue = 0.012f)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    listOf(android.graphics.Color.WHITE to "Blanco", android.graphics.Color.BLACK to "Negro", android.graphics.Color.YELLOW to "Amarillo", android.graphics.Color.RED to "Rojo", android.graphics.Color.CYAN to "Cian").forEach { (color, label) ->
                        FilterChip(selected = brushColor == color, onClick = { brushColor = color }, enabled = !loading && !saving, label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) { Text("●", color = androidx.compose.ui.graphics.Color(color)); Text(label) } })
                    }
                }
                Text(if (eraserMode) "Borrador activo: elimina trazos completos incluso si rozas un segmento. Puedes recuperarlos con Rehacer." else "Activa Dibujar y arrastra el dedo sobre la imagen.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Text("Clonar fondo", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = cloneMode && cloneSourceMode, onClick = { clearPendingGesture(); cloneMode = true; cloneSourceMode = true; drawingMode = false; shapeMode = null; eraserMode = false; cropMode = false; effectMode = null; activeClonePoints = emptyList() }, enabled = !loading && !saving, label = { Text(if (cloneSourceMode) "Toca el origen…" else "Elegir origen") })
                    FilterChip(selected = cloneMode && !cloneSourceMode, onClick = { clearPendingGesture(); if (cloneMode) { cloneMode = false; cloneSourceMode = false; activeClonePoints = emptyList() } }, enabled = !loading && !saving && cloneMode, label = { Text("Terminar clonado") })
                }
                if (cloneMode) Text(if (cloneSourceMode) "Toca una zona limpia para tomarla como origen." else if (cloneSource == null) "Selecciona primero un punto de origen." else "Arrastra sobre la zona que deseas reparar. El pincel mantiene el desplazamiento desde el origen.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Text("Ocultar información", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = effectMode == "pixelate",
                        onClick = { clearPendingGesture(); effectMode = if (effectMode == "pixelate") null else "pixelate"; drawingMode = false; shapeMode = null; eraserMode = false; cropMode = false; cloneMode = false; cloneSourceMode = false },
                        enabled = !loading && !saving,
                        label = { Text(if (effectMode == "pixelate") "Pixelado activo" else "Pixelar") }
                    )
                    FilterChip(
                        selected = effectMode == "blur",
                        onClick = { clearPendingGesture(); effectMode = if (effectMode == "blur") null else "blur"; drawingMode = false; shapeMode = null; eraserMode = false; cropMode = false; cloneMode = false; cloneSourceMode = false },
                        enabled = !loading && !saving,
                        label = { Text(if (effectMode == "blur") "Desenfoque activo" else "Desenfocar") }
                    )
                }
                if (effectMode != null) Text("Pasa el dedo sobre la zona que deseas ocultar. Ajusta el grosor del pincel arriba.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                Text("Sustitución de texto (OCR)", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    TextButton(
                        enabled = !loading && !saving && !ocrRunning && preview != null,
                        onClick = {
                            val bitmap = preview ?: return@TextButton
                            // ML Kit may still be reading its input after a newer preview
                            // replaces and recycles the displayed bitmap. Give OCR an
                            // independent snapshot whose lifetime belongs to this task.
                            val ocrBitmap = try {
                                bitmap.copy(Bitmap.Config.ARGB_8888, false)
                                    ?: error("No se pudo preparar la imagen para el reconocimiento.")
                            } catch (failure: Exception) {
                                error = failure.message ?: "No se pudo preparar la imagen para el reconocimiento."
                                return@TextButton
                            }
                            ocrRunning = true
                            selectedOcrRegion = null
                            // Enter the try/finally immediately so disposal cannot strand
                            // the snapshot before the coroutine gets its first dispatch.
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    val result = withContext(NonCancellable + Dispatchers.Default) {
                                        runCatching { detectOcrRegions(ocrBitmap) }
                                    }
                                    result.onSuccess { regions ->
                                        ocrRegions = regions
                                        if (regions.isEmpty()) error = "No se encontró texto reconocible en esta imagen."
                                    }.onFailure { error = it.message ?: "No se pudo detectar el texto." }
                                } finally {
                                    if (!ocrBitmap.isRecycled) ocrBitmap.recycle()
                                    ocrRunning = false
                                }
                            }
                        }
                    ) { Text(if (ocrRunning) "Analizando…" else "Detectar texto") }
                    TextButton(onClick = { ocrRegions = emptyList(); selectedOcrRegion = null }, enabled = !loading && !saving && ocrRegions.isNotEmpty()) { Text("Limpiar") }
                }
                if (ocrRegions.isNotEmpty()) {
                    Text("Selecciona una región para preparar su sustitución:", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        ocrRegions.forEachIndexed { index, region ->
                            FilterChip(
                                selected = selectedOcrRegion == region,
                                onClick = {
                                    selectedOcrRegion = region
                                    overlayText = region.text.take(160)
                                    overlayX = ((region.left + region.right) / 2f).coerceIn(0.05f, 0.95f)
                                    overlayY = ((region.top + region.bottom) / 2f).coerceIn(0.05f, 0.95f)
                                },
                                enabled = !loading && !saving,
                                label = { Text("${index + 1}. ${region.text.take(42)}", maxLines = 1) }
                            )
                        }
                    }
                }
                selectedOcrRegion?.let {
                    Text("La región se reconstruye con interpolación de los bordes; funciona mejor sobre fondos lisos o degradados. En texturas complejas puede requerir retoque manual.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { overlayText = "" }, enabled = !loading && !saving) { Text("Eliminar texto original sin reemplazo") }
                }
                OutlinedTextField(value = overlayText, onValueChange = { overlayText = it.take(160) }, modifier = Modifier.fillMaxWidth(), enabled = !loading && !saving, label = { Text("Texto nuevo o corregido") }, placeholder = { Text("Escribe el texto…") }, singleLine = false, maxLines = 3)
                EditorSlider("Tamaño del texto", overlayScale, 0.025f..0.16f, { overlayScale = it }, !loading && !saving, defaultValue = 0.075f)
                EditorSlider("Posición horizontal", overlayX, 0.05f..0.95f, { overlayX = it }, !loading && !saving, defaultValue = 0.5f)
                EditorSlider("Posición vertical", overlayY, 0.05f..0.95f, { overlayY = it }, !loading && !saving, defaultValue = 0.5f)
                Text("Color del texto", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    listOf(
                        android.graphics.Color.WHITE to "Blanco",
                        android.graphics.Color.BLACK to "Negro",
                        android.graphics.Color.YELLOW to "Amarillo",
                        android.graphics.Color.RED to "Rojo",
                        android.graphics.Color.CYAN to "Cian"
                    ).forEach { (color, label) ->
                        FilterChip(
                            selected = overlayColor == color,
                            onClick = { overlayColor = color },
                            enabled = !loading && !saving,
                            label = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("●", color = androidx.compose.ui.graphics.Color(color))
                                    Text(label)
                                }
                            }
                        )
                    }
                }
                Text("Guardar reemplaza la imagen actual conservando una copia original recuperable. Guardar copia crea otro archivo.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !loading && !saving && original != null,
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            runCatching {
                                val request = MediaStore.createWriteRequest(context.contentResolver, listOf(source))
                                writeAccessLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                            }.onFailure {
                                error = "Android no pudo solicitar permiso para modificar este archivo. El original permanece intacto; usa «Guardar copia»."
                            }
                        } else {
                            persistEditedOriginal()
                        }
                    }
                ) { Text(if (saving) "Guardando…" else "Guardar") }
                TextButton(
                    enabled = !loading && !saving && original != null,
                    onClick = {
                        val bitmap = original ?: return@TextButton
                        if (!activeSave.compareAndSet(false, true)) return@TextButton
                        activeBitmapTasks.incrementAndGet()
                        saving = true
                        error = null
                        scope.launch(NonCancellable) {
                            val result = try {
                                withContext(Dispatchers.IO) {
                                    bitmapRenderMutex.lock()
                                    try {
                                        runCatching { saveEditedCopy(context, bitmap, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, selectedOcrRegion) }
                                    } finally {
                                        bitmapRenderMutex.unlock()
                                    }
                                }
                            } finally {
                                activeSave.set(false)
                                releaseBitmapTask(bitmap)
                            }
                            if (!editorDisposed.get()) {
                                saving = false
                                result.onSuccess(onSaved).onFailure { error = it.message ?: "No se pudo guardar la copia." }
                            }
                        }
                    }
                ) { Text("Guardar copia") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancelar") } }
    )
}

@Composable
private fun EditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    enabled: Boolean,
    defaultValue: Float = range.start
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$label · ${String.format(Locale.getDefault(), "%.2f", value)}", style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
            if (kotlin.math.abs(value - defaultValue) > 0.0005f) {
                TextButton(
                    onClick = { onChange(defaultValue) },
                    enabled = enabled
                ) { Text("Restablecer") }
            }
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled)
    }
}


private suspend fun detectOcrRegions(bitmap: Bitmap): List<OcrTextRegion> =
    suspendCancellableCoroutine { continuation ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val closed = AtomicBoolean(false)
        val completed = AtomicBoolean(false)
        fun close() { if (closed.compareAndSet(false, true)) recognizer.close() }
        continuation.invokeOnCancellation { completed.set(true); close() }
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    if (completed.compareAndSet(false, true)) {
                        val regions = result.textBlocks
                            .flatMap { block -> block.lines }
                            .mapNotNull { line ->
                                val bounds = line.boundingBox ?: return@mapNotNull null
                                OcrTextRegion(
                                    line.text.trim(),
                                    (bounds.left.toFloat() / bitmap.width).coerceIn(0f, 1f),
                                    (bounds.top.toFloat() / bitmap.height).coerceIn(0f, 1f),
                                    (bounds.right.toFloat() / bitmap.width).coerceIn(0f, 1f),
                                    (bounds.bottom.toFloat() / bitmap.height).coerceIn(0f, 1f)
                                ).takeIf { it.text.isNotBlank() }
                            }
                            .sortedWith(compareBy<OcrTextRegion> { it.top }.thenBy { it.left })
                        continuation.resume(regions)
                    }
                    close()
                }
                .addOnFailureListener { failure ->
                    if (completed.compareAndSet(false, true)) continuation.resumeWith(Result.failure(failure))
                    close()
                }
        } catch (failure: Exception) {
            if (completed.compareAndSet(false, true)) continuation.resumeWith(Result.failure(failure))
            close()
        }
    }

/** Reconstructs an OCR line from edge samples using one scanline buffer to limit peak memory. */
private fun reconstructOcrBackground(bitmap: Bitmap, region: OcrTextRegion) {
    val margin = (minOf(bitmap.width, bitmap.height) * 0.0025f).toInt().coerceAtLeast(2)
    val left = ((region.left * bitmap.width).toInt() - margin).coerceIn(0, bitmap.width - 1)
    val top = ((region.top * bitmap.height).toInt() - margin).coerceIn(0, bitmap.height - 1)
    val right = ((region.right * bitmap.width).toInt() + margin).coerceIn(left + 1, bitmap.width)
    val bottom = ((region.bottom * bitmap.height).toInt() + margin).coerceIn(top + 1, bitmap.height)
    val width = right - left
    val height = bottom - top
    if (width < 2 || height < 2) return
    val sampleTopY = (top - 1).coerceAtLeast(0)
    val sampleBottomY = bottom.coerceAtMost(bitmap.height - 1)
    val sampleLeftX = (left - 1).coerceAtLeast(0)
    val sampleRightX = right.coerceAtMost(bitmap.width - 1)
    // Bulk-read the four boundary strips. Calling getPixel() inside the
    // nested width × height loop crosses the Bitmap/JNI boundary per pixel.
    val topColors = IntArray(width)
    val bottomColors = IntArray(width)
    val leftColors = IntArray(height)
    val rightColors = IntArray(height)
    bitmap.getPixels(topColors, 0, width, left, sampleTopY, width, 1)
    bitmap.getPixels(bottomColors, 0, width, left, sampleBottomY, width, 1)
    bitmap.getPixels(leftColors, 0, 1, sampleLeftX, top, 1, height)
    bitmap.getPixels(rightColors, 0, 1, sampleRightX, top, 1, height)
    val topLeft = topColors.first()
    val topRight = topColors.last()
    val bottomLeft = bottomColors.first()
    val bottomRight = bottomColors.last()
    val row = IntArray(width)
    for (y in 0 until height) {
        val ty = y.toFloat() / (height - 1).coerceAtLeast(1)
        for (x in 0 until width) {
            val tx = x.toFloat() / (width - 1).coerceAtLeast(1)
            row[x] = interpolateOcrBackgroundColor(
                top = topColors[x],
                bottom = bottomColors[x],
                left = leftColors[y],
                right = rightColors[y],
                topLeft = topLeft,
                topRight = topRight,
                bottomLeft = bottomLeft,
                bottomRight = bottomRight,
                x = tx,
                y = ty
            )
        }
        bitmap.setPixels(row, 0, width, left, top + y, width, 1)
    }
}

private fun cropToBounds(source: Bitmap, bounds: Rect?): Bitmap {
    if (bounds == null) return source
    val left = (bounds.left * source.width).toInt().coerceIn(0, source.width - 1)
    val top = (bounds.top * source.height).toInt().coerceIn(0, source.height - 1)
    val right = (bounds.right * source.width).toInt().coerceIn(left + 1, source.width)
    val bottom = (bounds.bottom * source.height).toInt().coerceIn(top + 1, source.height)
    if (left == 0 && top == 0 && right == source.width && bottom == source.height) return source
    return Bitmap.createBitmap(source, left, top, right - left, bottom - top)
}

private fun centerCrop(source: Bitmap, targetRatio: Float?): Bitmap {
    if (targetRatio == null || targetRatio <= 0f) return source
    val sourceRatio = source.width.toFloat() / source.height.toFloat()
    val cropWidth: Int
    val cropHeight: Int
    if (sourceRatio > targetRatio) {
        cropHeight = source.height
        cropWidth = (cropHeight * targetRatio).toInt().coerceIn(1, source.width)
    } else {
        cropWidth = source.width
        cropHeight = (cropWidth / targetRatio).toInt().coerceIn(1, source.height)
    }
    if (cropWidth == source.width && cropHeight == source.height) return source
    val left = (source.width - cropWidth) / 2
    val top = (source.height - cropHeight) / 2
    return Bitmap.createBitmap(source, left, top, cropWidth, cropHeight)
}

private fun renderEditedBitmap(
    source: Bitmap,
    rotation: Int,
    straighten: Float,
    cropRatio: Float?,
    cropBounds: Rect?,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    overlayText: String,
    overlayScale: Float,
    overlayX: Float,
    overlayY: Float,
    overlayColor: Int,
    strokes: List<EditorStroke>,
    effects: List<EditorEffectStroke>,
    cloneStrokes: List<EditorCloneStroke>,
    replacementRegion: OcrTextRegion?
): Bitmap {
    val bounded = cropToBounds(source, cropBounds)
    val cropped = try {
        centerCrop(bounded, cropRatio)
    } catch (failure: Throwable) {
        if (bounded !== source && !bounded.isRecycled) bounded.recycle()
        throw failure
    }
    if (bounded !== source && bounded !== cropped && !bounded.isRecycled) bounded.recycle()
    val matrix = Matrix().apply {
        postRotate(rotation.toFloat())
        postRotate(straighten)
    }
    val rotated = try {
        Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)
    } catch (failure: Throwable) {
        if (cropped !== source && !cropped.isRecycled) cropped.recycle()
        throw failure
    }
    // Keep aliased bitmaps alive: createBitmap may return its input for an identity transform.
    if (cropped !== source && cropped !== rotated && !cropped.isRecycled) cropped.recycle()
    val colorMatrix = ColorMatrix().apply {
        setSaturation(saturation)
        val scale = contrast
        val translate = 128f * (1f - scale) + brightness * 255f
        postConcat(ColorMatrix(floatArrayOf(
            scale, 0f, 0f, 0f, translate,
            0f, scale, 0f, 0f, translate,
            0f, 0f, scale, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )))
    }
    val output = try {
        Bitmap.createBitmap(rotated.width, rotated.height, Bitmap.Config.ARGB_8888)
    } catch (failure: Throwable) {
        if (rotated !== source && !rotated.isRecycled) rotated.recycle()
        throw failure
    }
    try {
        val canvas = Canvas(output)
        canvas.drawBitmap(rotated, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { colorFilter = ColorMatrixColorFilter(colorMatrix) })
        if (rotated !== source && !rotated.isRecycled) rotated.recycle()
        if (replacementRegion != null) reconstructOcrBackground(output, replacementRegion)
    effects.forEach { effect ->
        if (effect.points.isEmpty()) return@forEach
        val factor = if (effect.mode == "pixelate") 22 else 6
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = (effect.width * minOf(output.width, output.height)).coerceAtLeast(2f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        }
        val halfStroke = maskPaint.strokeWidth / 2f
        val bounds = android.graphics.RectF(
            (effect.points.minOf { it.first } * output.width - halfStroke).coerceAtLeast(0f),
            (effect.points.minOf { it.second } * output.height - halfStroke).coerceAtLeast(0f),
            (effect.points.maxOf { it.first } * output.width + halfStroke).coerceAtMost(output.width.toFloat()),
            (effect.points.maxOf { it.second } * output.height + halfStroke).coerceAtMost(output.height.toFloat())
        )
        val baseLeft = kotlin.math.floor(bounds.left).toInt()
        val baseTop = kotlin.math.floor(bounds.top).toInt()
        val baseRight = kotlin.math.ceil(bounds.right).toInt()
        val baseBottom = kotlin.math.ceil(bounds.bottom).toInt()
        // Blur needs surrounding pixels to avoid a visible seam at the crop
        // edge. Pixelation aligns to a stable image-space block grid.
        val patch = calculateEditorEffectPatchBounds(
            baseLeft, baseTop, baseRight, baseBottom,
            output.width, output.height, factor, effect.mode == "blur"
        )
        val left = patch.left
        val top = patch.top
        val right = patch.right
        val bottom = patch.bottom
        // Downsample only the padded, affected patch rather than the whole photo.
        val downsample = Matrix().apply { setScale(1f / factor, 1f / factor) }
        val small = Bitmap.createBitmap(
            output, left, top, right - left, bottom - top,
            downsample, effect.mode == "blur"
        )
        try {
            val maskPath = android.graphics.Path()
            effect.points.forEachIndexed { index, point ->
                val x = point.first * output.width
                val y = point.second * output.height
                if (index == 0) maskPath.moveTo(x, y) else maskPath.lineTo(x, y)
            }
            val layer = canvas.saveLayer(bounds, null)
            canvas.drawBitmap(
                small,
                null,
                android.graphics.Rect(left, top, right, bottom),
                Paint(if (effect.mode == "blur") Paint.FILTER_BITMAP_FLAG else 0)
            )
            if (effect.points.size == 1) {
                val point = effect.points.first()
                canvas.drawCircle(
                    point.first * output.width,
                    point.second * output.height,
                    halfStroke,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE
                        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                    }
                )
            } else {
                canvas.drawPath(maskPath, maskPaint)
            }
            canvas.restoreToCount(layer)
            maskPaint.xfermode = null
        } finally {
            if (!small.isRecycled) small.recycle()
        }
    }
    cloneStrokes.forEach { stroke ->
        val radius = (stroke.width * minOf(output.width, output.height) / 2f).coerceAtLeast(1f)
        val samples = buildCloneStampSamples(stroke.source.first, stroke.source.second, stroke.points, output.width, output.height, radius)
        if (samples.isNotEmpty()) {
            // Snapshot only the source patch touched by this stroke, not the full image.
            val margin = kotlin.math.ceil(radius).toInt()
            val sourceLeft = (samples.minOf { it.sourceX } - margin).coerceIn(0, output.width - 1)
            val sourceTop = (samples.minOf { it.sourceY } - margin).coerceIn(0, output.height - 1)
            val sourceRight = (samples.maxOf { it.sourceX } + margin + 1).coerceIn(sourceLeft + 1, output.width)
            val sourceBottom = (samples.maxOf { it.sourceY } + margin + 1).coerceIn(sourceTop + 1, output.height)
            val sourceSnapshot = Bitmap.createBitmap(output, sourceLeft, sourceTop, sourceRight - sourceLeft, sourceBottom - sourceTop)
            try {
                samples.forEach { sample ->
                    val targetX = sample.targetX.toFloat()
                    val targetY = sample.targetY.toFloat()
                    val bounds = android.graphics.RectF(targetX - radius, targetY - radius, targetX + radius, targetY + radius)
                    val layer = canvas.saveLayer(bounds, null)
                    canvas.drawBitmap(
                        sourceSnapshot,
                        (sample.targetX - sample.sourceX + sourceLeft).toFloat(),
                        (sample.targetY - sample.sourceY + sourceTop).toFloat(),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    )
                    val feather = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = android.graphics.RadialGradient(
                            targetX, targetY, radius,
                            intArrayOf(android.graphics.Color.WHITE, android.graphics.Color.WHITE, android.graphics.Color.TRANSPARENT),
                            floatArrayOf(0f, 0.78f, 1f),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
                    }
                    canvas.drawCircle(targetX, targetY, radius, feather)
                    feather.shader = null
                    feather.xfermode = null
                    canvas.restoreToCount(layer)
                }
            } finally { sourceSnapshot.recycle() }
        }
    }
    strokes.forEach { stroke ->
        val points = stroke.points
        val path = android.graphics.Path()
        points.forEachIndexed { index, point ->
            val x = point.first * output.width
            val y = point.second * output.height
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = stroke.color
            style = if (points.size == 1) Paint.Style.FILL else Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = stroke.width * minOf(output.width, output.height)
        }
        if (stroke.shape != "freehand" && points.size >= 2) {
            val a = points.first(); val b = points.last()
            val left = minOf(a.first, b.first) * output.width
            val top = minOf(a.second, b.second) * output.height
            val right = maxOf(a.first, b.first) * output.width
            val bottom = maxOf(a.second, b.second) * output.height
            when (stroke.shape) {
                "rectangle" -> canvas.drawRect(left, top, right, bottom, paint)
                "ellipse" -> canvas.drawOval(left, top, right, bottom, paint)
                "highlight" -> canvas.drawRect(left, top, right, bottom, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = stroke.color; alpha = 72; style = Paint.Style.FILL })
                "arrow" -> {
                    val sx = a.first * output.width; val sy = a.second * output.height
                    val ex = b.first * output.width; val ey = b.second * output.height
                    canvas.drawLine(sx, sy, ex, ey, paint)
                    val angle = kotlin.math.atan2(ey - sy, ex - sx)
                    val head = paint.strokeWidth * 4f
                    val pathHead = android.graphics.Path().apply {
                        moveTo(ex, ey)
                        lineTo(ex - head * kotlin.math.cos(angle - 0.5f), ey - head * kotlin.math.sin(angle - 0.5f))
                        moveTo(ex, ey)
                        lineTo(ex - head * kotlin.math.cos(angle + 0.5f), ey - head * kotlin.math.sin(angle + 0.5f))
                    }
                    canvas.drawPath(pathHead, paint)
                }
            }
        } else if (points.size == 1) {
            val point = points.first()
            canvas.drawCircle(point.first * output.width, point.second * output.height, paint.strokeWidth / 2f, paint)
        } else if (points.isNotEmpty()) canvas.drawPath(path, paint)
    }
    if (overlayText.isNotBlank()) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.WHITE
            textSize = (output.width.coerceAtMost(output.height) * overlayScale).coerceAtLeast(18f)
            this.color = overlayColor
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            setShadowLayer(textSize * 0.12f, 1f, 2f, android.graphics.Color.BLACK)
        }
        val lines = overlayText.split('\n').take(3).map { it.take(80) }
        var centerX = output.width * overlayX
        var centerY = output.height * overlayY
        replacementRegion?.let { region ->
            val left = region.left * output.width
            val top = region.top * output.height
            val right = region.right * output.width
            val bottom = region.bottom * output.height
            val maxWidth = ((right - left) * 0.92f).coerceAtLeast(8f)
            val maxHeight = ((bottom - top) * 0.90f).coerceAtLeast(8f)
            val measuredWidth = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
            val metrics = textPaint.fontMetrics
            val lineSpacing = textPaint.textSize * 1.12f
            val naturalHeight = (metrics.descent - metrics.ascent) +
                (lines.size - 1).coerceAtLeast(0) * lineSpacing
            val fittedScale = calculateTextFitScale(
                initialTextSize = textPaint.textSize,
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                measuredWidth = measuredWidth,
                fontHeight = metrics.descent - metrics.ascent,
                lineCount = lines.size
            )
            textPaint.textSize *= fittedScale
            centerX = (output.width * overlayX).coerceIn(left, right)
            centerY = (output.height * overlayY).coerceIn(top, bottom)
            val halfTextWidth = (lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f) / 2f
            centerX = if (right - left > halfTextWidth * 2f) {
                centerX.coerceIn(left + halfTextWidth, right - halfTextWidth)
            } else (left + right) / 2f
            val fittedMetrics = textPaint.fontMetrics
            val fittedLineHeight = textPaint.textSize * 1.12f
            val blockHeight = (fittedMetrics.descent - fittedMetrics.ascent) +
                (lines.size - 1).coerceAtLeast(0) * fittedLineHeight
            centerY = if (bottom - top > blockHeight) {
                centerY.coerceIn(top + blockHeight / 2f, bottom - blockHeight / 2f)
            } else (top + bottom) / 2f
        }
        val metrics = textPaint.fontMetrics
        val lineHeight = textPaint.textSize * 1.12f
        val blockHeight = (metrics.descent - metrics.ascent) +
            (lines.size - 1).coerceAtLeast(0) * lineHeight
        val firstBaseline = centerY - blockHeight / 2f - metrics.ascent
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, centerX, firstBaseline + index * lineHeight, textPaint)
        }
    }
        return output
    } catch (failure: Throwable) {
        // A failed render must not leave temporary full-resolution bitmaps allocated.
        if (!output.isRecycled) output.recycle()
        if (rotated !== source && !rotated.isRecycled) rotated.recycle()
        throw failure
    }
}

private fun saveEditedOverOriginal(
    context: Context,
    sourceUri: Uri,
    source: Bitmap,
    rotation: Int,
    straighten: Float,
    cropRatio: Float?,
    cropBounds: Rect?,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    overlayText: String,
    overlayScale: Float,
    overlayX: Float,
    overlayY: Float,
    overlayColor: Int,
    strokes: List<EditorStroke>,
    effects: List<EditorEffectStroke>,
    cloneStrokes: List<EditorCloneStroke>,
    replacementRegion: OcrTextRegion?
): Uri {
    val edited = renderEditedBitmap(source, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, replacementRegion)
    var overwriteMayHaveStarted = false
    try {
        // Preserve the exact source bytes before attempting any overwrite.
        OriginalImageBackupStore(context).createBackupIfAbsent(sourceUri)
        val mimeType = context.contentResolver.getType(sourceUri)?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        // Never write JPEG bytes into an unsupported container (for example
        // GIF, HEIC, AVIF or an unknown provider type). Keep the source intact
        // and let the user choose the always-JPEG "Guardar copia" path.
        val format = when (mimeType) {
            "image/jpeg", "image/jpg" -> Bitmap.CompressFormat.JPEG
            "image/png" -> Bitmap.CompressFormat.PNG
            "image/webp" -> Bitmap.CompressFormat.WEBP
            else -> error("Este formato no admite reemplazo seguro desde K-visor. El original permanece intacto; utiliza «Guardar copia».")
        }
        // Some providers truncate as soon as the stream is opened. From this point,
        // any failure must trigger restoration from the protected original backup.
        overwriteMayHaveStarted = true
        val output = context.contentResolver.openOutputStream(sourceUri, "wt")
            ?: error("Android no permitió modificar esta imagen. Usa «Guardar copia» si no permite la edición.")
        output.use { stream ->
            check(edited.compress(format, 95, stream)) { "No se pudo escribir la imagen modificada." }
            stream.flush()
        }
        return sourceUri
    } catch (failure: Throwable) {
        // A provider may fail after truncating the destination. Restore the
        // protected bytes immediately and retain the backup for manual recovery.
        if (overwriteMayHaveStarted) {
            runCatching {
                OriginalImageBackupStore(context).restoreBytesKeepingBackup(sourceUri)
            }.onFailure { rollbackFailure ->
                failure.addSuppressed(rollbackFailure)
            }
        }
        throw failure
    } finally {
        if (!edited.isRecycled) edited.recycle()
    }
}

private fun saveEditedCopy(
    context: Context,
    source: Bitmap,
    rotation: Int,
    straighten: Float,
    cropRatio: Float?,
    cropBounds: Rect?,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    overlayText: String,
    overlayScale: Float,
    overlayX: Float,
    overlayY: Float,
    overlayColor: Int,
    strokes: List<EditorStroke>,
    effects: List<EditorEffectStroke>,
    cloneStrokes: List<EditorCloneStroke>,
    replacementRegion: OcrTextRegion?
): Uri {
    val edited = renderEditedBitmap(source, rotation, straighten, cropRatio, cropBounds, brightness, contrast, saturation, overlayText, overlayScale, overlayX, overlayY, overlayColor, strokes, effects, cloneStrokes, replacementRegion)
    val name = "K-visor_edit_${System.currentTimeMillis()}.jpg"
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/K-visor")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("No se pudo crear el archivo de destino.")
            try {
                val written = context.contentResolver.openOutputStream(uri)?.use { output ->
                    edited.compress(Bitmap.CompressFormat.JPEG, 95, output)
                } ?: false
                check(written) { "No se pudo escribir la imagen editada." }
                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                val published = context.contentResolver.update(uri, ready, null, null)
                check(published > 0) { "No se pudo publicar la imagen editada en la galería." }
                return uri
            } catch (failure: Throwable) {
                context.contentResolver.delete(uri, null, null)
                throw failure
            }
        }
        val saved = MediaStore.Images.Media.insertImage(context.contentResolver, edited, name, "Editada con K-visor")
        return Uri.parse(saved ?: error("No se pudo guardar la imagen editada."))
    } finally {
        if (!edited.isRecycled) edited.recycle()
    }
}
