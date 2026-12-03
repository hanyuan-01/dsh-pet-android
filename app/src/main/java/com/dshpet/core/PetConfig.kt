package com.dshpet.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Settings store, ported from the desktop `pet.config` JSON layout.
 *
 * The desktop app keeps a JSON document under %APPDATA% and writes it atomically.
 * On Android we keep the same key names but persist through SharedPreferences so
 * that writes are already atomic and crash-safe; `toJson()` reproduces the
 * desktop document for export/import.
 */
class PetConfig(ctx: Context) {

    private val sp: SharedPreferences = ctx.getSharedPreferences("dshpet", Context.MODE_PRIVATE)

    /**
     * Colour theme: "light" | "dark" | "system".
     *
     * The desktop app carries `context_menu_appearance.theme` with exactly these
     * three values. Android needs it per-App as well: a user who keeps the phone
     * in light mode may still want a dark pet panel, and — more practically —
     * the settings screen must be readable in BOTH modes even on a device whose
     * system night mode cannot be switched (many OEM ROMs lock it).
     */
    var theme: String
        get() = sp.getString(K_THEME, "system") ?: "system"
        set(v) = sp.edit().putString(K_THEME, if (v in THEME_VALUES) v else "system").apply()

    // ---- pet appearance -------------------------------------------------
    var scale: Float
        get() = sp.getFloat(K_SCALE, Catalog.DEFAULT_SCALE.toFloat())
        set(v) = sp.edit().putFloat(K_SCALE, v.coerceIn(0.3f, 2.0f)).apply()

    var characterId: String
        get() = sp.getString(K_CHARACTER, Catalog.DEFAULT_CHARACTER) ?: Catalog.DEFAULT_CHARACTER
        set(v) = sp.edit().putString(K_CHARACTER, v).apply()

    /** Display name belongs to the active character profile, not the chat provider. */
    val characterProfile: PersonaProfile
        get() = PersonaProfiles.forId(characterId)

    var characterDisplayName: String
        get() = PersonaProfiles.normalizeName(
            sp.getString(characterProfile.displayNamePreferenceKey, characterProfile.defaultDisplayName),
            characterProfile.defaultDisplayName,
        )
        set(v) {
            val profile = characterProfile
            val normalized = PersonaProfiles.normalizeName(v, profile.defaultDisplayName)
            sp.edit().putString(profile.displayNamePreferenceKey, normalized).apply()
        }

    var clickThrough: Boolean
        get() = sp.getBoolean(K_CLICK_THROUGH, false)
        set(v) = sp.edit().putBoolean(K_CLICK_THROUGH, v).apply()

    var alwaysOnTop: Boolean
        get() = sp.getBoolean(K_ON_TOP, true)
        set(v) = sp.edit().putBoolean(K_ON_TOP, v).apply()

    var autostart: Boolean
        get() = sp.getBoolean(K_AUTOSTART, true)
        set(v) = sp.edit().putBoolean(K_AUTOSTART, v).apply()

    /**
     * The user pressed 退出桌宠 — not a crash, not a system reclaim.
     *
     * Android restarts a [android.app.Service] that returns START_STICKY even
     * after stopSelf() in some situations (a pending start command, a task
     * removal while the process is still alive), and BOOT_COMPLETED would bring
     * the pet back on the next reboot. Both are wrong after a deliberate exit,
     * so the intent is persisted here and every entry point checks it. It is
     * cleared the moment the user starts the pet again, so the switch is a
     * statement of intent, not a permanent off.
     */
    var userQuit: Boolean
        get() = sp.getBoolean(K_USER_QUIT, false)
        set(v) = sp.edit().putBoolean(K_USER_QUIT, v).apply()

    var noMove: Boolean
        get() = sp.getBoolean(K_NO_MOVE, false)
        set(v) = sp.edit().putBoolean(K_NO_MOVE, v).apply()

    var returnCorner: Boolean
        get() = sp.getBoolean(K_RETURN_CORNER, false)
        set(v) = sp.edit().putBoolean(K_RETURN_CORNER, v).apply()

    /**
     * Seconds of forced atmosphere-gap animation between actions (0 = off).
     *
     * The desktop default is **0.0** (`pet.config.DEFAULT_ANIMATION_GAP_SECONDS`,
     * confirmed in the bytecode of `_normalize_pet_settings`), i.e. the desktop
     * never inserts a gap step at all. This port shipped 6.0, which was the
     * single biggest cause of "the pet only ever looks around": a gap step is
     * drawn from `idles + turns - moves`, and this character pack has exactly
     * ONE idle (`待机呼吸休闲`) and ONE turn (`东张西望`). With a 6 s gap after
     * every 10 s clip, roughly half of all screen time was spent alternating
     * between those two clips.
     */
    var animationGapSeconds: Float
        get() = sp.getFloat(K_ANIM_GAP, DEFAULT_ANIMATION_GAP_SECONDS)
        set(v) = sp.edit().putFloat(K_ANIM_GAP, v.coerceIn(0f, 3600f)).apply()

    /** Playback-rate setting, kept separate from the inter-action gap. */
    var playbackSpeed: Float
        get() = sp.getFloat(K_PLAYBACK_SPEED, DEFAULT_PLAYBACK_SPEED)
        set(v) = sp.edit().putFloat(K_PLAYBACK_SPEED, normalizePlaybackSpeed(v)).apply()

