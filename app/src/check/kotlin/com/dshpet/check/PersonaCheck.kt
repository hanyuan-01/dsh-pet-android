package com.dshpet.check

import com.dshpet.core.PersonaProfile
import com.dshpet.core.PersonaProfiles

fun main() {
    val shenshen = PersonaProfiles.forId(PersonaProfiles.DEFAULT_CHARACTER_ID)
    check(shenshen.defaultDisplayName == "深深")
    check(PersonaProfiles.normalizeName("", shenshen.defaultDisplayName) == "深深")
    check(PersonaProfiles.normalizeName("  小鱼\n{system}  ", shenshen.defaultDisplayName) == "小鱼system")
    check(PersonaProfiles.normalizeName("鲸".repeat(40), shenshen.defaultDisplayName).codePointCount(0, PersonaProfiles.normalizeName("鲸".repeat(40), shenshen.defaultDisplayName).length) == PersonaProfiles.NAME_MAX_CODE_POINTS)
    check(PersonaProfiles.forId("other").displayNamePreferenceKey != shenshen.displayNamePreferenceKey)

    val prompt = PersonaProfiles.renderSystemPrompt(
        "你是「${PersonaProfiles.PROMPT_NAME_TOKEN}」，当前 API 模型 deepseek-chat。",
        shenshen,
        "小鱼",
    )
    check(prompt.contains("你是「小鱼」"))
    check(prompt.contains("deepseek-chat"))
    check(!prompt.contains("{character_name}"))
    check(!prompt.contains("「深深」"))

    val migratedLegacyPrompt = PersonaProfiles.renderSystemPrompt("你好，我是深深。", shenshen, "鲸鲸")
    check(migratedLegacyPrompt.startsWith("你好，我是鲸鲸。"))
    check(PersonaProfiles.forId("other") == PersonaProfile("other", "角色"))
    println("OK: persona defaults, sanitization, length, profile isolation and prompt rendering")
}
