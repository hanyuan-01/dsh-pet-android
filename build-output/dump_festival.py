"""Dump the desktop festival tables by EXECUTING the pyc modules.

Lesson from divination: never reconstruct data by scanning co_consts (marshal
dedupes strings and BUILD_TUPLE may reference them out of order). Import the
modules for real and serialise the resulting objects.
"""
import json
import marshal
import os
import sys
import types

PYC = r"D:\dsh-pet\_extract\pyc3"
OUT = r"D:\dsh-pet\android-port\build-output"


def load_pkg(name, path):
    mod = types.ModuleType(name)
    mod.__path__ = []
    mod.__package__ = name
    sys.modules[name] = mod
    with open(path, "rb") as fh:
        data = fh.read()
    exec(marshal.loads(data[16:]), mod.__dict__)
    return mod


def load_mod(name, path):
    mod = types.ModuleType(name)
    mod.__package__ = name.rsplit(".", 1)[0] if "." in name else ""
    sys.modules[name] = mod
    with open(path, "rb") as fh:
        data = fh.read()
    exec(marshal.loads(data[16:]), mod.__dict__)
    return mod


# package skeleton for pet.festival
pet = types.ModuleType("pet")
pet.__path__ = []
sys.modules["pet"] = pet
fest = types.ModuleType("pet.festival")
fest.__path__ = []
sys.modules["pet.festival"] = fest

q_cn = load_mod("pet.festival.quotes_cn", os.path.join(PYC, "pet.festival.quotes_cn.pyc"))
q_west = load_mod("pet.festival.quotes_west", os.path.join(PYC, "pet.festival.quotes_west.pyc"))
q_movie = load_mod("pet.festival.quotes_west_movie", os.path.join(PYC, "pet.festival.quotes_west_movie.pyc"))
q_game = load_mod("pet.festival.quotes_west_game", os.path.join(PYC, "pet.festival.quotes_west_game.pyc"))
q_song = load_mod("pet.festival.quotes_west_song", os.path.join(PYC, "pet.festival.quotes_west_song.pyc"))

# NOTE: pet.voice_chime is deliberately NOT loaded. It imports the whole TTS
# provider stack (pet.tts.edge / pet.tts.mimo), which pulls in edge-tts and has
# no bearing on the data tables dumped here. festival.data only needs its three
# pure cleaners, so provide a faithful shim with the same semantics.
import re as _re

_vc = types.ModuleType("pet.voice_chime")


def _clean_flag(value, default=True):
    if isinstance(value, bool):
        return value
    if isinstance(value, str):
        v = value.strip().lower()
        if v in ("1", "true", "yes", "on"):
            return True
        if v in ("0", "false", "no", "off", ""):
            return False
    return default


def _clean_custom_times(raw):
    out = []
    if not isinstance(raw, (list, tuple)):
        return tuple(out)
    for piece in raw:
        p = str(piece).strip()
        if not _re.match(r"^([01]?\d|2[0-3]):([0-5]\d)$", p):
            continue
        hh, mm = p.split(":")
        out.append("%02d:%02d" % (int(hh), int(mm)))
    return tuple(sorted(set(out)))


def _clean_custom_quotes(raw, max_len=120):
    out = []
    if not isinstance(raw, (list, tuple)):
        return tuple(out)
    for piece in raw:
        p = str(piece).strip()
        if not p:
            continue
        out.append(p[:max_len])
    return tuple(out)


_vc.clean_flag = _clean_flag
_vc.clean_custom_times = _clean_custom_times
_vc.clean_custom_quotes = _clean_custom_quotes
_vc.MODE_KEYS = ("hourly", "every_30", "every_15", "every_5", "every_minute", "custom")
sys.modules["pet.voice_chime"] = _vc
fest.voice_chime = _vc

# pet.festival.calendar hard-requires lunar-python (MIT) which is not installed
# here, and the DATA table only needs SOLAR_TERMS from it at import time. Stub
# the calendar with the real SOLAR_TERMS tuple and the same signatures.
import datetime as _dt
import dataclasses as _dc

SOLAR_TERMS = (
    "小寒", "大寒", "立春", "雨水", "惊蛰", "春分", "清明", "谷雨",
    "立夏", "小满", "芒种", "夏至", "小暑", "大暑", "立秋", "处暑",
    "白露", "秋分", "寒露", "霜降", "立冬", "小雪", "大雪", "冬至",
)


@_dc.dataclass
class LunarDate:
    year: int
    month: int
    day: int
    is_leap: bool = False


cal = types.ModuleType("pet.festival.calendar")
cal.SOLAR_TERMS = SOLAR_TERMS
cal.LunarDate = LunarDate
cal.solar_to_lunar = lambda day: LunarDate(day.year, 1, 1, False)
cal.lunar_to_solar = lambda y, m, d, is_leap=False: _dt.date(y, m, d)
cal.solar_term_on = lambda day: None
cal.spring_festival = lambda year: None
cal.new_year_eve = lambda year: None
cal.easter = lambda year: None
cal.nth_weekday = lambda year, month, weekday, n: None
cal.statutory_holiday_name = lambda day: None
sys.modules["pet.festival.calendar"] = cal
fest.calendar = cal

load_mod("pet.festival.data", os.path.join(PYC, "pet.festival.data.pyc"))
data = sys.modules["pet.festival.data"]

fests = []
for f in data.FESTIVALS:
    row = {
        "id": f.id,
        "name": f.name,
        "categories": list(f.categories),
        "kind": f.kind,
        "month": f.month,
        "day": f.day,
        "lunar_month": f.lunar_month,
        "lunar_day": f.lunar_day,
        "term": f.term,
        "weekday": f.weekday,
        "nth": f.nth,
    }
    fests.append(row)

payload = {
    "categories": {
        "CATEGORY_CN": data.CATEGORY_CN,
        "CATEGORY_SOLAR_TERM": data.CATEGORY_SOLAR_TERM,
        "CATEGORY_WEST": data.CATEGORY_WEST,
        "CATEGORY_ORDER": list(data.CATEGORY_ORDER),
    },
    "kinds": {
        "KIND_SOLAR": data.KIND_SOLAR,
        "KIND_LUNAR": data.KIND_LUNAR,
        "KIND_LUNAR_LAST": data.KIND_LUNAR_LAST,
        "KIND_SOLAR_TERM": data.KIND_SOLAR_TERM,
        "KIND_EASTER": data.KIND_EASTER,
        "KIND_NTH_WEEKDAY": data.KIND_NTH_WEEKDAY,
    },
    "festivals": fests,
    "quotes_cn": {k: list(v) for k, v in q_cn.QUOTES_CN.items()},
    "quotes_west": {k: list(v) for k, v in q_west.QUOTES_WEST.items()},
    "quotes_west_movie": {k: list(v) for k, v in q_movie.QUOTES_WEST_MOVIE.items()},
    "quotes_west_game": {k: list(v) for k, v in q_game.QUOTES_WEST_GAME.items()},
    "quotes_west_song": {k: list(v) for k, v in q_song.QUOTES_WEST_SONG.items()},
}

path = os.path.join(OUT, "festival_data.json")
with open(path, "w", encoding="utf-8") as fh:
    json.dump(payload, fh, ensure_ascii=False, indent=1)

print("festivals:", len(fests))
for k in ("quotes_cn", "quotes_west", "quotes_west_movie", "quotes_west_game", "quotes_west_song"):
    print(k, len(payload[k]), {kk: len(vv) for kk, vv in payload[k].items()})
for f in fests:
    print(" ", f)
