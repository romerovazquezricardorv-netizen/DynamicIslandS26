package com.island.s26

import android.app.Activity
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

/**
 * Responder un mensaje desde la isla: una pastilla negra arriba con el mensaje,
 * un campo de texto y el botón de enviar. Usa la acción "Responder" de la propia
 * notificación (WhatsApp, Instagram, Telegram, Mensajes…).
 */
class ReplyActivity : Activity() {
    companion object { const val SENT = "\u0000sent" }

    private lateinit var card: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val a = Reply.pending
        val action = a?.reply
        if (a == null || action == null) { finish(); return }
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(0.25f)

        val root = FrameLayout(this).apply { setOnClickListener { close() } }
        card = column().apply {
            background = roundBg(Color.BLACK, dp(30).toFloat())
            setPadding(dp(16), dp(14), dp(12), dp(12))
            isClickable = true
            elevation = dp(8).toFloat()
        }
        val top = row()
        val icon = ImageView(this).apply { setImageDrawable(a.icon); scaleType = ImageView.ScaleType.CENTER_CROP; ovalClip() }
        top.addView(icon, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(10) })
        val texts = column()
        texts.addView(label(15f, bold = true).apply { text = a.title; maxLines = 1 })
        if (a.text.isNotBlank()) texts.addView(label(13f, Col.LIGHT).apply { text = a.text; maxLines = 3 })
        top.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(label(11f, Col.GRAY).apply { text = a.app }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8); gravity = Gravity.TOP })
        card.addView(top)

        val bottom = row()
        val input = EditText(this).apply {
            hint = "Responder…"
            setHintTextColor(Col.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            background = roundBg(Col.FILL, dp(20).toFloat())
            setPadding(dp(14), dp(9), dp(14), dp(9))
            maxLines = 4
            imeOptions = EditorInfo.IME_ACTION_SEND
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val send = circleButton(R.drawable.ic_send, Col.BLUE, Color.WHITE, 40, 10) { send(input.text.toString(), action) }
        input.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) { send(input.text.toString(), action); true } else false
        }
        bottom.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        bottom.addView(send)
        card.addView(bottom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val sbId = resources.getIdentifier("status_bar_height", "dimen", "android")
        val top0 = if (sbId != 0) resources.getDimensionPixelSize(sbId) else dp(30)
        root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            leftMargin = dp(10); rightMargin = dp(10); topMargin = top0 + dp(6)
        })
        setContentView(root)

        // Sale de la isla: crece desde arriba.
        card.pivotY = 0f; card.pivotX = resources.displayMetrics.widthPixels / 2f
        card.scaleX = 0.35f; card.scaleY = 0.2f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(420)
            .setInterpolator(android.view.animation.PathInterpolator(0.2f, 0.9f, 0.25f, 1f)).start()
        input.requestFocus()
        input.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0) }, 150)
    }

    private fun send(text: String, action: android.app.Notification.Action) {
        if (text.isBlank()) return
        val inputs = action.remoteInputs ?: return close()
        val results = Bundle()
        for (ri in inputs) results.putCharSequence(ri.resultKey, text)
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, intent, results)
        val ok = runCatching { action.actionIntent.send(this, 0, intent); true }.getOrDefault(false)
        if (ok) {
            IslandState.alert(Alert.Done(Reply.pending?.icon, SENT))
            Reply.pending = null
        }
        close()
    }

    private fun close() {
        card.animate().cancel()
        card.animate().scaleX(0.35f).scaleY(0.2f).alpha(0f).setDuration(240).withEndAction {
            finish(); overridePendingTransition(0, 0)
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = close()
}
