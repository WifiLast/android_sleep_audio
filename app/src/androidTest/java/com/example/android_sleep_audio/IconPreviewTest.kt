package com.example.android_sleep_audio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Renders the launcher and notification icons to PNGs in the app's cache for visual review. */
@RunWith(AndroidJUnit4::class)
class IconPreviewTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun renderIcons() {
        val size = 432
        val sheet = Bitmap.createBitmap(size * 3 + 80, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.rgb(235, 235, 240))

        // 1) Launcher icon as the launcher masks it (adaptive icon).
        val launcher = context.getDrawable(R.mipmap.ic_launcher)
        assertTrue(launcher is AdaptiveIconDrawable)
        launcher!!.setBounds(0, 0, size, size)
        launcher.draw(canvas)

        // 2) Themed (monochrome) layer, tinted like Android 13+ themed icons.
        val mono = (launcher as AdaptiveIconDrawable).monochrome!!.mutate()
        canvas.save()
        canvas.translate(size + 40f, 0f)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint().apply { color = Color.rgb(48, 52, 70) })
        mono.setTint(Color.rgb(200, 210, 255))
        mono.setBounds(-size / 4, -size / 4, size + size / 4, size + size / 4)
        mono.draw(canvas)
        canvas.restore()

        // 3) Notification / tile icon on a dark status-bar background.
        canvas.save()
        canvas.translate(2f * size + 80f, 0f)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), Paint().apply { color = Color.rgb(20, 20, 28) })
        context.getDrawable(R.drawable.ic_stat_quiet)!!.apply {
            setBounds(size / 6, size / 6, size - size / 6, size - size / 6)
            draw(canvas)
        }
        canvas.restore()

        val file = File(context.cacheDir, "icon_preview.png")
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
