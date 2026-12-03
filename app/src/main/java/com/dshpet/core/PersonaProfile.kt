package com.dshpet.core

/** Character-owned identity data; it is deliberately independent of chat providers. */
data class PersonaProfile(
    val id: String,
    val defaultDisplayName: String,
) {
    val displayNamePreferenceKey: String
        get() = "character_profile.$id.display_name"
}

object PersonaProfiles {
    const val DEFAULT_CHARACTER_ID = "shenshen"
    const val DEFAULT_DISPLAY_NAME = "深深"
    const val NAME_MAX_CODE_POINTS = 16
    const val PROMPT_NAME_TOKEN = "{character_name}"

    /** Add future character IDs here; each profile receives its own preference key. */
    fun forId(id: String): PersonaProfile = when (id) {
        DEFAULT_CHARACTER_ID -> PersonaProfile(DEFAULT_CHARACTER_ID, DEFAULT_DISPLAY_NAME)
        else -> PersonaProfile(id.ifBlank { DEFAULT_CHARACTER_ID }, "角色")
    }

    /** Keeps a short single-line name and strips prompt delimiters/control characters. */
    fun normalizeName(raw: String?, defaultName: String): String {
        if (raw == null) return defaultName
        val out = StringBuilder()
        var offset = 0
        var kept = 0
        while (offset < raw.length && kept < NAME_MAX_CODE_POINTS) {
            val codePoint = raw.codePointAt(offset)
            offset += Character.charCount(codePoint)
            if (Character.isLetterOrDigit(codePoint) || codePoint == '·'.code ||
                codePoint == '_'.code || codePoint == '-'.code
            ) {
                out.appendCodePoint(codePoint)
                kept++
            }
        }
        val result = out.toString().trim('·', '_', '-')
        return result.ifBlank { defaultName }
    }

    /** Applies a profile name to default or legacy prompts before every new request. */
    fun renderSystemPrompt(template: String, profile: PersonaProfile, configuredName: String): String {
        val name = normalizeName(configuredName, profile.defaultDisplayName)
        val base = if (PROMPT_NAME_TOKEN in template) {
            template.replace(PROMPT_NAME_TOKEN, name)
        } else {
            // Older saved prompts may contain the former name as literal text.
            template.replace(profile.defaultDisplayName, name)
        }
        val identity = "当前角色自称为「$name」。请使用这个角色名称自称；角色名称属于当前角色配置，" +
            "不要将模型名称、API 标识或服务商名称当作角色名称。"
        return base.trimEnd() + "\n\n" + identity
    }
}
