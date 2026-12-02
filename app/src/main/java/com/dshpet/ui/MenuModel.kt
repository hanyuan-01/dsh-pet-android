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
 * The pet's right-click menu, ported 1:1 from
 * `pet/menu_templates/modern-default-v1.json` and `pet/context_menus/registry.py`.
 *
 * Node order, submenu nesting and every label are copied from the desktop
 * `ACTION_LABELS` table so the Android menu is the same menu: same rows, same
 * order, same wording. Items are described declaratively so the same structure
 * can be rendered in an overlay window or inside an activity.
 */
object MenuModel {

    data class Item(
        val id: String,
        val label: String,
        val kind: Kind = Kind.ACTION,
        val children: List<Item> = emptyList(),
    ) {
        enum class Kind { ACTION, SUBMENU, SEPARATOR }
    }

    fun separator(id: String) = Item(id, "", Item.Kind.SEPARATOR)

    /**
     * Mirrors `modern-default-v1.json` node order exactly:
     * profile | interaction | playback | pet | tools | system.
     */
    fun defaultLayout(): List<Item> = listOf(
        // --- profile
        Item("ojingjing", "厉害了我的鲸"),
        separator("sep-profile"),
        // --- interaction
        Item("chat", "AI 对话"),
        Item("look_screen", "看看屏幕"),
        Item("screen_capture", "截图提问"),
        separator("sep-interaction"),
        // --- playback
        // Filled lazily on first expand (see MenuBuilder.childProvider): the
        // desktop only walks the animation list when the submenu opens.
        Item("animations_hub", "播放动画", Item.Kind.SUBMENU),
        Item("character", "切换角色"),
        Item("playback_speed", "播放速率"),
        Item("size", "大小"),
        Item(
            "music", "音乐", Item.Kind.SUBMENU, listOf(
                Item("music_pause", "暂停 / 播放"),
                Item("music_next", "切歌"),
                Item("music_prev", "上一首"),
                Item("music_quit", "退出音乐模式"),
                Item("music_lyric_align", "歌词对齐"),
                separator("sep-music-launch"),
                Item("music_open_netease", "打开网易云并播放"),
                Item("music_open_qqmusic", "打开QQ音乐并播放"),
                Item("music_open_kugou", "打开酷狗音乐并播放"),
                Item("music_open_soda", "打开汽水音乐并播放"),
            ),
        ),
        separator("sep-playback"),
        // --- pet controls
        Item(
            "pet_controls", "桌宠控制", Item.Kind.SUBMENU, listOf(
                Item("drag_physics", "拖动物理"),
                Item("no_move", "不移动"),
                Item("on_top", "窗口置顶"),
                Item("autostart", "开机自启"),
                Item("return_corner", "回到右下角"),
                Item("hide_pet", "隐藏桌宠"),
                Item("spawn_pet", "生小肥鱼"),
                Item("clear_spawned_pets", "退出子肥鱼"),
                Item("agent_cost", "显示本轮消费"),
                Item("golden_spin", "黄金回旋"),
                Item("edge_probe", "边缘探头"),
            ),
        ),
        Item("quick_launch", "快捷启动"),
        separator("sep-pet"),
        // --- tools & help
        Item(
            "tools_help", "工具与帮助", Item.Kind.SUBMENU, listOf(
                Item("balance", "DeepSeek 余额"),
                Item("harness", "启动 DeepSeek Harness"),
                Item("deepseek_web", "打开网页版 DeepSeek"),
                Item("check_update", "检查更新"),
                Item("network_info", "网络信息"),
                Item("github_project", "GitHub 项目页"),
                Item("quark_download", "夸克网盘下载"),
            ),
        ),
        Item("agent_link", "智能体联动"),
        Item("proactive_screen", "主动识屏"),
        Item("todo_panel", "待办提醒"),
        Item("quiet_mode", "免打扰"),
        Item("memory_trim", "回收内存"),
        Item("weather", "查看天气"),
        Item("weather_cities", "天气城市"),
        Item("voice_chime_now", "立即报时"),
        Item("voice_chime_toggle", "启用语音报时"),
        Item("festival_now", "今日节日"),
        Item("festival_toggle", "启用节日提醒"),
        Item("divination_draw", "抽支签"),
        separator("sep-tools"),
        // --- system
        Item("modern_settings", "桌宠设置"),
        Item("quit", "退出"),
    )
}
