package com.dshpet.ui

import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.dshpet.BuildConfig

/**
 * 「关于 DSH Pet」.
 *
 * Attribution rules this page has to satisfy (from the port brief):
 *  - the Android author is 漢元, GitHub https://github.com/hanyuan-01, role
 *    「Android 移植、开发与维护」;
 *  - the desktop original's authorship and licence notices are preserved and are
 *    NOT attributed to the porter — they are shown as a separate block with the
 *    original project's own wording;
 *  - third-party components keep their notices.
 */
class AboutActivity : AppCompatActivity() {

    private lateinit var ui: UiKit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = UiKit(this)
        setContentView(build())
    }

    private fun build(): ScrollView {
        val page = ui.column().apply {
            setPadding(ui.dp(18), ui.dp(20), ui.dp(18), ui.dp(28))
        }

        page.addView(ui.pageTitle("关于 DSH Pet"))
        page.addView(ui.caption("版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）").apply {
            setPadding(0, ui.dp(4), 0, ui.dp(18))
        })

        // ---- 本移植版 -------------------------------------------------------
        page.addView(ui.sectionTitle("本移植版").apply {
            setPadding(ui.dp(2), 0, 0, ui.dp(8))
        })
        page.addView(ui.card().apply {
            addView(ui.itemTitle("作者　漢元"))
            addView(ui.itemDesc("Android 移植、开发与维护").apply {
                setPadding(0, ui.dp(4), 0, ui.dp(8))
            })
            addView(linkRow("GitHub", "https://github.com/hanyuan-01"))
            addView(ui.divider())
            addView(ui.itemDesc(
                "本应用是 DSH Pet 桌宠的 Android 移植版本，独立开发与维护，" +
                    "在桌面原版功能的基础上适配了触屏、悬浮窗和 Android 后台机制。",
            ).apply { setPadding(0, ui.dp(8), 0, 0) })
        })

        // ---- 桌面原版 -------------------------------------------------------
        page.addView(ui.sectionTitle("桌面原版").apply {
            setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8))
        })
        page.addView(ui.cardTinted().apply {
            addView(ui.itemDesc(
                "角色美术、动画素材与桌面版本体由桌面 DSH Pet 项目的原作者创作，" +
                    "著作权与许可归原作者所有。本移植版不主张这些素材的著作权。",
            ))
            addView(ui.gap(8))
            addView(ui.caption(
                "桌面项目：dsh-pet-standalone-webm-chat\n" +
                    "角色包：shenshen 2.0.0-base-640x360（106 段动画、25423 帧）",
            ))
        })

        // ---- 第三方组件 -----------------------------------------------------
        page.addView(ui.sectionTitle("第三方组件").apply {
            setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8))
        })
        page.addView(ui.card().apply {
            addView(thirdParty("AndroidX / AppCompat / Core-KTX", "Apache License 2.0"))
            addView(ui.divider())
            addView(thirdParty("Kotlin 标准库与协程", "Apache License 2.0"))
            addView(ui.divider())
            addView(thirdParty("ML Kit 文字识别（中文）", "Google ML Kit 使用条款"))
            addView(ui.divider())
            addView(thirdParty("农历与节气换算", "本项目自行实现（未使用 GPL 的 lunar-python）"))
        })

        // ---- 说明 -----------------------------------------------------------
        page.addView(ui.sectionTitle("说明").apply {
            setPadding(ui.dp(2), ui.dp(14), 0, ui.dp(8))
        })
        page.addView(ui.card().apply {
            addView(ui.itemDesc(
                "AI 对话、余额查询、截图识别等功能需要你自己填写 API Key，并依赖对应服务的可用性；" +
                    "这部分数据由你填写的服务提供方处理，本应用不做上传。",
            ))
        })

        return ScrollView(this).apply {
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(
                this@AboutActivity, com.dshpet.R.color.bg_page,
            ))
            addView(page)
            isFillViewport = true
        }
    }

    /** A name + licence pair, stacked, as one card row. */
    private fun thirdParty(name: String, licence: String): android.widget.LinearLayout =
        ui.column().apply {
            addView(ui.itemTitle(name))
            addView(ui.caption(licence).apply { setPadding(0, ui.dp(2), 0, 0) })
            setPadding(0, ui.dp(6), 0, ui.dp(6))
        }

    private fun linkRow(label: String, url: String): TextView {
        val shown = "$label  $url"
        val sp = SpannableString(shown)
        val start = shown.indexOf(url)
        if (start >= 0) {
            sp.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) {
                    startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url),
                        ),
                    )
                }
            }, start, start + url.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return ui.itemDesc(shown).apply {
            movementMethod = LinkMovementMethod.getInstance()
            setTextColor(androidx.core.content.ContextCompat.getColor(
                this@AboutActivity, com.dshpet.R.color.accent,
            ))
            this.text = sp
        }
    }
}
