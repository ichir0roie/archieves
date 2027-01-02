import { terms as t } from "./terms";

/** stats の画面(統計ダッシュボード・ランキング)の文言。 */
export const stats = {
  averageUnit: (unit: string) => `${t.average}${unit}`,
  card: {
    round: `${t.round}${t.totalPoints}`,
    end: `${t.end}${t.totalPoints}`,
    point: `${t.arrow}1本あたり`,
  },
  metric: {
    min: "最小",
    max: "最大",
    median: "中央値",
    count: "件数",
  },
  chart: {
    empty: `表示できる${t.round}がありません`,
    ariaLabel: (axis: string) => `日ごとの${axis}の推移を示す線グラフ`,
    pointTitle: (date: string, value: string, count: number, smoothed: string) =>
      `${date}\n${value}${t.unit.point}(${count}件の${t.average})\nこの日までの流れ ${smoothed}${t.unit.point}`,
    legendDay: `その日の${t.average}`,
    legendSmoothed: (days: number) => `直近${days}日ぶんの${t.average}`,
  },
  filter: {
    startMonth: "開始月",
    endMonth: "終了月",
    monthPlaceholder: "YYYY/MM",
  },
  analysis: {
    title: `${t.statistics}ダッシュボード`,
    presetLabel: "期間のプリセット",
    preset: {
      year: "直近1年",
      month: "直近1か月",
      all: t.allPeriod,
      custom: "その他",
    },
    axis: "グラフの軸",
    axisOption: {
      round: `${t.round}${t.average}`,
      end: `${t.end}${t.average}`,
      point: `${t.arrow}1本の${t.average}`,
    },
    kind: {
      bowType: t.bowType,
      distance: t.distance,
      targetType: t.targetType,
      endSize: `1${t.end}の${t.arrow}数`,
      roundSize: `${t.end}数`,
      gameSize: `${t.round}数`,
      place: t.place,
      venue: t.venue,
      weather: t.weather,
      windSpeed: t.windSpeed,
      windDirection: t.windDirection,
    },
    conditions: `${t.place}・${t.weather}・${t.wind}で絞る`,
    conditionsHint: `選ぶと、それを書いた${t.game}だけになります`,
    arrows: (count: number) => `${count}${t.unit.arrow}`,
    distribution: {
      title: "点の内訳",
      lead: "点を落としているのが、外れなのか、7・8点の多さなのかが分かります",
      count: (count: number) => `${count}${t.unit.arrow}`,
      percent: (percent: number) => `${percent}%`,
    },
    groups: {
      title: `${t.arrow}の集まり方`,
      lead: "中心のずれは照準で、広がりは射形で直します",
      name: (bow: string | null, distanceM: number, target: string) =>
        [bow, `${distanceM}m`, target].filter(Boolean).join("・"),
      average: (average: string, count: number) => `${t.average}${average}${t.unit.point}(${count}${t.unit.arrow})`,
      mapLabel: "集まりの中心と広がりを重ねた的",
      center: "中心のずれ",
      spread: "広がり",
      /** 右と下が正(cm) */
      offset: (xCm: number, yCm: number) => {
        const parts = [
          Math.abs(xCm) >= 0.05 ? `${xCm > 0 ? "右" : "左"}に${Math.abs(xCm).toFixed(1)}cm` : null,
          Math.abs(yCm) >= 0.05 ? `${yCm > 0 ? "下" : "上"}に${Math.abs(yCm).toFixed(1)}cm` : null,
        ].filter(Boolean);
        return parts.length === 0 ? "なし" : parts.join("・");
      },
      radius: (radiusCm: string) => `半径${radiusCm}cmに、およそ6割が入る`,
      noPositions: `位置を記録した${t.arrow}がありません(数字だけの入力では位置が残りません)`,
      tooFew: (count: number) => `位置のある${t.arrow}が${count}${t.unit.arrow}なので、ずれはまだ読めません`,
      offCenter: "中心がはっきりずれています。照準を直すと点が伸びそうです",
      onCenter: "中心のずれは、たまたま出るくらいの大きさです。照準はこのままでよさそうです",
    },
    steadiness: {
      title: `${t.end}のいつもの幅`,
      lead: `${t.end}の${t.total}のうち、真ん中の半分が入る幅です。狭いほど安定しています`,
      endSize: (arrows: number, ends: number) => `${arrows}${t.unit.arrow}の${t.end}(${ends}回)`,
      range: (lower: string, upper: string) => `${lower}〜${upper}${t.unit.point}`,
      average: (average: string) => `${t.average}${average}${t.unit.point}`,
    },
    byEnd: {
      title: `何${t.end}目かごとの${t.average}`,
      lead: `最初の${t.end}が苦手か、後半に落ちるかが分かります(${t.arrow}1本の${t.average})`,
      halves: (first: string, second: string) => `前半 ${first}${t.unit.point}、後半 ${second}${t.unit.point}`,
      end: (number: number) => `${number}${t.end}目`,
    },
    byCondition: {
      title: `${t.place}・${t.weather}・${t.wind}ごとの${t.average}`,
      lead: `${t.arrow}1本の${t.average}です。${t.distance}が混ざると差が分からなくなるので、上で${t.distance}を選んでから見てください`,
      name: {
        place: t.place,
        venue: t.venue,
        weather: t.weather,
        wind_speed: t.windSpeed,
        wind_direction: t.windDirection,
      },
    },
  },
  ranking: {
    title: t.ranking,
    organization: t.affiliation,
    organizationHint: `名前の先頭を打って、候補から選ぶとその${t.affiliation}で絞ります。空ならすべて`,
    region: "地域ID",
    empty: "該当するデータがありません",
    visibilityNote: `${t.ranking}を公開している人(全体公開か、同じ${t.affiliation}へのグループ公開)だけが載ります。`,
    period: "期間",
    periodOption: {
      month: "月間",
      year: "年間",
      total: t.allPeriod,
    },
    metric: "順位の基準",
    metricOption: {
      total_score: t.totalPoints,
      average_round_score: `${t.round}${t.average}`,
      average_point_score: `${t.arrow}${t.average}`,
    },
    bowType: t.bowType,
    distance: t.distance,
    unit: {
      total_score: t.unit.point,
      average_round_score: `${t.unit.point}/${t.round}`,
      average_point_score: `${t.unit.point}/${t.unit.arrow}`,
    },
    rounds: (count: number) => `${count} ${t.round}`,
  },
};
