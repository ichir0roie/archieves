"""build_materials.py が書き出した文を Claude API に送り、コメントと実際の費用を出す。

    .venv/bin/python debug/ai_comment/call_claude.py <材料のフォルダ> [--kind today_menu]
        [--effort low] [--only wind]

プロンプト(app/agent/<kind>.md)を変えたら、これで架空のゲームに書かせて読む。
呼ぶたびに費用がかかる(5 件で $0.1 ほど)。
認証は SDK に任せる(`ant auth login` か ANTHROPIC_API_KEY)。
"""

import argparse
import re
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

import anthropic

MODEL = "claude-opus-5-6"
# 100 万トークンあたりのドル(2026-12 の価格)
INPUT_PRICE = 4.0
OUTPUT_PRICE = 20.0
MAX_TOKENS = 16000
# 一度の実行で使ってよい額。全部が MAX_TOKENS まで書いても越えない件数だけを受ける
BUDGET_USD = 2.0
PROMPTS_DIR = Path(__file__).resolve().parents[2] / "app" / "agent"


@dataclass(frozen=True)
class Rules:
    """プロンプトの書き方のうち、機械で見分けられるもの。"""

    # 見出しと、その下の項目の数の上限
    max_items: dict[str, int]
    max_length: int


RULES = {
    "game_comment": Rules(
        max_items={"【良かった点】": 2, "【指摘】": 2, "【次の練習で試すこと】": 2},
        max_length=400,
    ),
    "today_menu": Rules(
        max_items={"【今日の目標】": 2, "【気をつけること】": 3, "【練習の流れ】": 4},
        max_length=450,
    ),
}


def broken_rules(text: str, rules: Rules) -> list[str]:
    broken = []
    headings = re.findall(r"^【.*】$", text, re.MULTILINE)
    if headings != list(rules.max_items):
        broken.append("見出し")
    if re.search(r"\*\*|^#|^\|", text, re.MULTILINE):
        broken.append("マークダウン")
    parts = re.split(r"^【.*】$", text, flags=re.MULTILINE)[1:]
    if any(
        part.count("\n・") > rules.max_items.get(heading, 0)
        for heading, part in zip(headings, parts, strict=True)
    ):
        broken.append("項目の数")
    if len(text) > rules.max_length:
        broken.append("長さ")
    return broken


def write_comment(
    client: anthropic.Anthropic,
    path: Path,
    kind: str,
    effort: str,
) -> tuple[str, float]:
    # 安全の判定で断られたら、同じ要求の中で別のモデルに書かせる
    response = client.beta.messages.create(
        model=MODEL,
        max_tokens=MAX_TOKENS,
        system=(PROMPTS_DIR / f"{kind}.md").read_text(encoding="utf-8"),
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
        f"守られていない: {broken_rules(text, RULES[kind]) or 'なし'}\n{text}"
    )
    return report, cost


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("materials", type=Path)
    parser.add_argument("--kind", default="game_comment", choices=list(RULES))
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
        results = list(
            pool.map(lambda path: write_comment(client, path, args.kind, args.effort), paths)
        )
    for report, _ in results:
        print(report)
    print(f"合計 ${sum(cost for _, cost in results):.4f}")


if __name__ == "__main__":
    main()
