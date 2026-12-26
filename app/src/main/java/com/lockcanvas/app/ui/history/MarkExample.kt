package com.lockcanvas.app.ui.history

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lockcanvas.app.notifications.*
import com.lockcanvas.app.wallpaper.LockCanvasWallpaperService

internal enum class MarkSurface { LOCK, SHARED, OTHER, UNAVAILABLE, UNKNOWN }

internal fun markSurface(context: Context): MarkSurface {
    if (Build.VERSION.SDK_INT < 34) return MarkSurface.UNAVAILABLE
    return runCatching {
        val manager = WallpaperManager.getInstance(context)
        val own = ComponentName(context, LockCanvasWallpaperService::class.java)
        val home = manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)?.component
        val lock = manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component
        when {
            home == own && (lock == own || manager.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0) -> MarkSurface.SHARED
            lock == own -> MarkSurface.LOCK
            else -> MarkSurface.OTHER
        }
    }.getOrDefault(MarkSurface.UNKNOWN)
}

internal fun markNotice(surface: MarkSurface, state: CaptureState, enabled: Boolean, now: Long): String = when {
    surface == MarkSurface.UNAVAILABLE -> "Android 14以降で使えます。"
    surface == MarkSurface.SHARED -> "ホームと兼用のため表示しません。"
    surface == MarkSurface.UNKNOWN -> "壁紙の適用先を確認できないため表示しません。"
    surface == MarkSurface.OTHER -> "LockCanvasをロック画面だけに設定すると使えます。"
    !enabled -> "目印はオフです。"
    state.failed -> "記録の保存を確認できないため表示しません。"
    !state.access -> "通知へのアクセスがないため表示しません。"
    LaterMark.deadline(state) <= now -> "保留がないため表示しません。"
    else -> "ロック中だけ表示します。最後の保留がなくなると消えます。"
}

@Composable
internal fun MarkExample(state: CaptureState, enabled: Boolean) {
    val context = LocalContext.current
    val surface = remember(context, state.revision) { markSurface(context) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Canvas(Modifier.width(54.dp).height(100.dp)) {
            drawRoundRect(Color(0xff344156), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()))
            val point = Offset(size.width / 2, size.height * .87f)
            drawCircle(Color.Black.copy(alpha = .6f), 4.dp.toPx(), point)
            drawCircle(Color.White, 2.dp.toPx(), point)
        }
        Column(Modifier.weight(1f)) {
            Text("目印の見本（拡大）", style = MaterialTheme.typography.labelLarge)
            Text(markNotice(surface, state, enabled, System.currentTimeMillis()), style = MaterialTheme.typography.bodyMedium)
            Text("周囲にも保留の有無が伝わります。件数や内容は表示しません。", style = MaterialTheme.typography.bodySmall)
        }
    }
}
