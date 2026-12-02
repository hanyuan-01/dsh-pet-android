"""Exec pet.festival with a stubbed calendar, then dump constants + disassembly.

The pure logic module is the authority for wording, defaults and slot formats.
Calendar is stubbed only because lunar-python (MIT) is not installed here; the
solar / easter / nth_weekday paths still work, which is enough to read every
constant and to disassemble the text builders.
"""
import dis
import datetime as dt
import io
import marshal
import os
import sys
import types

PYC = r"D:\dsh-pet\_extract\pyc3"
OUT = r"D:\dsh-pet\android-port\build-output"


def load_mod(name, path):
    mod = types.ModuleType(name)
    mod.__package__ = name.rsplit(".", 1)[0] if "." in name else ""
    sys.modules[name] = mod
    with open(path, "rb") as fh:
        exec(marshal.loads(fh.read()[16:]), mod.__dict__)
    return mod


pet = types.ModuleType("pet")
pet.__path__ = []
sys.modules["pet"] = pet
fest = types.ModuleType("pet.festival")
fest.__path__ = []
sys.modules["pet.festival"] = pet.festival = fest

# stub calendar (real SOLAR_TERMS + easter + nth_weekday, no lunar)
import calendar as _cal

SOLAR_TERMS = (
    "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨",
    "立夏", "小满", "芒种", "夏至", "小暑", "大暑", "立秋", "处暑",
    "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
)
cal = types.ModuleType("pet.festival.calendar")
cal.SOLAR_TERMS = SOLAR_TERMS


class LunarDate:
    def __init__(self, year, month, day, is_leap=False):
        self.year, self.month, self.day, self.is_leap = year, month, day, is_leap


cal.LunarDate = LunarDate
cal.solar_to_lunar = lambda d: LunarDate(d.year, 1, 1, False)
cal.lunar_to_solar = lambda y, m, d, is_leap=False: dt.date(y, m, d)
cal.solar_term_on = lambda d: None
cal.spring_festival = lambda y: None
cal.new_year_eve = lambda y: None


def easter(year):
    a = year % 19
    b, c = divmod(year, 100)
    d, e = divmod(b, 4)
    f = (b + 8) // 25
    g = (b - f + 1) // 3
    h = (19 * a + b - d - g + 15) % 30
    i, k = divmod(c, 4)
    l = (32 + 2 * e + 2 * i - h - k) % 7
    m = (a + 11 * h + 22 * l) // 451
    month, day = divmod(h + l - 7 * m + 114, 31)
    return dt.date(year, month, day + 1)


def nth_weekday(year, month, weekday, n):
    first = dt.date(year, month, 1)
    offset = (weekday - first.weekday()) % 7
    return first + dt.timedelta(days=offset + 7 * (n - 1))


cal.easter = easter
cal.nth_weekday = nth_weekday
cal.statutory_holiday_name = lambda d: None
sys.modules["pet.festival.calendar"] = cal
fest.calendar = cal

for name in ("quotes_cn", "quotes_west", "quotes_west_movie", "quotes_west_game", "quotes_west_song"):
    m = load_mod("pet.festival." + name, os.path.join(PYC, "pet.festival.%s.pyc" % name))
    setattr(fest, name, m)

# voice_chime shim: only the three pure cleaners are used
vc = types.ModuleType("pet.voice_chime")
import re as _re


def clean_flag(value, default=True):
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        v = value.strip().lower()
        if v in ("1", "true", "yes", "on"):
            return True
        if v in ("0", "false", "no", "off", ""):
            return False
    return default


def clean_custom_times(raw):
    out = []
    if isinstance(raw, (list, tuple)):
        for piece in raw:
            p = str(piece).strip()
            if _re.match(r"^([01]?\d|2[0-3]):([0-5]\d)$", p):
                hh, mm = p.split(":")
                out.append("%02d:%02d" % (int(hh), int(mm)))
    return tuple(sorted(set(out)))


def clean_custom_quotes(raw, max_len=120):
    out = []
    if isinstance(raw, (list, tuple)):
        for piece in raw:
            p = str(piece).strip()
            if p:
                out.append(p[:max_len])
    return tuple(out)


vc.clean_flag = clean_flag
vc.clean_custom_times = clean_custom_times
vc.clean_custom_quotes = clean_custom_quotes
sys.modules["pet.voice_chime"] = vc
fest.voice_chime = vc

data = load_mod("pet.festival.data", os.path.join(PYC, "pet.festival.data.pyc"))
fest.data = data

# The pyc IS the package __init__: exec it INTO the already-registered
# pet.festival module so its relative imports (`from .calendar import ...`)
# resolve against __package__ == "pet.festival" rather than "pet".
fest.__package__ = "pet.festival"
with open(os.path.join(PYC, "pet.festival.pyc"), "rb") as fh:
    exec(marshal.loads(fh.read()[16:]), fest.__dict__)
fest_mod = fest

lines = []
for name in (
    "MODE_KEYS", "MODE_LABELS", "MODE_TIMES", "MODE_CUSTOM", "DEFAULT_MODE",
    "DEFAULT_COUNT", "MIN_COUNT", "MAX_COUNT", "DEFAULT_TIMES",
    "_WINDOW_START_MINUTE", "_WINDOW_END_MINUTE", "DEFAULT_SHOW_QUOTE",
    "NO_FESTIVAL_TEXT",
):
    lines.append("%s = %r" % (name, getattr(fest_mod, name, "<missing>")))
lines.append("CATEGORY_CN = %r" % (data.CATEGORY_CN,))
lines.append("CATEGORY_SOLAR_TERM = %r" % (data.CATEGORY_SOLAR_TERM,))
lines.append("CATEGORY_WEST = %r" % (data.CATEGORY_WEST,))
lines.append("CATEGORY_ORDER = %r" % (data.CATEGORY_ORDER,))
lines.append("KIND_SOLAR=%r KIND_LUNAR=%r KIND_LUNAR_LAST=%r KIND_SOLAR_TERM=%r KIND_EASTER=%r KIND_NTH_WEEKDAY=%r" % (
    data.KIND_SOLAR, data.KIND_LUNAR, data.KIND_LUNAR_LAST,
    data.KIND_SOLAR_TERM, data.KIND_EASTER, data.KIND_NTH_WEEKDAY))

buf = io.StringIO()
buf.write("\n".join(lines) + "\n\n")
for fn in ("normalize_festival_config", "enabled_categories", "is_festival_enabled",
           "festivals_on", "reminder_times", "quote_pool", "pick_quote",
           "build_festival_text", "reminder_slot", "startup_slot", "_fmt_minutes"):
    f = getattr(fest_mod, fn, None)
    buf.write("=" * 60 + "\n" + fn + "\n" + "=" * 60 + "\n")
    if f is None:
        buf.write("<missing>\n")
        continue
    dis.dis(f, file=buf)
    buf.write("\n")

path = os.path.join(OUT, "festival_logic.txt")
with open(path, "w", encoding="utf-8") as fh:
    fh.write(buf.getvalue())
print("\n".join(lines))
print("wrote", path)