    /**
     * Drag physics: the pet follows the finger through a damped spring and is
     * thrown on release.
     *
     * The desktop default is **false** (`drag_physics=False` in
     * `Config._initial_data()`); with it off the pet tracks the finger exactly
     * and is not thrown, which is what "跟手" means. This port shipped `true`,
     * so every drag felt laggy (a 200/30 spring at 60 Hz takes ~120 ms to catch
     * up) and every release flung the pet even for a slow, deliberate drag.
     */
    var dragPhysics: Boolean
        get() = sp.getBoolean(K_DRAG_PHYSICS, DEFAULT_DRAG_PHYSICS)
        set(v) = sp.edit().putBoolean(K_DRAG_PHYSICS, v).apply()

    var throwStrength: String
        get() = Physics.normalizeThrowStrength(sp.getString(K_THROW_STRENGTH, "standard"))
        set(v) = sp.edit().putString(K_THROW_STRENGTH, Physics.normalizeThrowStrength(v)).apply()

    // ---- collision ------------------------------------------------------

    /**
     * Master switch for pet-vs-pet collisions.
     *
     * Off means every pet keeps its own motion and passes through the others —
     * the desktop default is ON, and the whole point of the multi-pet feature is
     * that they bump into each other.
     */
    var collisionEnabled: Boolean
        get() = sp.getBoolean(K_COLLISION_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_COLLISION_ENABLED, v).apply()

    /**
     * Bounciness of a pet-vs-pet hit, 0..1.
     *
     * 0.82 is the desktop default: lively but not a pinball table. The island
     * uses its own 1.3 (see `CollisionMath.STATIC_RESTITUTION`) and does not read
     * this value.
     */
    var collisionRestitution: Float
        get() = sp.getFloat(K_COLLISION_RESTITUTION, 0.82f).coerceIn(0f, 1f)
        set(v) = sp.edit().putFloat(K_COLLISION_RESTITUTION, v.coerceIn(0f, 1f)).apply()

    /** Tangential friction of a hit, 0..0.3. Higher makes pets drag each other. */
    var collisionFriction: Float
        get() = sp.getFloat(K_COLLISION_FRICTION, 0.08f).coerceIn(0f, 0.3f)
        set(v) = sp.edit().putFloat(K_COLLISION_FRICTION, v.coerceIn(0f, 0.3f)).apply()

    /**
     * Mass scale, 0.5..2.0.
     *
     * Above 1 the pets behave heavier (slower separation, softer bounces); below 1
     * they skitter. 1.0 reproduces the desktop feel exactly.
     */
    var collisionMassScale: Float
        get() = sp.getFloat(K_COLLISION_MASS_SCALE, 1f).coerceIn(0.5f, 2f)
        set(v) = sp.edit().putFloat(K_COLLISION_MASS_SCALE, v.coerceIn(0.5f, 2f)).apply()

    /** Impulse ceiling in px/s per unit mass, 1000..12000. */
    var collisionImpulseCap: Float
        get() = sp.getFloat(K_COLLISION_IMPULSE_CAP, 9000f).coerceIn(1000f, 12000f)
        set(v) = sp.edit().putFloat(K_COLLISION_IMPULSE_CAP, v.coerceIn(1000f, 12000f)).apply()

    /** Play a sound on a real hit (not on a mere position separation). */
    var collisionSoundEnabled: Boolean
        get() = sp.getBoolean(K_COLLISION_SOUND, true)
        set(v) = sp.edit().putBoolean(K_COLLISION_SOUND, v).apply()

    var collisionSoundVolume: Float
        get() = sp.getFloat(K_COLLISION_VOLUME, 0.7f).coerceIn(0f, 1f)
        set(v) = sp.edit().putFloat(K_COLLISION_VOLUME, v.coerceIn(0f, 1f)).apply()

    /**
     * Island (dynamic-island card) collision, separate from pet-vs-pet.
     *
     * Off means pets walk and get thrown straight through the island card; the
     * desktop keeps this independent so a user can have pet collisions without
     * the island acting as a floor.
     */
    var islandCollisionEnabled: Boolean
        get() = sp.getBoolean(K_ISLAND_COLLISION, true)
        set(v) = sp.edit().putBoolean(K_ISLAND_COLLISION, v).apply()

    /** Squash-and-stretch on a hit, matching the desktop `_on_collision_squash`. */
    var collisionSquashEnabled: Boolean
        get() = sp.getBoolean(K_COLLISION_SQUASH, true)
        set(v) = sp.edit().putBoolean(K_COLLISION_SQUASH, v).apply()

    var clickSound: Boolean
        get() = sp.getBoolean(K_CLICK_SOUND, true)
        set(v) = sp.edit().putBoolean(K_CLICK_SOUND, v).apply()

    var clickSoundVolume: Float
        get() = sp.getFloat(K_CLICK_VOLUME, 0.7f)
        set(v) = sp.edit().putFloat(K_CLICK_VOLUME, v.coerceIn(0f, 1f)).apply()

