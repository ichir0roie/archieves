from decimal import Decimal

from sqlalchemy import BigInteger, Boolean, ForeignKey, Index, Integer, Numeric, String
from sqlalchemy.orm import Mapped, mapped_column

from app.core.ai_billing import AI_FUNDING_MAX_LENGTH, AiFunding
from app.core.ai_jobs import AI_JOB_KIND_MAX_LENGTH
from app.core.ai_prices import MODEL_NAME_MAX_LENGTH
from app.db.base_class import Base, TimestampMixin


class AiUsage(TimestampMixin, Base):
    """Claude API の利用。モデルを一回動かすたびに一行足し、書き換えない。

    失敗して捨てた分も費用はかかるので残す。払った額の記録なので、アカウントや仕事(ai_jobs)を
    消しても残し、だれの分かだけを外す。
    """

    __tablename__ = "ai_usages"
    __table_args__ = (Index("ix_ai_usages_created_at", "created_at"),)

    user_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="SET NULL"), index=True, default=None
    )
    # app/core/ai_jobs.py の AiJobKind
    kind: Mapped[str] = mapped_column(String(AI_JOB_KIND_MAX_LENGTH))
    model: Mapped[str] = mapped_column(String(MODEL_NAME_MAX_LENGTH))
    # キャッシュに当たらなかった入力
    input_tokens: Mapped[int] = mapped_column(Integer)
    cache_write_tokens: Mapped[int] = mapped_column(Integer, default=0)
    cache_read_tokens: Mapped[int] = mapped_column(Integer, default=0)
    output_tokens: Mapped[int] = mapped_column(Integer)
    # 使った時の単価で計算した額。あとで単価を変えても、前の分は変えない。
    # 単価の分からないモデル(app/core/ai_prices.py)なら null
    cost_usd: Mapped[Decimal | None] = mapped_column(Numeric(12, 6), default=None)
    # 書いたものを使えたか
    succeeded: Mapped[bool] = mapped_column(Boolean)
    # 費用を何でまかなったか
    funding: Mapped[str] = mapped_column(
        String(AI_FUNDING_MAX_LENGTH), default=AiFunding.COMPLIMENTARY
    )
    # organization のときの、払う組織
    organization_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("organizations.id", ondelete="SET NULL"), index=True, default=None
    )
