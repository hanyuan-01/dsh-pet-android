import sys, io, os, shutil
sys.stdout.reconfigure(encoding='utf-8')

SRC = r'D:\dsh-pet\android-port\build-output\PetService.broken.kt'
DST = r'D:\dsh-pet\android-port\app\src\main\java\com\dshpet\service\PetService.kt'
BAK = r'D:\dsh-pet\android-port\build-output\PetService.before_repair.kt'

raw = open(SRC, 'rb').read()
t = raw.decode('utf-8', 'surrogateescape')

GAP = '\x01'


def is_bad(c):
    return 0xDC80 <= ord(c) <= 0xDCFF


o = []
i = 0
n = len(t)
while i < n:
    if is_bad(t[i]):
        while i < n and is_bad(t[i]):
            i += 1
        o.append(GAP)
    else:
        o.append(t[i])
        i += 1
t2 = ''.join(o)

crlf = t2.count('\r\n') > 0
if crlf:
    t2 = t2.replace('\r\n', '\n')
lines = t2.split('\n')

F = {}


def put(no, *reps):
    F[no] = list(reps)


put(88, '     * own timed dismissal, which means a card could be overwritten by "咕噜咕噜…"')
put(89, '     * two seconds after it appeared — the same visual bug, but now with the user')
put(99, '    /** Extra spawned pets ("再出现一只"). */')
put(158, '        // after a deliberate 退出桌宠')
put(161, '        //                            notification, BootReceiver) — the user wants')
put(253, '     * reporting coverage does — and the misses are printed so a genuinely')
put(516, '                "🐋 深深：肥鱼图鉴 · 深海小宠物\\n陪伴、卖萌、会跑会跳，还会帮你截图认字～", 6000,')
put(540, '                    null -> showBubble("没有正在播放的音乐，或者还没给通知权限～", 3500)')
put(541, '                    true -> showBubble("继续播放 ▶ ${trackLabel()}", 3000)')
put(542, '                    false -> showBubble("已暂停 ⏸ ${trackLabel()}", 3000)')
put(546, '                showBubble(if (MusicControl.next(this)) "下一首 ⏭" else NO_MEDIA_SESSION, 3000)')
put(548, '                showBubble(if (MusicControl.previous(this)) "上一首 ⏮" else NO_MEDIA_SESSION, 3000)')
put(550, '                showBubble(if (MusicControl.quit(this)) "已退出音乐模式" else NO_MEDIA_SESSION, 3000)')
put(553, '                showBubble(if (app.config.musicLyricBubble) "歌词气泡已开启" else "歌词气泡已关闭", 2500)')
put(557, '                if (AppLauncher.launch(this, pkg)) showBubble("打开音乐 App…", 2500)')
put(558, '                else showBubble("没有安装对应的音乐 App，已打开商店。", 3500)')
put(571, '            "on_top" -> showBubble("悬浮窗本来就是最上层的哦～", 2500)')
put(574, '                showBubble(if (app.config.autostart) "开机自启：开" else "开机自启：关", 2500)')
put(583, '                showBubble("回到角落啦", 2500)')
put(587, '                showBubble("深深先躲起来啦，点通知可恢复", 3500)')
put(606, '                showBubble("黄金回旋！", 1800)')
put(625, '            // the installed version plus where updates come from — not a fake')
put(626, '            // "已是最新" for a fixed literal that would go stale on the next build.')
put(628, '                "当前版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）\\n" +')
put(629, '                    "更新请到项目的 GitHub Releases 页面",')
put(637, '                val info = active?.typeName ?: "无网络"')
put(638, '                showBubble("网络：$info", 3000)')
put(643, '                showBubble("智能体联动：正在跳转 DeepSeek 网页，和深深说说话吧～", 3500)')
put(653, '                        showBubble("主动看屏幕：开（只在画面变了才说话）", 3000)')
put(662, '                    showBubble("主动看屏幕：关", 2500)')
put(668, '                showBubble(if (app.config.quietEnabled) "安静模式：开（少打扰）" else "安静模式：关", 2500)')
put(676, '                showBubble("查天气中…", 2500)')
put(681, '            "weather_cities" -> showBubble("在「设置 → 天气」里改城市（当前：${app.config.weatherCity}）", 3500)')
put(686, '                    if (app.config.voiceChimeEnabled) "语音报时：启用" else "语音报时：关闭",')
put(692,
    '                // 手动查看忽略总开关，与桌面 remind_now() 一致',
    '                val cfg = Festival.config(app.config)')
