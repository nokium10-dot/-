package com.pirtech.piriconscale

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private var percent = PirIconScaleApp.DEFAULT_PERCENT
    private lateinit var valueText: TextView
    private lateinit var scaleSeek: SeekBar
    private lateinit var enabledCheck: CheckBox
    private val worker = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val app = application as PirIconScaleApp
        val local = app.localPreferences()
        percent = local.getInt(PirIconScaleApp.KEY_PERCENT, PirIconScaleApp.DEFAULT_PERCENT).coerceIn(100, 150)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(24))
            setBackgroundColor(Color.rgb(17, 17, 22))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }

        root.addView(TextView(this).apply {
            text = "PIR ICON SCALE"
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Увеличение значков POCO Launcher"
            textSize = 15f
            setTextColor(Color.rgb(190, 188, 202))
            setPadding(0, dp(7), 0, dp(22))
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(Color.rgb(31, 30, 39))
        }
        root.addView(card, matchWrap())

        enabledCheck = CheckBox(this).apply {
            text = "Включить изменение размера"
            textSize = 16f
            setTextColor(Color.WHITE)
            isChecked = local.getBoolean(PirIconScaleApp.KEY_ENABLED, true)
            buttonTintList = android.content.res.ColorStateList.valueOf(Color.rgb(184, 164, 255))
        }
        card.addView(enabledCheck)

        valueText = TextView(this).apply {
            text = "$percent%"
            textSize = 31f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.rgb(216, 205, 255))
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(6))
        }
        card.addView(valueText)

        scaleSeek = SeekBar(this).apply {
            max = 50
            progress = percent - 100
            progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(184, 164, 255))
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.rgb(220, 210, 255))
        }
        card.addView(scaleSeek)
        scaleSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                percent = 100 + progress
                valueText.text = "$percent%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        card.addView(TextView(this).apply {
            text = "100% — исходный размер                      150% — максимум модуля"
            textSize = 11f
            setTextColor(Color.rgb(157, 155, 169))
            setPadding(0, dp(7), 0, dp(4))
        })

        root.addView(TextView(this).apply {
            text = "Меняется только размер обычных значков приложений на рабочем столе. Папки и виджеты не масштабируются."
            textSize = 14f
            setTextColor(Color.rgb(218, 216, 226))
            setPadding(0, dp(20), 0, dp(5))
        })
        root.addView(TextView(this).apply {
            text = "Целевая сборка: POCO Launcher RELEASE-8.01.03.346"
            textSize = 12f
            setTextColor(Color.rgb(157, 155, 169))
            setPadding(0, dp(8), 0, dp(18))
        })
        root.addView(TextView(this).apply {
            text = "В Vector включи Pir Icon Scale и оставь в области действия только POCO Launcher (com.mi.android.globallauncher). После изменения перезапусти лаунчер."
            textSize = 13f
            setTextColor(Color.rgb(190, 188, 202))
            setPadding(0, dp(2), 0, dp(18))
        })

        root.addView(Button(this).apply {
            text = "Применить и перезапустить"
            setOnClickListener { saveAndRestart() }
        }, matchWrap())

        root.addView(Button(this).apply {
            text = "Сбросить до 100%"
            setOnClickListener {
                percent = 100
                scaleSeek.progress = 0
                saveAndRestart()
            }
        }, matchWrap().apply { topMargin = dp(8) })

        root.addView(TextView(this).apply {
            text = if (PirIconScaleApp.moduleService != null) {
                "Связь с Vector: подключена"
            } else {
                "Связь с Vector пока не установлена. Настройки сохраняются локально."
            }
            textSize = 12f
            setTextColor(Color.rgb(157, 155, 169))
            setPadding(0, dp(20), 0, 0)
        })

        setContentView(scroll)
    }

    private fun saveAndRestart() {
        val app = application as PirIconScaleApp
        val enabled = enabledCheck.isChecked
        val safePercent = percent.coerceIn(100, 150)

        app.localPreferences().edit()
            .putBoolean(PirIconScaleApp.KEY_ENABLED, enabled)
            .putInt(PirIconScaleApp.KEY_PERCENT, safePercent)
            .commit()

        var remoteSaved = false
        try {
            val remote = app.remotePreferences()
            if (remote != null) {
                remote.edit()
                    .putBoolean(PirIconScaleApp.KEY_ENABLED, enabled)
                    .putInt(PirIconScaleApp.KEY_PERCENT, safePercent)
                    .commit()
                remoteSaved = true
            }
        } catch (_: Throwable) { }

        Toast.makeText(
            this,
            if (remoteSaved) "Настройки сохранены" else "Сохранено локально; Vector должен подключиться к модулю",
            Toast.LENGTH_LONG
        ).show()

        worker.execute {
            try {
                val command = "am force-stop com.mi.android.globallauncher; sleep 1; " +
                    "am start -a android.intent.action.MAIN -c android.intent.category.HOME"
                val process = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
                val exitCode = process.waitFor()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (exitCode == 0) "POCO Launcher перезапущен" else "Не удалось перезапустить через root. Перезапусти лаунчер вручную.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (_: Throwable) {
                runOnUiThread {
                    Toast.makeText(this, "Настройки сохранены. Перезапусти POCO Launcher вручную.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
