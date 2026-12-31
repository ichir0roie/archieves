from datetime import datetime, timedelta, timezone

# The app has no multi-timezone requirement yet; everything is recorded and
# displayed in Japan Standard Time. JST has no DST, so a fixed offset is exact.
JST = timezone(timedelta(hours=9), name="JST")


def jst_midnight(now: datetime) -> datetime:
    """now の日(日本時間)の始まり。"""
    return now.astimezone(JST).replace(hour=0, minute=0, second=0, microsecond=0)
