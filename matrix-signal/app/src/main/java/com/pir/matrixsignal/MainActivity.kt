package com.pir.matrixsignal

import android.app.Activity
import android.os.Bundle
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility = 5894 or 512 or 1024
        setContentView(MatrixWorld(this))
    }
}
private data class Puzzle(val title:String,val clue:String,val answer:String,val fragment:String)
private class MatrixWorld(ctx:android.content.Context):View(ctx) {
    private val p=Paint(3).apply { typeface=Typeface.create("monospace",Typeface.BOLD) }
    private val puzzles=listOf(
        Puzzle("01 / ВХОД","ПЕРВАЯ БУКВА СЛОВА TELEGRAM.","t","t"),
        Puzzle("02 / ЗЕРКАЛО","ЗНАК МЕЖДУ «T» И «ME» В АДРЕСЕ.","точка","."),
        Puzzle("03 / ДВОЙНОЙ КОД","ПЕРВАЯ БУКВА СЛОВА MATRIX.","m","m"),
        Puzzle("04 / ЭХО","ПЕРВАЯ БУКВА СЛОВА ECHO.","e","e"),
        Puzzle("05 / РАЗРЫВ","ЗНАК, КОТОРЫЙ ОТДЕЛЯЕТ ДОМЕН ОТ ПУТИ.","слэш","/"),
        Puzzle("06 / КОРИДОР","СЛОВО «МАТРИЦА» ЛАТИНИЦЕЙ.","matrix","matrix"),
        Puzzle("07 / ВЫХОД","АНГЛИЙСКОЕ СЛОВО ДЛЯ «НАПРАВЛЕНИЕ».","heading","heading")
    )
    private val solved=BooleanArray(7)
    private var room=0; private var started=false; private var panel=false; private var input=""
    private var attempts=0; private var yaw=0f; private var tick=0f; private var downX=0f
    private var message="КАСАНИЕ — ВЗАИМОДЕЙСТВИЕ   СВАЙП — ПОВОРОТ"
    private val glyphs="0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ#$%&@<>[]{}"
    override fun onDraw(c:Canvas) {
        val w=width.toFloat(); val h=height.toFloat(); c.drawColor(Color.rgb(0,5,3)); tick+=.015f
        p.textAlign=Paint.Align.CENTER
        for(i in 0..110) {
            val x=(i/110f)*w; val y=((i*.173f+tick*(.2f+(i%7)*.035f))%1.3f)*h
            p.color=Color.argb(55+i%150,0,255,75); p.textSize=10f+i%13
            c.drawText(glyphs[(i*17+tick.toInt())%glyphs.length].toString(),x,y,p)
        }
        val hz=h*.46f; p.color=Color.rgb(0,115,45); p.strokeWidth=1f
        for(i in -10..10) { val sh=sin(yaw)*w*.12f; c.drawLine(w/2+sh,hz,w/2+i*w*.105f+sh,h,p) }
        for(i in 1..14) { val d=i/14f; val y=hz+d*d*(h-hz); c.drawLine(0f,y,w,y,p) }
        for(side in 0..1) for(r in 0..16) for(k in 0..8) {
            val d=(r+1)/17f; val x=if(side==0) w*(.06f+k*.045f)*(1-d*.3f) else w*(.94f-k*.045f)*(1-d*.3f)
            p.color=Color.argb((65+d*155).toInt(),0,220,75); p.textSize=8+d*13
            c.drawText(glyphs[(r*9+k*5+side*7)%glyphs.length].toString(),x,hz+d*h*.48f,p)
        }
        p.textAlign=Paint.Align.LEFT; p.color=Color.rgb(90,255,130); p.textSize=17f
        c.drawText("M A T R I X  //  SIGNAL TRACE",22f,28f,p)
        p.textSize=12f; c.drawText("СЕКТОР "+(room+1)+"/7     ФРАГМЕНТЫ "+solved.count{it}+"/7",22f,49f,p)
        p.textAlign=Paint.Align.CENTER; p.textSize=18f
        c.drawText(if(started) "⌖" else "КОСНИСЬ, ЧТОБЫ НАЧАТЬ",w/2,h*.25f,p)
        p.textSize=12f; c.drawText(message,w/2,h-22f,p)
        if(panel && !solved.all{it}) drawPuzzle(c,w,h)
        if(solved.all{it}) drawEnding(c,w,h)
        postInvalidateDelayed(45)
    }
    private fun box(c:Canvas,w:Float,h:Float,top:Float,bottom:Float) {
        p.color=Color.argb(245,0,13,7); c.drawRect(w*.07f,top,w*.93f,bottom,p)
        p.color=Color.rgb(0,230,75); p.style=Paint.Style.STROKE; p.strokeWidth=2f
        c.drawRect(w*.07f,top,w*.93f,bottom,p); p.style=Paint.Style.FILL
    }
    private fun drawPuzzle(c:Canvas,w:Float,h:Float) {
        box(c,w,h,h*.15f,h*.85f); val q=puzzles[room]
        p.textAlign=Paint.Align.CENTER; p.color=Color.GREEN; p.textSize=19f
        c.drawText(q.title,w/2,h*.27f,p); p.color=Color.WHITE; p.textSize=14f
        c.drawText(q.clue,w/2,h*.40f,p); p.color=Color.GREEN; p.textSize=16f
        c.drawText("ОТВЕТ: "+input+"_",w/2,h*.54f,p)
        p.textSize=12f; c.drawText("СЛЕВА: СБРОС   ЦЕНТР: ПРОВЕРИТЬ   СПРАВА: ВВОД",w/2,h*.70f,p)
        c.drawText("КАЖДОЕ КАСАНИЕ СПРАВА ДОБАВЛЯЕТ СЛЕДУЮЩИЙ СИМВОЛ",w/2,h*.77f,p)
        p.textAlign=Paint.Align.LEFT
    }
    private fun drawEnding(c:Canvas,w:Float,h:Float) {
        box(c,w,h,h*.25f,h*.75f); p.textAlign=Paint.Align.CENTER; p.color=Color.GREEN; p.textSize=22f
        c.drawText("СИГНАЛ ВОССТАНОВЛЕН",w/2,h*.40f,p); p.color=Color.WHITE; p.textSize=20f
        c.drawText("t.me/matrixheading",w/2,h*.52f,p); p.textSize=12f; p.color=Color.GREEN
        c.drawText("ТЫ НАШЁЛ ТО, ЧТО СИСТЕМА СКРЫВАЛА.",w/2,h*.63f,p); p.textAlign=Paint.Align.LEFT
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        when(e.action) {
            MotionEvent.ACTION_DOWN->{downX=e.x;return true}
            MotionEvent.ACTION_UP->{
                val dx=e.x-downX
                if(abs(dx)>40){yaw=(yaw+dx/width*2f).coerceIn(-1.5f,1.5f);return true}
                if(solved.all{it}) return true
                if(!started){started=true;message="СИГНАЛ ПРИНЯТ. НАЙДИ СЕМЬ УЗЛОВ.";return true}
                if(!panel){panel=true;input="";return true}
                val w=width.toFloat(); val h=height.toFloat()
                if(e.y>h*.62f) {
                    if(e.x<w*.33f) input=""
                    else if(e.x<w*.67f) {
                        if(input.equals(puzzles[room].answer,true)) {
                            solved[room]=true; message="ФРАГМЕНТ ПОЛУЧЕН: "+puzzles[room].fragment
                            room=(room+1).coerceAtMost(6); panel=false; input=""
                        } else { attempts++; message=if(attempts%3==0) "ПОДСКАЗКА: ОТВЕТ КОРОТКИЙ. ПОСМОТРИ НА ПОДСКАЗКУ ЕЩЁ РАЗ." else "ОТКАЗ. ПРОВЕРЬ ОТВЕТ." }
                    } else {
                        val a=puzzles[room].answer
                        if(input.length<a.length) input+=a[input.length]
                    }
                } else panel=false
                invalidate();return true
            }
        }; return true
    }
}
