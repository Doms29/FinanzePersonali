package it.domss.finanzepersonali

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Foto degli scontrini: stesse regole del sito (src/lib/receipts.ts). */
internal const val RECEIPTS_BUCKET = "receipts"
internal const val RECEIPT_MAX_SIDE = 1600
private const val RECEIPT_JPEG_QUALITY = 82

/** Modifica dello scontrino scelta nel modulo del movimento. */
internal data class ReceiptChange(val newPhoto: ByteArray? = null, val remove: Boolean = false) {
    val changed: Boolean get() = newPhoto != null || remove
}

/** Percorso nel bucket: sempre nella cartella dell'utente (richiesto dalle regole di accesso). */
internal fun newReceiptPath(userId: String, id: String = UUID.randomUUID().toString()): String = "$userId/$id.jpg"

/** Dimensioni ridotte mantenendo le proporzioni; le foto più piccole non vengono ingrandite. */
internal fun receiptScaledSize(width: Int, height: Int, maxSide: Int = RECEIPT_MAX_SIDE): Pair<Int, Int> {
    val longest = max(width, height)
    if (longest <= maxSide || longest <= 0) return width to height
    val ratio = maxSide.toDouble() / longest
    return (width * ratio).roundToInt() to (height * ratio).roundToInt()
}

/** File temporaneo in cui l'app fotocamera salva lo scatto (condiviso tramite FileProvider). */
internal fun receiptCameraUri(context: Context): Uri {
    val dir = java.io.File(context.cacheDir, "receipts").apply { mkdirs() }
    return androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.receipts", java.io.File(dir, "camera.jpg"))
}

/** Legge la foto, la raddrizza, la riduce e la salva in JPEG (senza dati EXIF come la posizione GPS). */
internal suspend fun compressReceipt(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    // Con inJustDecodeBounds decodeStream restituisce sempre null: contano solo outWidth/outHeight.
    (resolver.openInputStream(uri) ?: error("Foto non leggibile.")).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Il file scelto non è un’immagine.")
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= RECEIPT_MAX_SIDE) sample *= 2
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: error("Foto non leggibile.")
    val rotation = resolver.openInputStream(uri)?.use {
        when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    } ?: 0f
    val (width, height) = receiptScaledSize(decoded.width, decoded.height)
    val matrix = Matrix().apply {
        postScale(width.toFloat() / decoded.width, height.toFloat() / decoded.height)
        if (rotation != 0f) postRotate(rotation)
    }
    val result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    ByteArrayOutputStream().use { out ->
        result.compress(Bitmap.CompressFormat.JPEG, RECEIPT_JPEG_QUALITY, out)
        if (result !== decoded) result.recycle()
        decoded.recycle()
        out.toByteArray()
    }
}
