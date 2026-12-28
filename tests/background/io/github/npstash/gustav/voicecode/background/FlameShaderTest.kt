package io.github.npstash.gustav.voicecode.background

import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.media.Image
import android.media.ImageReader
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.FileOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Runs the program of the flames on the JVM, writes its pictures and checks their properties. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class FlameShaderTest {
    private val pictures = File(System.getProperty("test.output.dir"), "flames")
    private val width: Int = 270
    private val height: Int = 585

    private fun motion(level: Float, speech: Float, seconds: Float = 3f): FlameMotion {
        val motion = FlameMotion()
        val sound = SoundFrame(bands = List(size = BAND_COUNT) { level }, speech = speech)
        repeat(times = (seconds * 30f).toInt()) { motion.advance(sound = sound, seconds = 1f / 30f) }
        return motion
    }

    private fun render(name: String, argb: Int, motion: FlameMotion, circleArgb: Int = argb): Bitmap {
        val shader: RuntimeShader = assertNotNull(compileFlameShader(source = FLAME_SHADER_SOURCE))
        FlameUniforms().apply(shader = shader, width = width.toFloat(), height = height.toFloat(), argb = argb, motion = motion, circleArgb = circleArgb)
        val node = RenderNode("flames")
        node.setPosition(0, 0, width, height)
        node.beginRecording().drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { setShader(shader) })
        node.endRecording()
        val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1).use { reader: ImageReader ->
            val renderer = HardwareRenderer()
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage().use { image: Image ->
                val plane: Image.Plane = image.planes[0]
                assertEquals(expected = width * 4, actual = plane.rowStride)
                bitmap.copyPixelsFromBuffer(plane.buffer)
            }
            renderer.destroy()
        }
        pictures.mkdirs()
        FileOutputStream(File(pictures, "$name.png")).use { stream: FileOutputStream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        return bitmap
    }

    private fun luminanceAt(bitmap: Bitmap, x: Int, y: Int): Double = luminance(rgb = channels(argb = bitmap.getPixel(x, y)))

    private fun meanLuminance(bitmap: Bitmap, rows: IntRange, columns: IntRange = 0 until width): Double {
        var sum: Double = 0.0
        for (y: Int in rows) for (x: Int in columns) sum += luminanceAt(bitmap = bitmap, x = x, y = y)
        return sum / (rows.count() * columns.count())
    }

    @Test
    fun theProgramCompiles() {
        // A failure here shows the message of the compiler.
        RuntimeShader(FLAME_SHADER_SOURCE)
    }

    @Test
    fun aProgramWithAnErrorGivesNoShader() {
        assertNull(compileFlameShader(source = "half4 main(float2 xy) { return nothing; }"))
    }

    /** The first row below the line of the flames. The row above it is its mirror row. */
    private val axisRow: Int = height - (height * FLAME_AXIS).toInt()

    @Test
    fun aDarkerBaseColourKeepsTheMiddleOfTheCircle() {
        for ((index: Int, color: Int) in baseColors.withIndex()) {
            val dark: Int = (color ushr 1 and 0x7F7F7F) or 0xFF000000.toInt()
            val sound: FlameMotion = motion(level = 0f, speech = 1f)
            val full: Bitmap = render(name = "circle_full_$index", argb = color, motion = sound)
            val darker: Bitmap = render(name = "circle_dark_base_$index", argb = dark, motion = sound, circleArgb = color)
            val middle: IntRange = height / 2 - 2..height / 2 + 2
            val columns: IntRange = width / 2 - 2..width / 2 + 2
            assertEquals(
                expected = meanLuminance(bitmap = full, rows = middle, columns = columns),
                actual = meanLuminance(bitmap = darker, rows = middle, columns = columns),
                absoluteTolerance = 0.003,
            )
            val corner: IntRange = 0..4
            assertEquals(
                expected = luminance(rgb = channels(argb = dark)),
                actual = meanLuminance(bitmap = darker, rows = corner, columns = corner),
                absoluteTolerance = 0.002,
            )
        }
    }

    @Test
    fun theFlamesStayAroundTheirLineAndGrowWithTheEnergy() {
        val color: Int = baseColors[0]
        val quiet: Bitmap = render(name = "bands_0", argb = color, motion = motion(level = 0f, speech = 0f))
        val half: Bitmap = render(name = "bands_half", argb = color, motion = motion(level = 0.5f, speech = 0f))
        val loud: Bitmap = render(name = "bands_full", argb = color, motion = motion(level = 1f, speech = 0f))
        val flameTop: Int = height - (height * (FLAME_AXIS + FLAME_MAX_HEIGHT)).toInt() - 1
        for (y: Int in 0 until flameTop) {
            for (x: Int in 0 until width) {
                assertEquals(expected = quiet.getPixel(x, y), actual = loud.getPixel(x, y), message = "no flame at $x, $y")
            }
        }
        val line: IntRange = axisRow - 6 until axisRow + 6
        val low: Double = meanLuminance(bitmap = quiet, rows = line)
        val middle: Double = meanLuminance(bitmap = half, rows = line)
        val high: Double = meanLuminance(bitmap = loud, rows = line)
        assertEquals(expected = luminance(rgb = channels(argb = color)), actual = low, absoluteTolerance = 0.002)
        assertTrue(middle > low * 1.3 && high > middle * 1.2, "brighter with more energy: $low, $middle, $high")
        // A flame with more energy is longer, up and down.
        val near: Int = (height * 0.08f).toInt()
        val far: Int = (height * 0.12f).toInt()
        for (rows: IntRange in listOf(axisRow - far until axisRow - near, axisRow + near until axisRow + far)) {
            assertEquals(expected = low, actual = meanLuminance(bitmap = half, rows = rows), absoluteTolerance = 0.002)
            assertTrue(meanLuminance(bitmap = loud, rows = rows) > low * 1.1)
        }
    }

    @Test
    fun theFlamesAreTheSameAboveAndBelowTheirLine() {
        // A colour that is brighter than the limit of its glow has no circle. Thus the picture has only the flames.
        val color: Int = 0xFFB4B4B4.toInt()
        val base: List<Float> = channels(argb = color)
        val bitmap: Bitmap = render(name = "bands_mirror", argb = color, motion = motion(level = 0.8f, speech = 0f))
        fun change(x: Int, y: Int): List<Float> =
            channels(argb = bitmap.getPixel(x, y)).zip(base) { loud: Float, silent: Float -> loud - silent }
        assertEquals(expected = height * FLAME_AXIS, actual = (height - axisRow).toFloat(), message = "the line is between two rows")
        var lit: Int = 0
        for (offset: Int in 0 until height - axisRow) {
            for (x: Int in 0 until width) {
                val above: List<Float> = change(x = x, y = axisRow - 1 - offset)
                val below: List<Float> = change(x = x, y = axisRow + offset)
                for (index: Int in 0..2) {
                    assertEquals(expected = above[index], actual = below[index], absoluteTolerance = 0.012f, message = "mirror at $x, $offset")
                }
                if (below.min() < -0.05f) lit++
            }
        }
        assertTrue(lit > width * 10, "the picture has flames: $lit")
        // The picture above the flames is plain: the colour gets no circle and no wrong point.
        for (y: Int in 0 until axisRow - (height * FLAME_MAX_HEIGHT).toInt() - 1) {
            for (x: Int in 0 until width) {
                assertTrue(change(x = x, y = y).all { it > -0.012f && it < 0.012f }, "plain at $x, $y")
            }
        }
    }

    @Test
    fun eachBandHasItsOwnFlame() {
        val motion = FlameMotion()
        val sound = SoundFrame(bands = List(size = BAND_COUNT) { index: Int -> if (index == 2 || index == 15) 1f else 0f }, speech = 0f)
        repeat(times = 60) { motion.advance(sound = sound, seconds = 1f / 30f) }
        val color: Int = baseColors[3]
        val bitmap: Bitmap = render(name = "bands_2_and_15", argb = color, motion = motion)
        val base: Double = luminance(rgb = channels(argb = color))
        val line: IntRange = axisRow - 4 until axisRow + 4
        val band: Float = width.toFloat() / BAND_COUNT
        fun bandLuminance(index: Int): Double =
            meanLuminance(bitmap = bitmap, rows = line, columns = (index * band).toInt() + 5 until ((index + 1) * band).toInt() - 4)
        assertTrue(bandLuminance(index = 2) > base * 1.5)
        assertTrue(bandLuminance(index = 15) > base * 1.5, "the highest band is at the right")
        assertEquals(expected = base, actual = bandLuminance(index = 8), absoluteTolerance = 0.002)
        assertEquals(expected = base, actual = bandLuminance(index = 0), absoluteTolerance = 0.002)
    }

    @Test
    fun theCircleIsClearWithoutSpeechAndLargerAndBrighterWithSpeech() {
        val color: Int = baseColors[1]
        val base: Double = luminance(rgb = channels(argb = color))
        val idle: Bitmap = render(name = "speech_0", argb = color, motion = motion(level = 0f, speech = 0f))
        val half: Bitmap = render(name = "speech_half", argb = color, motion = motion(level = 0f, speech = 0.5f))
        val full: Bitmap = render(name = "speech_full", argb = color, motion = motion(level = 0f, speech = 1f))
        val centre: List<Double> = listOf(idle, half, full).map { luminanceAt(bitmap = it, x = width / 2, y = height / 2) }
        assertTrue(centre[0] > base * 1.8 && centre[0] < base * 2.6, "clear and not bright without speech: ${centre[0]} on $base")
        assertTrue(centre[1] > centre[0] * 1.15 && centre[2] > centre[1] * 1.1, "brighter with speech: $centre")
        assertTrue(centre[1] > base * 5.0, "bright with half speech: ${centre[1]} on $base")
        assertTrue(centre[2] > base * 6.5, "bright with full speech: ${centre[2]} on $base")
        // The circle at rest reaches a point near the side.
        val rest: Double = luminanceAt(bitmap = idle, x = width / 2 + (width * 0.36f).toInt(), y = height / 2)
        assertTrue(rest > base * 1.05, "large without speech: $rest on $base")
        // A point above the circle at rest is inside of the larger circle.
        val y: Int = height / 2 - (width * 0.60f).toInt()
        val above: List<Double> = listOf(idle, full).map { luminanceAt(bitmap = it, x = width / 2, y = y) }
        assertTrue(above[0] < base * 1.03 && above[1] > base * 1.15, "larger with speech: $above on $base")
        // The edge is soft: the brightness falls in small steps from the middle to the side.
        for (step: Int in width / 2 until width - 1) {
            val drop: Double = luminanceAt(bitmap = full, x = step, y = height / 2) - luminanceAt(bitmap = full, x = step + 1, y = height / 2)
            assertTrue(drop > -0.004 && drop < 0.01, "no hard edge at $step: $drop")
        }
    }

    @Test
    fun whiteTextIsReadableOnEachPointOfTheLoudestPicture() {
        for (color: Int in baseColors) {
            val name: String = "loudest_${Integer.toHexString(color).substring(startIndex = 2)}"
            val bitmap: Bitmap = render(name = name, argb = color, motion = motion(level = 1f, speech = 1f))
            var lowest: Double = Double.MAX_VALUE
            for (y: Int in 0 until height) {
                for (x: Int in 0 until width) {
                    lowest = minOf(lowest, whiteContrast(rgb = channels(argb = bitmap.getPixel(x, y))))
                }
            }
            assertTrue(lowest >= 3.0, "contrast $lowest of $name")
            // The circle is brightest at the top of its pulse.
            val peak: FlameMotion = motion(level = 1f, speech = 1f, seconds = 2.74f)
            assertTrue(peak.pulse > 0.95f, "the top of the pulse: ${peak.pulse}")
            val brightest: Bitmap = render(name = "${name}_pulse", argb = color, motion = peak)
            val middle: Double = whiteContrast(rgb = channels(argb = brightest.getPixel(width / 2, height / 2)))
            assertTrue(middle >= 3.0, "contrast $middle in the middle of ${name}_pulse")
        }
    }

    @Test
    fun thePictureAboveTheFlamesHasOnlyTheHueOfTheBaseColour() {
        val color: Int = baseColors[2]
        val base: List<Float> = channels(argb = color)
        val bitmap: Bitmap = render(name = "hue", argb = color, motion = motion(level = 0.8f, speech = 0.8f))
        val flameTop: Int = height - (height * (FLAME_AXIS + FLAME_MAX_HEIGHT)).toInt() - 1
        for (y: Int in 0 until flameTop step 3) {
            for (x: Int in 0 until width step 3) {
                val rgb: List<Float> = channels(argb = bitmap.getPixel(x, y))
                val factor: Float = rgb[0] / base[0]
                assertTrue(factor > 0.98f, "no point is darker than the base colour")
                for (index: Int in 1..2) {
                    assertEquals(expected = base[index] * factor, actual = rgb[index], absoluteTolerance = 0.012f)
                }
            }
        }
    }

    @Test
    fun theFlamesHaveTheirOwnColoursOnEachBaseColour() {
        val band: Float = width.toFloat() / BAND_COUNT
        for (color: Int in baseColors) {
            val name: String = "fire_${Integer.toHexString(color).substring(startIndex = 2)}"
            val bitmap: Bitmap = render(name = name, argb = color, motion = motion(level = 1f, speech = 0f))
            // The core of each loud flame is on the line. It has the yellow of the core and nothing of the base colour.
            for (index: Int in 0 until BAND_COUNT) {
                val rgb: List<Float> = channels(argb = bitmap.getPixel(((index + 0.5f) * band).toInt(), axisRow))
                for (channel: Int in 0..2) {
                    assertEquals(expected = FLAME_CORE_COLOR[channel], actual = rgb[channel], absoluteTolerance = 0.03f, message = "core of $index in $name")
                }
            }
        }
        // A flame of a medium level is smaller and not more transparent. Its core lets nothing of the base colour through.
        val medium: List<Bitmap> = baseColors.map { color: Int ->
            val name: String = "fire_medium_${Integer.toHexString(color).substring(startIndex = 2)}"
            render(name = name, argb = color, motion = motion(level = 0.4f, speech = 0f))
        }
        for (index: Int in 0 until BAND_COUNT) {
            val x: Int = ((index + 0.5f) * band).toInt()
            val first: List<Float> = channels(argb = medium[0].getPixel(x, axisRow))
            assertTrue(first[0] > 0.5f && first[0] < 0.7f && first[0] > first[1] * 1.5f && first[2] < 0.12f, "a flame colour in the core of $index: $first")
            for (bitmap: Bitmap in medium.drop(n = 1)) {
                val rgb: List<Float> = channels(argb = bitmap.getPixel(x, axisRow))
                for (channel: Int in 0..2) {
                    assertEquals(expected = first[channel], actual = rgb[channel], absoluteTolerance = 0.02f, message = "medium core of $index")
                }
            }
        }
        // On the darkest colour, a point with little red is a point of an edge. It has nearly no green.
        val dark: Bitmap = render(name = "fire_edges", argb = baseColors[5], motion = motion(level = 1f, speech = 0f))
        var edges: Int = 0
        var cores: Int = 0
        for (y: Int in axisRow - (height * FLAME_MAX_HEIGHT).toInt() until height) {
            for (x: Int in 0 until width) {
                val rgb: List<Float> = channels(argb = dark.getPixel(x, y))
                if (rgb[0] > 0.20f && rgb[0] < 0.36f) {
                    edges++
                    assertTrue(rgb[1] < rgb[0] * 0.35f, "a red edge at $x, $y: $rgb")
                }
                if (rgb[1] > 0.36f) {
                    cores++
                    assertTrue(rgb[0] > 0.56f && rgb[0] < 0.7f && rgb[2] < 0.12f, "a yellow core at $x, $y: $rgb")
                }
            }
        }
        assertTrue(edges > 500 && cores > 500, "the picture has edges and cores: $edges, $cores")
    }
}
