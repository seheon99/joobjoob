"use client";
import { useState } from "react";
import { RssImportForm } from "@/components/rss-import-form";
import { DoneBody } from "@/components/sheet/done-body";
import { SheetFrame } from "@/components/sheet/sheet-frame";
import type { RssPreview } from "@/lib/api/preview-rss";

/** One sheet for a checked feed: article count selection, then subscription confirmation. */
export function RssSubscribeFlow({
  preview,
  onClose,
}: {
  /** The checked feed; null keeps the sheet closed. */
  preview: RssPreview | null;
  onClose: () => void;
}) {
  const [importedArticleCount, setImportedArticleCount] = useState<
    number | null
  >(null);
  function close() {
    setImportedArticleCount(null);
    onClose();
  }
  return (
    <SheetFrame open={!!preview} onClose={close}>
      {importedArticleCount !== null ? (
        <DoneBody
          onClose={close}
          title={
            importedArticleCount
              ? `${importedArticleCount}개의 소식이 추가되었어요!`
              : "구독을 시작했어요!"
          }
          description={
            importedArticleCount
              ? undefined
              : "새 소식이 올라오면 받은 항목에 쌓여요."
          }
          next={{ href: "/", label: "확인하기" }}
        />
      ) : (
        preview && (
          <RssImportForm
            key={preview.url}
            preview={preview}
            onClose={close}
            onSubscribed={setImportedArticleCount}
          />
        )
      )}
    </SheetFrame>
  );
}
