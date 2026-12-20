package io.github.wifilast.sleepaudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wifilast.sleepaudio.audio.EngineMode
import io.github.wifilast.sleepaudio.audio.Equalizer
import io.github.wifilast.sleepaudio.audio.SleepSchedule
import io.github.wifilast.sleepaudio.audio.SoundType
import io.github.wifilast.sleepaudio.data.SettingsStore
import io.github.wifilast.sleepaudio.service.AudioControlService
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Renders Google Play store assets from the real app into the app's cache:
 * phone screenshots (1080×1920, 9:16, with a caption) and the 1024×500 feature graphic.
 * The user's settings are saved first and restored afterwards.
 */
@RunWith(AndroidJUnit4::class)
class StoreAssetsTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun renderStoreAssets() {
        val prefs = context.getSharedPreferences("sleep_audio_settings", android.content.Context.MODE_PRIVATE)
        val saved = prefs.all
        try {
            prepareShowcaseState()
            shot(1, "Quieter than your phone's lowest volume step") {}
            shot(2, "Sleep hours, night mode and a timer that waits until you put the phone down") {
                compose.onNodeWithText("Sleep timer").performScrollTo()
            }
            shot(3, "Clearer sound with a cut-only equalizer and age-based hearing adjustment") {
                compose.onNodeWithText("Equalizer").performClick()
            }
            shot(4, "Pink noise, white noise and binaural beats: quiet, with automatic stop") {
                compose.onNodeWithText("Sounds").performClick()
            }
            shot(5, "What sleep research says about sound") {
                compose.onNodeWithText("Studies").performClick()
            }
            renderFeatureGraphic()
        } finally {
            compose.runOnUiThread {
                AudioControlService.stopSound(context)
                AudioControlService.setTimer(context, 0)
            }
            Thread.sleep(2_000)
            prefs.edit().clear().apply {
                saved.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Float -> putFloat(key, value)
                        is String -> putString(key, value)
                    }
                }
            }.commit()
            // Let the running service pick the restored values up again.
            compose.runOnUiThread {
                val s = SettingsStore(context)
                AudioControlService.setGain(context, s.gainDb)
                AudioControlService.setSchedule(context, s.schedule)
                AudioControlService.setHearingAge(context, s.hearingAge)
            }
        }
    }

    private fun prepareShowcaseState() {
        val now = SleepSchedule.minuteOfDayNow()
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setGain(context, -24f)
            AudioControlService.setEq(context, Equalizer.FLAT)
            AudioControlService.setClarity(context, true)
            AudioControlService.setHearingAge(context, 55)
            AudioControlService.setSoundLevel(context, -40f) // barely audible while the screenshots run
            AudioControlService.setSoundMinutes(context, 30)
            AudioControlService.setSchedule(
                context,
                SettingsStore(context).schedule.copy(
                    enabled = true,
                    startMinute = 21 * 60,
                    endMinute = 7 * 60,
                ),
            )
            AudioControlService.start(context)
        }
        compose.waitUntil(5_000) { AudioControlService.state.value.running }
        compose.runOnUiThread {
            AudioControlService.setTimer(context, 30)
            AudioControlService.playSound(context, SoundType.PINK_NOISE)
        }
        compose.waitUntil(5_000) { AudioControlService.state.value.sound != null }
        compose.waitForIdle()
        // Keep the 21:00–07:00 window visible even if it is daytime now.
        if (SleepSchedule.isActive(SettingsStore(context).schedule, now)) Unit
    }

    private fun shot(index: Int, caption: String, navigate: () -> Unit) {
        navigate()
        compose.waitForIdle()
        Thread.sleep(600)
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        save(frame(screen, caption), "screenshot_$index.png")
    }

    /** 1080×1920 (9:16) image: night gradient, caption on top, app screenshot below. */
    private fun frame(screen: Bitmap, caption: String): Bitmap {
        val w = 1080
        val h = 1920
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(0f, 0f, 0f, h.toFloat()))

        val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val layout = StaticLayout.Builder.obtain(caption, 0, caption.length, text, w - 160)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(8f, 1f)
            .build()
        canvas.save()
        canvas.translate(80f, 110f)
        layout.draw(canvas)
        canvas.restore()

        val top = 110f + layout.height + 70f
        val maxH = h - top - 60f
        val scale = minOf((w - 140f) / screen.width, maxH / screen.height)
        val sw = screen.width * scale
        val sh = screen.height * scale
        val rect = RectF((w - sw) / 2, top, (w + sw) / 2, top + sh)
        val clip = Path().apply { addRoundRect(rect, 36f, 36f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(screen, null, rect, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        return out
    }

    /** 1024×500 feature graphic: icon on the left, name and tagline on the right. */
    private fun renderFeatureGraphic() {
        val w = 1024
        val h = 500
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradient(0f, 0f, w.toFloat(), h.toFloat()))

        val star = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        listOf(120f to 70f, 300f to 420f, 640f to 60f, 900f to 110f, 960f to 430f, 560f to 455f).forEachIndexed { i, (x, y) ->
            star.alpha = 60 + (i % 3) * 25
            canvas.drawCircle(x, y, 3f + i % 2, star)
        }

        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val size = 420
        icon.foreground.setBounds(10, (h - size) / 2, 10 + size, (h + size) / 2)
        icon.foreground.draw(canvas)

        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 66f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val tagline = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 241, 238, 255)
            textSize = 36f
        }
        canvas.drawText("Sleep Audio", 420f, 225f, title)
        canvas.drawText("Control", 420f, 300f, title)
        canvas.drawText("Finer volume for quiet nights", 422f, 365f, tagline)
        save(out, "feature_graphic.png")
    }

    private fun gradient(x0: Float, y0: Float, x1: Float, y1: Float) = Paint().apply {
        shader = LinearGradient(x0, y0, x1, y1, Color.rgb(26, 29, 69), Color.rgb(52, 64, 127), Shader.TileMode.CLAMP)
    }

    /** Google Play wants feature graphics and screenshots without alpha (24-bit PNG or JPEG). */
    private fun save(bitmap: Bitmap, name: String) {
        bitmap.setHasAlpha(false)
        File(context.cacheDir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