    /**
     * Desktop `golden_spin_on_click` / `golden_spin_direct`.
     *
     * Both default to **false** in the desktop's `Config._initial_data()` —
     * verified by disassembling the bytecode, not by reading a doc:
     *
     *     LOAD_CONST 'golden_spin_on_click' / LOAD_CONST False / MAP_ADD 1
     *     LOAD_CONST 'golden_spin_direct'   / LOAD_CONST False / MAP_ADD 1
     *
     * So on a stock desktop install a click plays a random `click` clip and
     * nothing else. This port shipped `true`, which made every click spin the
     * character instead of playing the click response — the bug the user
     * reported. Do not "improve" this default: a default that differs from the
     * desktop is a behaviour difference, not a preference.
     */
    var goldenSpinOnClick: Boolean
        get() = sp.getBoolean(K_GOLDEN_SPIN, false)
        set(v) = sp.edit().putBoolean(K_GOLDEN_SPIN, v).apply()

    /** Desktop `golden_spin_direct`: skip the click clip and spin immediately. */
    var goldenSpinDirect: Boolean
        get() = sp.getBoolean(K_GOLDEN_SPIN_DIRECT, false)
        set(v) = sp.edit().putBoolean(K_GOLDEN_SPIN_DIRECT, v).apply()

    /** Desktop `edge_probe_enabled`, also false by default. */
    var edgeProbeEnabled: Boolean
        get() = sp.getBoolean(K_EDGE_PROBE, false)
        set(v) = sp.edit().putBoolean(K_EDGE_PROBE, v).apply()

    /** Desktop `agent_cost_enabled`: show the turn's spend from the balance delta. */
    var agentCostEnabled: Boolean
        get() = sp.getBoolean(K_AGENT_COST, true)
        set(v) = sp.edit().putBoolean(K_AGENT_COST, v).apply()

    // ---- speech bubble --------------------------------------------------
    var bubbleEnabled: Boolean
        get() = sp.getBoolean(K_BUBBLE, true)
        set(v) = sp.edit().putBoolean(K_BUBBLE, v).apply()

    var selfTalkEnabled: Boolean
        get() = sp.getBoolean(K_SELF_TALK, true)
        set(v) = sp.edit().putBoolean(K_SELF_TALK, v).apply()

    var selfTalkMinSeconds: Float
        get() = sp.getFloat(K_SELF_TALK_MIN, 20f)
        set(v) = sp.edit().putFloat(K_SELF_TALK_MIN, v).apply()

    var selfTalkMaxSeconds: Float
        get() = sp.getFloat(K_SELF_TALK_MAX, 60f)
        set(v) = sp.edit().putFloat(K_SELF_TALK_MAX, v).apply()

    var selfTalkImageChance: Float
        get() = sp.getFloat(K_SELF_TALK_IMG, 0.08f)
        set(v) = sp.edit().putFloat(K_SELF_TALK_IMG, v.coerceIn(0f, 1f)).apply()

    // ---- quiet mode -----------------------------------------------------
    var quietEnabled: Boolean
        get() = sp.getBoolean(K_QUIET, false)
        set(v) = sp.edit().putBoolean(K_QUIET, v).apply()

    var quietMinutes: Int
        get() = sp.getInt(K_QUIET_MIN, 30)
        set(v) = sp.edit().putInt(K_QUIET_MIN, v.coerceIn(1, 24 * 60)).apply()

    // ---- AI chat --------------------------------------------------------
    var chatBaseUrl: String
        get() = sp.getString(K_CHAT_BASE, "https://api.deepseek.com") ?: ""
        set(v) = sp.edit().putString(K_CHAT_BASE, v.trim()).apply()

    var chatPath: String
        get() = sp.getString(K_CHAT_PATH, "/v1/chat/completions") ?: ""
        set(v) = sp.edit().putString(K_CHAT_PATH, v.trim()).apply()

    var chatModel: String
        get() = sp.getString(K_CHAT_MODEL, "deepseek-chat") ?: ""
        set(v) = sp.edit().putString(K_CHAT_MODEL, v.trim()).apply()

    var chatApiKey: String
        get() = sp.getString(K_CHAT_KEY, "") ?: ""
        set(v) = sp.edit().putString(K_CHAT_KEY, v.trim()).apply()

    var chatTemperature: Float
        get() = sp.getFloat(K_CHAT_TEMP, 0.7f)
        set(v) = sp.edit().putFloat(K_CHAT_TEMP, v.coerceIn(0f, 2f)).apply()

    var chatMaxTokens: Int
        get() = sp.getInt(K_CHAT_MAXTOK, 2048)
        set(v) = sp.edit().putInt(K_CHAT_MAXTOK, v.coerceIn(64, 32768)).apply()

    var chatHistoryMax: Int
        get() = sp.getInt(K_CHAT_HISTORY, 40)
        set(v) = sp.edit().putInt(K_CHAT_HISTORY, v.coerceIn(2, 400)).apply()

    var chatSystemPrompt: String
        get() = sp.getString(K_CHAT_PROMPT, DEFAULT_SYSTEM_PROMPT) ?: DEFAULT_SYSTEM_PROMPT
        set(v) = sp.edit().putString(K_CHAT_PROMPT, v).apply()

    // ---- voice ----------------------------------------------------------
    var ttsEnabled: Boolean
        get() = sp.getBoolean(K_TTS, false)
        set(v) = sp.edit().putBoolean(K_TTS, v).apply()

