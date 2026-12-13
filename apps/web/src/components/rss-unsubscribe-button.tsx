"use client";
import { useState } from "react";
import { useSWRConfig } from "swr";
import { refreshRss } from "@/lib/api/refresh-rss";
import { unsubscribeRss } from "@/lib/api/unsubscribe-rss";
import { useUnsubscribeNotice } from "@/lib/rss/use-unsubscribe-notice";

/** 구독 해지 for an RSS feed, then the 해지 notice with 되돌리기; articles already received stay. Reports a failure through `onError`. */
export function RssUnsubscribeButton({
  id,
  title,
  url,
  onError,
}: {
  id: string;
  title: string;
  /** Subscribed to again if the reader undoes. */
  url: string;
  onError: (message: string) => void;
}) {
  const { mutate } = useSWRConfig();
  const [busy, setBusy] = useState(false);
  const notify = useUnsubscribeNotice((state) => state.show);
  async function unsubscribe() {
    setBusy(true);
    onError("");
    try {
      await unsubscribeRss(id, window.localStorage);
      notify({ title, url });
      await refreshRss(mutate);
    } catch (cause) {
      onError(
        cause instanceof Error
          ? cause.message
          : "RSS 구독을 해지하지 못했어요.",
      );
    } finally {
      setBusy(false);
    }
  }
  return (
    <button
      type="button"
      aria-label={`${title} 구독 해지`}
      disabled={busy}
      onClick={() => void unsubscribe()}
      className="flex min-h-10 flex-none cursor-pointer items-center rounded-full bg-fill px-3 text-u-small font-medium text-ink-secondary disabled:opacity-50"
    >
      구독 해지
    </button>
  );
}
