package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.example.protocol.VeloProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class StoredStereoPhoto(
    val id: String,
    val filePath: String,
    val sizeBytes: Long
)

class StereoPhotoRepository(private val context: Context) {

    private val photosDir: File by lazy {
        File(context.filesDir, DIR_NAME).apply { mkdirs() }
    }

    private val indexFile: File by lazy {
        File(photosDir, INDEX_FILE)
    }

    suspend fun loadPhotos(): List<StoredStereoPhoto> = withContext(Dispatchers.IO) {
        readIndex()
    }

    suspend fun addPhotosFromUris(uris: List<Uri>): Pair<List<StoredStereoPhoto>, List<StoredStereoPhoto>> =
        withContext(Dispatchers.IO) {
            val existing = readIndex().toMutableList()
            val remaining = (MAX_PHOTOS - existing.size).coerceAtLeast(0)
            if (remaining == 0 || uris.isEmpty()) {
                return@withContext existing to emptyList()
            }

            val added = mutableListOf<StoredStereoPhoto>()
            for (uri in uris.take(remaining)) {
                val bitmap = decodeScaledBitmap(uri) ?: continue
                val encoded = VeloProtocol.encodeBitmapJpeg(
                    bitmap = bitmap,
                    maxDimPx = VeloProtocol.PHOTO_MAX_DIM_PX,
                    quality = VeloProtocol.PHOTO_JPEG_QUALITY,
                    useRgb565 = true
                )
                bitmap.recycle()
                if (encoded == null) continue

                val id = UUID.randomUUID().toString().replace("-", "").take(16)
                val outFile = File(photosDir, "$id.jpg")
                try {
                    outFile.writeBytes(encoded.bytes)
                    val entry = StoredStereoPhoto(
                        id = id,
                        filePath = outFile.absolutePath,
                        sizeBytes = encoded.bytes.size.toLong()
                    )
                    existing.add(entry)
                    added.add(entry)
                } catch (_: Exception) {
                }
            }

            writeIndex(existing)
            existing to added
        }

    suspend fun removePhoto(id: String): List<StoredStereoPhoto> = withContext(Dispatchers.IO) {
        val current = readIndex()
        val target = current.firstOrNull { it.id == id }
        if (target != null) {
            try {
                File(target.filePath).delete()
            } catch (_: Exception) {
            }
        }
        val updated = current.filterNot { it.id == id }
        writeIndex(updated)
        updated
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        try {
            photosDir.listFiles()?.forEach { file ->
                if (file.name != INDEX_FILE) file.delete()
            }
        } catch (_: Exception) {
        }
        writeIndex(emptyList())
    }

    suspend fun readBase64NoWrap(photo: StoredStereoPhoto): String? = withContext(Dispatchers.IO) {
        try {
            val file = File(photo.filePath)
            if (!file.exists()) return@withContext null
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun readIndex(): List<StoredStereoPhoto> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            val result = mutableListOf<StoredStereoPhoto>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val path = obj.optString("path")
                if (id.isBlank() || path.isBlank()) continue
                val file = File(path)
                if (!file.exists()) continue
                result.add(
                    StoredStereoPhoto(
                        id = id,
                        filePath = path,
                        sizeBytes = file.length()
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeIndex(list: List<StoredStereoPhoto>) {
        try {
            val arr = JSONArray()
            list.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("path", item.filePath)
                    }
                )
            }
            indexFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val maxSide = maxOf(info.size.width, info.size.height)
                    if (maxSide > VeloProtocol.PHOTO_MAX_DIM_PX * 2) {
                        decoder.setTargetSampleSize(
                            (maxSide / VeloProtocol.PHOTO_MAX_DIM_PX).coerceAtLeast(1)
                        )
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
                var sample = 1
                val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxSide / sample > VeloProtocol.PHOTO_MAX_DIM_PX * 2) sample *= 2
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val MAX_PHOTOS = 15
        private const val DIR_NAME = "stereo_photos"
        private const val INDEX_FILE = "index.json"
    }
}