    var ttsRate: Float
        get() = sp.getFloat(K_TTS_RATE, 1.0f)
        set(v) = sp.edit().putFloat(K_TTS_RATE, v.coerceIn(0.3f, 3f)).apply()

    var ttsPitch: Float
        get() = sp.getFloat(K_TTS_PITCH, 1.0f)
        set(v) = sp.edit().putFloat(K_TTS_PITCH, v.coerceIn(0.3f, 2f)).apply()

    // ---- 今日一签 ---------------------------------------------------------

    /** Day (yyyy-MM-dd) the stored [divinationDrawn] ids belong to. */
    var divinationDay: String
        get() = sp.getString(K_DIV_DAY, "") ?: ""
        set(v) = sp.edit().putString(K_DIV_DAY, v).apply()

    /** Comma-separated quote ids already drawn today (desktop `drawn_ids`). */
    var divinationDrawn: String
        get() = sp.getString(K_DIV_DRAWN, "") ?: ""
        set(v) = sp.edit().putString(K_DIV_DRAWN, v).apply()

    /** The quote id locked in for [divinationDay] (desktop `quote_id`), 0 = none. */
    var divinationQuoteId: Int
        get() = sp.getInt(K_DIV_QUOTE, 0)
        set(v) = sp.edit().putInt(K_DIV_QUOTE, v).apply()

    /** 今日一签 master switch (`divination_enabled`), off by default like the desktop. */
    var divinationEnabled: Boolean
        get() = sp.getBoolean(K_DIV_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_DIV_ENABLED, v).apply()

    /** Speak the quote out loud (`divination_speak`). */
    var divinationSpeak: Boolean
        get() = sp.getBoolean(K_DIV_SPEAK, false)
        set(v) = sp.edit().putBoolean(K_DIV_SPEAK, v).apply()

    /** Bubble a one-line hint on the first interaction of a day (`divination_hint`). */
    var divinationHint: Boolean
        get() = sp.getBoolean(K_DIV_HINT, true)
        set(v) = sp.edit().putBoolean(K_DIV_HINT, v).apply()

    /** Day whose hint was already shown (`divination.hint_date`). */
    var divinationHintDate: String
        get() = sp.getString(K_DIV_HINT_DATE, "") ?: ""
        set(v) = sp.edit().putString(K_DIV_HINT_DATE, v).apply()

    var voiceChimeEnabled: Boolean
        get() = sp.getBoolean(K_CHIME, false)
        set(v) = sp.edit().putBoolean(K_CHIME, v).apply()

    /** Chime schedule: hourly / every_30 / every_15 / every_5 / every_minute / custom. */
    var voiceChimeSchedule: String
        get() = sp.getString(K_CHIME_SCHEDULE, "hourly") ?: "hourly"
        set(v) = sp.edit().putString(K_CHIME_SCHEDULE, v).apply()

    /** Custom chime times, `HH:MM` separated by comma/space (as typed in settings). */
    var voiceChimeCustomTimes: String
        get() = sp.getString(K_CHIME_CUSTOM, "") ?: ""
        set(v) = sp.edit().putString(K_CHIME_CUSTOM, v).apply()

    /** Show the rotating quote/lyric after the time in both speech and bubble. */
    var voiceChimeShowQuote: Boolean
        get() = sp.getBoolean(K_CHIME_QUOTE, true)
        set(v) = sp.edit().putBoolean(K_CHIME_QUOTE, v).apply()

    /** Show a bubble in addition to speaking. */
    var voiceChimeShowBubble: Boolean
        get() = sp.getBoolean(K_CHIME_BUBBLE, true)
        set(v) = sp.edit().putBoolean(K_CHIME_BUBBLE, v).apply()

    /**
     * Festival reminder master switch (`festival_reminder_enabled`).
     *
     * Defaults to OFF like the desktop: this is an active-interruption feature, so
     * the whole 46-festival table and its five quote tables stay dormant until the
     * user turns it on.
     */
    var festivalReminderEnabled: Boolean
        get() = sp.getBoolean(K_FESTIVAL, false)
        set(v) = sp.edit().putBoolean(K_FESTIVAL, v).apply()

    /** Include Chinese festivals (`festival_reminder_cn`). */
    var festivalCn: Boolean
        get() = sp.getBoolean(K_FESTIVAL_CN, true)
        set(v) = sp.edit().putBoolean(K_FESTIVAL_CN, v).apply()

    /** Include the 24 solar terms (`festival_reminder_solar_terms`). */
    var festivalSolarTerms: Boolean
        get() = sp.getBoolean(K_FESTIVAL_TERMS, true)
        set(v) = sp.edit().putBoolean(K_FESTIVAL_TERMS, v).apply()

    /** Include western festivals (`festival_reminder_west`). */
    var festivalWest: Boolean
        get() = sp.getBoolean(K_FESTIVAL_WEST, true)
        set(v) = sp.edit().putBoolean(K_FESTIVAL_WEST, v).apply()

    /** Reminder mode: `times` (evenly spread) or `custom` (`festival_reminder_mode`). */
    var festivalMode: String
        get() = sp.getString(K_FESTIVAL_MODE, "times") ?: "times"
        set(v) = sp.edit().putString(K_FESTIVAL_MODE, v).apply()

