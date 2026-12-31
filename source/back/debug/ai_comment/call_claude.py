"""build_materials.py が書き出した文を Claude API に送り、コメントと実際の費用を出す。

    .venv/bin/python debug/ai_comment/call_claude.py <材料のフォルダ> [--effort low] [--only wind]

プロンプト(app/agent/game_comment.md)を変えたら、これで架空のゲームに書かせて読む。
呼ぶたびに費用がかかる(5 件で $0.1 ほど)。
認証は SDK に任せる(`ant auth login` か ANTHROPIC_API_KEY)。
"""

import argparse
import re
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import anthropic

MODEL = "claude-opus-5-6"
# 100 万トークンあたりのドル(2026-12 の価格)
INPUT_PRICE = 4.0
OUTPUT_PRICE = 20.0
MAX_TOKENS = 16000
# 一度の実行で使ってよい額。全部が MAX_TOKENS まで書いても越えない件数だけを受ける
BUDGET_USD = 2.0
PROMPT = (Path(__file__).resolve().parents[2] / "app" / "agent" / "game_comment.md").read_text(
    encoding="utf-8"
)


HEADINGS = ["【良かった点】", "【指摘】", "【次の練習で試すこと】"]
MAX_LENGTH = 400
MAX_ITEMS = 2


def broken_rules(text: str) -> list[str]:
    """game_comment.md の書き方のうち、機械で見分けられるもので守られていないもの。"""
    broken = []
    if re.findall(r"^【.*】$", text, re.MULTILINE) != HEADINGS:
        broken.append("見出し")
    if re.search(r"\*\*|^#|^\|", text, re.MULTILINE):
        broken.append("マークダウン")
    if any(
        part.count("\n・") > MAX_ITEMS for part in re.split(r"^【.*】$", text, flags=re.MULTILINE)
    ):
        broken.append("項目の数")
    if len(text) > MAX_LENGTH:
        broken.append("長さ")
    return broken


def write_comment(client: anthropic.Anthropic, path: Path, effort: str) -> tuple[str, float]:
    # 安全の判定で断られたら、同じ要求の中で別のモデルに書かせる
    response = client.beta.messages.create(
        model=MODEL,
        max_tokens=MAX_TOKENS,
        system=PROMPT,
        output_config={"effort": effort},
        betas=["server-side-fallback-2026-07-01"],
        fallbacks="default",
        messages=[{"role": "user", "content": path.read_text(encoding="utf-8")}],
    )
    usage = response.usage
    cost = (usage.input_tokens * INPUT_PRICE + usage.output_tokens * OUTPUT_PRICE) / 1e6
    text = "".join(block.text for block in response.content if block.type == "text")
    path.with_suffix(f".{effort}.out").write_text(text, encoding="utf-8")
    report = (
        f"===== {path.stem} effort={effort} stop={response.stop_reason} "
        f"in={usage.input_tokens} out={usage.output_tokens} ${cost:.4f} {len(text)}字 "
        f"守られていない: {broken_rules(text) or 'なし'}\n{text}"
    )
    return report, cost


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("materials", type=Path)
    parser.add_argument("--effort", default="medium", choices=["low", "medium", "high"])
    parser.add_argument("--only")
    args = parser.parse_args()

    paths = [
        path
        for path in sorted(args.materials.glob("*.txt"))
        if args.only is None or path.stem == args.only
    ]
    worst = len(paths) * MAX_TOKENS * OUTPUT_PRICE / 1e6
    if worst > BUDGET_USD:
        raise SystemExit(f"最悪 ${worst:.2f} かかり、${BUDGET_USD} を越える。--only で絞る")
    client = anthropic.Anthropic()
    with ThreadPoolExecutor() as pool:
        results = list(pool.map(lambda path: write_comment(client, path, args.effort), paths))
    for report, _ in results:
        print(report)
    print(f"合計 ${sum(cost for _, cost in results):.4f}")


if __name__ == "__main__":
    main()
