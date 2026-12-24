export type BarListRow = {
  key: string;
  label: string;
  /** 棒の長さ(0〜1) */
  ratio: number;
  value: string;
  /** 値の横に小さく添える文(本数など) */
  note?: string;
};

/** 見出し・棒・値を一行ずつ並べた横棒のグラフ。値は文字で出すので、棒は読み上げない */
export default function BarList({ rows, label }: { rows: ReadonlyArray<BarListRow>; label: string }) {
  return (
    <ul
      className="BarList bar-list"
      aria-label={label}
    >
      {rows.map((row) => (
        <li key={row.key}>
          <span className="bar-label">{row.label}</span>
          <span
            className="bar-track"
            aria-hidden="true"
          >
            <span
              className="bar-fill"
              style={{ width: `${Math.min(1, row.ratio) * 100}%` }}
            />
          </span>
          <span className="bar-value">
            {row.value}
            {row.note && <span className="muted small"> {row.note}</span>}
          </span>
        </li>
      ))}
    </ul>
  );
}