put(702, '                    if (app.config.festivalReminderEnabled) "节日提醒：启用" else "节日提醒：关闭",')
put(721, '     * 报时。手动触发不占用调度槽位（桌面 `say_now` 的注释：与自动报时允许同分钟')
put(722,
    '     * 并存，因为是用户主动发起）。',
    '     *')
put(723,
    '     * 气泡用阿拉伯数字、语音用中文数字，二者解耦 —— 桌面刻意分开两套文本：',
    '     * 因为「现在下午 03:00」读起来别扭而「现在是下午三点整」写成气泡又太长。',
    '     */')
put(739,
    '     * 报时让位给节日提醒：同一分钟两者都想说话时，节日优先（桌面 `should_speak_at`）。',
    '     * 配置现读，不看缓存的 `_cfg` —— 用户刚在设置里改了开关要立刻生效。',
    '     */')
put(750, '    /** 20 s 一跳（桌面 TICK_INTERVAL_MS = 20000，取质数避免整点漂移）。 */')
put(775,
    '     * 待办提醒 tick —— 移植自桌面 `TodoReminderService._on_tick`。',
    '     *')
put(776, '     * 桌面是 30 s 的 QTimer：待办的触发窗口是 [触发时刻, +grace]，grace 默认 10')
put(777, '     * 分钟，所以 30 s 的采样精度绰绰有余；同时盖戳（slot）是持久化的，重启或')
put(778,
    '     * 休眠唤醒都不会重复提醒。这里保持同样的语义和同样的 30 s 周期。',
    '     *')
put(779,
    '     * 语音播报（`todoSpeak`，默认关）在免打扰静音里被 `showBubble` 一并拦下 ——',
    '     * 桌面也是这么做的：免打扰拦下的那一档不出声、也不补播。',
    '     */')
put(810, '                voice.speak(text.replace("⏰", ""), cfg.ttsRate, cfg.ttsPitch)')
put(813, '            // overlay 窗口，窗口不可用时 showBubble 自己会失败，所以这里始终发通知')
put(814,
    '            // （受 system_notifications_enabled 控制），不算重复。',
    '            if (cfg.systemNotificationsEnabled) postTodoNotification(fire)')
put(828, '                    ).apply { description = "待办到点与提前提醒" }')
put(837, '            .setContentText(TodoLogic.fireText(fire).replace("⏰ 待办提醒：", ""))')
put(850,
    '     * 待办提醒自检 —— 用注入的时钟把引擎推到各个边界，而不依赖真实时间流逝。',
    '     *')
put(851, '     * 为什么必须这样测：提醒的正确性全在「窗口」上（提前档 / 到点档 / grace 内 /')
put(852, '     * grace 外 / 跨午夜 / 一次性归档），真实等一分钟只能证明一个点，而且证明不了')
put(853,
    '     * "grace 外静默盖戳" 这类负向行为。',
    '     */')
put(873, '            id = "a", title = "开会", kind = "once", time = "15:00",')
put(881, '        // 到点前 1 分钟：不该响')
put(885,
    '        // 已经盖过戳：不重复',
    '        val stamped = once.copy(firedDueSlot = "2026-06-01T15:00#due")')
put(889,
    '        // grace 外（+11 分钟）：静默盖戳，不响',
    '        val afterGrace = run("after_grace", listOf(once), on, LocalDateTime.of(2026, 6, 1, 15, 11))')
put(893,
    '        // 提前档',
    '        run("lead_5min", listOf(once), lead5, LocalDateTime.of(2026, 6, 1, 14, 55))')
put(894,
    '        // 每日：今天已过点则明天',
    '        run("daily_at", listOf(daily), on, LocalDateTime.of(2026, 6, 1, 9, 0))')
put(896, '        // 跨午夜 grace：23:59 的每日待办在 00:05 仍要补响')
put(910,
    '     * 总开关。之后不再注入任何东西 —— 真实的 30 s tick 自己会发现它、弹气泡、发通知。',
    '     * 这样才能证明「提醒链路是通的」，而不是证明 `advanceState` 的返回值好看。',
    '     */')
put(926, '    /** 30 s 一跳：桌面 TICK_INTERVAL_MS = 30000，保证每一分钟都被采样两次。 */')
put(950, '     * 启动补报（桌面 `_catch_up`）：服务在提醒时间之后才起来时，当天那次提醒不能')
put(951,
    '     * 就这么丢掉；同时把当前分钟的正常槽位标记成已发，避免下一跳重复。',
    '     */')
