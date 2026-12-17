from datetime import date, datetime
from zoneinfo import ZoneInfo

import pytest

from dabir import dates


@pytest.mark.parametrize("g,j", [
    (date(2024, 3, 20), (1403, 1, 1)),
    (date(2025, 3, 21), (1404, 1, 1)),
    (date(2026, 3, 21), (1405, 1, 1)),
    (date(2026, 12, 17), (1405, 9, 26)),
    (date(2025, 3, 20), (1403, 12, 30)),  # 1403 is a leap year
    (date(1979, 2, 11), (1357, 11, 22)),
])
def test_round_trip(g, j):
    assert dates.to_jalali(g) == j
    assert dates.from_jalali(*j) == g


def test_every_day_round_trips():
    d = date(2000, 1, 1)
    while d < date(2040, 1, 1):
        assert dates.from_jalali(*dates.to_jalali(d)) == d
        d = d.fromordinal(d.toordinal() + 1)


def test_leap():
    assert dates.is_jalali_leap(1403)
    assert not dates.is_jalali_leap(1404)


def test_local_to_utc():
    assert dates.local_to_utc_iso("2026-12-18", "16:00", "Asia/Tehran") == "2026-12-18T12:30:00Z"


def test_date_table():
    now = datetime(2026, 12, 17, 9, 0, tzinfo=ZoneInfo("Asia/Tehran"))
    table = dates.date_table(now, "fa")
    assert "| +0 | پنجشنبه | 2026-12-17 | 26 آذر 1405 |" in table
    assert "| +13 |" in table
    assert "1 دی 1405 = 2026-12-22" in table
