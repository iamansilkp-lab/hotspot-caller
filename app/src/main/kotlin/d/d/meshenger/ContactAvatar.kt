/*
* Copyright (C) 2025 Meshenger Contributors
* SPDX-License-Identifier: GPL-3.0-or-later
*/

package d.d.meshenger

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.util.LruCache
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.min

/*
 * Contact pictures are stored as small JPEG files next to the database, named after a hash of the
 * contact's public key. The database format is not changed. Contacts without a picture get a
 * round avatar with their initials.
 */
object ContactAvatar {
    private val cache = LruCache<String, Bitmap>(32)

    private val palette = intArrayOf(
        Color.parseColor("#5E7CE2"),
        Color.parseColor("#34A853"),
        Color.parseColor("#E8710A"),
        Color.parseColor("#B93BC2"),
        Color.parseColor("#0097A7"),
        Color.parseColor("#D93F5C"),
        Color.parseColor("#6D5BD0"),
        Color.parseColor("#5F6B7A")
    )

    fun key(publicKey: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(publicKey)
        return Utils.byteArrayToHexString(hash.copyOf(8)).lowercase()
    }

    private fun file(context: Context, publicKey: ByteArray): File {
        val dir = File(context.filesDir, "contact_photos")
        dir.mkdirs()
        return File(dir, key(publicKey) + ".jpg")
    }

    fun hasPhoto(context: Context, publicKey: ByteArray): Boolean {
        return file(context, publicKey).exists()
    }

    fun removePhoto(context: Context, publicKey: ByteArray) {
        file(context, publicKey).delete()
        cache.evictAll()
    }

    // Read the picked image, rotate it as the camera says, crop to a square and store it at most 512x512.
    fun savePhoto(context: Context, publicKey: ByteArray, uri: Uri): Boolean {
        try {
            val resolver = context.contentResolver

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 512 && bounds.outHeight / (sample * 2) >= 512) {
                sample *= 2
            }

            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val source = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return false

            var rotation = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                resolver.openInputStream(uri)?.use {
                    val exif = android.media.ExifInterface(it)
                    rotation = when (exif.getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL
                    )) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                }
            }

            val side = min(source.width, source.height)
            val matrix = Matrix()
            if (rotation != 0) {
                matrix.postRotate(rotation.toFloat())
            }
            val square = Bitmap.createBitmap(
                source, (source.width - side) / 2, (source.height - side) / 2, side, side, matrix, true
            )
            val result = if (square.width > 512) {
                Bitmap.createScaledBitmap(square, 512, 512, true)
            } else {
                square
            }

            file(context, publicKey).outputStream().use {
                result.compress(Bitmap.CompressFormat.JPEG, 88, it)
            }
            cache.evictAll()
            return true
        } catch (e: Exception) {
            Log.e(this, "savePhoto() $e")
            return false
        }
    }

    private fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            words.isEmpty() -> "?"
            words.size == 1 -> words[0].take(1).uppercase()
            else -> (words[0].take(1) + words[1].take(1)).uppercase()
        }
    }

    // Round avatar: the contact's picture, or initials on a colored circle.
    fun bitmap(context: Context, publicKey: ByteArray, name: String, size: Int): Bitmap {
        val f = file(context, publicKey)
        val cacheKey = "${key(publicKey)}:${f.lastModified()}:$size:$name"
        cache.get(cacheKey)?.let { return it }

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radius = size / 2f

        val photo = if (f.exists()) BitmapFactory.decodeFile(f.path) else null
        if (photo != null) {
            val shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val matrix = Matrix()
            val scale = size.toFloat() / min(photo.width, photo.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(
                (size - photo.width * scale) / 2f,
                (size - photo.height * scale) / 2f
            )
            shader.setLocalMatrix(matrix)
            paint.shader = shader
            canvas.drawCircle(radius, radius, radius, paint)
        } else {
            paint.color = palette[abs(name.hashCode()) % palette.size]
            canvas.drawCircle(radius, radius, radius, paint)

            val text = initials(name)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            textPaint.color = Color.WHITE
            textPaint.textSize = size * 0.4f
            textPaint.textAlign = Paint.Align.CENTER
            val y = radius - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(text, radius, y, textPaint)
        }

        cache.put(cacheKey, out)
        return out
    }
}
