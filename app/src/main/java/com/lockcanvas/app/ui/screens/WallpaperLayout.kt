package com.lockcanvas.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Keep the artwork visible even when controls need more height in a short window. */
@Composable
internal fun WallpaperLayout(
    modifier: Modifier,
    controlsMaxFraction: Float = .76f,
    artwork: @Composable BoxScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight && maxWidth >= 440.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(0.35f).fillMaxHeight(), Alignment.Center, content = artwork)
                Column(Modifier.weight(0.65f).verticalScroll(rememberScrollState()), content = controls)
            }
        } else {
            Column {
                Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center, content = artwork)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = this@BoxWithConstraints.maxHeight * controlsMaxFraction)
                        .verticalScroll(rememberScrollState()),
                    content = controls,
                )
            }
        }
    }
}
