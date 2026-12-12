"use client";
import { type FormEvent, useState } from "react";
import { mutate } from "swr";
import { BottomSheet } from "@/components/sheet/bottom-sheet";
import { SheetField } from "@/components/sheet/sheet-field";
import { FEED_KEY } from "@/lib/api/get-feed";
import { RSS_SUBSCRIPTIONS_KEY } from "@/lib/api/get-rss-subscriptions";
import { subscribeRss } from "@/lib/api/subscribe-rss";

/** 직접 가져오기: subscribe to an RSS or Atom feed by its address. */
export function FeedImportSheet({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  const [url, setUrl] = useState("");
  const [feedback, setFeedback] = useState("");
  const [busy, setBusy] = useState(false);

  async function register(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFeedback("피드를 확인하고 있어요.");
    try {
      await subscribeRss(url.trim(), window.localStorage);
      void mutate(FEED_KEY);
      void mutate(RSS_SUBSCRIPTIONS_KEY);
      setUrl("");
      setFeedback("");
      onClose();
    } catch (cause) {
      setFeedback(
        cause instanceof Error
          ? cause.message
          : "출처를 추가하지 못했어요. RSS 주소를 확인하고 다시 시도해 주세요.",
      );
    } finally {
      setBusy(false);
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
      onSubmit={register}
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
        <p role="status" className="text-[13px]/[1.45] text-muted empty:hidden">
          {feedback}
        </p>
      </div>
    </BottomSheet>
  );
}
