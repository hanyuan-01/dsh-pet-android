package com.dshpet.ui

import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dshpet.PetApp
import com.dshpet.core.Catalog
import com.dshpet.core.PetConfig
import com.dshpet.core.PersonaProfiles
import com.dshpet.service.PetService
import com.dshpet.tools.Festival
import com.dshpet.voice.VoiceChime
import java.time.LocalDateTime
import kotlin.math.roundToInt

/**
 * Settings screen, rebuilt on [UiKit] with a real visual hierarchy.
 *
 * What changed and why (the user's complaint was that the text was unreadable):
 *  - the window background is now a theme token instead of a hard-coded dark hex,
 *    so light mode no longer draws dark text on a dark page;
 *  - text has a scale (page title 26sp / section 13sp accent / item 16sp /
 *    description 13sp secondary) instead of one 13sp size for everything;
 *  - every group is a raised card on a warm page, so the page has regions;
 *  - switches show their state on a tinted track, sliders show a live number, and
 *    the current option of a segmented control is FILLED rather than disabled;
 *  - touch targets are >= 46dp.
 *
 * Nothing was removed: every switch, slider, field and button the previous version
 * exposed is still here, in the same order, with the same config keys.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var app: PetApp
    private lateinit var ui: UiKit
    private lateinit var permHost: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as PetApp
        ui = UiKit(this)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        // The permission buttons send the user out to a system page and back;
        // re-reading here is what makes the summary reflect what they just did.
        if (::permHost.isInitialized) refreshPermissions()
    }

    private fun build(): ScrollView {
        val page = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(20), ui.dp(18), ui.dp(28))
        }

        page.addView(ui.pageTitle("桌宠设置"))
        page.addView(ui.caption("所有设置即时生效，并会保存下来。").apply {
            setPadding(0, ui.dp(4), 0, ui.dp(18))
        })

        // ---- 角色身份 ------------------------------------------------------
        page.addView(section("角色身份"))
        page.addView(ui.card().apply {
            addView(ui.labelled("角色自称", "最多 16 个字；清空后恢复默认「深深」"))
            val nameField = ui.field(app.config.characterDisplayName, "深深") {
                app.config.characterDisplayName = it
            }.apply {
                filters = arrayOf(InputFilter.LengthFilter(PersonaProfiles.NAME_MAX_CODE_POINTS * 2))
            }
            nameField.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    app.config.characterDisplayName = s?.toString().orEmpty()
                }
            })
            nameField.setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    val saved = app.config.characterDisplayName
                    if (nameField.text.toString() != saved) nameField.setText(saved)
                }
            }
            addView(nameField)
        })

        // ---- 外观 ----------------------------------------------------------
        page.addView(section("外观"))
        page.addView(ui.card().apply {
            addView(ui.labelled("界面主题", "跟随系统、浅色或深色；深色模式下同样清晰可读"))
            addView(ui.chips(
                listOf("跟随系统", "浅色", "深色"),
                PetConfig.THEME_VALUES.indexOf(app.config.theme).coerceAtLeast(0),
            ) { i ->
                app.config.theme = PetConfig.THEME_VALUES[i]
                (application as PetApp).applyTheme()
                // Recreate so the choice is visible immediately instead of only
                // after the next cold start.
                recreate()
            })

            addView(ui.divider())
            addView(ui.labelled("大小", "桌宠在屏幕上的显示比例"))
            addView(ui.chips(
                Catalog.SCALE_STEPS.map { "${(it * 100).roundToInt()}%" },
                Catalog.SCALE_STEPS.indexOfFirst { kotlin.math.abs(it - app.config.scale) < 0.02 }
                    .coerceAtLeast(0),
            ) { i ->
                app.config.scale = Catalog.SCALE_STEPS[i].toFloat()
                PetService.reload(this@SettingsActivity)
                // UiKit.chips snapshots its selected index when built; recreate
                // so the highlight immediately follows the persisted scale.
                recreate()
                toast("大小已设为 ${(Catalog.SCALE_STEPS[i] * 100).roundToInt()}%")
            })

            addView(ui.divider())
            addView(ui.labelled("播放速度", "数值越大，动作播放越快"))
            addView(ui.slider(PetConfig.MIN_PLAYBACK_SPEED, PetConfig.MAX_PLAYBACK_SPEED, app.config.playbackSpeed, { v ->
                String.format("%.2f×", v)
            }) { v ->
                app.config.playbackSpeed = v
                PetService.reload(this@SettingsActivity)
            })
        })

        // ---- 行为 ----------------------------------------------------------
        page.addView(section("行为"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("允许自动走动", "关掉后桌宠只会在原地做动作", !app.config.noMove) { on ->
                app.config.noMove = !on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("开启拖拽物理", "拖动后松手会带着惯性飞出去", app.config.dragPhysics) { on ->
                app.config.dragPhysics = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("点击音效", "点桌宠时播放「咕噜」", app.config.clickSound) { on ->
                app.config.clickSound = on
            })
            addView(ui.divider())
            addView(ui.switchRow("点击时黄金回旋", "点一下就原地转一圈", app.config.goldenSpinOnClick) { on ->
                app.config.goldenSpinOnClick = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("边缘探头", "停在屏幕边缘时侧身探头张望", app.config.edgeProbeEnabled) { on ->
                app.config.edgeProbeEnabled = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("显示本轮消费", "一轮对话结束后气泡显示花费金额", app.config.agentCostEnabled) { on ->
                app.config.agentCostEnabled = on
            })
            addView(ui.divider())
            addView(ui.switchRow("安静模式", "暂停自说自话与主动打扰", app.config.quietEnabled) { on ->
                app.config.quietEnabled = on
            })
            addView(ui.divider())
            addView(ui.switchRow("开机自动启动", "重启手机后自动唤醒桌宠", app.config.autostart) { on ->
                app.config.autostart = on
            })
        })

        // ---- 语音与播报 -----------------------------------------------------
        page.addView(section("语音与播报"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("朗读对话", "用系统语音朗读角色回复", app.config.ttsEnabled) { on ->
                app.config.ttsEnabled = on
            })
            addView(ui.divider())
            addView(ui.labelled("语速", "1.0 为正常语速"))
            addView(ui.slider(0.3f, 3f, app.config.ttsRate, { String.format("%.2f×", it) }) { v ->
                app.config.ttsRate = v
            })
            addView(ui.labelled("音调", "越高越尖细"))
            addView(ui.slider(0.3f, 2f, app.config.ttsPitch, { String.format("%.2f", it) }) { v ->
                app.config.ttsPitch = v
            })
        })

        // ---- 语音报时 -------------------------------------------------------
        page.addView(section("语音报时"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("启用语音报时", "到点用语音报出当前时间", app.config.voiceChimeEnabled) { on ->
                app.config.voiceChimeEnabled = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.labelled("报时频率", ""))
            addView(ui.chips(
                VoiceChime.SCHEDULE_LABELS.toList(),
                VoiceChime.SCHEDULE_KEYS.indexOf(app.config.voiceChimeSchedule).coerceAtLeast(0),
            ) { i ->
                app.config.voiceChimeSchedule = VoiceChime.SCHEDULE_KEYS[i]
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.labelled("自定义时间点", "仅选择「自定义时间点」时生效，格式 09:30, 18:00"))
            addView(ui.field(
                app.config.voiceChimeCustomTimes,
                "例如 09:30, 12:00, 18:00",
            ) { v ->
                app.config.voiceChimeCustomTimes = v
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.gap(8))
            addView(ui.switchRow("报时带一句台词", "在时间后面接一句诗或电影台词", app.config.voiceChimeShowQuote) { on ->
                app.config.voiceChimeShowQuote = on
            })
            addView(ui.divider())
            addView(ui.switchRow("报时显示气泡", "除了朗读，还在桌宠上弹出文字", app.config.voiceChimeShowBubble) { on ->
                app.config.voiceChimeShowBubble = on
            })
        })

        // ---- 节日提醒 -------------------------------------------------------
        page.addView(section("节日提醒"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("启用节日提醒", "传统节日、节气和西方节日提醒", app.config.festivalReminderEnabled) { on ->
                app.config.festivalReminderEnabled = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("中国节日", "春节、端午、中秋等", app.config.festivalCn) { on ->
                app.config.festivalCn = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("二十四节气", "立春、清明、冬至等", app.config.festivalSolarTerms) { on ->
                app.config.festivalSolarTerms = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("西方节日", "情人节、万圣节、圣诞等", app.config.festivalWest) { on ->
                app.config.festivalWest = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("语音播报节日", "朗读节日名称与寄语", app.config.festivalSpeak) { on ->
                app.config.festivalSpeak = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("提醒带一句寄语", "附上一句节日相关的句子", app.config.festivalShowQuote) { on ->
                app.config.festivalShowQuote = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.labelled("提醒方式", ""))
            addView(ui.chips(
                listOf("按提醒次数", "自定义提醒时间"),
                if (app.config.festivalMode == Festival.MODE_CUSTOM) 1 else 0,
            ) { i ->
                app.config.festivalMode =
                    if (i == 1) Festival.MODE_CUSTOM else Festival.MODE_TIMES
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.labelled("每天提醒次数", "1–6 次，均匀分布在 09:00–21:00"))
            addView(ui.chips((1..6).map { it.toString() }, app.config.festivalCount - 1) { i ->
                app.config.festivalCount = i + 1
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.labelled("自定义提醒时间", "多个时间用逗号分隔，如 08:00, 20:30"))
            addView(ui.field(app.config.festivalTimes, "例如 08:00, 20:30") { v ->
                app.config.festivalTimes = v
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.gap(10))
            addView(ui.caption("今天：" + Festival.todaySummary(LocalDateTime.now())))
        })

        // ---- 今日一签 -------------------------------------------------------
        page.addView(section("今日一签"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("启用今日一签", "在菜单里可以抽一支签", app.config.divinationEnabled) { on ->
                app.config.divinationEnabled = on
                PetService.reload(this@SettingsActivity)
            })
            addView(ui.divider())
            addView(ui.switchRow("语音念签", "把签文读出来", app.config.divinationSpeak) { on ->
                app.config.divinationSpeak = on
            })
            addView(ui.divider())
            addView(ui.switchRow("当天首次互动时提示", "还没抽签时，轻点一下提醒你", app.config.divinationHint) { on ->
                app.config.divinationHint = on
            })
        })

        // ---- 天气 ----------------------------------------------------------
        page.addView(section("天气"))
        page.addView(ui.card().apply {
            addView(ui.switchRow("启用天气", "菜单里查天气时使用", app.config.weatherEnabled) { on ->
                app.config.weatherEnabled = on
            })
            addView(ui.divider())
            addView(ui.labelled("城市", "填中文城市名，例如 北京 / 上海"))
            addView(ui.field(app.config.weatherCity, "北京") { v ->
                if (v.isNotEmpty()) app.config.weatherCity = v
            })
        })

        // ---- 权限 ----------------------------------------------------------
        // Every item below is a system grant this app cannot make for itself, and
        // each one silently disables a feature when missing: no overlay grant means
        // no pet, no notification access means the music controls have no session
        // to talk to, no battery exemption means the OS kills the service
        // overnight. One block with live state is the difference between
        // "the pet is broken" and "one switch is off".
        page.addView(section("权限"))
        permHost = ui.cardTinted()
        page.addView(permHost)
        refreshPermissions()

        // ---- 桌宠开关 -------------------------------------------------------
        page.addView(section("桌宠"))
        page.addView(ui.card().apply {
            addView(ui.primaryButton("启动桌宠") { PetService.start(this@SettingsActivity) })
            addView(ui.dangerButton("收起桌宠") { PetService.stop(this@SettingsActivity) })
            addView(ui.outlineButton("关于 DSH Pet") {
                startActivity(android.content.Intent(this@SettingsActivity, AboutActivity::class.java))
            })
        })

        return ScrollView(this).apply {
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this@SettingsActivity, com.dshpet.R.color.bg_page,
            ))
            addView(page)
            isFillViewport = true
        }
    }

    private fun section(t: String): TextView = ui.sectionTitle(t).apply {
        setPadding(ui.dp(2), ui.dp(20), 0, ui.dp(8))
    }

    /**
     * Rebuilds the permission block from live state. Called on resume because the
     * user walks out to a system page and comes straight back.
     */
    private fun refreshPermissions() {
        permHost.removeAllViews()
        val overlay = android.provider.Settings.canDrawOverlays(this)
        val notif = com.dshpet.music.MusicListenerService.isEnabled(this)
        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
        val battery = pm.isIgnoringBatteryOptimizations(packageName)

        permHost.addView(ui.statusLine("悬浮窗权限", overlay))
        permHost.addView(ui.caption("必须开启，否则桌宠无法显示在其他应用之上").apply {
            setPadding(ui.dp(20), ui.dp(2), 0, ui.dp(8))
        })
        permHost.addView(ui.statusLine("通知使用权", notif))
        permHost.addView(ui.caption("音乐播放控制需要它读取其他播放器的会话").apply {
            setPadding(ui.dp(20), ui.dp(2), 0, ui.dp(8))
        })
        permHost.addView(ui.statusLine("电池白名单", battery))
        permHost.addView(ui.caption("避免系统在后台把桌宠杀掉").apply {
            setPadding(ui.dp(20), ui.dp(2), 0, ui.dp(10))
        })

        if (!overlay) {
            permHost.addView(ui.primaryButton("授予悬浮窗权限") {
                startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName"),
                    ),
                )
            })
        }
        if (!notif) {
            permHost.addView(ui.outlineButton("打开通知使用权") {
                startActivity(android.content.Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            })
        }
        if (!battery) {
            permHost.addView(ui.outlineButton("关闭电池优化") {
                @Suppress("BatteryLife")
                startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        android.net.Uri.parse("package:$packageName"),
                    ),
                )
            })
        }
        permHost.addView(ui.outlineButton("打开应用信息") {
            startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:$packageName"),
                ),
            )
        })
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