    /** How many reminders a day, 1..6 (`festival_reminder_count`). */
    var festivalCount: Int
        get() = sp.getInt(K_FESTIVAL_COUNT, 2)
        set(v) = sp.edit().putInt(K_FESTIVAL_COUNT, v).apply()

    /** Custom reminder times, `HH:MM` separated (`festival_reminder_times`). */
    var festivalTimes: String
        get() = sp.getString(K_FESTIVAL_TIMES, "09:00") ?: "09:00"
        set(v) = sp.edit().putString(K_FESTIVAL_TIMES, v).apply()

    /** Append a rotating quote to the reminder (`festival_reminder_show_quote`). */
    var festivalShowQuote: Boolean
        get() = sp.getBoolean(K_FESTIVAL_QUOTE, true)
        set(v) = sp.edit().putBoolean(K_FESTIVAL_QUOTE, v).apply()

    /** Speak the reminder out loud (`festival_reminder_speak`, off by default). */
    var festivalSpeak: Boolean
        get() = sp.getBoolean(K_FESTIVAL_SPEAK, false)
        set(v) = sp.edit().putBoolean(K_FESTIVAL_SPEAK, v).apply()

    /** User's own Chinese quotes, one per line (`festival_custom_quotes_cn`). */
    var festivalCustomCn: String
        get() = sp.getString(K_FESTIVAL_CUSTOM_CN, "") ?: ""
        set(v) = sp.edit().putString(K_FESTIVAL_CUSTOM_CN, v).apply()

    /** User's own western quotes, one per line (`festival_custom_quotes_west`). */
    var festivalCustomWest: String
        get() = sp.getString(K_FESTIVAL_CUSTOM_WEST, "") ?: ""
        set(v) = sp.edit().putString(K_FESTIVAL_CUSTOM_WEST, v).apply()

    // ---------------------------------------------------------------- 待办提醒
    // Desktop keys: todo_reminder_enabled / todo_reminder_lead_minutes /
    // todo_reminder_speak / system_notifications_enabled.

    /** Master switch for the todo reminder engine (`todo_reminder_enabled`). */
    var todoReminderEnabled: Boolean
        get() = sp.getBoolean(K_TODO_ENABLED, false)
        set(v) = sp.edit().putBoolean(K_TODO_ENABLED, v).apply()

    /** How many minutes early the "lead" phase fires (`todo_reminder_lead_minutes`, 0..1440). */
    var todoLeadMinutes: Int
        get() = sp.getInt(K_TODO_LEAD, 5).coerceIn(0, 1440)
        set(v) = sp.edit().putInt(K_TODO_LEAD, v.coerceIn(0, 1440)).apply()

    /** Speak the reminder as well as bubbling it (`todo_reminder_speak`, off by default). */
    var todoSpeak: Boolean
        get() = sp.getBoolean(K_TODO_SPEAK, false)
        set(v) = sp.edit().putBoolean(K_TODO_SPEAK, v).apply()

    /** Whether todo reminders may also raise a system notification (`system_notifications_enabled`). */
    var systemNotificationsEnabled: Boolean
        get() = sp.getBoolean(K_SYS_NOTIF, true)
        set(v) = sp.edit().putBoolean(K_SYS_NOTIF, v).apply()

    /** Shortcut list for `quick_launch`: "包名|标签" per line. */
    var quickLaunchApps: String
        get() = sp.getString(K_QUICK_APPS, "") ?: ""
        set(v) = sp.edit().putString(K_QUICK_APPS, v).apply()

    // ---- music ----------------------------------------------------------
    var musicEnabled: Boolean
        get() = sp.getBoolean(K_MUSIC, true)
        set(v) = sp.edit().putBoolean(K_MUSIC, v).apply()

    var musicLyricBubble: Boolean
        get() = sp.getBoolean(K_MUSIC_LYRIC, true)
        set(v) = sp.edit().putBoolean(K_MUSIC_LYRIC, v).apply()

    var musicPlayerPackage: String
        get() = sp.getString(K_MUSIC_PKG, "") ?: ""
        set(v) = sp.edit().putString(K_MUSIC_PKG, v).apply()

    // ---- screenshot / vision -------------------------------------------
    var ocrEnabled: Boolean
        get() = sp.getBoolean(K_OCR, true)
        set(v) = sp.edit().putBoolean(K_OCR, v).apply()

    var visionAutoDescribe: Boolean
        get() = sp.getBoolean(K_VISION_AUTO, false)
        set(v) = sp.edit().putBoolean(K_VISION_AUTO, v).apply()

    // ---- proactive screen watching (desktop `proactive_screen.*`) --------
    // Defaults mirror the desktop's "balanced" preset so a fresh install behaves
    // like a fresh desktop profile instead of an arbitrary Android default.
    var proactiveEnabled: Boolean
        get() = sp.getBoolean(K_PROACTIVE_ON, false)
        set(v) = sp.edit().putBoolean(K_PROACTIVE_ON, v).apply()

    /** Desktop `dwell_seconds` — how long the same window must stay in front. */
    var proactiveDwellSeconds: Int
        get() = sp.getInt(K_PROACTIVE_DWELL, 45)
        set(v) = sp.edit().putInt(K_PROACTIVE_DWELL, v.coerceIn(5, 600)).apply()

