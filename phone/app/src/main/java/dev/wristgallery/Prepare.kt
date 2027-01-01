package dev.wristgallery

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.core.graphics.createBitmap
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.*

internal fun guid() = UUID.randomUUID().toString()

internal data class Jpeg(val file: File, val width: Int, val height: Int, val digest: String) {
    fun json() = JSONObject().put("mime", "image/jpeg").put("width", width).put("height", height)
        .put("bytes", file.length()).put("sha256", digest)
}

internal data class PairFiles(
    val photoId: String, val transferId: String, val display: Jpeg, val thumbnail: Jpeg,
    val preview: Bitmap
) {
    val size get() = display.file.length() + thumbnail.file.length()
    fun clear() { display.file.delete(); thumbnail.file.delete() }
}

private fun scale(w: Int, h: Int, limit: Int): Pair<Int, Int> {
    val factor = min(1.0, limit.toDouble() / max(w, h))
    return max(1, floor(w * factor).toInt()) to max(1, floor(h * factor).toInt())
}

// The test number changes on every run so a packaged resource cannot pass the test.
private fun card(): Bitmap {
    val image = createBitmap(466, 350)
    val canvas = Canvas(image)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawColor(0xff143935.toInt())
    listOf(0xff7ee8be, 0xffffc979, 0xffc7b1ff, 0xfff78870).forEachIndexed { i, c ->
        paint.color = c.toInt()
        val x = if (i % 2 == 0) 8f else 406f
        val y = if (i < 2) 8f else 290f
        canvas.drawRect(x, y, x + 52f, y + 52f, paint)
    }
    paint.color = Color.WHITE
    paint.textAlign = Paint.Align.CENTER
    paint.textSize = 34f
    canvas.drawText("WristGallery", 233f, 145f, paint)
    paint.textSize = 60f
    canvas.drawText(guid().take(6).uppercase(), 233f, 222f, paint)
    return image
}

internal fun prepare(context: Context, uri: Uri?): PairFiles {
    val source = if (uri == null) card() else {
        // ImageDecoder applies EXIF, including mirror transforms.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            require(!info.isAnimated && info.mimeType in setOf("image/jpeg", "image/png", "image/webp", "image/heif", "image/heic"))
            val (w, h) = scale(info.size.width, info.size.height, 466)
            decoder.setTargetSize(w, h)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    }
    val id = guid().replace("-", "")
    val folder = File(context.noBackupFilesDir, "pair").apply { mkdirs() }
    fun write(prefix: String, limit: Int): Jpeg {
        val (w, h) = scale(source.width, source.height, limit)
        val out = createBitmap(w, h)
        Canvas(out).apply {
            drawColor(Color.BLACK)
            drawBitmap(source, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val file = File(folder, "$prefix$id.jpg")
        file.outputStream().use { check(out.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
        out.recycle()
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }
        return Jpeg(file, w, h, hash)
    }
    try {
        val display = write("d", 466)
        val thumbnail = write("t", 144)
        return PairFiles(guid(), id, display, thumbnail, BitmapFactory.decodeFile(display.file.path))
    } catch (e: Exception) {
        for (prefix in listOf("d", "t")) File(folder, "$prefix$id.jpg").delete()
        throw e
    } finally { source.recycle() }
}
