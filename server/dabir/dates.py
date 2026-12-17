"""Jalali calendar and local dates. Ported from jalaali-js (MIT); calendar math lives here, not in the model."""
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo

_BREAKS = [-61, 9, 38, 199, 426, 686, 756, 818, 1111, 1181, 1210, 1635, 2060, 2097, 2192, 2262, 2324, 2394, 2456, 3178]

MONTHS_FA = ["فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"]
MONTHS_EN = ["Farvardin", "Ordibehesht", "Khordad", "Tir", "Mordad", "Shahrivar", "Mehr", "Aban", "Azar", "Dey", "Bahman", "Esfand"]
WEEKDAYS_FA = ["دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "شنبه", "یکشنبه"]  # date.weekday() order
WEEKDAYS_EN = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"]


def _div(a: int, b: int) -> int:
    return int(a / b)


def _mod(a: int, b: int) -> int:
    return a - _div(a, b) * b


def _jal_cal(jy: int) -> tuple[int, int, int]:
    """(leap, gregorian year, March day of Farvardin 1st)."""
    gy = jy + 621
    leap_j = -14
    jp = _BREAKS[0]
    jump = 0
    for jm in _BREAKS[1:]:
        jump = jm - jp
        if jy < jm:
            break
        leap_j += _div(jump, 33) * 8 + _div(_mod(jump, 33), 4)
        jp = jm
    n = jy - jp
    leap_j += _div(n, 33) * 8 + _div(_mod(n, 33) + 3, 4)
    if _mod(jump, 33) == 4 and jump - n == 4:
        leap_j += 1
    leap_g = _div(gy, 4) - _div((_div(gy, 100) + 1) * 3, 4) - 150
    march = 20 + leap_j - leap_g
    if jump - n < 6:
        n = n - jump + _div(jump + 4, 33) * 33
    leap = _mod(_mod(n + 1, 33) - 1, 4)
    if leap == -1:
        leap = 4
    return leap, gy, march


def to_jalali(d: date) -> tuple[int, int, int]:
    gy = d.year
    jy = gy - 621
    leap, _, march = _jal_cal(jy)
    k = d.toordinal() - date(gy, 3, march).toordinal()
    if k >= 0:
        if k <= 185:
            return jy, 1 + _div(k, 31), _mod(k, 31) + 1
        k -= 186
    else:
        jy -= 1
        k += 179
        if leap == 1:
            k += 1
    return jy, 7 + _div(k, 30), _mod(k, 30) + 1


def from_jalali(jy: int, jm: int, jd: int) -> date:
    _, gy, march = _jal_cal(jy)
    return date(gy, 3, march) + timedelta(days=(jm - 1) * 31 - _div(jm, 7) * (jm - 7) + jd - 1)


def is_jalali_leap(jy: int) -> bool:
    return _jal_cal(jy)[0] == 0


def jalali_str(d: date, lang: str = "fa") -> str:
    jy, jm, jd = to_jalali(d)
    return f"{jd} {(MONTHS_FA if lang == 'fa' else MONTHS_EN)[jm - 1]} {jy}"


def now_local(tz: str) -> datetime:
    return datetime.now(ZoneInfo(tz))


def today_local(tz: str) -> date:
    return now_local(tz).date()


def local_to_utc_iso(day: str, hhmm: str, tz: str) -> str:
    """'2026-12-18', '16:00' in Tehran -> '2026-12-18T12:30:00Z'."""
    dt = datetime.fromisoformat(f"{day}T{hhmm}").replace(tzinfo=ZoneInfo(tz))
    return dt.astimezone(ZoneInfo("UTC")).strftime("%Y-%m-%dT%H:%M:%SZ")


def date_table(now: datetime, lang: str = "fa", days: int = 14) -> str:
    """The table the model gets: weekday, Gregorian, Jalali for the next `days` days, plus Jalali month starts."""
    wd = WEEKDAYS_FA if lang == "fa" else WEEKDAYS_EN
    today = now.date()
    lines = ["| offset | weekday | gregorian | jalali |", "|---|---|---|---|"]
    for i in range(days):
        d = today + timedelta(days=i)
        lines.append(f"| +{i} | {wd[d.weekday()]} | {d.isoformat()} | {jalali_str(d, lang)} |")
    jy, jm, _ = to_jalali(today)
    starts = []
    for k in range(1, 4):
        y, m = (jy + (jm - 1 + k) // 12, (jm - 1 + k) % 12 + 1)
        starts.append(f"1 {(MONTHS_FA if lang == 'fa' else MONTHS_EN)[m - 1]} {y} = {from_jalali(y, m, 1).isoformat()}")
    return "\n".join(lines) + "\nJalali month starts: " + "; ".join(starts)
