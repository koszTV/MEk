package com.mek.app

import android.app.Activity
import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.graphics.drawable.GradientDrawable
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pełny ekran połączenia przychodzącego, także na zablokowanym telefonie. Pokazuje tylko, kto dzwoni.
 * Rozmów nie widać: okno MEK-a otwiera się dopiero po odblokowaniu.
 */
internal class CallActivity : Activity() {
    private lateinit var face: ImageView
    private lateinit var name: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        face = ImageView(this)
        name = TextView(this).apply { textSize = 26f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); setPadding(0, dp(20), 0, dp(6)) }
        val about = TextView(this).apply { text = "Dzwoni do Ciebie na Messengerze"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(0xFFC9CEDA.toInt()) }
        val buttons = LinearLayout(this).apply {
            addView(button("Odrzuć", 0xFFC23B3B.toInt()) { Page.notifier.caller()?.let { Page.notifier.decline(it.id) }; finish() }, LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginEnd = dp(8) })
            addView(button("Odbierz", 0xFF1F7A45.toInt()) { answer() }, LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginStart = dp(8) })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(48)); setBackgroundColor(getColor(R.color.mek_bg))
            addView(face, LinearLayout.LayoutParams(dp(128), dp(128)))
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(about, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(72) })
        })
        Page.ready(this, false)
        Page.notifier.onRing = { show() }
        show()
    }

    /** Dzwonienie ustało albo odebrano gdzie indziej: okno znika samo. */
    private fun show() {
        val who = Page.notifier.caller() ?: return finish()
        name.text = who.name; face.setImageBitmap(who.face)
    }

    private fun answer() {
        val intent = Page.notifier.answerIntent() ?: return finish()
        val open = { startActivity(intent); finish() }
        val lock = getSystemService(KeyguardManager::class.java)
        if (!lock.isKeyguardLocked) return open()
        lock.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() { open() } })
    }

    private fun button(label: String, color: Int, tap: () -> Unit) = TextView(this).apply {
        text = label; textSize = 17f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt())
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(28).toFloat() }
        setOnClickListener { tap() }
    }

    override fun onDestroy() { if (isFinishing) Page.notifier.onRing = null; super.onDestroy() }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
