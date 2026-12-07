package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

data class ImportedSheetPage(
    val label: String,
    val bitmap: Bitmap
)

object MediaPageLoader {
    const val MAX_PAGES = 20
    private const val MAX_DIMENSION = 1280

    suspend fun loadPhotos(context: Context, uris: List<Uri>): List<ImportedSheetPage> =
        withContext(Dispatchers.IO) {
            uris.take(MAX_PAGES).mapIndexedNotNull { index, uri ->
                decodeScaledImageUri(context, uri)?.let { bmp ->
                    ImportedSheetPage(label = "Photo ${index + 1}", bitmap = bmp)
                }
            }
        }

    suspend fun loadPdfPages(context: Context, pdfUri: Uri): List<ImportedSheetPage> =
        withContext(Dispatchers.IO) {
            val pages = mutableListOf<ImportedSheetPage>()
            context.contentResolver.openFileDescriptor(pdfUri, "r")?.use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val count = renderer.pageCount.coerceAtMost(MAX_PAGES)
                    for (i in 0 until count) {
                        renderer.openPage(i).use { page ->
                            val scale = (MAX_DIMENSION.toFloat() / maxOf(page.width, page.height))
                                .coerceIn(1f, 2.5f)
                            val targetW = (page.width * scale).toInt().coerceAtLeast(1)
                            val targetH = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            pages.add(
                                ImportedSheetPage(
                                    label = "PDF p.${i + 1}/${renderer.pageCount}",
                                    bitmap = compressBitmapForAi(bmp)
                                )
                            )
                        }
                    }
                }
            }
            pages
        }

    private fun decodeScaledImageUri(context: Context, uri: Uri): Bitmap? {
        val orientation = readExifOrientation(context, uri)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > MAX_DIMENSION) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null
        val upright = applyExifOrientation(decoded, orientation)
        return compressBitmapForAi(upright)
    }

    private fun readExifOrientation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.preScale(-1f, 1f)
                matrix.postRotate(270f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.preScale(-1f, 1f)
                matrix.postRotate(90f)
            }
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun compressBitmapForAi(source: Bitmap): Bitmap {
        val maxSide = maxOf(source.width, source.height)
        val scaled = if (maxSide > MAX_DIMENSION) {
            val ratio = MAX_DIMENSION.toFloat() / maxSide
            Bitmap.createScaledBitmap(
                source,
                (source.width * ratio).toInt().coerceAtLeast(1),
                (source.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 80, stream)
        val bytes = stream.toByteArray()
        val rgb565Opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val compact = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, rgb565Opts)
        if (compact != null) {
            if (scaled !== source && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (!source.isRecycled) {
                source.recycle()
            }
            return compact
        }
        if (scaled !== source && !source.isRecycled) {
            source.recycle()
        }
        return scaled
    }

    fun rotateBitmap90(source: Bitmap): Bitmap {
        val matrix = Matrix().apply { postRotate(90f) }
        return try {
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } catch (_: Exception) {
            source
        }
    }
}
