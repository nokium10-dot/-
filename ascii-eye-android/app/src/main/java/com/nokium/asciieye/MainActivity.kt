package com.nokium.asciieye

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.Choreographer
import kotlin.math.*

class MainActivity : Activity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.navigationBarColor = Color.BLACK
        window.statusBarColor = Color.BLACK
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        setContentView(EyeView(this))
    }
}

private class EyeView(ctx: android.content.Context) : View(ctx), Choreographer.FrameCallback {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("monospace", Typeface.BOLD)
        textAlign = Paint.Align.CENTER
        isSubpixelText = true
    }
    private val started = System.nanoTime()
    private var lastTime = 0.0
    private var touchX = 0f
    private var touchY = 0f
    private var touching = false

    // Blink is a repeating close -> hold -> open animation, never a one-shot.
    private var blink = 0f
    private var closing = false
    private var blinkWait = 1.8f
    private var closedHold = 0f

    private val chars = " .,:;!+*irsXA253hMHGS#9B&@"
    private val irisChars = ".:;+=*xX#@"
    private val warmWhite = intArrayOf(
        Color.rgb(80, 57, 48), Color.rgb(125, 91, 73),
        Color.rgb(174, 137, 111), Color.rgb(218, 191, 166)
    )

    init { Choreographer.getInstance().postFrameCallback(this) }

    override fun doFrame(frameTimeNanos: Long) {
        val t = (frameTimeNanos - started) / 1e9
        val dt = (t - lastTime).coerceIn(0.0, 0.05).toFloat()
        lastTime = t

        if (closedHold > 0f) {
            closedHold -= dt
            if (closedHold <= 0f) closing = false
        } else if (closing) {
            blink = (blink + dt * 4.8f).coerceAtMost(1f)
            if (blink >= 1f) closedHold = 0.075f
        } else if (blink > 0f) {
            blink = (blink - dt * 3.2f).coerceAtLeast(0f)
            if (blink == 0f) {
                val variation = (abs(sin(t * 1.73)) * 1.8).toFloat()
                blinkWait = 2.0f + variation
            }
        } else {
            blinkWait -= dt
            if (blinkWait <= 0f) closing = true
        }

        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touchX = e.x
                touchY = e.y
                touching = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                invalidate()
                return true
            }
        }
        return true
    }

    private fun colorWithAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.49f
        val eyeW = min(w * 0.94f, h * 1.28f)
        val eyeH = eyeW * 0.39f
        val time = (System.nanoTime() - started) / 1e9

        val targetX = if (touching) ((touchX - cx) / (w * .5f)).coerceIn(-1f, 1f) * .12f
            else sin(time * .36).toFloat() * .028f
        val targetY = if (touching) ((touchY - cy) / (h * .5f)).coerceIn(-1f, 1f) * .075f
            else cos(time * .29).toFloat() * .014f
        val irisX = cx + targetX * eyeW
        val irisY = cy + targetY * eyeH

        val open = 1f - (blink * .985f).coerceIn(0f, .985f)
        val columns = 132
        val rows = 62
        val cell = max(4.6f, eyeW / columns)
        paint.textSize = cell * 1.04f

        for (iy in 0 until rows) {
            val ny = (iy - (rows - 1) / 2f) / ((rows - 1) / 2f)
            for (ix in 0 until columns) {
                val nx = (ix - (columns - 1) / 2f) / ((columns - 1) / 2f)

                // Almond-shaped eye opening, with sharper inner and outer corners.
                val taper = (1f - abs(nx).pow(1.62f)).coerceAtLeast(0f)
                val upper = (0.055f + 0.945f * taper) * open
                val lower = (0.045f + 0.80f * taper) * open
                if (ny > upper || ny < -lower) continue

                val x = cx + nx * eyeW * .5f
                val y = cy - ny * eyeH * .5f * open
                val dx = (x - irisX) / (eyeW * .205f)
                val dy = (y - irisY) / (eyeH * .49f)
                val radius = sqrt(dx * dx + dy * dy)
                val pupilRadius = sqrt(
                    ((x - irisX) / (eyeW * .078f)).pow(2) +
                    ((y - irisY) / (eyeH * .205f)).pow(2)
                )

                val edgeDist = min(abs(ny - upper), abs(ny + lower))
                val corner = abs(nx) > .89f
                val lash = edgeDist < .052f && (iy % 3 == 0 || corner)
                val iris = radius < 1f
                val pupil = pupilRadius < 1f
                val angle = atan2(dy, dx)
                val spoke = (abs(sin(angle * 19f + radius * 9f)) > .72f)

                // Stable character texture: no flickering between frames.
                val noise = abs(sin(ix * 127.1 + iy * 311.7)) * 43758.5453
                val grain = (noise - floor(noise)).toFloat()

                val ch = when {
                    pupil -> if (grain > .55f) '@' else '#'
                    iris && spoke -> irisChars[(grain * (irisChars.length - 1)).toInt()]
                    iris -> chars[(grain * (chars.length - 1)).toInt()]
                    lash -> if ((ix + iy) % 2 == 0) '/' else '\\'
                    edgeDist < .025f -> if (ny > 0f) '—' else '_'
                    else -> chars[(grain * (chars.length - 1)).toInt()]
                }

                val alpha = when {
                    pupil -> 245
                    lash -> 205
                    iris -> (105 + 125f * (1f - radius)).toInt().coerceIn(75, 230)
                    edgeDist < .025f -> 155
                    else -> (22 + 105f * (1f - abs(ny))).toInt().coerceIn(16, 125)
                }

                paint.color = when {
                    pupil -> Color.argb(alpha, 5, 4, 4)
                    lash -> Color.argb(alpha, 125, 68, 61)
                    iris -> {
                        val band = ((1f - radius).coerceIn(0f, 1f) * 3.5f).toInt().coerceIn(0, 3)
                        val base = warmWhite[band]
                        val shade = if (spoke) .82f else 1f
                        Color.argb(alpha, (Color.red(base) * shade).toInt(),
                            (Color.green(base) * shade).toInt(), (Color.blue(base) * shade).toInt())
                    }
                    else -> Color.argb(alpha, 177, 151, 139)
                }
                canvas.drawText(ch.toString(), x, y, paint)
            }
        }

        // Tiny reflected highlights make the pupil read as glossy.
        if (open > .42f) {
            paint.textSize = cell * 1.65f
            paint.color = Color.argb((235 * open).toInt(), 255, 244, 224)
            canvas.drawText("·", irisX - eyeW * .035f, irisY - eyeH * .075f, paint)
            paint.textSize = cell * .95f
            paint.color = Color.argb((150 * open).toInt(), 235, 222, 202)
            canvas.drawText("'", irisX + eyeW * .027f, irisY + eyeH * .045f, paint)
        }
    }
}
