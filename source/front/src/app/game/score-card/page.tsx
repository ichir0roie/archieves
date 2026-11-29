"use client";

import ScoreEntryShell from "@/components/ScoreEntryShell";
import NumberPadInput from "@/components/NumberPadInput";
import PhotoCaptureInput from "@/components/PhotoCaptureInput";
import TargetCircleInput from "@/components/TargetCircleInput";

export default function Page() {
  return (
    <ScoreEntryShell
      renderInput={(props) => {
        // 写真モードの撮影は、推測し終えるまで写真を出す。推測し終えたら、推測した矢を的に入れ、写真を
        // 的に重ねて直す(TargetCircleInput)
        if (props.photo?.phase === "record" && !props.photo.view?.result) return <PhotoCaptureInput {...props} />;
        if (props.numberPad) return <NumberPadInput {...props} />;
        return <TargetCircleInput {...props} />;
      }}
    />
  );
}
