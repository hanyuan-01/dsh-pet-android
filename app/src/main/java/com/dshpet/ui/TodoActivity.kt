package com.dshpet.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.dshpet.PetApp
import com.dshpet.tools.TodoItemStore
import com.dshpet.tools.TodoLogic
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 待办面板 — port of the desktop `pet.todo.panel` (a Qt panel).
 *
 * Why this is no longer a flat string list: the desktop todo panel is a reminder
 * LIST, not a note list. Every entry carries a time, a kind (once/daily) and, for
 * `once`, a date — because that is what the reminder engine in
 * [com.dshpet.tools.TodoLogic] consumes. A single line of text could never drive
 * `advanceState`, so the old screen silently could not remind anyone.
 *
 * What the panel does now (matching the desktop panel's affordances):
 *  - add an entry with title + kind + time + (date for `once`);
 *  - enable/disable an entry (disabled ones stay visible but greyed, which is
 *    exactly how the desktop archives a stale `once` item);
 *  - delete an entry;
 *  - show 下一条提醒 from `TodoLogic.summarizeNext`, so the user can see the
 *    engine's opinion rather than guessing;
 *  - show the reminder master switch + lead minutes, since those live next to
 *    the list in the desktop settings dialog.
 */
class TodoActivity : AppCompatActivity() {

    private lateinit var ui: UiKit
    private lateinit var listBox: LinearLayout
    private lateinit var summary: android.widget.TextView
    private var kind = "once"
    private var items: MutableList<TodoLogic.TodoItem> = ArrayList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = UiKit(this)
        buildUi()
        reload()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun cfg() = (application as PetApp).config

    private fun buildUi() {
        val page = ui.column()
        page.setPadding(ui.dp(18), ui.dp(20), ui.dp(18), ui.dp(20))
        page.background = androidx.core.content.ContextCompat.getDrawable(this, com.dshpet.R.color.bg_page)

        page.addView(ui.pageTitle("待办"))
        page.addView(ui.caption("到点会在桌宠旁边提醒你。").apply {
            setPadding(0, ui.dp(4), 0, ui.dp(16))
        })

        // ---- 下周提醒摘要 ------------------------------------------------
        summary = ui.itemDesc("")
        val summaryCard = ui.cardTinted().apply {
            addView(ui.itemTitle("下一条提醒"))
            addView(summary.apply { setPadding(0, ui.dp(4), 0, 0) })
        }
        page.addView(summaryCard)

        // ---- 提醒开关 ----------------------------------------------------
        page.addView(ui.sectionTitle("提醒").apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(8)) })
        val switchCard = ui.card()
        switchCard.addView(
            ui.switchRow(
                "启用待办提醒",
                "关掉后条目仍会保存，只是不再提醒",
                cfg().todoReminderEnabled,
            ) { on -> cfg().todoReminderEnabled = on; refreshSummary() }
        )
        switchCard.addView(ui.divider())
        switchCard.addView(ui.labelled("提前提醒", "到点前多少分钟先提醒一次；0 表示只在到点时提醒"))
        switchCard.addView(
            ui.slider(0f, 60f, cfg().todoLeadMinutes.toFloat(), { v ->
                val m = v.toInt()
                if (m == 0) "到点" else "提前 $m 分钟"
            }) { v -> cfg().todoLeadMinutes = v.toInt() }
        )
        page.addView(switchCard)

        // ---- 新增条目 ----------------------------------------------------
        page.addView(ui.sectionTitle("新增").apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(8)) })
        val addCard = ui.card()
        val titleField = ui.field("", "要做的事…") { }
        addCard.addView(titleField)

        addCard.addView(ui.labelled("类型").apply { setPadding(0, ui.dp(10), 0, ui.dp(4)) })
        val kindHolder = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        addCard.addView(kindHolder)

        val timeLabel = ui.labelled("时间", "24 小时制，例如 09:00 / 21:30")
        val timeField = ui.field("09:00", "时间 HH:MM") { }
        val dateLabel = ui.labelled("日期", "只对「一次性」有效")
        val dateField = ui.field(LocalDate.now().toString(), "日期 YYYY-MM-DD") { }

        addCard.addView(timeLabel)
        addCard.addView(timeField)
        addCard.addView(ui.gap(8))
        addCard.addView(dateLabel)
        addCard.addView(dateField)

        // `once` needs a date; `daily` must not show one (a daily entry with a
        // date is contradictory, and the desktop panel hides the field too).
        fun applyKind(k: String) {
            kind = k
            val showDate = k == "once"
            dateLabel.visibility = if (showDate) View.VISIBLE else View.GONE
            dateField.visibility = if (showDate) View.VISIBLE else View.GONE
        }

        fun renderKindChips(selected: Int) {
            kindHolder.removeAllViews()
            kindHolder.addView(ui.chips(listOf("一次性", "每天"), selected) { i ->
                applyKind(if (i == 1) "daily" else "once")
                renderKindChips(i)
            })
        }
        renderKindChips(0)
        applyKind("once")

        addCard.addView(ui.primaryButton("添加") {
            val title = titleField.text.toString().trim()
            if (title.isEmpty()) return@primaryButton
            val item = TodoLogic.newTodoItem(
                title = title,
                kind = kind,
                timeText = timeField.text.toString(),
                dateText = dateField.text.toString(),
                today = LocalDate.now(),
            )
            val all = items.toMutableList()
            all.add(item)
            items = TodoLogic.cleanItems(all).toMutableList()
            TodoItemStore.save(this, items)
            titleField.setText("")
            reload()
        })
        page.addView(addCard)

        // ---- 列表 --------------------------------------------------------
        page.addView(ui.sectionTitle("清单").apply { setPadding(ui.dp(4), ui.dp(6), 0, ui.dp(8)) })
        listBox = ui.column()
        page.addView(listBox)

        page.addView(ui.dangerButton("清空全部") {
            items = ArrayList()
            TodoItemStore.save(this, items)
            reload()
        })

        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
    }

    private fun reload() {
        items = TodoItemStore.load(this).toMutableList()
        renderList()
        refreshSummary()
    }

    private fun renderList() {
        listBox.removeAllViews()
        if (items.isEmpty()) {
            listBox.addView(ui.card().apply {
                addView(ui.itemDesc("还没有待办。"))
            })
            return
        }
        for (item in items) {
            val card = ui.card()
            val line = ui.row()
            val texts = ui.column().apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(ui.itemTitle(item.title))
                val meta = buildString {
                    append(if (item.kind == "daily") "每天 " else "")
                    if (item.kind == "once" && item.date.isNotEmpty()) append(item.date).append(" ")
                    append(item.time)
                    if (!item.enabled) append(" · 已停用")
                }
                addView(ui.itemDesc(meta).apply { setPadding(0, ui.dp(3), 0, 0) })
            }
            if (!item.enabled) texts.alpha = 0.45f
            line.addView(texts)
            line.addView(ui.switch(item.enabled) { on -> setEnabled(item, on) },
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { leftMargin = ui.dp(12) })
            card.addView(line)
            card.addView(ui.divider())
            card.addView(ui.outlineButton("删除") { delete(item) })
            listBox.addView(card)
        }
    }

    private fun setEnabled(item: TodoLogic.TodoItem, on: Boolean) {
        val idx = items.indexOfFirst { it.id == item.id }
        if (idx < 0) return
        items[idx] = items[idx].copy(enabled = on)
        TodoItemStore.save(this, items)
        renderList()
        refreshSummary()
    }

    private fun delete(item: TodoLogic.TodoItem) {
        items = items.filterNot { it.id == item.id }.toMutableList()
        TodoItemStore.save(this, items)
        renderList()
        refreshSummary()
    }

    private fun refreshSummary() {
        val now = LocalDateTime.now()
        val s = TodoLogic.summarizeNext(items, now)
        summary.text = if (s.isEmpty()) "（没有待提醒的条目）" else s
    }
}
