"use client";
import { useState } from "react";
import { RssLookbackForm } from "@/components/rss-lookback-form";
import { DoneBody } from "@/components/sheet/done-body";
import { SheetFrame } from "@/components/sheet/sheet-frame";
import type { RssPreview } from "@/lib/api/preview-rss";

/** One sheet for a checked feed: the lookback form, then how many articles arrived. */
export function RssSubscribeFlow({
  preview,
  onClose,
}: {
  /** The checked feed; null keeps the sheet closed. */
  preview: RssPreview | null;
  onClose: () => void;
}) {
  const [added, setAdded] = useState<number | null>(null);
  function close() {
    setAdded(null);
    onClose();
  }
  return (
    <SheetFrame open={!!preview} onClose={close}>
      {added !== null ? (
        <DoneBody
          onClose={close}
          title={
            added ? `${added}개의 소식이 추가되었어요!` : "구독을 시작했어요!"
          }
          description={
            added ? undefined : "새 소식이 올라오면 받은 항목에 쌓여요."
          }
          next={{ href: "/", label: "확인하기" }}
        />
      ) : (
        preview && (
          <RssLookbackForm
            key={preview.url}
            preview={preview}
            onClose={close}
            onSubscribed={setAdded}
          />
        )
      )}
    </SheetFrame>
  );
}