    /** Desktop `cooldown_minutes`. */
    var proactiveCooldownMinutes: Float
        get() = sp.getFloat(K_PROACTIVE_COOLDOWN, 5.0f)
        set(v) = sp.edit().putFloat(K_PROACTIVE_COOLDOWN, v.coerceIn(0f, 720f)).apply()

    /** Desktop `daily_cap`. */
    var proactiveDailyCap: Int
        get() = sp.getInt(K_PROACTIVE_CAP, 15)
        set(v) = sp.edit().putInt(K_PROACTIVE_CAP, v.coerceIn(1, 200)).apply()

    /** Desktop `min_request_interval_seconds`. */
    var proactiveMinInterval: Int
        get() = sp.getInt(K_PROACTIVE_INTERVAL, 60)
        set(v) = sp.edit().putInt(K_PROACTIVE_INTERVAL, v.coerceIn(5, 3600)).apply()

    /**
     * Desktop `change_threshold` — the dHash Hamming distance (0..64) between
     * consecutive frames required before the screen counts as "changed". Keeping
     * the same scale means the two implementations are comparable.
     */
    var proactiveChangeThreshold: Int
        get() = sp.getInt(K_PROACTIVE_THRESH, 8)
        set(v) = sp.edit().putInt(K_PROACTIVE_THRESH, v.coerceIn(0, 64)).apply()

    /** Desktop `pre_cue` — say "让我看看……" before spending a request. */
    var proactivePreCue: Boolean
        get() = sp.getBoolean(K_PROACTIVE_CUE, true)
        set(v) = sp.edit().putBoolean(K_PROACTIVE_CUE, v).apply()

    // ---- proactive limiter state (desktop `proactive_screen_dryrun_state`) ----
    var proactiveCount: Int
        get() = sp.getInt(K_PROACTIVE_COUNT, 0)
        set(v) = sp.edit().putInt(K_PROACTIVE_COUNT, v).apply()

    var proactiveLastRequest: Long
        get() = sp.getLong(K_PROACTIVE_LASTREQ, 0L)
        set(v) = sp.edit().putLong(K_PROACTIVE_LASTREQ, v).apply()

    var proactiveLastTrigger: Long
        get() = sp.getLong(K_PROACTIVE_LASTTRIG, 0L)
        set(v) = sp.edit().putLong(K_PROACTIVE_LASTTRIG, v).apply()

    var proactiveConsecutiveFailures: Int
        get() = sp.getInt(K_PROACTIVE_FAILS, 0)
        set(v) = sp.edit().putInt(K_PROACTIVE_FAILS, v).apply()

    /** ISO date of the current counting day; a new day resets [proactiveCount]. */
    var proactiveCountDate: String
        get() = sp.getString(K_PROACTIVE_DATE, "") ?: ""
        set(v) = sp.edit().putString(K_PROACTIVE_DATE, v).apply()

    var proactivePausedUntilDate: String
        get() = sp.getString(K_PROACTIVE_PAUSED, "") ?: ""
        set(v) = sp.edit().putString(K_PROACTIVE_PAUSED, v).apply()

    // ---- agent link -----------------------------------------------------
    var agentSoundEnabled: Boolean
        get() = sp.getBoolean(K_AGENT_SOUND, true)
        set(v) = sp.edit().putBoolean(K_AGENT_SOUND, v).apply()

    var agentSoundVolume: Float
        get() = sp.getFloat(K_AGENT_VOL, 0.65f)
        set(v) = sp.edit().putFloat(K_AGENT_VOL, v.coerceIn(0f, 1f)).apply()

    var agentCooldown: Float
        get() = sp.getFloat(K_AGENT_CD, 2.0f)
        set(v) = sp.edit().putFloat(K_AGENT_CD, v.coerceIn(0f, 120f)).apply()

    // ---- weather --------------------------------------------------------
    var weatherEnabled: Boolean
        get() = sp.getBoolean(K_WEATHER, false)
        set(v) = sp.edit().putBoolean(K_WEATHER, v).apply()

    var weatherCity: String
        get() = sp.getString(K_WEATHER_CITY, "北京") ?: "北京"
        set(v) = sp.edit().putString(K_WEATHER_CITY, v).apply()

    // ---- position memory ------------------------------------------------
    var lastX: Int
        get() = sp.getInt(K_LAST_X, -1)
        set(v) = sp.edit().putInt(K_LAST_X, v).apply()

    var lastY: Int
        get() = sp.getInt(K_LAST_Y, -1)
        set(v) = sp.edit().putInt(K_LAST_Y, v).apply()

    var firstRun: Boolean
        get() = sp.getBoolean(K_FIRST_RUN, true)
        set(v) = sp.edit().putBoolean(K_FIRST_RUN, v).apply()

    fun bumpSessionCount() = sp.edit().putInt(K_SESSIONS, sessionCount + 1).apply()
    val sessionCount: Int get() = sp.getInt(K_SESSIONS, 0)

