"""ゲームをした場所の名前。本人が自由に書く(射場の名前など)。

db の列(app/db/models/game_model.py)と、要求の検証(app/schemas/game.py)で長さを揃える。
フロントの scoreConfig.ts の PLACE_MAX_LENGTH とも揃える。
"""

PLACE_MAX_LENGTH = 50
# 入力の画面に候補として出す場所の数
MAX_RECENT_PLACES = 20
