package com.huga55.opencodepulse

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class SessionAlertActivity : Activity() {
    private val dismissHandler = Handler(Looper.getMainLooper())
    private val dismissTask = Runnable { finish() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val isRussian = resources.configuration.locales[0].language == "ru"
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 32, 32, 32)
            setBackgroundColor(Color.rgb(13, 15, 18))
            addView(TextView(this@SessionAlertActivity).apply {
                text = getString(R.string.app_name)
                setTextColor(Color.rgb(199, 243, 107))
                textSize = 22f
                gravity = Gravity.CENTER
            })
            addView(TextView(this@SessionAlertActivity).apply {
                text = if (isRussian) "Получен ответ агента" else "Agent response received"
                setTextColor(Color.WHITE)
                textSize = 16f
                gravity = Gravity.CENTER
                setPadding(0, 20, 0, 0)
            })
            addView(TextView(this@SessionAlertActivity).apply {
                text = if (isRussian) "Нажмите, чтобы открыть OpenCode Pulse" else "Tap to open OpenCode Pulse"
                setTextColor(Color.LTGRAY)
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 0)
            })
            setOnClickListener {
                startActivity(
                    Intent(this@SessionAlertActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
                finish()
            }
        }
        setContentView(content)
        dismissHandler.postDelayed(dismissTask, ALERT_DISPLAY_MS)
    }

    override fun onDestroy() {
        dismissHandler.removeCallbacks(dismissTask)
        super.onDestroy()
    }

    companion object {
        private const val ALERT_DISPLAY_MS = 5_000L
    }
}
