package dz.sntp.market.data.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/**
 * Prepares a shop photo for the moderation queue.
 *
 * Two rules, both of which the plan asks for and neither of which the server can
 * enforce on a file it receives:
 *
 *  · **No EXIF.** A phone photo carries the GPS fix, the device model and the
 *    capture time. Decoding and re-encoding as WebP drops every metadata block,
 *    which is why this is a re-encode and not a byte copy. A shop owner who
 *    uploads a picture of his storefront is not consenting to publishing the
 *    coordinates of his flat.
 *  · **At most 1200 px wide.** A 12 MP JPEG is several megabytes over an
 *    Algerian mobile uplink, and the moderator only needs to recognise a shop
 *    front.
 *
 * The scaling arithmetic is a pure function so it can be tested without a
 * Bitmap; decoding cannot run in a plain JVM unit test.
 */
object ImageCompressor {

    const val MAX_WIDTH = 1200

    /** Lossy, but a shop front stays readable; the cap is what keeps the file small. */
    private const val QUALITY = 82

    /**
     * Width/height after fitting [width] into [maxWidth], never upscaling.
     *
     * Never upscaling matters for more than size: stretching a 400 px thumbnail
     * to 1200 px triples the upload for a picture that is just as blurry, and it
     * hides from the moderator that the original was too small to judge.
     */
    fun scaledSize(width: Int, height: Int, maxWidth: Int = MAX_WIDTH): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        if (width <= maxWidth) return width to height
        // Integer maths with rounding, and a floor of 1: a very wide, very short
        // image (a panorama strip) would otherwise round its height to 0 and the
        // encoder would fail on an empty bitmap.
        val scaledHeight = ((height.toLong() * maxWidth) / width).toInt().coerceAtLeast(1)
        return maxWidth to scaledHeight
    }

    /**
     * WebP bytes ready to upload, or null when the file is not a decodable image.
     *
     * Null is a normal answer, not an error: a HEIC the platform cannot decode, a
     * truncated download or a text file renamed to `.jpg` all land here, and the
     * caller must submit the shop without a photo rather than fail the whole
     * claim.
     */
    fun prepare(bytes: ByteArray, maxWidth: Int = MAX_WIDTH): ByteArray? {
        if (bytes.isEmpty()) return null

        // Every step is wrapped. A corrupt file makes the platform decoder throw
        // rather than return null (OutOfMemoryError on a huge panorama, a
        // RuntimeException from the native decoder on a truncated JPEG), and this
        // runs while a trader is submitting a claim: an exception here crashed the
        // app instead of letting him send the claim without a photo.
        return runCatching { encode(bytes, maxWidth) }.getOrNull()
    }

    private fun encode(bytes: ByteArray, maxWidth: Int): ByteArray? {
        // `inJustDecodeBounds` reads the header only, so a 12 MP photo does not
        // allocate 48 MB just to learn it needs shrinking.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val (targetW, targetH) = scaledSize(bounds.outWidth, bounds.outHeight, maxWidth)
        if (targetW <= 0 || targetH <= 0) return null

        // inSampleSize must be a power of two; a coarse decode first keeps the
        // peak allocation near the target instead of near the original.
        val sample = sampleSize(bounds.outWidth, targetW)
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        val scaled = if (decoded.width == targetW && decoded.height == targetH) {
            decoded
        } else {
            Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        }

        val out = ByteArrayOutputStream()
        // WebP carries no EXIF container, so this encode is also the strip.
        // `WEBP_LOSSY` only exists from API 30; the plain `WEBP` constant is the
        // lossy one on every version this app supports, so using the new name
        // unconditionally would have crashed every Android 7-10 phone at upload.
        val format = if (android.os.Build.VERSION.SDK_INT >= 30) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val ok = runCatching { scaled.compress(format, QUALITY, out) }.getOrDefault(false)
        scaled.recycle()
        if (!ok) return null
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** Largest power of two that still leaves the image at least [targetWidth] wide. */
    fun sampleSize(sourceWidth: Int, targetWidth: Int): Int {
        if (targetWidth <= 0) return 1
        var sample = 1
        while (sourceWidth / (sample * 2) >= targetWidth) sample *= 2
        return sample
    }
}
