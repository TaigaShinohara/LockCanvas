package com.lockcanvas.app.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

internal object CanvasImageStore {
    // Tall enough to fill a 1080x2400 lock screen without upscaling.
    private const val MAX_SIDE = 2400

    fun importImage(context: Context, source: Uri): String? {
        val resolver = context.contentResolver
        val directory = File(context.filesDir, "canvas_images")
        val name = "img_${UUID.randomUUID()}"
        val temporary = File(directory, "$name.tmp")
        val target = File(directory, "$name.webp")
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            val options = BitmapFactory.Options().apply {
                while (maxSide / (inSampleSize.coerceAtLeast(1) * 2) >= MAX_SIDE) {
                    inSampleSize = inSampleSize.coerceAtLeast(1) * 2
                }
            }
            val decoded = resolver.openInputStream(source)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null
            val oriented = applyExifOrientation(resolver, source, decoded)
            val orientedSide = maxOf(oriented.width, oriented.height)
            val scaled = if (orientedSide > MAX_SIDE) {
                val ratio = MAX_SIDE.toFloat() / orientedSide
                Bitmap.createScaledBitmap(
                    oriented,
                    (oriented.width * ratio).roundToInt().coerceAtLeast(1),
                    (oriented.height * ratio).roundToInt().coerceAtLeast(1),
                    true,
                )
            } else {
                oriented
            }
            try {
                directory.mkdirs()
                val encoded = temporary.outputStream().use { scaled.compress(webpFormat(), 88, it) }
                if (encoded && temporary.renameTo(target)) Uri.fromFile(target).toString() else null
            } finally {
                if (scaled !== oriented) scaled.recycle()
                oriented.recycle()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } finally {
            temporary.delete()
        }
    }

    /** Stores image bytes from a design file. Anything that is not a readable image is refused. */
    fun importBytes(context: Context, bytes: ByteArray): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || maxOf(bounds.outWidth, bounds.outHeight) > 8000) {
            return null
        }
        val directory = File(context.filesDir, "canvas_images")
        val target = File(directory, "img_${UUID.randomUUID()}.webp")
        return try {
            directory.mkdirs()
            target.writeBytes(bytes)
            Uri.fromFile(target).toString()
        } catch (_: IOException) {
            target.delete()
            null
        }
    }

    fun readBytes(uriString: String): ByteArray? {
        val uri = Uri.parse(uriString)
        if (uri.scheme != "file") return null
        val file = File(uri.path ?: return null)
        return try {
            if (file.isFile && file.length() in 1..DesignBundle.MAX_IMAGE_BYTES) file.readBytes() else null
        } catch (_: IOException) {
            null
        }
    }

    /** A photo kept in app storage that is no longer there, e.g. after restoring a backup. */
    fun isMissing(uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        if (uri.scheme != "file") return false
        val path = uri.path ?: return true
        return !File(path).exists()
    }

    fun missingImageCount(design: com.lockcanvas.app.model.CanvasDesign): Int =
        design.elements.count {
            it is com.lockcanvas.app.model.ImageElement && it.uriString.isNotBlank() && isMissing(it.uriString)
        }

    fun removeUnreferenced(context: Context, references: Set<String>) {
        val directory = File(context.filesDir, "canvas_images")
        directory.listFiles()?.filter { file ->
            file.isFile && file.name.startsWith("img_") && Uri.fromFile(file).toString() !in references
        }?.forEach { it.delete() }
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    fun applyExifOrientation(
        resolver: ContentResolver,
        uri: Uri,
        source: Bitmap,
    ): Bitmap {
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return source
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
            if (rotated != source) source.recycle()
            rotated
        }.getOrElse { source }
    }

}
