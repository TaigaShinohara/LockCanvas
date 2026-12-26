package com.lockcanvas.app.ui.screens

import com.lockcanvas.app.engine.PixelLockLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lockcanvas.app.model.TextElement

@Composable
internal fun PreviewZoom(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    focus: TextElement? = null,
    draw: DrawScope.() -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(if (focus == null) 1f else 3f) }
    var center by remember { mutableStateOf(Offset(focus?.xFraction ?: .5f, focus?.yFraction ?: .5f)) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).clipToBounds(),
            contentAlignment = Alignment.Center) {
            // Match the actual portrait viewport. Preserve portrait composition in landscape.
            val viewport = if (maxHeight > maxWidth) Modifier.fillMaxSize()
                else Modifier.aspectRatio(PixelLockLayout.previewAspect)
            Canvas(
                viewport
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = (.5f - center.x) * size.width * zoom
                        translationY = (.5f - center.y) * size.height * zoom
                        clip = true
                    }
                    .then(modifier)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, scale, _ ->
                            zoom = (zoom * scale).coerceIn(1f, 6f)
                            val edge = .5f / zoom
                            center = Offset(
                                (center.x - pan.x / size.width / zoom).coerceIn(edge, 1f - edge),
                                (center.y - pan.y / size.height / zoom).coerceIn(edge, 1f - edge),
                            )
                        }
                    },
                onDraw = draw,
            )
            Surface(
                modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 8.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
            ) {
                Row {
                    TextButton(onClick = { zoom = 1f; center = Offset(.5f, .5f) }) { Text("全体") }
                    TextButton(onClick = { zoom = (zoom + 1f).coerceAtMost(6f) }, enabled = zoom < 6f) { Text("拡大＋") }
                    TextButton(onClick = onClose) { Text("閉じる") }
                }
            }
        }
    }
}

@Composable
internal fun DesignThumbnail(
    height: androidx.compose.ui.unit.Dp,
    focus: TextElement? = null,
    draw: DrawScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Canvas(
        Modifier.height(height).aspectRatio(PixelLockLayout.previewAspect).clipToBounds()
            .clickable(onClickLabel = "プレビューを拡大") { expanded = true },
        onDraw = draw,
    )
    if (expanded) PreviewZoom({ expanded = false }, focus = focus, draw = draw)
}
