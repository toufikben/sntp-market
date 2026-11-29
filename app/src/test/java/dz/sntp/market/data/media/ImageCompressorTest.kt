package dz.sntp.market.data.media

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The arithmetic is tested here because it is the part that can be wrong without
 * a device: a bad ratio produces a stretched photo, a zero height produces a
 * failed encode, and an upscale produces a bigger file for a blurrier picture.
 * Decoding itself needs the platform and is exercised on device.
 */
class ImageCompressorTest {

    @Test
    fun `a wide photo is capped and keeps its aspect ratio`() {
        val (w, h) = ImageCompressor.scaledSize(4000, 3000)
        assertEquals(1200, w)
        assertEquals(900, h)
    }

    @Test
    fun `a small photo is never upscaled`() {
        val (w, h) = ImageCompressor.scaledSize(400, 300)
        assertEquals(400, w)
        assertEquals(300, h)
    }

    @Test
    fun `a photo exactly at the cap is left alone`() {
        val (w, h) = ImageCompressor.scaledSize(1200, 1600)
        assertEquals(1200, w)
        assertEquals(1600, h)
    }

    @Test
    fun `a panorama strip keeps a height of at least one pixel`() {
        val (w, h) = ImageCompressor.scaledSize(8000, 3)
        assertEquals(1200, w)
        assertEquals(1, h)
    }

    @Test
    fun `degenerate dimensions do not produce a bitmap`() {
        assertEquals(0 to 0, ImageCompressor.scaledSize(0, 100))
        assertEquals(0 to 0, ImageCompressor.scaledSize(100, 0))
        assertEquals(0 to 0, ImageCompressor.scaledSize(-5, -5))
    }

    @Test
    fun `sample size is the largest power of two that keeps the target width`() {
        // 4000 / 2 = 2000 >= 1200, 4000 / 4 = 1000 < 1200 → 2
        assertEquals(2, ImageCompressor.sampleSize(4000, 1200))
        assertEquals(1, ImageCompressor.sampleSize(1200, 1200))
        assertEquals(4, ImageCompressor.sampleSize(9000, 1200))
        assertEquals(1, ImageCompressor.sampleSize(400, 1200))
    }

    @Test
    fun `an undecodable file is refused instead of throwing`() {
        // Not an image: no header, so bounds stay unset and the caller is told to
        // submit the claim without a photo. (Decoding is a platform call, which
        // returns 0 in a plain JVM test, so this asserts the null path either way.)
        assertEquals(null, ImageCompressor.prepare(ByteArray(0)))
        assertEquals(null, ImageCompressor.prepare("not an image".toByteArray()))
    }
}
