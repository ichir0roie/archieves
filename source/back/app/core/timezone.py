from datetime import datetime, timedelta, timezone

# The app has no multi-timezone requirement yet; everything is recorded and
# displayed in Japan Standard Time. JST has no DST, so a fixed offset is exact.
JST = timezone(timedelta(hours=9), name="JST")


def jst_midnight(now: datetime) -> datetime:
    """now の日(日本時間)の始まり。"""
    return now.astimezone(JST).replace(hour=0, minute=0, second=0, microsecond=0)


def jst_month(now: datetime) -> str:
    """now の月(日本時間)。YYYY-MM"""
    return now.astimezone(JST).strftime("%Y-%m")


def next_month(month: str) -> str:
    year, number = map(int, month.split("-"))
    return f"{year + number // 12:04}-{number % 12 + 1:02}"


def jst_month_range(month: str) -> tuple[datetime, datetime]:
    """month(YYYY-MM)の始まりと、次の月の始まり。"""

    def start(value: str) -> datetime:
        year, number = map(int, value.split("-"))
        return datetime(year, number, 1, tzinfo=JST)

    return start(month), start(next_month(month))
