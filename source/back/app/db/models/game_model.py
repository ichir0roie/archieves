from __future__ import annotations

from datetime import date, datetime
from typing import TYPE_CHECKING

from sqlalchemy import (
    BigInteger,
    Boolean,
    Date,
    DateTime,
    Float,
    ForeignKey,
    Integer,
    String,
    UniqueConstraint,
    false,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.core.arrow_colors import ARROW_COLOR_MAX_LENGTH
from app.core.conditions import CONDITION_MAX_LENGTH
from app.core.match_codes import MATCH_ID_MAX_LENGTH
from app.core.places import PLACE_MAX_LENGTH
from app.core.target_types import TARGET_TYPE_MAX_LENGTH
from app.db.base_class import Base, TimestampMixin

if TYPE_CHECKING:
    from app.db.models.comment_model import (
        EndComment,
        GameAiComment,
        GameComment,
        RoundComment,
    )
    from app.db.models.match_model import Match
    from app.db.models.photo_model import EndPhoto
    from app.db.models.system_model import User


class Game(TimestampMixin, Base):
    """An archery session/competition, made up of one or more rounds."""

    __tablename__ = "games"
    __table_args__ = (
        UniqueConstraint("user_id", "client_key", name="uq_games_user_id_client_key"),
    )

    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    recorded_at: Mapped[date] = mapped_column(Date)

    # How many rounds the player set up for this game before recording started.
    game_size: Mapped[int | None] = mapped_column(Integer, default=None)
    # BowType の値、またはプリセット以外の自由入力の名前。
    # 弓の種類を持たなかった頃の記録と旧アプリからの取り込みは null。
    bow_type: Mapped[str | None] = mapped_column(String(20), default=None)
    # 入力の画面が新しいゲームに付けるキー。一括の保存(PUT /games/sheet)の応答を失って送り直しても、
    # 同じゲームを上書きして二つ作らないために使う。画面を通らずに作ったゲームは null
    client_key: Mapped[str | None] = mapped_column(String(64), default=None)
    # 矢の直径(mm)。記入画面が的の大きさとの比で px に直し、点数の決め方に使う。
    # 設定する前の記録は null(画面は既定の太さで扱う)
    arrow_diameter_mm: Mapped[int | None] = mapped_column(Integer, default=None)
    # インサイドアウト: 矢が帯に完全に入らなければ、その帯の点にしない(線にかかれば低い方)
    all_in: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())
    # 矢のノック・羽根の色(app/core/arrow_colors.py の ArrowColor)。写真モードで自分の矢を見分ける。
    # 決めていなければ null
    nock_color: Mapped[str | None] = mapped_column(String(ARROW_COLOR_MAX_LENGTH), default=None)
    fletch_color: Mapped[str | None] = mapped_column(String(ARROW_COLOR_MAX_LENGTH), default=None)
    # ゲームをした場所の名前(射場など)。書かなければ null
    place: Mapped[str | None] = mapped_column(String(PLACE_MAX_LENGTH), default=None)
    # 屋内外・天気・風(app/core/conditions.py)。選ばなければ null
    venue: Mapped[str | None] = mapped_column(String(CONDITION_MAX_LENGTH), default=None)
    weather: Mapped[str | None] = mapped_column(String(CONDITION_MAX_LENGTH), default=None)
    wind_speed: Mapped[str | None] = mapped_column(String(CONDITION_MAX_LENGTH), default=None)
    wind_direction: Mapped[str | None] = mapped_column(String(CONDITION_MAX_LENGTH), default=None)
    # あとから入力: スコアの一覧で日付を決めて入れたゲーム。ラウンド・エンド・矢の日付と矢の時刻は、
    # 編集で足した分も、入れた時でなくゲームの recorded_at にそろえる(フロントの ScoreManager)
    backfilled: Mapped[bool] = mapped_column(Boolean, default=False, server_default=false())
    # 試合のゲームなら、その試合。試合のラウンド数・エンド数・矢数と日付で始めたゲーム
    match_id: Mapped[str | None] = mapped_column(
        String(MATCH_ID_MAX_LENGTH),
        ForeignKey("matches.id", ondelete="SET NULL"),
        index=True,
        default=None,
    )

    user: Mapped[User] = relationship(back_populates="games", lazy="noload")
    match: Mapped[Match | None] = relationship(back_populates="games", lazy="noload")
    # 子の関係はどれも noload。記録を丸ごと読むところ(crud/game.py の get_game_sheet)だけが
    # ローダーのオプションで読み、そのときの並びを order_by で決める
    rounds: Mapped[list[Round]] = relationship(
        back_populates="game",
        cascade="all, delete-orphan",
        lazy="noload",
        order_by=lambda: [Round.number, Round.id],
    )
    comment: Mapped[GameComment | None] = relationship(
        back_populates="game", cascade="all, delete-orphan", uselist=False, lazy="noload"
    )
    ai_comment: Mapped[GameAiComment | None] = relationship(
        back_populates="game", cascade="all, delete-orphan", uselist=False, lazy="noload"
    )


