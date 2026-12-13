"use client";
import { useEffect, useState } from "react";
import { useSWRConfig } from "swr";
import { refreshRss } from "@/lib/api/refresh-rss";
import { subscribeRss } from "@/lib/api/subscribe-rss";
import { useUnsubscribeNotice } from "@/lib/rss/use-unsubscribe-notice";

const SHOWN_MS = 5000;

/**
 * "{feed} 구독을 해지했어요" above the bottom navigation for a few seconds, with 되돌리기.
 * Undoing subscribes again without importing past articles; the ones already received never left.
 */
export function UnsubscribeNotice() {
  const { feed, clear } = useUnsubscribeNotice();
  const { mutate } = useSWRConfig();
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
    if (!feed) return;
    const timer = setTimeout(clear, SHOWN_MS);
    return () => clearTimeout(timer);
  }, [feed, clear]);

  async function undo() {
    if (!feed) return;
    try {
      await subscribeRss(feed.url, window.localStorage, 0);
      clear();
      await refreshRss(mutate);
    } catch {
      setFailed(true);
    }
  }

  if (!feed) return null;
  return (
    <div
      role="status"
      className="fixed inset-x-0 bottom-[calc(76px+max(8px,env(safe-area-inset-bottom)))] z-40 mx-auto w-full max-w-app px-4"
    >
      <div className="flex min-h-12 items-center gap-2 rounded-sm bg-ink py-1 pr-1 pl-4 text-u-body text-canvas">
        <span className="min-w-0 flex-1">
          {failed
            ? "다시 구독하지 못했어요."
            : `${feed.title} 구독을 해지했어요`}
        </span>
        <button
          type="button"
          onClick={() => void undo()}
          className="min-h-10 flex-none cursor-pointer rounded-full px-3 text-u-label font-bold text-inverse-primary"
        >
          되돌리기
        </button>
      </div>
    </div>
  );
}
