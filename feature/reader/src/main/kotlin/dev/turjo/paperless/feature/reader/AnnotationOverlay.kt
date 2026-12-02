package dev.turjo.paperless.feature.reader

import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import dev.turjo.paperless.core.designsystem.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import dev.turjo.paperless.core.designsystem.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import dev.turjo.paperless.core.model.Annotation
import dev.turjo.paperless.core.model.AnnotationType
import dev.turjo.paperless.core.model.PdfKey

private val swatches = listOf(
    "Black" to 0xFF252525.toInt(), "Blue" to 0xFF215DC8.toInt(), "Red" to 0xFFCE3030.toInt(),
    "Yellow" to 0xFFFFD524.toInt(), "Green" to 0xFF278D49.toInt(), "Purple" to 0xFF813EB7.toInt(),
)

/**
 * Annotation tools as a slim rail floating at the screen edge, like the markup tools in other PDF apps. It sits on a
 * solid surface so it stays legible over any page and folds down to a single handle. Drag the handle to move the
 * rail up and down, or to the other edge; the options panel moves with it. Undo, Redo and Done live in the app bar.
 * Fills its parent; only the rail itself takes touches.
 */
@Composable
internal fun AnnotationRail(
    layer: AnnotationLayer,
    update: ((AnnotationLayer) -> AnnotationLayer) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (layer.signaturePicker != null) {
        SignaturePicker(
            onDismiss = { update { it.copy(signaturePicker = null) } },
            openPadWhenEmpty = layer.signaturePicker == SignaturePickerMode.DRAW_IF_EMPTY,
            onPick = { signature ->
                update { it.copy(pendingSignature = signature, signaturePicker = null) }
            },
        )
    }
    var collapsed by rememberSaveable { mutableStateOf(false) }
    var onLeft by rememberSaveable { mutableStateOf(false) }
    var verticalShift by rememberSaveable { mutableFloatStateOf(0f) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var railSize by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val sideMargin = with(density) { 8.dp.toPx() }
    // The rail may only travel inside the free area, so no part of it can leave the screen.
    val limitY by rememberUpdatedState(((area.height - railSize.height) / 2f).coerceAtLeast(0f))
    val limitX by rememberUpdatedState((area.width - railSize.width - 2 * sideMargin).coerceAtLeast(0f))
    val areaWidth by rememberUpdatedState(area.width.toFloat())
    val usesInk = layer.tool.type != null && layer.tool != AnnotationTool.NOTE
    val showOptions = !collapsed && (usesInk || layer.tool == AnnotationTool.SIGNATURE)
    Box(modifier.onSizeChanged { area = it }) {
        Row(
            Modifier.align(if (onLeft) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 8.dp)
                .onSizeChanged { railSize = it }
                .offset { IntOffset(dragX.roundToInt(), verticalShift.coerceIn(-limitY, limitY).roundToInt()) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val panel: @Composable () -> Unit = {
                if (showOptions) {
                    if (layer.tool == AnnotationTool.SIGNATURE) {
                        SignatureOptions(layer, update)
                    } else {
                        ToolOptions(layer, update)
                    }
                }
            }
            if (!onLeft) {
                panel()
                if (showOptions) Spacer(Modifier.width(8.dp))
            }
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 10.dp,
            ) {
                Column(
                    Modifier
                        // As wide as the longest label, so large text sizes widen the rail instead of cutting words.
                        .width(IntrinsicSize.Max)
                        .heightIn(max = with(density) { area.height.toDp() }.coerceAtLeast(120.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    RailButton(
                        label = stringResource(if (collapsed) R.string.annotate_tools else R.string.annotate_hide),
                        selected = false,
                        onClick = { collapsed = !collapsed },
                        extra = Modifier.pointerInput(onLeft) {
                            detectDragGestures(
                                onDrag = { change, drag ->
                                    change.consume()
                                    // Sideways travel stays between the two edges.
                                    dragX = if (onLeft) (dragX + drag.x).coerceIn(0f, limitX)
                                    else (dragX + drag.x).coerceIn(-limitX, 0f)
                                    verticalShift = (verticalShift + drag.y).coerceIn(-limitY, limitY)
                                },
                                onDragEnd = {
                                    // Past a quarter of the screen toward the other edge, the rail moves over to it.
                                    if (!onLeft && dragX < -areaWidth / 4) onLeft = true
                                    else if (onLeft && dragX > areaWidth / 4) onLeft = false
                                    dragX = 0f
                                },
                                onDragCancel = { dragX = 0f },
                            )
                        },
                    ) { Text(if (collapsed) (if (onLeft) "›" else "‹") else "⠿", style = MaterialTheme.typography.titleLarge) }
                    if (!collapsed) {
                        for (tool in railTools) {
                            val selected = layer.tool == tool
                            RailButton(label = tool.railLabel(), selected = selected, onClick = {
                                update {
                                    it.copy(
                                        tool = tool,
                                        pendingSignature = null,
                                        signaturePicker = if (tool == AnnotationTool.SIGNATURE) SignaturePickerMode.DRAW_IF_EMPTY else null,
                                    )
                                }
                            }) { ToolGlyph(tool) }
                        }
                    }
                }
            }
            if (onLeft) {
                if (showOptions) Spacer(Modifier.width(8.dp))
                panel()
            }
        }
    }
}

/** The signature in hand, with a way to swap it. A default signature is placed as soon as Sign is chosen. */
@Composable
private fun SignatureOptions(layer: AnnotationLayer, update: ((AnnotationLayer) -> AnnotationLayer) -> Unit) {
    val store = rememberSignatureStore()
    val pending = layer.pendingSignature
    val image by produceState<android.graphics.Bitmap?>(null, pending?.id) {
        value = pending?.let { readerResult { store.bitmap(it.id) } }
    }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
    ) {
        Column(Modifier.padding(10.dp).width(112.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val bitmap = image
            if (bitmap != null) {
                androidx.compose.foundation.Image(
                    bitmap.asImageBitmap(), stringResource(R.string.annotate_sign),
                    Modifier.fillMaxWidth().height(44.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(4.dp),
                )
            }
            TextButton({ update { it.copy(signaturePicker = SignaturePickerMode.PICK) } }) {
                Text(stringResource(R.string.annotate_change_signature))
            }
        }
    }
}

private val railTools = listOf(
    AnnotationTool.SIGNATURE, AnnotationTool.PEN, AnnotationTool.HIGHLIGHTER, AnnotationTool.UNDERLINE,
    AnnotationTool.STRIKE, AnnotationTool.NOTE, AnnotationTool.ERASER, AnnotationTool.MOVE,
)

@Composable
private fun AnnotationTool.railLabel(): String = when (this) {
    AnnotationTool.SIGNATURE -> stringResource(R.string.annotate_sign)
    AnnotationTool.PEN -> "Pen"
    AnnotationTool.HIGHLIGHTER -> "Highlight"
    AnnotationTool.UNDERLINE -> "Underline"
    AnnotationTool.STRIKE -> "Strike"
    AnnotationTool.NOTE -> "Note"
    AnnotationTool.ERASER -> "Eraser"
    AnnotationTool.MOVE -> "Scroll"
}

@Composable
private fun RailButton(
    label: String, selected: Boolean, onClick: () -> Unit, extra: Modifier = Modifier, glyph: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().widthIn(min = 60.dp).heightIn(min = 52.dp)
            .then(extra)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = label }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides
                    if (selected) colors.onSecondaryContainer else colors.onSurface,
            ) { glyph() }
        }
        Text(
            label, style = MaterialTheme.typography.labelSmall, maxLines = 1,
            color = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun ToolGlyph(tool: AnnotationTool) {
    val style = MaterialTheme.typography.titleMedium
    when (tool) {
        AnnotationTool.SIGNATURE -> Icon(painterResource(R.drawable.ic_annot_sign), null, Modifier.size(22.dp))
        AnnotationTool.PEN -> Icon(painterResource(R.drawable.ic_annot_pen), null, Modifier.size(22.dp))
        AnnotationTool.HIGHLIGHTER -> Box(Modifier.size(width = 22.dp, height = 11.dp)
            .background(Color(0xFFFFD524), RoundedCornerShape(3.dp)))
        AnnotationTool.UNDERLINE -> Text("U", style = style, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
        AnnotationTool.STRIKE -> Text("S", style = style, textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
        AnnotationTool.NOTE -> Text("T", style = style)
        AnnotationTool.ERASER -> Box(Modifier.size(width = 20.dp, height = 12.dp)
            .border(2.dp, androidx.compose.material3.LocalContentColor.current, RoundedCornerShape(3.dp)))
        AnnotationTool.MOVE -> Text("✥", style = style)
    }
}

/** Colour and thickness, in a small panel beside the rail, only while the chosen tool uses them. */
@Composable
private fun ToolOptions(layer: AnnotationLayer, update: ((AnnotationLayer) -> AnnotationLayer) -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in swatches.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, value) in row) {
                        Surface(
                            Modifier.size(36.dp)
                                .semantics { contentDescription = name; selected = layer.color == value }
                                .clickable(role = Role.Button) { update { it.copy(color = value) } },
                            shape = CircleShape,
                            color = Color(value),
                            border = if (layer.color == value) androidx.compose.foundation.BorderStroke(
                                3.dp, MaterialTheme.colorScheme.onSurface,
                            ) else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            content = {},
                        )
                    }
                }
            }
            for ((label, width) in listOf("Thin" to 1.5f, "Medium" to 3f, "Thick" to 6f)) {
                val chosen = layer.width == width
                Box(
                    Modifier.width(80.dp).heightIn(min = 36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable(role = Role.Button) { update { it.copy(width = width) } }
                        .semantics { contentDescription = label; selected = chosen },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.width(52.dp).height((width + 1f).dp)
                        .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}

/**
 * A short instruction for the chosen tool, shown above the bottom bar for a few seconds and gone after that.
 * It comes back when you pick another tool or the signature in hand changes.
 */
@Composable
internal fun AnnotationHint(layer: AnnotationLayer, modifier: Modifier = Modifier) {
    val hint = when (layer.tool) {
        AnnotationTool.SIGNATURE ->
            if (layer.pendingSignature == null) R.string.signature_edit_hint else R.string.signature_place_hint
        AnnotationTool.ERASER -> R.string.annotate_hint_eraser
        AnnotationTool.NOTE -> R.string.annotate_hint_note
        AnnotationTool.MOVE -> R.string.annotate_hint_move
        else -> null
    }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(hint) {
        visible = true
        kotlinx.coroutines.delay(HINT_MILLIS)
        visible = false
    }
    if (hint == null || !visible) return
    Surface(
        modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        shadowElevation = 6.dp,
    ) {
        Text(stringResource(hint), Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

private const val HINT_MILLIS = 4000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AnnotationSavePrompt(prompt: AnnotationPrompt, layer: AnnotationLayer, viewModel: ReaderViewModel) {
    val dismiss = viewModel::dismissAnnotationPrompt
    val save = { viewModel.saveAnnotations(prompt, flatten = true) }
    val discard = { viewModel.discardAnnotations(prompt) }
    if (prompt.closing) {
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("Save unsaved annotations?") },
            confirmButton = { TextButton(save, enabled = !layer.saving) { Text("Save copy") } },
            dismissButton = {
                Row {
                    TextButton(dismiss, enabled = !layer.saving) { Text("Cancel") }
                    TextButton(discard, enabled = !layer.saving) { Text("Discard") }
                }
            },
        )
    } else {
        ModalBottomSheet(onDismissRequest = dismiss) {
            TextButton(save, enabled = !layer.saving) { Text("Save as new PDF (flattened)") }
            TextButton({ viewModel.saveAnnotations(prompt, flatten = false) }, enabled = !layer.saving) {
                Text("Keep as editable layer")
            }
            TextButton(discard, enabled = !layer.saving) { Text("Discard") }
        }
    }
}

internal typealias AnnotationGesture = (Int, AnnotationTool, Int, Float, List<PointF>, String?) -> Unit

@Composable
internal fun AnnotationOverlay(
    page: Int,
    transform: PageTransform,
    layer: AnnotationLayer,
    onGesture: AnnotationGesture?,
    night: Boolean,
) {
    val mapping by rememberUpdatedState(transform)
    val commit by rememberUpdatedState(onGesture)
    val active = layer.editing && !layer.saving && onGesture != null && layer.tool != AnnotationTool.MOVE && layer.tool != AnnotationTool.SIGNATURE
    val tool = layer.tool
    val color = layer.color
    val width = if (tool == AnnotationTool.HIGHLIGHTER) layer.width * 4 else layer.width
    var preview by remember(page, tool, color, width, active) { mutableStateOf<List<PointF>>(emptyList()) }
    val pageMarks = remember(layer.marks, page) { layer.marks.filter { it.page == page } }
    var noteAnchor by remember(page, tool, active) { mutableStateOf<PointF?>(null) }
    val gestures = if (active) Modifier.pointerInput(page, tool, color, width) {
        awaitEachGesture {
            fun toPage(position: Offset): PointF {
                val (x, y) = mapping.unmap(position.x, position.y)
                return PointF(x, y)
            }

            val down = awaitFirstDown()
            val points = mutableListOf(toPage(down.position))
            down.consume()
            if (tool == AnnotationTool.PEN || tool == AnnotationTool.HIGHLIGHTER) preview = points.toList()
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                    val point = toPage(change.position)
                    if (point != points.last()) points += point
                    change.consume()
                    if (!change.pressed) {
                        if (tool == AnnotationTool.NOTE) noteAnchor = points.first()
                        else commit?.invoke(page, tool, color, width, points.toList(), null)
                        break
                    }
                    if (tool == AnnotationTool.PEN || tool == AnnotationTool.HIGHLIGHTER) preview = points.toList()
                }
            } finally {
                preview = emptyList()
            }
        }
    } else Modifier

    Canvas(Modifier.fillMaxSize().then(gestures)) {
        pageMarks.filterNot { it.type == AnnotationType.SIGNATURE }.forEach { drawAnnotation(it, transform, night) }
        if (preview.isNotEmpty()) {
            drawAnnotation(Annotation("", PdfKey(""), page, checkNotNull(tool.type), color, width, preview), transform, night)
        }
    }
    noteAnchor?.let { point ->
        var note by remember(point) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { noteAnchor = null },
            title = { Text("Text note") },
            text = { OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note") }) },
            confirmButton = {
                TextButton({
                    commit?.invoke(page, tool, color, width, listOf(point), note.trim())
                    noteAnchor = null
                }, enabled = note.isNotBlank()) { Text("Add note") }
            },
            dismissButton = { TextButton({ noteAnchor = null }) { Text("Cancel") } },
        )
    }

}

private fun DrawScope.drawAnnotation(mark: Annotation, transform: PageTransform, night: Boolean) {
    fun point(x: Float, y: Float) = Offset(transform.mapX(x), transform.mapY(y))
    val color = Color(mark.color).let { if (mark.type == AnnotationType.HIGHLIGHT) it.copy(alpha = 0.35f) else it }
    // Dark marks need a light edge against inverted paper to retain their original color.
    val edge = if (night && color.luminance() < 0.12f) 1.dp.toPx() else 0f
    val edgeColor = Color.White.copy(alpha = 0.75f)
    val width = transform.mapX(mark.width) - transform.mapX(0f)
    for (rect in mark.rects) {
        val bounds = transform.map(rect)
        if (mark.type == AnnotationType.HIGHLIGHT) {
            val topLeft = Offset(bounds.left, bounds.top)
            val size = Size(bounds.right - bounds.left, bounds.bottom - bounds.top)
            drawRect(color, topLeft, size)
            if (edge > 0f) drawRect(edgeColor, topLeft, size, style = Stroke(edge))
        } else {
            val y = if (mark.type == AnnotationType.UNDERLINE) bounds.bottom else (bounds.top + bounds.bottom) / 2
            val start = Offset(bounds.left, y)
            val end = Offset(bounds.right, y)
            if (edge > 0f) drawLine(edgeColor, start, end, width + 2 * edge, StrokeCap.Round)
            drawLine(color, start, end, width, StrokeCap.Round)
        }
    }
    val first = mark.points.firstOrNull() ?: return
    val start = point(first.x, first.y)
    if (mark.type == AnnotationType.NOTE) {
        val end = point(first.x + 9, first.y + 9)
        val size = Size(end.x - start.x, end.y - start.y)
        drawRect(color, start, size)
        if (edge > 0f) drawRect(edgeColor, start, size, style = Stroke(edge))
        for (line in listOf(3f, 6f)) {
            drawLine(Color.White, point(first.x + 2, first.y + line), point(first.x + 7, first.y + line), width / mark.width)
        }
    } else if (mark.points.size == 1) {
        if (edge > 0f) drawCircle(edgeColor, width / 2 + edge, start)
        drawCircle(color, width / 2, start)
    } else {
        val path = Path().apply {
            moveTo(start.x, start.y)
            for ((a, b) in mark.points.zipWithNext()) {
                val control = point(a.x, a.y)
                val middle = point((a.x + b.x) / 2, (a.y + b.y) / 2)
                quadraticTo(control.x, control.y, middle.x, middle.y)
            }
            val last = mark.points.last()
            val end = point(last.x, last.y)
            lineTo(end.x, end.y)
        }
        val stroke = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (edge > 0f) {
            drawPath(path, edgeColor, style = Stroke(width + 2 * edge, cap = stroke.cap, join = stroke.join))
        }
        drawPath(path, color, style = stroke)
    }
}