class Round(TimestampMixin, Base):
    """A round within a game, made up of one or more ends."""

    __tablename__ = "rounds"

    game_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("games.id", ondelete="CASCADE"), index=True
    )
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    number: Mapped[int] = mapped_column(Integer)
    recorded_at: Mapped[date] = mapped_column(Date)
    end_size: Mapped[int] = mapped_column(Integer)
    round_size: Mapped[int | None] = mapped_column(Integer, default=None)
    distance_m: Mapped[int] = mapped_column(Integer)
    # Target face, e.g. "122cm".
    target_type: Mapped[str] = mapped_column(String(TARGET_TYPE_MAX_LENGTH))

    game: Mapped[Game] = relationship(back_populates="rounds", lazy="noload")
    ends: Mapped[list[End]] = relationship(
        back_populates="round",
        cascade="all, delete-orphan",
        lazy="noload",
        order_by=lambda: [End.number, End.id],
    )
    comment: Mapped[RoundComment | None] = relationship(
        back_populates="round", cascade="all, delete-orphan", uselist=False, lazy="noload"
    )


class End(TimestampMixin, Base):
    """An end within a round: a group of arrows shot together, each recorded as a Point."""

    __tablename__ = "ends"

    round_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("rounds.id", ondelete="CASCADE"), index=True
    )
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    number: Mapped[int] = mapped_column(Integer)
    recorded_at: Mapped[date] = mapped_column(Date)

    round: Mapped[Round] = relationship(back_populates="ends", lazy="noload")
    points: Mapped[list[Point]] = relationship(
        back_populates="end",
        cascade="all, delete-orphan",
        lazy="noload",
        order_by=lambda: [Point.number, Point.id],
    )
    comment: Mapped[EndComment | None] = relationship(
        back_populates="end", cascade="all, delete-orphan", uselist=False, lazy="noload"
    )
    # 写真モードで撮った写真。置き場のファイルは行を消しても残る(app/services/photo_storage.py)
    photo: Mapped[EndPhoto | None] = relationship(
        back_populates="end", cascade="all, delete-orphan", uselist=False, lazy="noload"
    )


class Point(TimestampMixin, Base):
    """A single arrow's result within an end: its score and where it hit the target."""

    __tablename__ = "points"

    end_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("ends.id", ondelete="CASCADE"), index=True
    )
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), index=True
    )
    number: Mapped[int] = mapped_column(Integer)
    score: Mapped[int] = mapped_column(Integer)
    # Hit position relative to the target center, e.g. in millimeters.
    # 数字だけの入力(位置を付けない)の矢は null
    x: Mapped[float | None] = mapped_column(Float, nullable=True)
    y: Mapped[float | None] = mapped_column(Float, nullable=True)
    # x/y converted to real-world centimeters using the round's target_type
    # size at save time; null when the target size couldn't be resolved or
    # x/y carry no real position (see app.core.target_types).
    x_cm: Mapped[float | None] = mapped_column(Float, default=None)
    y_cm: Mapped[float | None] = mapped_column(Float, default=None)
    recorded_at: Mapped[date] = mapped_column(Date)
    # 入力の画面で矢を記録した時刻。それより前の記録・取り込んだ記録は null
    shot_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), default=None)

    end: Mapped[End] = relationship(back_populates="points", lazy="noload")
