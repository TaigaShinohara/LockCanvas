package com.lockcanvas.app.data

import com.lockcanvas.app.model.CanvasDesign
import com.lockcanvas.app.model.ImageElement
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 * One design in a single shareable file. Photos travel inside it, so the file
 * still works after a phone change, when the app-private image files are gone.
 */
@Serializable
internal data class DesignBundle(
    val format: String = FORMAT,
    val version: Int = VERSION,
    val design: CanvasDesign,
    /** Original image URI of the design -> Base64 of the image file. */
    val images: Map<String, String> = emptyMap(),
) {
    sealed interface Decoded {
        class Ok(val design: CanvasDesign, val images: Map<String, ByteArray>) : Decoded
        /** Not one of our files, or damaged. */
        data object Invalid : Decoded
        /** Written by a newer version of the app. */
        data object TooNew : Decoded
    }

    companion object {
        const val FORMAT = "lockcanvas-design"
        const val VERSION = 1
        const val MAX_FILE_CHARS = 48_000_000
        const val MAX_IMAGE_BYTES = 8_000_000
        const val MAX_IMAGES = 30

        fun encode(design: CanvasDesign, requireAll: Boolean = false, readImage: (String) -> ByteArray?): String {
            val references = design.elements.filterIsInstance<ImageElement>()
                .map { it.uriString }.filter { it.isNotBlank() }.distinct()
            val images = references.take(MAX_IMAGES).mapNotNull { uri ->
                val bytes = readImage(uri)?.takeIf { it.size in 1..MAX_IMAGE_BYTES } ?: return@mapNotNull null
                uri to Base64.getEncoder().encodeToString(bytes)
            }.toMap()
            if (requireAll) require(images.size == references.size)
            return LockCanvasJson.encodeToString(DesignBundle(design = design, images = images)).also {
                if (requireAll) require(it.toByteArray(Charsets.UTF_8).size <= MAX_FILE_CHARS)
            }
        }

        fun decode(raw: String): Decoded {
            if (raw.length > MAX_FILE_CHARS) return Decoded.Invalid
            return try {
                val root = LockCanvasJson.parseToJsonElement(raw) as? JsonObject ?: return Decoded.Invalid
                if (root["format"]?.jsonPrimitive?.content != FORMAT) return Decoded.Invalid
                if ((root["version"]?.jsonPrimitive?.int ?: return Decoded.Invalid) > VERSION) return Decoded.TooNew
                val bundle = LockCanvasJson.decodeFromJsonElement<DesignBundle>(root)
                val images = bundle.images.entries.take(MAX_IMAGES).mapNotNull { (uri, text) ->
                    val bytes = try {
                        Base64.getDecoder().decode(text)
                    } catch (_: IllegalArgumentException) {
                        return@mapNotNull null
                    }
                    if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) null else uri to bytes
                }.toMap()
                Decoded.Ok(bundle.design, images)
            } catch (_: Exception) {
                Decoded.Invalid
            }
        }

        /**
         * Turns a decoded file into a design of this device: a fresh id (an import never
         * overwrites anything), photos stored locally, and no reference to any path the
         * file's author chose.
         */
        fun toLocalDesign(
            decoded: Decoded.Ok,
            saveImage: (ByteArray) -> String?,
            newId: String = "design_${UUID.randomUUID().toString().take(8)}",
            now: Long = System.currentTimeMillis(),
        ): CanvasDesign {
            val saved = HashMap<String, String>()
            val elements = decoded.design.elements.map { element ->
                if (element !is ImageElement) return@map element
                val local = saved.getOrPut(element.uriString) {
                    decoded.images[element.uriString]?.let(saveImage).orEmpty()
                }
                element.copy(uriString = local)
            }
            return decoded.design.copy(id = newId, elements = elements, updatedAtEpochMs = now)
        }

        /** Never treat an omitted or unwritable photo as an intentional empty placeholder. */
        fun importComplete(decoded: Decoded.Ok, saveImage: (ByteArray) -> String?): CanvasDesign? {
            val required = decoded.design.elements.filterIsInstance<ImageElement>().filter { it.uriString.isNotBlank() }
            if (required.any { it.uriString !in decoded.images }) return null
            val result = toLocalDesign(decoded, saveImage)
            return result.takeIf { design ->
                design.elements.filterIsInstance<ImageElement>().count { it.uriString.isNotBlank() } == required.size
            }
        }
    }
}
