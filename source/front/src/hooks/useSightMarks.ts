import { useEffect, useState } from "react";
import { useCachedAppUser } from "@/hooks/useCachedAppUser";
import { useLoad } from "@/hooks/useLoad";
import { listSightMarks, type SightMarkRead } from "@/lib/api";
import { loadSightMarksCache, saveSightMarksCache } from "@/lib/storage";

/**
 * 照準の目盛り帳を、手元の控えから出す。控えがあるとき(書いたことのある人)だけ、裏で API から読み直して
 * 控えも新しくする。ゲームは API を叩かずに始められるようにしてあるので、書いていない人には何も読まない
 */
export function useSightMarks(): { marks: Array<SightMarkRead>; reload: () => void } {
  const sub = useCachedAppUser()?.sub ?? null;
  const [marks, setMarks] = useState<Array<SightMarkRead>>([]);
  // 書いたあとに読み直すための鍵
  const [version, setVersion] = useState(0);

  useEffect(() => {
    if (sub !== null) setMarks(loadSightMarksCache(sub));
  }, [sub]);

  const { data } = useLoad(
    () =>
      sub !== null && (version > 0 || loadSightMarksCache(sub).length > 0)
        ? listSightMarks()
        : Promise.resolve(null),
    [sub, version],
  );
  useEffect(() => {
    if (sub === null || data === null) return;
    setMarks(data);
    saveSightMarksCache(sub, data);
  }, [sub, data]);

  return { marks, reload: () => setVersion((v) => v + 1) };
}
