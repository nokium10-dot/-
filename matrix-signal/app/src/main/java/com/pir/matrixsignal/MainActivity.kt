package com.pir.matrixsignal

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.graphics.*
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.*
import android.content.Context
import android.graphics.RectF
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.ArrayDeque
import java.util.Locale
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

private data class Riddle(
    val title: String,
    val clue: String,
    val answer: String,
    val fragment: String,
    val hints: List<String>
)

private val RIDDLES = listOf(
    Riddle("01 · СДВИГ", "Шифр Цезаря: в записи FDW каждую букву сдвинули на три позиции вперёд. Верни буквы назад.", "cat", "t",
        listOf("Сдвигай F, D и W в обратную сторону.", "F превращается в C, D — в A.", "Последняя буква получившегося слова — нужный фрагмент.")),
    Riddle("02 · ЗНАК", "В сообщениях точка отделяет имя узла от его продолжения. Как называется этот знак?", "точка", ".",
        listOf("Это не запятая и не двоеточие.", "Она выглядит как маленький круг внизу строки.", "Ответ — название знака препинания.")),
    Riddle("03 · ПЕРЕВОД", "В старом журнале слово «матрица» записано по-английски. Восстанови его.", "matrix", "m",
        listOf("Ищи название фильма и математической структуры.", "В слове шесть букв.", "Начинается на M и заканчивается на X.")),
    Riddle("04 · ЭХО", "На стене осталось слово OHCE. Система записывала его задом наперёд. Восстанови исходное слово.", "echo", "e",
        listOf("Прочитай четыре символа справа налево.", "Это то, что возвращает звук.", "Английское слово из четырёх букв.")),
    Riddle("05 · РАЗДЕЛИТЕЛЬ", "Нужен символ, который в адресах отделяет домен от пути к странице.", "слэш", "/",
        listOf("Это наклонная черта.", "Она смотрит снизу слева вверх направо.", "По-английски — slash.")),
    Riddle("06 · НОМЕР", "Алфавитный замок: A=1, B=2, C=3. Какой номер у буквы M?", "13", "m",
        listOf("Считай по пять: E=5, J=10.", "После J идут K и L.", "M — тринадцатая буква.")),
    Riddle("07 · АРХИВ", "Ключ спрятан в слове ARCHIVE. Возьми его первую букву и назови её латиницей.", "archive", "a",
        listOf("Не переводи всё слово.", "Нужен только первый символ.", "Это первая буква латинского алфавита.")),
    Riddle("08 · ДВОИЧНЫЙ СЛЕД", "Число 10100 записано в двоичной системе. Переведи его в десятичную и назови результат словами.", "20", "t",
        listOf("Разряды справа налево: 1, 2, 4, 8, 16.", "Сложи только разряды с единицами.", "16 + 4 = 20.")),
    Riddle("09 · СОСЕД", "В алфавите найди букву, которая стоит сразу после Q. Введи её.", "r", "r",
        listOf("После P идёт Q.", "Следующая буква — не S.", "Введи одну латинскую букву.")),
    Riddle("10 · КОРОТКИЙ СИГНАЛ", "В азбуке Морзе сигнал ·· означает одну латинскую букву. Какую?", "i", "i",
        listOf("Один сигнал · — это E.", "Два коротких сигнала подряд.", "Ответ — буква между H и J.")),
    Riddle("11 · НЕИЗВЕСТНОЕ", "В выражении 5 × 5 = 25 знак умножения похож на букву. Назови эту букву.", "x", "x",
        listOf("Посмотри на форму знака умножения.", "Его часто используют вместо неизвестного.", "Это латинская буква X.")),
    Riddle("12 · ВОЗВРАЩЕНИЕ", "Система спрашивает: какое английское слово означает «дом», место, куда возвращаются?", "home", "h",
        listOf("Это не house: речь о чувстве места.", "Четыре буквы.", "Начинается на H.")),
    Riddle("13 · ГЛАСНАЯ", "В ряду A, E, I, O, U какая гласная стоит второй? Введи её название — сам символ.", "e", "e",
        listOf("Ряд начинается с A.", "После A идёт следующая гласная.", "Нужна одна буква.")),
    Riddle("14 · НАЧАЛО", "Как называется первая буква латинского алфавита? Введи её.", "a", "a",
        listOf("Алфавит начинается не с B.", "Это первая буква в слове ALPHA.", "Один символ: A.")),
    Riddle("15 · ASCII", "В таблице ASCII десятичное число 100 обозначает строчную латинскую букву. Какую?", "d", "d",
        listOf("Не путай десятичное число с двоичным.", "Код 97 — это a; дальше b, c, d.", "Ответ — четвёртая буква алфавита.")),
    Riddle("16 · РИМСКИЙ КОД", "Римская цифра I обозначает единицу. На какую латинскую букву она похожа?", "i", "i",
        listOf("Это вертикальная черта.", "В латинице есть буква с точкой сверху.", "Введи строчную i.")),
    Riddle("17 · ПРОПУСК", "В последовательности K, L, M, ?, O пропущена одна буква. Какая?", "n", "n",
        listOf("Порядок латинского алфавита не меняется.", "После M идёт следующая буква.", "Ответ — одна строчная буква.")),
    Riddle("18 · ПОСЛЕДНИЙ КЛЮЧ", "В алфавите назови букву, которая идёт сразу после F.", "g", "g",
        listOf("F — шестая буква.", "Следующая — седьмая.", "Финальный символ — G."))
)

