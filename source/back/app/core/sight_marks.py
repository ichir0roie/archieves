"""照準の目盛り帳の欄の長さ。

db の列(app/db/models/sight_mark_model.py)と、要求の検証(app/schemas/sight_mark.py)で揃える。
フロントの lib/score/sightMarks.ts とも揃える。
"""

# サイトの目盛りの数字のほか、「タブの 3 目盛り下」のような言葉でも書ける長さ
SIGHT_MARK_VALUE_MAX_LENGTH = 30
SIGHT_MARK_NOTE_MAX_LENGTH = 200
