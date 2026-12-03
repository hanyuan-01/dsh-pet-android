package com.dshpet.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dshpet.PetApp
import com.dshpet.R
import com.dshpet.chat.ChatEngine

/**
 * Chat screen. Streams the model's answer into the transcript while it arrives.
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var engine: ChatEngine
    private lateinit var transcript: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var send: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as PetApp
        engine = ChatEngine(this)
        setContentView(buildUi())
        renderHistory()
        if (!app.config.chatApiKey.isBlank()) return
        addLine("提示：还没有填写 API Key，去「设置 → AI 对话」填一个 DeepSeek Key，就能和${app.config.characterDisplayName}聊天了。", true)
    }

    override fun onResume() {
        super.onResume()
        if (::input.isInitialized) {
            input.hint = "和${(application as PetApp).config.characterDisplayName}说点什么…"
        }
    }

    private fun buildUi(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0E1621.toInt())
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        bar.addView(TextView(this).apply {
            text = getString(R.string.menu_chat)
            textSize = 18f
            setTextColor(0xFFEAF4FF.toInt())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Button(this).apply {
            text = "清空"
            setOnClickListener {
                engine.clear()
                transcript.removeAllViews()
            }
        })
        root.addView(bar)

        transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        scroll = ScrollView(this).apply {
            addView(transcript)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        root.addView(scroll)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(6), dp(8), dp(12))
        }
        input = EditText(this).apply {
            hint = "和${(application as PetApp).config.characterDisplayName}说点什么…"
            setTextColor(0xFFEAF4FF.toInt())
            setHintTextColor(0x66EAF4FF)
            maxLines = 4
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                send.isEnabled = s?.isNotBlank() == true && !engine.isBusy()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        bottom.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        send = Button(this).apply {
            text = "发送"
            isEnabled = false
            setOnClickListener { submit() }
        }
        bottom.addView(send)
        root.addView(bottom)
        return root
    }

    private fun submit() {
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || engine.isBusy()) return
        input.setText("")
        addLine(text, false)
        val pending = addLine("…", true)
        engine.ask(
            text,
            onDelta = { piece ->
                runOnUiThread {
                    val old = pending.text.toString()
                    pending.text = if (old == "…") piece else old + piece
                    scrollToBottom()
                }
            },
            onDone = {
                runOnUiThread {
                    if (pending.text.toString() == "…") pending.text = "（没有内容）"
                    scrollToBottom()
                }
            },
            onError = { err ->
                runOnUiThread {
                    pending.text = "⚠ $err"
                    scrollToBottom()
                }
            },
        )
    }

    private fun renderHistory() {
        for (m in engine.history()) {
            when (m.role) {
                "user" -> addLine(m.content, false)
                "assistant" -> addLine(m.content, true)
            }
        }
    }

    private fun addLine(text: String, fromPet: Boolean): TextView {
        val tv = TextView(this).apply {
            this.text = text
            textSize = 14.5f
            setTextColor(if (fromPet) 0xFF1B2430.toInt() else 0xFFEAF4FF.toInt())
            setPadding(dp(12), dp(9), dp(12), dp(9))
            if (fromPet) {
                setBackgroundColor(0xFFEAF4FF.toInt())
            }
        }
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (fromPet) Gravity.START else Gravity.END
            setPadding(0, dp(3), 0, dp(3))
            addView(tv, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).also { it.setMargins(dp(40), 0, dp(40), 0) })
        }
        transcript.addView(wrapper)
        scrollToBottom()
        return tv
    }

    private fun scrollToBottom() {
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