class MainActivity : Activity() {
    private lateinit var renderer: MatrixRenderer
    private lateinit var overlay: GameOverlay

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
        val root = FrameLayout(this)
        val surface = GLSurfaceView(this)
        surface.setEGLContextClientVersion(2)
        renderer = MatrixRenderer()
        surface.setRenderer(renderer)
        surface.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        surface.preserveEGLContextOnPause = true
        overlay = GameOverlay(this, renderer) { interact() }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        surfaceRef = surface
    }

    private var surfaceRef: GLSurfaceView? = null

    override fun onResume() { super.onResume(); surfaceRef?.onResume() }
    override fun onPause() { surfaceRef?.onPause(); super.onPause() }

    private fun interact() {
        val puzzleIndex = renderer.nearPuzzle
        if (puzzleIndex >= 0) {
            openRiddle(puzzleIndex)
            return
        }
        if (renderer.nearExit) {
            if (renderer.solvedCount == RIDDLES.size) showEnding()
            else Toast.makeText(this, "ВЫХОД ЗАКРЫТ. НАЙДИ ВСЕ 18 ФРАГМЕНТОВ.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "ПОДОЙДИ К СВЕТЯЩЕМУСЯ ТЕРМИНАЛУ.", Toast.LENGTH_SHORT).show()
    }

    private fun openRiddle(index: Int) {
        val riddle = RIDDLES[index]
        var hintLevel = 0
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val clue = TextView(this).apply {
            text = riddle.clue
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        val hints = TextView(this).apply {
            text = "ПОДСКАЗКИ: нажми кнопку ниже, чтобы открыть первую."
            textSize = 14f
            setTextColor(Color.rgb(0, 170, 80))
            setPadding(0, dp(12), 0, dp(12))
        }
        val answer = EditText(this).apply {
            hint = "Введи ответ вручную"
            textSize = 17f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val hintButton = Button(this).apply {
            text = "ПОКАЗАТЬ ПОДСКАЗКУ 1/3"
            setOnClickListener {
                if (hintLevel < riddle.hints.size) {
                    hints.text = "ПОДСКАЗКА " + (hintLevel + 1) + "/3\n" + riddle.hints[hintLevel]
                    hintLevel++
                    text = if (hintLevel < riddle.hints.size) "СЛЕДУЮЩАЯ ПОДСКАЗКА " + (hintLevel + 1) + "/3" else "ВСЕ ПОДСКАЗКИ ОТКРЫТЫ"
                    isEnabled = hintLevel < riddle.hints.size
                }
            }
        }
        layout.addView(clue)
        layout.addView(hints)
        layout.addView(hintButton)
        layout.addView(answer)
        val dialog = AlertDialog.Builder(this)
            .setTitle(riddle.title + "  ·  ФРАГМЕНТ " + (index + 1) + "/18")
            .setView(layout)
            .setNegativeButton("ВЕРНУТЬСЯ", null)
            .setPositiveButton("ПРОВЕРИТЬ", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val given = normalize(answer.text.toString())
                val expected = normalize(riddle.answer)
                if (given == expected) {
                    renderer.solve(index)
                    dialog.dismiss()
                    Toast.makeText(this, "ФРАГМЕНТ ПОЛУЧЕН: " + riddle.fragment + "  ·  " + renderer.solvedCount + "/18", Toast.LENGTH_LONG).show()
                    if (renderer.solvedCount == RIDDLES.size) {
                        AlertDialog.Builder(this)
                            .setTitle("МАРШРУТ ВОССТАНОВЛЕН")
                            .setMessage("Все 18 фрагментов собраны. Последний проход открыт. Найди выход в глубине комплекса.")
                            .setPositiveButton("ПОНЯТНО", null)
                            .show()
                    }
                } else {
                    Toast.makeText(this, "НЕВЕРНО. ИСПОЛЬЗУЙ ПОДСКАЗКИ И ПРОВЕРЬ ЗАПИСЬ.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun showEnding() {
        AlertDialog.Builder(this)
            .setTitle("СИГНАЛ ВОССТАНОВЛЕН")
            .setMessage("Ты прошёл комплекс и собрал все части адреса.\n\n t.me/matrixheading")
            .setPositiveButton("ЗАВЕРШИТЬ", null)
            .show()
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace('ё', 'е').filter { it.isLetterOrDigit() }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

private class GameOverlay(
    context: Context,
    private val renderer: MatrixRenderer,
    private val onInteract: () -> Unit
) : View(context) {
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("monospace", Typeface.BOLD)
        color = Color.rgb(80, 255, 130)
    }
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(135, 0, 8, 4) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 230, 75)
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val buttonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 0, 35, 18) }
    private var moveId = -1
    private var lookId = -1
    private var joyX = 0f
    private var joyY = 0f
    private var lookX = 0f
    private var lookY = 0f
    private val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 14f * density
        canvas.drawRoundRect(RectF(14f, 12f, w * .53f, 60f * density), 9f, 9f, dimPaint)
        canvas.drawText("M A T R I X  //  THE SIGNAL", 25f, 31f * density, textPaint)
        textPaint.textSize = 11f * density
        canvas.drawText("ФРАГМЕНТЫ  " + renderer.solvedCount + "/18    ·    СЕКТОР " + renderer.currentSector, 25f, 49f * density, textPaint)

        val cx = w * .16f
        val cy = h * .79f
        val radius = 62f * density
        canvas.drawCircle(cx, cy, radius, dimPaint)
        canvas.drawCircle(cx, cy, radius, linePaint)
        canvas.drawCircle(cx + renderer.moveX * radius * .55f, cy - renderer.moveY * radius * .55f, radius * .28f, buttonPaint)
        canvas.drawCircle(cx + renderer.moveX * radius * .55f, cy - renderer.moveY * radius * .55f, radius * .28f, linePaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 10f * density
        canvas.drawText("ХОДЬБА", cx, cy + radius + 17f * density, textPaint)

        val bx = RectF(w - 165f * density, h - 102f * density, w - 18f * density, h - 25f * density)
        canvas.drawRoundRect(bx, 14f, 14f, buttonPaint)
        canvas.drawRoundRect(bx, 14f, 14f, linePaint)
        textPaint.textSize = 12f * density
        val label = when {
            renderer.nearPuzzle >= 0 -> "ИЗУЧИТЬ УЗЕЛ"
            renderer.nearExit -> "ОТКРЫТЬ ВЫХОД"
            else -> "ВЗАИМОДЕЙСТВИЕ"
        }
        canvas.drawText(label, bx.centerX(), bx.centerY() + 4f * density, textPaint)

        textPaint.textSize = 10f * density
        textPaint.color = Color.argb(200, 150, 255, 175)
        canvas.drawText("ПРАВАЯ ЧАСТЬ ЭКРАНА — ПОВОРОТ КАМЕРЫ", w * .63f, h - 18f * density, textPaint)
        textPaint.color = Color.rgb(80, 255, 130)

        val midX = w * .5f
        val midY = h * .5f
        canvas.drawLine(midX - 9f, midY, midX + 9f, midY, linePaint)
        canvas.drawLine(midX, midY - 9f, midX, midY + 9f, linePaint)

        if (renderer.nearPuzzle >= 0 || renderer.nearExit) {
            val prompt = if (renderer.nearPuzzle >= 0) "СИГНАЛ ОБНАРУЖЕН · НАЖМИ «ИЗУЧИТЬ УЗЕЛ»" else "ВЫХОД ОБНАРУЖЕН"
            textPaint.textSize = 12f * density
            canvas.drawRoundRect(RectF(w * .25f, h * .68f, w * .75f, h * .68f + 32f * density), 8f, 8f, dimPaint)
            canvas.drawText(prompt, w * .5f, h * .68f + 21f * density, textPaint)
        }
        postInvalidateDelayed(80)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val w = width.toFloat()
        val h = height.toFloat()
        val button = RectF(w - 180f * density, h - 120f * density, w, h)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val index = event.actionIndex
                val id = event.getPointerId(index)
                val x = event.getX(index)
                val y = event.getY(index)
                if (button.contains(x, y)) {
                    onInteract()
                    return true
                }
                if (x < w * .43f && y > h * .42f && moveId == -1) {
                    moveId = id
                    joyX = x
                    joyY = y
                    updateMove(x, y)
                } else if (lookId == -1) {
                    lookId = id
                    lookX = x
                    lookY = y
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (id == moveId) updateMove(x, y)
                    if (id == lookId) {
                        val dx = x - lookX
                        val dy = y - lookY
                        renderer.look(dx, dy)
                        lookX = x
                        lookY = y
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val index = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else event.actionIndex
                if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.getPointerId(index) == moveId) {
                    moveId = -1
                    renderer.setMove(0f, 0f)
                }
                if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.getPointerId(index) == lookId) lookId = -1
                return true
            }
        }
        return true
    }

    private fun updateMove(x: Float, y: Float) {
        val max = 72f * density
        val dx = ((x - joyX) / max).coerceIn(-1f, 1f)
        val dy = ((joyY - y) / max).coerceIn(-1f, 1f)
        renderer.setMove(dx, dy)
    }
}

private data class MazeSpot(val x: Float, val z: Float)

private class MatrixRenderer : GLSurfaceView.Renderer {
    @Volatile var moveX = 0f
        private set
    @Volatile var moveY = 0f
        private set
    @Volatile var nearPuzzle = -1
        private set
    @Volatile var nearExit = false
        private set
    @Volatile var solvedCount = 0
        private set
    @Volatile var currentSector = 1
        private set
    private var solvedMask = 0
    private val size = 17
    private val gridSize = size * 2 + 1
    private val tile = 4f
    private val wallHeight = 4.1f
    private val walkable = Array(gridSize) { BooleanArray(gridSize) }
    private val terminals = ArrayList<MazeSpot>()
    private lateinit var exitSpot: MazeSpot
    private var px = tile * 1.5f
    private var pz = tile * 1.5f
    private var yaw = 0f
    private var pitch = 0f
    private var lastTime = 0L
    private var program = 0
    private var texture = 0
    private var worldMesh: GpuMesh? = null
    private var terminalMesh: GpuMesh? = null
    private var aPosition = 0
    private var aUv = 0
    private var aColor = 0
    private var uMvp = 0
    private var uTexture = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)
    private val random = Random(20261221)

    init { generateMaze() }

    fun setMove(x: Float, y: Float) {
        moveX = if (abs(x) < .08f) 0f else x
        moveY = if (abs(y) < .08f) 0f else y
    }

    fun look(dx: Float, dy: Float) {
        yaw += dx * .006f
        pitch = (pitch + dy * .0035f).coerceIn(-.65f, .65f)
    }

    fun solve(index: Int) {
        if (index in RIDDLES.indices && (solvedMask and (1 shl index)) == 0) {
            solvedMask = solvedMask or (1 shl index)
            solvedCount = Integer.bitCount(solvedMask)
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.0f, 0.012f, 0.006f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aUv = GLES20.glGetAttribLocation(program, "aUv")
        aColor = GLES20.glGetAttribLocation(program, "aColor")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uTexture = GLES20.glGetUniformLocation(program, "uTexture")
        texture = createGlyphTexture()
        buildMeshes()
        lastTime = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        Matrix.perspectiveM(projection, 0, 72f, width.toFloat() / max(1, height), .1f, 230f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastTime) / 1_000_000_000f).coerceIn(0f, .045f)
        lastTime = now
        movePlayer(dt)
        updateNearby()
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val cp = cos(pitch)
        Matrix.setLookAtM(
            view, 0,
            px, 1.72f, pz,
            px + sin(yaw) * cp, 1.72f + sin(pitch), pz - cos(yaw) * cp,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(mvp, 0, projection, 0, view, 0)
        GLES20.glUseProgram(program)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(uTexture, 0)
        worldMesh?.draw(aPosition, aUv, aColor)
        terminalMesh?.draw(aPosition, aUv, aColor)
    }

    private fun movePlayer(dt: Float) {
        val forward = moveY
        val side = moveX
        if (abs(forward) < .01f && abs(side) < .01f) return
        var dx = (sin(yaw) * forward + cos(yaw) * side) * 5.3f * dt
        var dz = (-cos(yaw) * forward + sin(yaw) * side) * 5.3f * dt
        val len = sqrt(dx * dx + dz * dz)
        if (len > 5.3f * dt) { dx *= (5.3f * dt / len); dz *= (5.3f * dt / len) }
        if (canStand(px + dx, pz)) px += dx
        if (canStand(px, pz + dz)) pz += dz
    }

    private fun canStand(x: Float, z: Float): Boolean {
        return gridOpen(x, z) && gridOpen(x + .35f, z) && gridOpen(x - .35f, z) &&
                gridOpen(x, z + .35f) && gridOpen(x, z - .35f)
    }

    private fun gridOpen(x: Float, z: Float): Boolean {
        val col = floor(x / tile).toInt()
        val row = floor(z / tile).toInt()
        return row in 0 until gridSize && col in 0 until gridSize && walkable[row][col]
    }

    private fun updateNearby() {
        var closest = -1
        var best = 5.1f
        for (i in terminals.indices) {
            if ((solvedMask and (1 shl i)) != 0) continue
            val dx = terminals[i].x - px
            val dz = terminals[i].z - pz
            val d = sqrt(dx * dx + dz * dz)
            if (d < best) { best = d; closest = i }
        }
        nearPuzzle = closest
        val ex = exitSpot.x - px
        val ez = exitSpot.z - pz
        nearExit = sqrt(ex * ex + ez * ez) < 6.0f
        currentSector = min(18, solvedCount + 1)
    }

    private fun generateMaze() {
        val visited = Array(size) { BooleanArray(size) }
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(Pair(0, 0))
        visited[0][0] = true
        walkable[1][1] = true
        val directions = listOf(Pair(-1, 0), Pair(1, 0), Pair(0, -1), Pair(0, 1))
        while (stack.isNotEmpty()) {
            val current = stack.peekLast()
            val options = directions.filter { (dr, dc) ->
                val nr = current.first + dr
                val nc = current.second + dc
                nr in 0 until size && nc in 0 until size && !visited[nr][nc]
            }
            if (options.isEmpty()) {
                stack.removeLast()
            } else {
                val direction = options[random.nextInt(options.size)]
                val nr = current.first + direction.first
                val nc = current.second + direction.second
                walkable[2 * current.first + 1 + direction.first][2 * current.second + 1 + direction.second] = true
                walkable[2 * nr + 1][2 * nc + 1] = true
                visited[nr][nc] = true
                stack.addLast(Pair(nr, nc))
            }
        }

        val parent = Array(size) { Array(size) { Pair(-1, -1) } }
        val seen = Array(size) { BooleanArray(size) }
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(Pair(0, 0))
        seen[0][0] = true
        var far = Pair(0, 0)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            far = node
            for ((dr, dc) in directions) {
                val nr = node.first + dr
                val nc = node.second + dc
                if (nr !in 0 until size || nc !in 0 until size || seen[nr][nc]) continue
                val passageRow = 2 * node.first + 1 + dr
                val passageCol = 2 * node.second + 1 + dc
                if (walkable[passageRow][passageCol]) {
                    seen[nr][nc] = true
                    parent[nr][nc] = node
                    queue.add(Pair(nr, nc))
                }
            }
        }
        val path = ArrayList<Pair<Int, Int>>()
        var node = far
        path.add(node)
        while (node != Pair(0, 0)) {
            node = parent[node.first][node.second]
            if (node.first < 0) break
            path.add(node)
        }
        path.reverse()
        if (path.size < RIDDLES.size + 2) {
            // Fixed fallback: a generated maze should always have a long route, but keep placement safe.
            for (i in 0 until RIDDLES.size) {
                val r = 1 + (i % (size - 2))
                val c = 1 + ((i * 3) % (size - 2))
                terminals.add(MazeSpot((2 * c + 1.5f) * tile, (2 * r + 1.5f) * tile))
            }
        } else {
            for (i in RIDDLES.indices) {
                val pathIndex = ((i + 1) * (path.size - 1) / (RIDDLES.size + 1)).coerceIn(1, path.size - 2)
                val cell = path[pathIndex]
                terminals.add(MazeSpot((2 * cell.second + 1.5f) * tile, (2 * cell.first + 1.5f) * tile))
            }
        }
        exitSpot = MazeSpot((2 * far.second + 1.5f) * tile, (2 * far.first + 1.5f) * tile)
        if (path.size > 1) {
            val dx = path[1].second - path[0].second
            val dz = path[1].first - path[0].first
            yaw = atan2(dx.toFloat(), -dz.toFloat())
        }
    }

    private fun buildMeshes() {
        val world = MeshBuilder()
        val marker = MeshBuilder()
        for (row in 0 until gridSize) {
            for (col in 0 until gridSize) {
                if (!walkable[row][col]) continue
                val x0 = col * tile
                val x1 = x0 + tile
                val z0 = row * tile
                val z1 = z0 + tile
                world.quad(x0, 0f, z0, x1, 0f, z0, x1, 0f, z1, x0, 0f, z1, .10f, .38f, .17f)
                world.quad(x0, wallHeight, z1, x1, wallHeight, z1, x1, wallHeight, z0, x0, wallHeight, z0, .08f, .32f, .14f)
                if (!isOpen(row - 1, col)) world.quad(x0, 0f, z0, x1, 0f, z0, x1, wallHeight, z0, x0, wallHeight, z0, .25f, .88f, .40f)
                if (!isOpen(row + 1, col)) world.quad(x1, 0f, z1, x0, 0f, z1, x0, wallHeight, z1, x1, wallHeight, z1, .22f, .72f, .34f)
                if (!isOpen(row, col - 1)) world.quad(x0, 0f, z1, x0, 0f, z0, x0, wallHeight, z0, x0, wallHeight, z1, .20f, .78f, .34f)
                if (!isOpen(row, col + 1)) world.quad(x1, 0f, z0, x1, 0f, z1, x1, wallHeight, z1, x1, wallHeight, z0, .20f, .78f, .34f)
            }
        }
        for (i in terminals.indices) {
            val spot = terminals[i]
            val active = (solvedMask and (1 shl i)) == 0
            val color = if (active) Triple(.18f, 1f, .38f) else Triple(.05f, .42f, .18f)
            marker.cube(spot.x, .68f, spot.z, 1.15f, 1.35f, 1.15f, color.first, color.second, color.third)
            marker.cube(spot.x, 1.42f, spot.z, 1.5f, .12f, 1.5f, .18f, .9f, .35f)
            marker.cube(spot.x, 2.0f, spot.z, .16f, .95f, .16f, .08f, .72f, .25f)
        }
        marker.cube(exitSpot.x, 1.8f, exitSpot.z, 2.4f, 2.8f, .3f, .08f, .9f, .3f)
        marker.cube(exitSpot.x, 1.8f, exitSpot.z, .3f, 2.8f, 2.4f, .08f, .9f, .3f)
        worldMesh = GpuMesh(world.toArray())
        terminalMesh = GpuMesh(marker.toArray())
    }

    private fun isOpen(row: Int, col: Int): Boolean =
        row in 0 until gridSize && col in 0 until gridSize && walkable[row][col]

    private fun createGlyphTexture(): Int {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(0, 8, 3))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("monospace", Typeface.BOLD)
            textSize = 18f
        }
        val chars = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ<>[]{}#$%&@"
        for (col in 0 until 24) {
            val x = col * 22f + 4f
            for (row in 0 until 28) {
                paint.color = Color.argb(70 + random.nextInt(170), 0, 210 + random.nextInt(46), 55 + random.nextInt(90))
                canvas.drawText(chars[random.nextInt(chars.length)].toString(), x, row * 19f + 16f, paint)
            }
        }
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        return ids[0]
    }

    private fun createProgram(vertex: String, fragment: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragment)
        return GLES20.glCreateProgram().also { id ->
            GLES20.glAttachShader(id, vs)
            GLES20.glAttachShader(id, fs)
            GLES20.glLinkProgram(id)
            val status = IntArray(1)
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) throw IllegalStateException(GLES20.glGetProgramInfoLog(id))
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, source)
        GLES20.glCompileShader(id)
        val status = IntArray(1)
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) throw IllegalStateException(GLES20.glGetShaderInfoLog(id))
        return id
    }

    private class MeshBuilder {
        private val data = ArrayList<Float>(120000)
        fun quad(
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            x4: Float, y4: Float, z4: Float,
            r: Float, g: Float, b: Float
        ) {
            vertex(x1, y1, z1, 0f, 0f, r, g, b)
            vertex(x2, y2, z2, 1f, 0f, r, g, b)
            vertex(x3, y3, z3, 1f, 1f, r, g, b)
            vertex(x1, y1, z1, 0f, 0f, r, g, b)
            vertex(x3, y3, z3, 1f, 1f, r, g, b)
            vertex(x4, y4, z4, 0f, 1f, r, g, b)
        }
        fun cube(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, r: Float, g: Float, b: Float) {
            val x0 = cx - sx / 2f; val x1 = cx + sx / 2f
            val y0 = cy - sy / 2f; val y1 = cy + sy / 2f
            val z0 = cz - sz / 2f; val z1 = cz + sz / 2f
            quad(x0,y0,z0, x1,y0,z0, x1,y1,z0, x0,y1,z0, r,g,b)
            quad(x1,y0,z1, x0,y0,z1, x0,y1,z1, x1,y1,z1, r,g,b)
            quad(x0,y0,z1, x0,y0,z0, x0,y1,z0, x0,y1,z1, r,g,b)
            quad(x1,y0,z0, x1,y0,z1, x1,y1,z1, x1,y1,z0, r,g,b)
            quad(x0,y1,z0, x1,y1,z0, x1,y1,z1, x0,y1,z1, r,g,b)
            quad(x0,y0,z1, x1,y0,z1, x1,y0,z0, x0,y0,z0, r,g,b)
        }
        private fun vertex(x: Float, y: Float, z: Float, u: Float, v: Float, r: Float, g: Float, b: Float) {
            data.add(x); data.add(y); data.add(z); data.add(u); data.add(v); data.add(r); data.add(g); data.add(b)
        }
        fun toArray(): FloatArray = data.toFloatArray()
    }

    private class GpuMesh(values: FloatArray) {
        private val buffer: FloatBuffer = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values); position(0) }
        private val count = values.size / 8
        fun draw(positionLoc: Int, uvLoc: Int, colorLoc: Int) {
            buffer.position(0)
            GLES20.glEnableVertexAttribArray(positionLoc)
            GLES20.glVertexAttribPointer(positionLoc, 3, GLES20.GL_FLOAT, false, 32, buffer)
            buffer.position(3)
            GLES20.glEnableVertexAttribArray(uvLoc)
            GLES20.glVertexAttribPointer(uvLoc, 2, GLES20.GL_FLOAT, false, 32, buffer)
            buffer.position(5)
            GLES20.glEnableVertexAttribArray(colorLoc)
            GLES20.glVertexAttribPointer(colorLoc, 3, GLES20.GL_FLOAT, false, 32, buffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
            GLES20.glDisableVertexAttribArray(positionLoc)
            GLES20.glDisableVertexAttribArray(uvLoc)
            GLES20.glDisableVertexAttribArray(colorLoc)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec3 aPosition;
            attribute vec2 aUv;
            attribute vec3 aColor;
            uniform mat4 uMvp;
            varying vec2 vUv;
            varying vec3 vColor;
            void main() {
                gl_Position = uMvp * vec4(aPosition, 1.0);
                vUv = aUv;
                vColor = aColor;
            }
        """
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexture;
            varying vec2 vUv;
            varying vec3 vColor;
            void main() {
                vec3 tex = texture2D(uTexture, vUv * 2.0).rgb;
                gl_FragColor = vec4(tex * vColor, 1.0);
            }
        """
    }
}