put(972, '    // ------------------------------------------------------------- 今日一签')
put(974,
    '     * 单次点击的附带效果：当天还没看签时冒一行提示。',
    '     *')
put(975,
    '     * 一天只提示一次（桌面 `hint_on_interaction`）：用户一天会点桌宠很多次，每次都',
    '     * 冒一次就不叫提醒、叫唠叨了。点击音效和黄金回旋由 PetWindow 自己处理。',
    '     */')
put(981,
    '        if (cfg.divinationDay == today) return // 今天已经抽过签',
    '        if (cfg.divinationHintDate == today) return // 今天已经提示过了')
put(987,
    '     * 抽签：先「抽签中...」，约 1 秒后揭签。',
    '     *')
put(988, '     * 桌面等的是「语音念完再等 2800 ms」，因为固定延时会被音色/语速吃掉；Android')
put(989, '     * 的 TTS 没有可靠的「念完」回调（`UtteranceProgressListener` 在部分国产 ROM')
put(990,
    '     * 上不回调 onDone），所以退化成固定 1 s —— 宁可间隔短，也不能把抽签卡死。',
    '     * 当天锁定：有记录就复用记录里的签号，重复点只再显示一次，不改签。',
    '     */')
put(994, '            showBubble("今日一签没开，去「设置 → 今日一签」打开～", 4000)')
put(999, '            showBubble("签筒空空的…", 3000)')
put(1005, '            showBubble("签筒空空的…", 3000)')
put(1020, '    /** `_resolve_today`: 当天锁定，抽过就复用；未抽过就抽一支并记进本轮已抽集合。 */')
put(1030,
    '        if (drawn.size >= Divination.quoteCount()) drawn.clear() // 一轮抽完，开新一轮',
    '        val quote = Divination.drawForDay(today, drawn) ?: return null')
put(1038, '    /** 桌面 `_bubble_ms`：4 s 起，每字 90 ms，封顶 30 s。 */')
put(1043,
    '     * 「· 歌名」这样的尾巴，接在播放控制的回执后面。',
    '     *')
put(1044,
    '     * 桌面把当前曲目直接写进气泡；Android 的媒体会话有时能读到曲目、有时只能',
    '     * 从通知里拿到，两条路都可能空，所以这里允许返回空串而不是占位文字。',
    '     */')
put(1066, '        showBubble("又来了一只！一共 ${spawned.size + 1} 只～", 3000)')
put(1221, '        /** 「抽签中...」到揭签的间隔（桌面等语音念完再走 READING_GAP_MS）。 */')
put(1224, '        private const val DIVINATION_HINT = "今日的签还没看 · 长按桌宠点「抽支签」"')
put(1227, '        private const val NO_MEDIA_SESSION = "没有正在播放的音乐，或者还没给通知权限～"')
put(1234, '        /** Comfortable reading time for "⏰ 待办提醒：<title>（HH:MM）". */')
put(1264, '         * a panel taller than the screen — fragile in automation and unavailable')
put(1285, '            "咕噜咕噜…",')
put(1287, '            "我在看着你哦，别摸鱼太久～",')
put(1288, '            "今天也要开心呀！",')
put(1289, '            "呼噜呼噜，深深最喜欢主人了。",')
put(1290, '            "屏幕盯久了对眼睛不好哦。",')

# ---- apply ----
out = []
i = 0
used = set()
while i < len(lines):
    no = i + 1
    if no in F:
        out.extend(F[no])
        used.add(no)
    else:
        out.append(lines[i])
    i += 1

missing = sorted(set(F) - used)
if missing:
    print('WARNING unused fixes:', missing)

text = '\n'.join(out)
if crlf:
    text = text.replace('\n', '\r\n')

b = text.encode('utf-8')
try:
    b.decode('utf-8')
except UnicodeDecodeError as e:
    print('STILL INVALID:', e)
    sys.exit(1)

leftover = text.count(GAP) + text.count('\ufffd')
print('gap/fffd left:', leftover, 'lines now:', len(out), 'bytes:', len(b))

if leftover:
    for j, l in enumerate(out, 1):
        if GAP in l or '\ufffd' in l:
            print('  LEFT %d: %s' % (j, l))
    sys.exit(1)

shutil.copyfile(SRC, BAK)
open(DST, 'wb').write(b)
print('WROTE', DST)
