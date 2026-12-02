package com.dshpet.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The pet's right-click menu, ported from `pet.menu_templates/modern-default-v1.json`.
 *
 * Layout: a rounded translucent panel with sections and submenus, exactly like the
 * desktop menu tree. Items are described declaratively so the same structure can be
 * rendered in an overlay window or inside an activity.
 */
/** Builds the menu view tree; returns the root view and a click callback. */
class MenuBuilder(private val ctx: Context) {

    private val density = ctx.resources.displayMetrics.density

    fun build(
        items: List<MenuModel.Item>,
        onAction: (String) -> Unit,
        maxHeightPx: Int = Int.MAX_VALUE,
        childProvider: ((String) -> List<MenuModel.Item>)? = null,
    ): View {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xEB1B2430.toInt())
                setStroke(dp(1), 0x55FFFFFF)
            }
        }
        val scroll = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                if (maxHeightPx < Int.MAX_VALUE) maxHeightPx else ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val rowIds = ArrayList<String>(items.size)
        for (it in items) {
            column.addView(row(it, onAction, childProvider))
            rowIds.add(it.id + (if (it.kind == MenuModel.Item.Kind.SUBMENU) "<" else ""))
        }
        scroll.addView(column)
        // The panel is taller than a phone screen, so the visible slice moves as
        // the user scrolls. Log the offset too: row tops below are content-space,
        // and an automation tap has to subtract this to land on the right row.
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            android.util.Log.i("MenuBuilder", "scroll y=$y")
        }
        root.addView(scroll)
        // Debounce smoke tests: log the EXACT on-screen row geometry after layout
        // so UI automation can tap deterministic rows (read from logcat).
        root.post {
            for (i in 0 until column.childCount) {
                val v = column.getChildAt(i)
                val id = if (i < rowIds.size) rowIds[i] else "?"
                android.util.Log.i(
                    "MenuBuilder",
                    "row[$i] id=$id top=${v.top} bottom=${v.bottom} h=${v.height}"
                )
            }
        }
        return root
    }

    private fun row(
        item: MenuModel.Item,
        onAction: (String) -> Unit,
        childProvider: ((String) -> List<MenuModel.Item>)?,
    ): View {
        return when (item.kind) {
            MenuModel.Item.Kind.SEPARATOR -> View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
                ).also { it.setMargins(dp(10), dp(5), dp(10), dp(5)) }
                setBackgroundColor(0x33FFFFFF)
            }
            MenuModel.Item.Kind.SUBMENU -> submenuRow(item, onAction, childProvider)
            MenuModel.Item.Kind.ACTION -> actionRow(item, onAction)
        }
    }

    private fun actionRow(item: MenuModel.Item, onAction: (String) -> Unit): TextView =
        TextView(ctx).apply {
            text = item.label
            textSize = 14.5f
            setTextColor(0xFFF2F6FA.toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener { onAction(item.id) }
            setOnHoverListener { v, e ->
                v.setBackgroundColor(if (e.action == android.view.MotionEvent.ACTION_HOVER_ENTER) 0x33FFFFFF else Color.TRANSPARENT)
                false
            }
        }

    /**
     * A submenu whose children are known up front is filled here; one with no
     * children (播放动画) is filled on FIRST EXPAND from [childProvider], which is
     * what the desktop does too — `pet/context_menus/shared.py` only populates
     * the animation categories on `aboutToShow`, "避免根菜单构建时遍历 91 个动画".
     */
    private fun submenuRow(
        item: MenuModel.Item,
        onAction: (String) -> Unit,
        childProvider: ((String) -> List<MenuModel.Item>)?,
    ): View {
        val container = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val header = TextView(ctx).apply {
            text = item.label + "  ›"
            textSize = 14.5f
            setTextColor(0xFFF2F6FA.toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isClickable = true
            isFocusable = true
        }
        val childBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), 0, 0, 0)
        }
        var populated = item.children.isNotEmpty()
        for (c in item.children) childBox.addView(row(c, onAction, childProvider))
        header.setOnClickListener {
            if (!populated && childProvider != null) {
                populated = true
                val supplied = childProvider(item.id)
                for (c in supplied) childBox.addView(row(c, onAction, childProvider))
                android.util.Log.i(
                    "MenuBuilder",
                    "populated submenu ${item.id} with ${supplied.size} children",
                )
            }
            childBox.visibility = if (childBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            header.text = if (childBox.visibility == View.VISIBLE) item.label + "  ⌄" else item.label + "  ›"
            android.util.Log.i(
                "MenuBuilder",
                "submenu ${item.id} -> ${if (childBox.visibility == View.VISIBLE) "open" else "closed"} children=${childBox.childCount}"
            )
        }
        container.addView(header)
        container.addView(childBox)
        return container
    }

    private fun dp(v: Int) = (v * density).toInt()
}
