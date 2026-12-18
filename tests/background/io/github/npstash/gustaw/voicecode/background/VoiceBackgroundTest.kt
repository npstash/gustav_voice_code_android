package io.github.npstash.gustaw.voicecode.background

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Checks when the background reads the sound and draws new pictures, and the fade of the base colour. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class VoiceBackgroundTest {
    @get:Rule
    val rule = createComposeRule()

    private val pictures = File(System.getProperty("test.output.dir"), "views")
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** How many times the background read the sound. */
    private var reads: Int = 0
    private val sound: () -> SoundFrame = {
        reads++
        SoundFrame.Silence
    }

    private fun show(style: BackgroundStyle, color: MutableState<Color>, moving: MutableState<Boolean>) {
        rule.mainClock.autoAdvance = false
        rule.setContent { VoiceBackground(style = style, color = color.value, flames = FlameStyle.Default, moving = moving.value, sound = sound) }
        rule.mainClock.advanceTimeByFrame()
    }

    /** Changes a state and lets the view see the change. */
    private fun change(action: () -> Unit) {
        action()
        shadowOf(context.mainLooper).idle()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun setPowerSaving(on: Boolean) {
        change {
            shadowOf(context.getSystemService(PowerManager::class.java)).setIsPowerSaveMode(on)
            context.sendBroadcast(Intent(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        }
    }

    /** Gives how many times the background reads the sound in one second. */
    private fun readsInOneSecond(): Int {
        val before: Int = reads
        rule.mainClock.advanceTimeBy(milliseconds = 1000L)
        return reads - before
    }

    /** Writes the picture of the view and gives the colour of its middle point. All points must have this colour. */
    private fun plainColor(name: String): Int {
        pictures.mkdirs()
        val file = File(pictures, "$name.png")
        rule.onRoot().captureRoboImage(file = file)
        val bitmap: Bitmap = BitmapFactory.decodeFile(file.path)
        val middle: Int = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        for (y: Int in 0 until bitmap.height step 7) {
            for (x: Int in 0 until bitmap.width step 7) {
                assertEquals(expected = middle, actual = bitmap.getPixel(x, y), message = "the colour at $x, $y")
            }
        }
        return middle
    }

    @Test
    fun aMovingBackgroundReadsTheSoundAboutThirtyTimesInOneSecond() {
        show(style = BackgroundStyle.Flames, color = mutableStateOf(Color(color = baseColors[0])), moving = mutableStateOf(true))
        val count: Int = readsInOneSecond()
        assertTrue(count in 24..36, "reads in one second: $count")
    }

    @Test
    fun aBackgroundThatDoesNotMoveIsPlainAndReadsNoSound() {
        val moving: MutableState<Boolean> = mutableStateOf(false)
        show(style = BackgroundStyle.Flames, color = mutableStateOf(Color(color = baseColors[1])), moving = moving)
        assertEquals(expected = 0, actual = readsInOneSecond())
        assertEquals(expected = baseColors[1], actual = plainColor(name = "flames_still"))

        change { moving.value = true }
        assertTrue(readsInOneSecond() > 20, "the pictures start")
        change { moving.value = false }
        assertEquals(expected = 0, actual = readsInOneSecond(), message = "the pictures stop")
    }

    @Test
    fun thePowerSavingModeStopsThePictures() {
        setPowerSaving(on = true)
        show(style = BackgroundStyle.Flames, color = mutableStateOf(Color(color = baseColors[2])), moving = mutableStateOf(true))
        assertEquals(expected = 0, actual = readsInOneSecond())
        assertEquals(expected = baseColors[2], actual = plainColor(name = "flames_power_saving"))

        setPowerSaving(on = false)
        assertTrue(readsInOneSecond() > 20, "the pictures start when the mode goes off")
        setPowerSaving(on = true)
        assertEquals(expected = 0, actual = readsInOneSecond(), message = "the pictures stop when the mode goes on")
    }

    @Test
    fun thePlainBackgroundReadsNoSound() {
        show(style = BackgroundStyle.Plain, color = mutableStateOf(Color(color = baseColors[3])), moving = mutableStateOf(true))
        assertEquals(expected = 0, actual = readsInOneSecond())
        assertEquals(expected = baseColors[3], actual = plainColor(name = "plain"))
    }

    @Test
    fun aNewColourOfThePlainBackgroundFadesInAboutThreeHundredMilliseconds() {
        checkFade(style = BackgroundStyle.Plain)
    }

    @Test
    fun aNewColourOfTheFlamesFadesInAboutThreeHundredMilliseconds() {
        checkFade(style = BackgroundStyle.Flames)
    }

    private fun checkFade(style: BackgroundStyle) {
        val color: MutableState<Color> = mutableStateOf(Color(color = 0xFF000000.toInt()))
        show(style = style, color = color, moving = mutableStateOf(false))
        change { color.value = Color(color = 0xFFC86432.toInt()) }
        rule.mainClock.advanceTimeBy(milliseconds = 150L)
        val half: List<Float> = channels(argb = plainColor(name = "fade_half_${style.id}"))
        assertTrue(half[0] > 0.2f && half[0] < 0.6f, "the colour is between the two colours after 150 ms: $half")
        rule.mainClock.advanceTimeBy(milliseconds = 200L)
        assertEquals(expected = 0xFFC86432.toInt(), actual = plainColor(name = "fade_end_${style.id}"))
        assertEquals(expected = 0, actual = reads)
    }
}
