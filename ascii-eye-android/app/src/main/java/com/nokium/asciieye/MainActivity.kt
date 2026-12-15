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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val started = System.nanoTime()
    private var touchX = 0f
    private var touchY = 0f
    private var touching = false
    private var blink = 0f
    private var nextBlink = 3.2
    private var lastTime = 0f
    private val chars = " .,:;irsXA253hMHGS#9B&@"
    private val browns = intArrayOf(
        Color.rgb(85,48,28), Color.rgb(135,82,43),
        Color.rgb(185,126,69), Color.rgb(215,166,105)
    )

    init { Choreographer.getInstance().postFrameCallback(this) }

    override fun doFrame(frameTimeNanos: Long) {
        val t = (frameTimeNanos - started) / 1e9
        val dt = (t - lastTime).coerceAtLeast(0.0).toFloat()
        lastTime = t.toFloat()
        if (t > nextBlink) {
            blink = min(1f, blink + dt * 5.5f)
            if (blink >= 1f) nextBlink = t + 0.18
        } else if (blink > 0f) blink = max(0f, blink - dt * 3.4f)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                touchX = e.x; touchY = e.y; touching = true; invalidate(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false; invalidate(); return true
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w * 0.5f
        val cy = h * 0.49f
        val eyeW = min(w * 0.88f, h * 1.18f)
        val eyeH = eyeW * 0.37f
        val time = (System.nanoTime() - started) / 1e9
        val lookX = if (touching) ((touchX-cx)/(w*.5f)).coerceIn(-1f,1f)*.13f else sin(time*.42).toFloat()*.035f
        val lookY = if (touching) ((touchY-cy)/(h*.5f)).coerceIn(-1f,1f)*.08f else cos(time*.31).toFloat()*.018f
        val irisX = cx + lookX * eyeW
        val irisY = cy + lookY * eyeH
        val scaleY = 1f - (blink * .92f).coerceIn(0f,.92f)
        val cell = max(5f, eyeW / 112f)
        paint.typeface = Typeface.create("monospace", Typeface.NORMAL)
        paint.textSize = cell * 1.05f
        paint.textAlign = Paint.Align.CENTER

        for (iy in 0 until 54) {
            val ny = (iy - 26.5f) / 26.5f
            for (ix in 0 until 116) {
                val nx = (ix - 57.5f) / 57.5f
                val taper = 0.10f + 0.90f * (1f - abs(nx).pow(1.7f))
                val yLimit = taper * scaleY
                if (abs(ny) > yLimit) continue
                val x = cx + nx * eyeW * .5f
                val y = cy + ny * eyeH * .5f * scaleY
                val dx = (x-irisX)/(eyeW*.205f)
                val dy = (y-irisY)/(eyeH*.50f)
                val r = sqrt(dx*dx + dy*dy)
                val edge = abs(abs(ny)-yLimit)
                val random = abs(sin(ix*12.9898 + iy*78.233)) * 43758.5
                val idx = (random % 1.0).toFloat()
                val isLash = edge < .045f && (iy % 3 == 0 || abs(nx) > .84f)
                val isIris = r < 1f
                val pupil = sqrt(((x-irisX)/(eyeW*.074f)).pow(2) + ((y-irisY)/(eyeH*.205f)).pow(2)) < 1f
                val ch = when {
                    pupil -> if (idx > .45f) '@' else '#'
                    isIris -> chars[(idx*(chars.length-1)).toInt()]
                    isLash -> if (idx > .35f) '/' else '\\'
                    else -> chars[(idx*(chars.length-1)).toInt()]
                }
                val alpha = when {
                    pupil -> 235
                    isLash -> 180
                    isIris -> (105 + 125*(1f-r)).toInt().coerceIn(90,230)
                    else -> (30 + 95*(1f-abs(ny))).toInt().coerceIn(18,130)
                }
                paint.color = when {
                    pupil -> Color.argb(alpha, 8, 7, 6)
                    isLash -> Color.argb(alpha, 145, 65, 55)
                    isIris -> {
                        val k = ((1f-r).coerceIn(0f,1f)*3).toInt().coerceIn(0,3)
                        Color.argb(alpha, Color.red(browns[k]), Color.green(browns[k]), Color.blue(browns[k]))
                    }
                    else -> Color.argb(alpha, 145, 112, 98)
                }
                canvas.drawText(ch.toString(), x, y, paint)
            }
        }
        if (scaleY > .35f) {
            paint.color = Color.argb(190, 225, 210, 190)
            paint.textSize = cell * 1.5f
            canvas.drawText("·", irisX-eyeW*.035f, irisY-eyeH*.075f, paint)
        }
    }
}
