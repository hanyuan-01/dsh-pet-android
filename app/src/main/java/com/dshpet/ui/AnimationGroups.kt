package com.dshpet.ui

/**
 * Groups a flat list of animation names into prefix "families" for the
 * 播放动画 › 随机动作 submenu, ported from
 * `pet/context_menus/shared.py: group_animation_entries` (line 478).
 *
 * Why group at all: the desktop ships 89 random clips, so a flat submenu is a
 * wall of text. The desktop folds clips that share a leading word ("吃元宵 /
 * 吃冰淇淋 / 吃西瓜") into a family submenu, and leaves the rest under 更多.
 *
 * The rules below are the desktop's, not invented:
 *  - fewer than ANIMATION_GROUP_MIN_ENTRIES (24) names → do not group at all;
 *  - a name containing "-" belongs to the family named by its prefix, which is
 *    how "余额-钱袋满溢" and friends group (dash family wins);
 *  - otherwise the family is decided by the FIRST CHARACTER, and the key used
 *    for display is the longest common prefix of that family (2..4 chars);
 *  - a family needs ANIMATION_FAMILY_MIN_MEMBERS (3) members, else its names
 *    fall into 更多;
 *  - families sort by member count descending (ties keep first-seen order) and
 *    更多 is always last. Every name lands somewhere — nothing is dropped.
 */
object AnimationGroups {

    const val RESIDUAL_LABEL = "更多"
    const val FAMILY_MIN_MEMBERS = 3
    const val FAMILY_MAX_KEY_LEN = 4
    const val GROUP_MIN_ENTRIES = 24

    /** Returns an empty list to mean "do not group"; callers then render flat. */
    fun group(entries: List<String>): List<Pair<String, List<String>>> {
        val names = entries
        if (names.size < GROUP_MIN_ENTRIES) return emptyList()

        val keys = LinkedHashMap<String, String?>()
        for (name in names) {
            keys[name] = dashFamilyKey(name) ?: prefixFamilyKey(name, names)
        }

        val counts = HashMap<String, Int>()
        for (k in keys.values) if (k != null) counts[k] = (counts[k] ?: 0) + 1

        val families = LinkedHashMap<String, MutableList<String>>()
        val residual = ArrayList<String>()
        for (name in names) {
            val key = keys[name]
            if (key == null || (counts[key] ?: 0) < FAMILY_MIN_MEMBERS) residual.add(name)
            else families.getOrPut(key) { ArrayList() }.add(name)
        }

        if (families.size + (if (residual.isNotEmpty()) 1 else 0) < 2) return emptyList()

        // stable sort by member count desc: sortedByDescending is stable in Kotlin
        val groups = families.entries
            .map { it.key to it.value.toList() }
            .sortedByDescending { it.second.size }
            .toMutableList()
        if (residual.isNotEmpty()) groups.add(RESIDUAL_LABEL to residual.toList())
        return groups
    }

    /** "余额-数金皱眉" → "余额". A dash is an explicit family marker. */
    private fun dashFamilyKey(name: String): String? {
        if (!name.contains("-")) return null
        val key = name.substringBefore("-").trim()
        return if (key.isNotEmpty() && key != RESIDUAL_LABEL) key else null
    }

    /**
     * Family by first character, keyed by the longest common prefix of the
     * whole family, trying shorter keys first so "吃元宵 / 吃冰淇淋 / 吃西瓜"
     * becomes "吃" rather than a longer fragment.
     */
    private fun prefixFamilyKey(name: String, names: List<String>): String? {
        val head = name.take(1)
        if (head.isEmpty() || head == RESIDUAL_LABEL) return null
        val family = names.filter { it.startsWith(head) }
        if (family.size < FAMILY_MIN_MEMBERS) return null
        var key = head
        for (length in 2..FAMILY_MAX_KEY_LEN) {
            if (name.length < length) break
            val prefix = name.substring(0, length)
            if (!family.all { it.startsWith(prefix) }) break
            key = prefix
        }
        return key
    }
}
