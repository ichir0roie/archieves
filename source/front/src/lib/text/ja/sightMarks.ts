import { terms as t } from "./terms";

/** 照準の目盛り帳(app/sight-marks/page.tsx)と、ゲーム設定の照準の行。 */
export const sightMarks = {
  title: "照準の目盛り帳",
  description: `${t.bowType}と${t.distance}ごとに、サイトの目盛りや、ベアボウの弦を取る位置を残します。書いておくと、${t.game}設定にその${t.distance}の値が出ます。`,
  empty: "まだ何も書いていません",
  add: `${t.distance}を足す`,
  addTitle: "照準を書く",
  editTitle: "照準を直す",
  latest: "前回の照準",
  write: "照準を書く",
  rewrite: "書き直す",
  update: "新しい値",
  target: (bowType: string, distanceM: number) => `${bowType} ${distanceM}m`,
  date: (date: string) => {
    const [year, month, day] = date.split("-");
    return `${year}/${Number(month)}/${Number(day)}`;
  },
  edit: (date: string, value: string) => `${date} の ${value} を直す`,
  value: "照準",
  valueHint: "目盛りの数字でも言葉でもかまいません(例: 4.2、タブの3目盛り下)",
  note: "メモ(任意)",
  recordedOn: "合わせた日",
  recordedOnHint: "同じ日に書き直すと上書きします。日が違えば、前の値も残ります",
  deleteTitle: "照準の削除",
  deleteConfirm: (date: string, value: string) => `${date} の「${value}」を削除します。元に戻せません。`,
};
