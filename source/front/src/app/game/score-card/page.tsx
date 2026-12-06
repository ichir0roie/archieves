"use client";

import ScoreEntryShell from "@/components/ScoreEntryShell";
import NumberPadInput from "@/components/NumberPadInput";
import PhotoCaptureInput from "@/components/PhotoCaptureInput";
import TargetCircleInput from "@/components/TargetCircleInput";

export default function Page() {
  return (
    <ScoreEntryShell
      renderInput={(props) => {
        // 写真モードの撮影で、写真がまだ無い・読めなかったエンドは、撮るボタンを大きく出す。処理している間も
        // 的を出し(コメントなどを書けるよう)、処理中は的の左上の窓に出す。推測し終えたら、推測した矢を的に
        // 入れ、写真を的に重ねて直す(TargetCircleInput)
        const view = props.photo?.view;
        if (props.photo?.phase === "record" && (!view || view.unreadable)) return <PhotoCaptureInput {...props} />;
        if (props.numberPad) return <NumberPadInput {...props} />;
        return <TargetCircleInput {...props} />;
      }}
    />
  );
}