    fun toJson(): JSONObject = JSONObject().apply {
        put("scale", scale.toDouble())
        put("character", characterId)
        put("character_display_name", characterDisplayName)
        put("click_through", clickThrough)
        put("always_on_top", alwaysOnTop)
            put("autostart", autostart)
            put("user_quit", userQuit)
        put("no_move", noMove)
        put("return_corner", returnCorner)
        put("animation_gap_seconds", animationGapSeconds.toDouble())
        put("playback_speed", playbackSpeed.toDouble())
        put("drag_physics", dragPhysics)
        put("throw_strength", throwStrength)
        put("collision_enabled", collisionEnabled)
        put("collision_restitution", collisionRestitution.toDouble())
        put("collision_friction", collisionFriction.toDouble())
        put("collision_mass_scale", collisionMassScale.toDouble())
        put("collision_impulse_cap", collisionImpulseCap.toDouble())
        put("collision_sound_enabled", collisionSoundEnabled)
        put("collision_sound_volume", collisionSoundVolume.toDouble())
        put("collision_squash_enabled", collisionSquashEnabled)
        put("island_collision_enabled", islandCollisionEnabled)
        put("click_sound", clickSound)
        put("click_sound_volume", clickSoundVolume.toDouble())
        put("golden_spin_on_click", goldenSpinOnClick)
        put("golden_spin_direct", goldenSpinDirect)
        put("edge_probe_enabled", edgeProbeEnabled)
        put("agent_cost_enabled", agentCostEnabled)
        put("bubble_enabled", bubbleEnabled)
        put("self_talk", selfTalkEnabled)
        put("quiet_enabled", quietEnabled)
        put("quiet_minutes", quietMinutes)
        put("chat_base_url", chatBaseUrl)
        put("chat_path", chatPath)
        put("chat_model", chatModel)
        put("tts_enabled", ttsEnabled)
        put("divination_day", divinationDay)
        put("divination_drawn", divinationDrawn)
        put("music_enabled", musicEnabled)
        put("weather_enabled", weatherEnabled)
        put("weather_city", weatherCity)
        put("vision_auto_describe", visionAutoDescribe)
        put("proactive_enabled", proactiveEnabled)
        put("proactive_dwell_seconds", proactiveDwellSeconds)
        put("proactive_cooldown_minutes", proactiveCooldownMinutes.toDouble())
        put("proactive_daily_cap", proactiveDailyCap)
        put("proactive_count", proactiveCount)
    }

    fun resetAll() {
        sp.edit().clear().apply()
    }

    companion object {
        /** Order matches the UI labels: 跟随系统 / 浅色 / 深色. */
        val THEME_VALUES = listOf("system", "light", "dark")

        /**
         * `pet.config.DEFAULT_ANIMATION_GAP_SECONDS` — the desktop ships 0.0, so
         * no gap step is ever inserted. See [animationGapSeconds] for why the old
         * 6.0 default made the pet look stuck on two clips.
         */
        const val DEFAULT_ANIMATION_GAP_SECONDS = 0.0f

        const val DEFAULT_PLAYBACK_SPEED = 1.0f
        const val MIN_PLAYBACK_SPEED = 0.25f
        const val MAX_PLAYBACK_SPEED = 2.0f

        fun normalizePlaybackSpeed(value: Float): Float =
            if (value.isFinite()) value.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED)
            else DEFAULT_PLAYBACK_SPEED

        /** `Config._initial_data()['drag_physics']` — the desktop ships false. */
        const val DEFAULT_DRAG_PHYSICS = false

