"use client";
import { ExclamationTriangleIcon } from "@heroicons/react/24/outline";
import { useRef, useState } from "react";
import { useSWRConfig } from "swr";
import { SourceMark } from "@/components/list/source-mark";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { refreshRss } from "@/lib/api/refresh-rss";
import { unsubscribeRss } from "@/lib/api/unsubscribe-rss";
import { useUnsubscribeNotice } from "@/lib/rss/use-unsubscribe-notice";
import { urlHost } from "@/lib/url-host";
import { SwipeableRow } from "./swipeable-row";

/** The subscribed RSS list with the Library swipe and More interaction. */
export function RssSubscriptionsSection() {
  const { subscriptions, error } = useRssSubscriptions();
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const busyRef = useRef(false);
  const notify = useUnsubscribeNotice((state) => state.show);
  const { mutate } = useSWRConfig();

  async function unsubscribe(id: string, title: string, url: string) {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    setFeedback("");
    try {
      await unsubscribeRss(id, window.localStorage);
      notify({ title, url });
      await refreshRss(mutate);
    } catch (cause) {
      setFeedback(
        cause instanceof Error
          ? cause.message
          : "RSS 구독을 해지하지 못했어요.",
      );
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  }

  return (
    <section className="flex flex-col gap-2 pt-2">
      <h2 className="text-u-small font-bold">
        구독 중인 피드
        <span className="ml-1 font-normal text-ink-muted">
          {subscriptions.length}
        </span>
      </h2>
      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-md border border-negative p-4"
        >
          <ExclamationTriangleIcon
            className="size-5 flex-none text-negative"
            aria-hidden="true"
          />
          <div className="flex flex-col gap-1">
            <p className="text-u-body font-medium text-negative">
              구독 목록을 불러오지 못했어요
            </p>
            <p className="text-u-small text-ink-secondary">{error.message}</p>
          </div>
        </div>
      )}
      {subscriptions.length === 0 ? (
        <p className="px-1 py-8 text-center text-u-small text-ink-muted">
          등록한 출처가 없어요.
        </p>
      ) : (
        <ul className="-mx-6">
          {subscriptions.map(({ id, title, url }) => (
            <SwipeableRow
              key={id}
              sourceName={title}
              actionLabel="구독 해지"
              disabled={busy}
              onAction={() => void unsubscribe(id, title, url)}
            >
              <SourceMark name={title} />
              <div className="flex min-h-12 min-w-0 flex-1 items-center gap-3 py-3 pr-1">
                <div className="flex min-w-0 flex-1 flex-col gap-0.5">
                  <div className="text-u-body font-medium wrap-anywhere text-ink">
                    {title}
                  </div>
                  <div className="text-u-small text-ink-secondary">
                    {urlHost(url)}
                  </div>
                </div>
              </div>
            </SwipeableRow>
          ))}
        </ul>
      )}
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
    </section>
  );
}
