"""fix imported misses and numbers

MyTargets の取り込みが、外れを負の点(-1)のまま、番号を 0 始まりのまま入れていた行を直す。
保存の API(PUT /games/sheet)は 0 以上の点と 1 以上の番号しか受けないので、そのままでは
ゲームを編集しても保存できない。番号は、同じ親の中でずらすだけで順番を変えない。

Revision ID: 5d2f8e1b7c40
Revises: 14ff0ab936cf
Create Date: 2027-01-02 17:00:00.000000

"""

from collections.abc import Sequence

from alembic import op

# revision identifiers, used by Alembic.
revision: str = "5d2f8e1b7c40"
down_revision: str | None = "14ff0ab936cf"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None

# 表と、番号を数える単位になる親の列
NUMBERED_TABLES = (
    ("rounds", "game_id"),
    ("ends", "round_id"),
    ("points", "end_id"),
)


def upgrade() -> None:
    op.execute("UPDATE points SET score = 0 WHERE score < 0")
    for table, parent in NUMBERED_TABLES:
        op.execute(
            f"""
            UPDATE {table} AS t
            SET number = t.number + 1 - lowest.number
            FROM (
                SELECT {parent}, min(number) AS number
                FROM {table}
                GROUP BY {parent}
                HAVING min(number) < 1
            ) AS lowest
            WHERE t.{parent} = lowest.{parent}
            """
        )


def downgrade() -> None:
    # どの行が負の点・0 始まりだったかは残していないので戻せない。今の値のままでも前のコードは読める
    pass
