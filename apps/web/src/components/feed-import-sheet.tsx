"use client";
import { type FormEvent, useState } from "react";
import { BottomSheet } from "@/components/sheet/bottom-sheet";
import { SheetField } from "@/components/sheet/sheet-field";

/** 직접 가져오기: check an RSS or Atom feed by its address, which opens the lookback sheet. */
export function FeedImportSheet({
  open,
  onClose,
  busy,
  onCheck,
}: {
  open: boolean;
  onClose: () => void;
  busy: boolean;
  /** Resolves to an error message, or "" when the feed checked out. */
  onCheck: (url: string) => Promise<string>;
}) {
  const [url, setUrl] = useState("");
  const [feedback, setFeedback] = useState("");

  async function submit(event: FormEvent) {
    event.preventDefault();
    setFeedback("피드를 확인하고 있어요.");
    const error = await onCheck(url.trim());
    setFeedback(error);
    if (!error) {
      setUrl("");
      onClose();
    }
  }

  return (
    <BottomSheet
      open={open}
      onClose={onClose}
      title="직접 가져오기"
      description="RSS나 Atom 피드 주소를 붙여 넣어 주세요."
      submitLabel="추가"
      busy={busy}
      onSubmit={submit}
    >
      <div className="flex flex-col gap-2">
        <SheetField
          label="피드 주소"
          type="url"
          inputMode="url"
          required
          placeholder="https://example.com/feed.xml"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
        />
        <p role="status" className="text-u-small text-ink-muted empty:hidden">
          {feedback}
        </p>
      </div>
    </BottomSheet>
  );
}
