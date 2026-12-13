/**
 * 置き場の写真のうち、補正した荒い画像(表示の画像)を的の後ろに敷く。
 * 保存したゲームを見る・直す画面(写真モードの補正でないもの)で使う。元の写真は読まない
 */

import { useLoad } from "@/hooks/useLoad";
import { listGamePhotos, photoFileUrl, type EndPhotoRead } from "@/lib/api";

/** 的の後ろに敷く画像。画像は的に対する割合で -extent〜1+extent の正方形 */
export type EndPhotoBackground = {
  url: string;
  extent: number;
};

/** 処理し終えて的を補正できた写真の、敷く画像。敷けなければ null */
export function backgroundOf(photo: EndPhotoRead | undefined): EndPhotoBackground | null {
  if (!photo || photo.status !== "processed" || !photo.rectified || !photo.display_url) return null;
  if (photo.display_extent == null) return null;
  return {
    url: photoFileUrl(photo.display_url),
    extent: photo.display_extent,
  };
}

/**
 * ゲームの写真を読み、エンドの id から敷く画像を引く関数を返す。gameId が null なら読まない。
 * 一覧は URL を返すだけなので、画像は敷いたエンドの分だけ読まれる
 */
export function useEndPhotoBackgrounds(gameId: number | null): (endId: number | null) => EndPhotoBackground | null {
  const loaded = useLoad(
    async () => (gameId === null ? [] : listGamePhotos(gameId)),
    [gameId],
  );
  const byEnd = new Map((loaded.data ?? []).map((photo) => [photo.end_id, photo]));
  return (endId) => (endId === null ? null : backgroundOf(byEnd.get(endId)));
}
