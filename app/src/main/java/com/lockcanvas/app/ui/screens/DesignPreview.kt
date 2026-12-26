package com.lockcanvas.app.ui.screens

import android.graphics.Point
import android.os.Build
import android.view.WindowManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.window.DialogWindowProvider
import com.lockcanvas.app.model.TextElement

internal data class PortraitViewport(val width: Int, val height: Int) {
    val aspect get() = width.toFloat() / height
}

/** A thumbnail, the inspection canvas and full-screen view must all crop the
 * photograph to the same portrait display, also in landscape and split-screen. */
@Composable
@Suppress("DEPRECATION")
internal fun portraitViewport(): PortraitViewport {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) {
        val wm = context.getSystemService(WindowManager::class.java)
        val size = if (Build.VERSION.SDK_INT >= 30 && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            Point(bounds.width(), bounds.height())
        } else {
            val metrics = context.resources.displayMetrics
            Point(metrics.widthPixels, metrics.heightPixels).also { wm?.defaultDisplay?.getRealSize(it) }
        }
        PortraitViewport(minOf(size.x, size.y).coerceAtLeast(1), maxOf(size.x, size.y).coerceAtLeast(1))
    }
}

/**
 * Compose 1.7 uses the entire display height when the platform width is disabled.
 * On API 35 the dialog can be shorter than that by both system bars, so a control
 * scrolled to its bottom edge can still be outside the window. Match the actual
 * window and let the platform pass its constraints to the scroll container.
 */
@Composable
internal fun WallpaperDialog(
    onClose: () -> Unit,
    fullScreen: Boolean = true,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(decorFitsSystemWindows = !fullScreen)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window, fullScreen) {
            window?.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                if (fullScreen) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
            )
        }
        content()
    }
}

@Composable
internal fun PreviewZoom(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    focus: TextElement? = null,
    draw: DrawScope.() -> Unit,
) {
    var zoom by remember { mutableFloatStateOf(if (focus == null) 1f else 3f) }
    var center by remember { mutableStateOf(Offset(focus?.xFraction ?: .5f, focus?.yFraction ?: .5f)) }
    WallpaperDialog(onClose) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).clipToBounds(),
            contentAlignment = Alignment.Center) {
            // Match the actual portrait viewport. Preserve portrait composition in landscape.
            val viewport = Modifier.aspectRatio(portraitViewport().aspect)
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
                Row(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    TextButton(
                        onClick = { zoom = 1f; center = Offset(.5f, .5f) },
                        modifier = Modifier.weight(1f),
                    ) { Text("全体") }
                    TextButton(
                        onClick = { zoom = (zoom + 1f).coerceAtMost(6f) },
                        enabled = zoom < 6f, modifier = Modifier.weight(1f),
                    ) { Text("拡大＋") }
                    TextButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("閉じる") }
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
        Modifier.height(height).aspectRatio(portraitViewport().aspect).clipToBounds()
            .clickable(onClickLabel = "プレビューを拡大") { expanded = true },
        onDraw = draw,
    )
    if (expanded) PreviewZoom({ expanded = false }, focus = focus, draw = draw)
}
