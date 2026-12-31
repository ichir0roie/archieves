"""AI に書かせる仕事(ai_jobs)の決まり。"""

from datetime import timedelta
from enum import StrEnum

AI_JOB_STATUS_MAX_LENGTH = 16
AI_JOB_ERROR_MAX_LENGTH = 500

# API の合言葉(app/core/api_keys.py)のうち、AI コメントを書く Lambda(app/ai_worker.py)の鍵の名前
WORKER_API_KEY_NAME = "worker"
# 自動で書いた AI コメントの author
AUTO_COMMENT_AUTHOR = "Claude"

# 一人が一日(日本時間)に積める仕事の数。画面の不具合や連打で、費用が膨らまないようにする
MAX_JOBS_PER_DAY = 10
MAX_ATTEMPTS = 3
# worker が受け取ってから返すまでの持ち時間。過ぎたら、落ちたものとみなして渡し直す。
# worker の Lambda の時間切れ(infra/lib/api-stack.ts)より長くする
LEASE = timedelta(minutes=10)
# 失敗してから次に試すまで。試した回数を掛ける
RETRY_DELAY = timedelta(minutes=2)
# 今回のゲームと比べるために渡す、直近のゲームの数
HISTORY_LIMIT = 30


class AiJobStatus(StrEnum):
    PENDING = "pending"
    RUNNING = "running"
    DONE = "done"
    FAILED = "failed"
