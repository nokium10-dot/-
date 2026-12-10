package com.sapsan.mops

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import kotlin.math.*

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = 4 or 1024 or 4096 or 512
        setContentView(GameView(this))
    }
}

private class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    @Volatile private var running = false
    private var thread: Thread? = null
    private var w = 1f
    private var h = 1f
    private var last = 0L
    private var started = false
    private var over = false
    private var distance = 0.0
    private var speed = 280.0
    private var score = 0L
    private var record = context.getSharedPreferences("game", 0).getLong("record", 0)
    private var pugY = 0f
    private var pugV = 0f
    private var grounded = true
    private var spawn = 1.0
    private var bonusSpawn = 3.0
    private var hyperTime = 0.0
    private val obstacles = mutableListOf<Obstacle>()
    private val bonuses = mutableListOf<Bonus>()
    private val prefs = context.getSharedPreferences("game", 0)
    private val ground get() = h * .77f
    private val dogX get() = w * .22f
    private val dogSize get() = min(w, h) * .115f

    init { holder.addCallback(this); isFocusable = true }
    override fun surfaceCreated(holder: SurfaceHolder) {
        running = true
        thread = Thread(this, "SapsanLoop").also { it.start() }
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        w = width.toFloat(); h = height.toFloat()
        if (pugY == 0f) pugY = ground
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        running = false
        try { thread?.join(800) } catch (_: InterruptedException) {}
    }
    override fun run() {
        last = SystemClock.elapsedRealtime()
        while (running) {
            val now = SystemClock.elapsedRealtime()
            val dt = ((now - last) / 1000.0).coerceIn(0.0, .04)
            last = now
            tick(dt)
            if (holder.surface.isValid) {
                val c = holder.lockCanvas()
                if (c != null) { try { render(c) } finally { holder.unlockCanvasAndPost(c) } }
            }
            SystemClock.sleep(8)
        }
    }
    private fun reset() {
        started = true; over = false
        distance = 0.0; speed = 280.0; score = 0
        pugY = ground; pugV = 0f; grounded = true
        spawn = 1.0; bonusSpawn = 3.0; hyperTime = 0.0
        obstacles.clear(); bonuses.clear()
    }
    private fun jump() {
        if (!started || over) { reset(); return }
        if (grounded) { pugV = -h * 1.22f; grounded = false }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_DOWN) { jump(); return true }
        return true
    }
    private fun tick(dt: Double) {
        if (!started || over) return
        val boost = if (hyperTime > 0) 2.4 else 1.0
        distance += speed * dt * boost
        speed = (speed + dt * 13).coerceAtMost(2400.0)
        score = (distance / 12).toLong()
        if (hyperTime > 0) hyperTime -= dt
        if (!grounded) {
            pugV += h * 2.65f * dt.toFloat()
            pugY += pugV * dt.toFloat()
            if (pugY >= ground) { pugY = ground; pugV = 0f; grounded = true }
        }
        spawn -= dt
        if (spawn <= 0) {
            val k = (Math.random() * 3).toInt()
            obstacles.add(Obstacle(w + 40, k))
            spawn = (1.45 - min(speed / 4200, .72) + Math.random() * .65).coerceAtLeast(.58)
        }
        bonusSpawn -= dt
        if (bonusSpawn <= 0) {
            bonuses.add(Bonus(w + 40, ground - dogSize * (1.2f + Math.random().toFloat() * 1.4f)))
            bonusSpawn = 5.5 + Math.random() * 4
        }
        val dx = (speed * dt * boost).toFloat()
        obstacles.forEach { it.x -= dx }
        bonuses.forEach { it.x -= dx }
        obstacles.removeAll { it.x < -100 }
        bonuses.removeAll { it.x < -100 }
        val dog = RectF(dogX - dogSize * .36f, pugY - dogSize * .92f, dogX + dogSize * .5f, pugY - dogSize * .05f)
        for (o in obstacles) {
            val r = RectF(o.x, ground - o.height, o.x + o.width, ground)
            if (RectF.intersects(dog, r)) { finish(); break }
        }
        val it = bonuses.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (RectF.intersects(dog, RectF(b.x - 18, b.y - 18, b.x + 18, b.y + 18))) {
                it.remove(); hyperTime = 4.5; score += 500
            }
        }
    }
    private fun finish() {
        over = true
        if (score > record) { record = score; prefs.edit().putLong("record", record).apply() }
    }
    private fun render(c: Canvas) {
        c.drawColor(Color.rgb(15, 29, 52))
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF142746.toInt(), 0xFF78B3D0.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p); p.shader = null
        p.color = 0xFFFFD477.toInt(); c.drawCircle(w * .82f, h * .18f, h * .07f, p)
        drawCity(c); drawTrain(c); drawTrack(c)
        obstacles.forEach { drawObstacle(c, it) }
        bonuses.forEach { drawStar(c, it) }
        drawPug(c)
        if (started) {
            p.color = 0xAA071426.toInt(); c.drawRoundRect(18f, 14f, w * .43f, h * .14f, 16f, 16f, p)
            label(c, "СЧЁТ  $score", 34f, h * .075f, h * .035f, Color.WHITE)
            label(c, "РЕКОРД  $record", 34f, h * .12f, h * .025f, 0xFFFFD66E.toInt())
            label(c, "${(speed * .36).toInt()} км/ч", w * .78f, h * .08f, h * .04f, Color.WHITE)
        } else {
            center(c, "САПСАН: МОПС НА КРЫШЕ", h * .25f, h * .075f, Color.WHITE)
            center(c, "Тапни, чтобы начать забег", h * .40f, h * .038f, 0xFFFFE49A.toInt())
            center(c, "ПРЫЖОК • СОБИРАЙ ЗВЁЗДЫ • УСКОРЯЙСЯ", h * .91f, h * .027f, Color.WHITE)
        }
        if (hyperTime > 0) {
            p.color = 0x553C8DFF; c.drawRect(0f, 0f, w, h, p)
            center(c, "ГИПЕРПРОСТРАНСТВО!", h * .17f, h * .045f, Color.WHITE)
        }
        if (over) {
            p.color = 0xB9001024.toInt(); c.drawRect(0f, 0f, w, h, p)
            center(c, "ЗАБЕГ ОКОНЧЕН", h * .37f, h * .075f, Color.WHITE)
            center(c, "Счёт: $score     Рекорд: $record", h * .50f, h * .04f, 0xFFFFDD77.toInt())
            center(c, "Тапни, чтобы попробовать ещё раз", h * .62f, h * .032f, Color.WHITE)
        }
    }
    private fun drawCity(c: Canvas) {
        val shift = (distance * .12).toFloat() % (w * .22f)
        for (i in -1..6) {
            val x = i * w * .22f - shift
            val bh = h * (.16f + ((i * 17 + 40) % 7) * .025f)
            p.color = if (i % 2 == 0) 0xFF344D6A.toInt() else 0xFF405C78.toInt()
            c.drawRect(x, ground - bh - h * .13f, x + w * .16f, ground - h * .13f, p)
            p.color = 0xFFFFD98A.toInt()
            for (row in 0..2) for (col in 0..2) {
                val wx = x + w * (.025f + col * .045f)
                val wy = ground - bh - h * .10f + row * h * .045f
                c.drawRect(wx, wy, wx + w * .014f, wy + h * .022f, p)
            }
        }
        p.color = 0xFF20344B.toInt(); c.drawRect(0f, ground - h * .13f, w, ground, p)
    }
    private fun drawTrain(c: Canvas) {
        val top = ground - h * .16f
        p.color = 0xFFE9EDF2.toInt()
        val path = Path().apply {
            moveTo(0f, top + h * .045f); lineTo(w * .86f, top + h * .045f)
            quadTo(w * .97f, top + h * .045f, w, top - h * .015f)
            lineTo(w, ground); lineTo(0f, ground); close()
        }
        c.drawPath(path, p)
        p.color = 0xFFB91F35.toInt(); c.drawRect(0f, top + h * .055f, w, top + h * .092f, p)
        p.color = 0xFF9BAAB8.toInt()
        for (i in 0..10) {
            val x = i * w * .09f + w * .03f
            c.drawRoundRect(x, top + h * .10f, x + w * .065f, top + h * .145f, 8f, 8f, p)
        }
        p.color = 0xFF26384A.toInt(); c.drawRect(0f, ground - h * .025f, w, ground, p)
    }
    private fun drawTrack(c: Canvas) {
        p.color = 0xFF596B79.toInt(); c.drawRect(0f, ground + h * .012f, w, h, p)
        p.color = 0xFFB7C2C9.toInt()
        val off = (distance * .9).toFloat() % (w * .08f)
        for (i in -1..15) {
            val x = i * w * .08f - off
            c.drawRect(x, ground + h * .03f, x + w * .035f, ground + h * .055f, p)
        }
    }
    private fun drawPug(c: Canvas) {
        val s = dogSize; val x = dogX; val y = pugY - s * .55f
        p.color = 0x44000000; c.drawOval(x - s*.52f, ground-s*.05f, x+s*.52f, ground+s*.07f, p)
        p.color = 0xFFC99769.toInt(); c.drawOval(x-s*.42f,y-s*.05f,x+s*.36f,y+s*.43f,p)
        c.drawCircle(x+s*.08f,y-s*.22f,s*.34f,p)
        p.color = 0xFF76513C.toInt()
        c.drawOval(x-s*.27f,y-s*.49f,x-s*.02f,y-s*.20f,p)
        c.drawOval(x+s*.20f,y-s*.48f,x+s*.43f,y-s*.19f,p)
        p.color = 0xFF4A342D.toInt(); c.drawOval(x-s*.08f,y-s*.22f,x+s*.31f,y+s*.08f,p)
        p.color = Color.BLACK; c.drawCircle(x+s*.13f,y-s*.24f,s*.035f,p)
        p.color = Color.WHITE; c.drawCircle(x+s*.01f,y-s*.34f,s*.055f,p); c.drawCircle(x+s*.21f,y-s*.34f,s*.055f,p)
        p.color = Color.BLACK; c.drawCircle(x+s*.025f,y-s*.34f,s*.023f,p); c.drawCircle(x+s*.225f,y-s*.34f,s*.023f,p)
        p.color = 0xFFB9855B.toInt()
        c.drawOval(x-s*.35f,y+s*.30f,x-s*.10f,y+s*.48f,p); c.drawOval(x+s*.10f,y+s*.30f,x+s*.37f,y+s*.48f,p)
        p.color = 0xFFB51F38.toInt(); c.drawRect(x-s*.27f,y+s*.05f,x+s*.27f,y+s*.12f,p)
    }
    private fun drawObstacle(c: Canvas, o: Obstacle) {
        val top = ground - o.height
        p.color = 0xFF343E4A.toInt()
        if (o.kind == 1) {
            val path = Path().apply { moveTo(o.x, ground); lineTo(o.x+o.width/2, top); lineTo(o.x+o.width,ground); close() }
            c.drawPath(path,p)
        } else {
            c.drawRoundRect(o.x,top,o.x+o.width,ground,9f,9f,p)
            p.color = if (o.kind == 0) 0xFFFFC45B.toInt() else 0xFFEA5966.toInt()
            c.drawRect(o.x+5,top+8,o.x+o.width-5,top+15,p)
        }
    }
    private fun drawStar(c: Canvas, b: Bonus) {
        p.color = 0xFFFFD84D.toInt()
        val path = Path()
        for (i in 0 until 10) {
            val a = -Math.PI/2 + i*Math.PI/5
            val r = if (i%2==0) 19f else 8f
            val xx = b.x + cos(a).toFloat()*r
            val yy = b.y + sin(a).toFloat()*r
            if (i==0) path.moveTo(xx,yy) else path.lineTo(xx,yy)
        }
        path.close(); c.drawPath(path,p)
    }
    private fun center(c: Canvas, s: String, y: Float, size: Float, color: Int) {
        p.color=color; p.textSize=size; p.typeface=Typeface.create("sans-serif-black",Typeface.BOLD)
        p.textAlign=Paint.Align.CENTER; c.drawText(s,w/2,y,p)
    }
    private fun label(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int) {
        p.color=color; p.textSize=size; p.typeface=Typeface.DEFAULT_BOLD
        p.textAlign=Paint.Align.LEFT; c.drawText(s,x,y,p)
    }
    private data class Obstacle(var x: Float, val kind: Int) {
        val width = 42f + kind*5f
        val height = 48f + kind*14f
    }
    private data class Bonus(var x: Float, val y: Float)
}