        private const val K_SCALE = "pet.scale"
        private const val K_CHARACTER = "pet.character"
        private const val K_CLICK_THROUGH = "pet.click_through"
        private const val K_ON_TOP = "pet.always_on_top"
    private const val K_AUTOSTART = "pet.autostart"
    private const val K_THEME = "ui.theme"
    private const val K_USER_QUIT = "pet.user_quit"
        private const val K_NO_MOVE = "pet.no_move"
        private const val K_RETURN_CORNER = "pet.return_corner"
        private const val K_ANIM_GAP = "pet.animation_gap_seconds"
        private const val K_PLAYBACK_SPEED = "pet.playback_speed"
        private const val K_DRAG_PHYSICS = "pet.drag_physics"
        private const val K_THROW_STRENGTH = "pet.throw_strength"
        private const val K_COLLISION_ENABLED = "pet.collision_enabled"
        private const val K_COLLISION_RESTITUTION = "pet.collision_restitution"
        private const val K_COLLISION_FRICTION = "pet.collision_friction"
        private const val K_COLLISION_MASS_SCALE = "pet.collision_mass_scale"
        private const val K_COLLISION_IMPULSE_CAP = "pet.collision_impulse_cap"
        private const val K_COLLISION_SOUND = "pet.collision_sound_enabled"
        private const val K_COLLISION_VOLUME = "pet.collision_sound_volume"
        private const val K_COLLISION_SQUASH = "pet.collision_squash_enabled"
        private const val K_ISLAND_COLLISION = "pet.island_collision_enabled"
        private const val K_CLICK_SOUND = "pet.click_sound"
        private const val K_CLICK_VOLUME = "pet.click_sound_volume"
        private const val K_GOLDEN_SPIN = "pet.golden_spin_on_click"
        private const val K_GOLDEN_SPIN_DIRECT = "pet.golden_spin_direct"
        private const val K_EDGE_PROBE = "pet.edge_probe_enabled"
        private const val K_AGENT_COST = "pet.agent_cost_enabled"
        private const val K_BUBBLE = "bubble.enabled"
        private const val K_SELF_TALK = "bubble.self_talk"
        private const val K_SELF_TALK_MIN = "bubble.self_talk_min"
        private const val K_SELF_TALK_MAX = "bubble.self_talk_max"
        private const val K_SELF_TALK_IMG = "bubble.self_talk_image_chance"
        private const val K_QUIET = "quiet.enabled"
        private const val K_QUIET_MIN = "quiet.minutes"
        private const val K_CHAT_BASE = "chat.base_url"
        private const val K_CHAT_PATH = "chat.path"
        private const val K_CHAT_MODEL = "chat.model"
        private const val K_CHAT_KEY = "chat.api_key"
        private const val K_CHAT_TEMP = "chat.temperature"
        private const val K_CHAT_MAXTOK = "chat.max_tokens"
        private const val K_CHAT_HISTORY = "chat.history_max"
        private const val K_CHAT_PROMPT = "chat.system_prompt"
        private const val K_TTS = "voice.tts_enabled"
        private const val K_TTS_RATE = "voice.tts_rate"
        private const val K_TTS_PITCH = "voice.tts_pitch"
        private const val K_DIV_DAY = "divination.day"
        private const val K_DIV_DRAWN = "divination.drawn"
        private const val K_DIV_QUOTE = "divination.quote_id"
        private const val K_DIV_ENABLED = "divination_enabled"
        private const val K_DIV_SPEAK = "divination_speak"
        private const val K_DIV_HINT = "divination_hint"
        private const val K_DIV_HINT_DATE = "divination.hint_date"
        private const val K_CHIME = "voice.chime_enabled"
        private const val K_CHIME_SCHEDULE = "voice.chime_schedule"
        private const val K_CHIME_CUSTOM = "voice.chime_custom_times"
        private const val K_CHIME_QUOTE = "voice.chime_show_quote"
        private const val K_CHIME_BUBBLE = "voice.chime_show_bubble"
        private const val K_FESTIVAL = "festival.reminder_enabled"
        private const val K_FESTIVAL_CN = "festival.reminder_cn"
        private const val K_FESTIVAL_TERMS = "festival.reminder_solar_terms"
        private const val K_FESTIVAL_WEST = "festival.reminder_west"
        private const val K_FESTIVAL_MODE = "festival.reminder_mode"
        private const val K_FESTIVAL_COUNT = "festival.reminder_count"
        private const val K_FESTIVAL_TIMES = "festival.reminder_times"
        private const val K_FESTIVAL_QUOTE = "festival.reminder_show_quote"
        private const val K_FESTIVAL_SPEAK = "festival.reminder_speak"
        private const val K_FESTIVAL_CUSTOM_CN = "festival.custom_quotes_cn"
        private const val K_FESTIVAL_CUSTOM_WEST = "festival.custom_quotes_west"
    private const val K_TODO_ENABLED = "todo.reminder_enabled"
    private const val K_TODO_LEAD = "todo.reminder_lead_minutes"
    private const val K_TODO_SPEAK = "todo.reminder_speak"
    private const val K_SYS_NOTIF = "system.notifications_enabled"
        private const val K_QUICK_APPS = "quick_launch.apps"
        private const val K_MUSIC = "music.enabled"
        private const val K_MUSIC_LYRIC = "music.lyric_bubble"
        private const val K_MUSIC_PKG = "music.player_package"
        private const val K_OCR = "vision.ocr_enabled"
        private const val K_VISION_AUTO = "vision.auto_describe"
        private const val K_PROACTIVE_ON = "proactive.enabled"
        private const val K_PROACTIVE_DWELL = "proactive.dwell_seconds"
        private const val K_PROACTIVE_COOLDOWN = "proactive.cooldown_minutes"
        private const val K_PROACTIVE_CAP = "proactive.daily_cap"
        private const val K_PROACTIVE_INTERVAL = "proactive.min_request_interval"
        private const val K_PROACTIVE_THRESH = "proactive.change_threshold"
        private const val K_PROACTIVE_CUE = "proactive.pre_cue"
        private const val K_PROACTIVE_COUNT = "proactive.count"
        private const val K_PROACTIVE_LASTREQ = "proactive.last_request"
        private const val K_PROACTIVE_LASTTRIG = "proactive.last_trigger"
        private const val K_PROACTIVE_FAILS = "proactive.consecutive_failures"
        private const val K_PROACTIVE_DATE = "proactive.count_date"
        private const val K_PROACTIVE_PAUSED = "proactive.paused_until_date"
        private const val K_AGENT_SOUND = "agent.sound_enabled"
        private const val K_AGENT_VOL = "agent.sound_volume"
        private const val K_AGENT_CD = "agent.cooldown"
        private const val K_WEATHER = "weather.enabled"
        private const val K_WEATHER_CITY = "weather.city"
        private const val K_LAST_X = "window.last_x"
        private const val K_LAST_Y = "window.last_y"
        private const val K_FIRST_RUN = "app.first_run"
        private const val K_SESSIONS = "app.session_count"

        const val DEFAULT_SYSTEM_PROMPT =
            "你是一只住在电脑桌面上的深海小宠物「{character_name}」。用简短、可爱、口语化的中文回答，" +
            "一般不超过 60 字。你有点傲娇但很关心主人。不要使用 Markdown 标记。"
    }
}
