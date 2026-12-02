package com.dshpet.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.dshpet.R

/**
 * Small view-building kit for the app's own pages (settings, about, todo, chat).
 *
 * Why this exists: the previous settings screen assembled raw widgets inline, so
 * every control carried its own ad-hoc padding and colour and the page had no
 * hierarchy — the concrete complaint was that the text was unreadable. Centralising
 * the pieces means a style cannot drift in one place and stay correct in another,
 * and the whole UI changes together when [res/values/colors.xml] changes.
 *
 * Everything here reads colour and type from resources so the dark theme in
 * `values-night/colors.xml` applies with no Kotlin change.
 */
class UiKit(private val ctx: Context) {

    val density: Float = ctx.resources.displayMetrics.density

    fun dp(v: Int): Int = (v * density).toInt()
    fun dp(v: Float): Int = (v * density).toInt()

    private fun color(id: Int): Int = ContextCompat.getColor(ctx, id)

    // ---- layout primitives ---------------------------------------------

    fun column(): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
    }

    fun row(): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    /** Transparent full-width spacer. */
    fun gap(heightDp: Int): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp))
    }

    /** 1px hairline, inset so it does not touch the card edge. */
    fun divider(insetDp: Int = 16): View = View(ctx).apply {
        setBackgroundColor(color(R.color.divider))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.7f)),
        ).apply {
            leftMargin = dp(insetDp)
            rightMargin = dp(insetDp)
        }
    }

    // ---- typography -----------------------------------------------------

    fun pageTitle(text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextAppearance(R.style.Text_PageTitle)
        setTextColor(color(R.color.text_primary))
    }

    fun sectionTitle(text: String): TextView = TextView(ctx).apply {
        this.text = text.uppercase()
        setTextAppearance(R.style.Text_Section)
        setTextColor(color(R.color.accent))
    }

    fun itemTitle(text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextAppearance(R.style.Text_ItemTitle)
        setTextColor(color(R.color.text_primary))
    }

    fun itemDesc(text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextAppearance(R.style.Text_ItemDesc)
        setTextColor(color(R.color.text_secondary))
        visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    fun caption(text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextAppearance(R.style.Text_Caption)
        setTextColor(color(R.color.text_secondary))
    }

    fun value(text: String): TextView = TextView(ctx).apply {
        this.text = text
        setTextAppearance(R.style.Text_Value)
        setTextColor(color(R.color.accent))
    }

    // ---- containers -----------------------------------------------------

    /**
     * A raised card. Children are added by the caller; the card supplies the
     * surface, border, corner radius and inner padding.
     */
    fun card(): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_card)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(12) }
    }

    /** Same as [card] but on the tinted surface, for the permission block. */
    fun cardTinted(): LinearLayout = (card()).apply {
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_card_alt)
    }

    // ---- rows -----------------------------------------------------------

    /**
     * The standard settings row: title (+ optional description) on the left, a
     * control on the right. Used for every switch in the app so the alignment is
     * identical everywhere.
     */
    fun switchRow(
        title: String,
        desc: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): LinearLayout {
        val line = row()
        val texts = column().apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(itemTitle(title).apply { setTextColor(color(R.color.text_primary)) })
            if (desc.isNotEmpty()) {
                addView(itemDesc(desc).apply {
                    setPadding(0, dp(3), 0, 0)
                })
            }
        }
        val sw = Switch(ctx).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
            trackDrawable = ContextCompat.getDrawable(ctx, R.drawable.switch_track)
            thumbDrawable = ContextCompat.getDrawable(ctx, R.drawable.switch_thumb)
        }
        line.addView(texts)
        line.addView(sw, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(12) })
        line.setPadding(0, dp(6), 0, dp(6))
        return line
    }

    /** Title + description stacked, no control (used above a slider or a field). */
    fun labelled(title: String, desc: String = ""): LinearLayout = column().apply {
        addView(itemTitle(title))
        if (desc.isNotEmpty()) {
            addView(itemDesc(desc).apply { setPadding(0, dp(3), 0, 0) })
        }
        setPadding(0, dp(8), 0, dp(6))
    }

    // ---- controls -------------------------------------------------------

    fun switch(on: Boolean, onChange: (Boolean) -> Unit): Switch = Switch(ctx).apply {
        isChecked = on
        setOnCheckedChangeListener { _, v -> onChange(v) }
        // The platform switch draws a thin, low-contrast track on Android 10;
        // these two drawables come from the token palette so the state is visible.
        trackDrawable = ContextCompat.getDrawable(ctx, R.drawable.switch_track)
        thumbDrawable = ContextCompat.getDrawable(ctx, R.drawable.switch_thumb)
        setPadding(0, dp(2), dp(2), dp(2))
    }

    fun primaryButton(text: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            this.text = text
            setTextAppearance(R.style.Btn_Primary)
            setTextColor(color(R.color.on_accent))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_button_filled)
            minHeight = dp(48)
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }

    fun outlineButton(text: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            this.text = text
            setTextAppearance(R.style.Btn_Outline)
            setTextColor(color(R.color.accent))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_button_outline)
            minHeight = dp(46)
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }

    fun dangerButton(text: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            this.text = text
            setTextAppearance(R.style.Btn_Danger)
            setTextColor(color(R.color.danger))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_button_danger)
            minHeight = dp(46)
            isAllCaps = false
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6) }
        }

    /**
     * Segmented control. The selected option is FILLED, not merely disabled — the
     * old screen conveyed "this is current" by disabling the button, which looks
     * identical to "this is broken".
     */
    fun chips(
        labels: List<String>,
        selected: Int,
        weightPerItem: Boolean = true,
        onPick: (Int) -> Unit,
    ): LinearLayout {
        val line = row()
        labels.forEachIndexed { i, text ->
            val on = i == selected
            val b = TextView(ctx).apply {
                this.text = text
                setTextAppearance(R.style.Chip)
                isSelected = on
                setTextColor(if (on) color(R.color.on_accent) else color(R.color.text_secondary))
                background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip)
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(8), dp(14), dp(8))
                isClickable = true
                isFocusable = true
                setOnClickListener { onPick(i) }
            }
            val lp = if (weightPerItem) {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            } else {
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            lp.rightMargin = dp(6)
            line.addView(b, lp)
        }
        line.setPadding(0, dp(2), 0, dp(2))
        return line
    }

    /**
     * Slider with a live value readout, because a bare SeekBar gives no feedback
     * about what number you just chose.
     */
    fun slider(
        min: Float,
        max: Float,
        value: Float,
        format: (Float) -> String,
        onChange: (Float) -> Unit,
    ): LinearLayout {
        val line = row()
        val bar = SeekBar(ctx).apply {
            this.max = 1000
            progress = (((value.coerceIn(min, max) - min) / (max - min)) * 1000).toInt()
            progressDrawable = ContextCompat.getDrawable(ctx, R.drawable.seek_track)
            thumb = ContextCompat.getDrawable(ctx, R.drawable.seek_thumb)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val readout = valueText(format(value))
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                val v = min + (max - min) * (p / 1000f)
                readout.text = format(v)
                if (fromUser) onChange(v)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
        line.addView(bar)
        line.addView(readout, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { leftMargin = dp(12) })
        line.setPadding(0, dp(4), 0, dp(4))
        return line
    }

    private fun valueText(t: String): TextView = TextView(ctx).apply {
        text = t
        setTextAppearance(R.style.Text_Value)
        setTextColor(color(R.color.accent))
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        minWidth = dp(56)
        gravity = Gravity.END
    }

    /** Single-line field; commits on focus loss so typing does not spam reloads. */
    fun field(
        initial: String,
        hint: String = "",
        multiline: Boolean = false,
        onCommit: (String) -> Unit,
    ): EditText = EditText(ctx).apply {
        setText(initial)
        this.hint = hint
        setTextAppearance(R.style.Field)
        setTextColor(color(R.color.text_primary))
        setHintTextColor(color(R.color.text_disabled))
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_field)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        if (multiline) {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            setSingleLine(false)
            minLines = 3
            gravity = Gravity.TOP
        } else {
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setSingleLine()
        }
        setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) onCommit(text.toString().trim())
        }
    }

    /** Status line: ✓ / ✗ prefix coloured by state. */
    fun statusLine(text: String, ok: Boolean): TextView = TextView(ctx).apply {
        this.text = (if (ok) "✓  " else "✗  ") + text
        setTextAppearance(R.style.Text_ItemDesc)
        setTextColor(color(if (ok) R.color.ok else R.color.warn))
    }
}
