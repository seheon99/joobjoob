"use client";
import { type FormEvent, useState } from "react";
import { useSWRConfig } from "swr";
import { SourceMark } from "@/components/list/source-mark";
import { SheetForm } from "@/components/sheet/sheet-form";
import type { RssPreview } from "@/lib/api/preview-rss";
import { refreshRss } from "@/lib/api/refresh-rss";
import { subscribeRss } from "@/lib/api/subscribe-rss";
import { urlHost } from "@/lib/url-host";

/** The sheet content for subscribing to a checked RSS feed: choose how far back to import, then subscribe. */
export function RssLookbackForm({
  preview,
  onClose,
  onSubscribed,
}: {
  preview: RssPreview;
  onClose: () => void;
  /** Called with the number of articles imported. */
  onSubscribed: (count: number) => void;
}) {
  const { mutate } = useSWRConfig();
  const [days, setDays] = useState(0);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const max = preview.maxLookbackDays;
  const count = preview.articleAges.filter((age) => age <= days).length;

  async function subscribe(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFeedback("");
    try {
      await subscribeRss(preview.url, window.localStorage, {
        lookbackDays: days,
        expectedCount: count,
      });
      await refreshRss(mutate);
      onSubscribed(count);
    } catch (cause) {
      setFeedback(
        cause instanceof Error ? cause.message : "출처를 추가하지 못했어요.",
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <SheetForm
      onClose={onClose}
      mark={<SourceMark name={preview.title} large />}
      title={preview.title}
      description={
        <>
          <span className="font-medium">RSS</span>
          {` · ${urlHost(preview.url)}`}
        </>
      }
      submitLabel={count > 0 ? `${count}개 받고 구독하기` : "구독하기"}
      busy={busy}
      onSubmit={subscribe}
    >
      <div className="flex flex-col items-center gap-1 rounded-md bg-primary-soft px-4 py-6 text-center">
        <label
          htmlFor="rss-lookback"
          className="text-u-small font-medium text-ink-secondary"
        >
          가져올 이전 소식
        </label>
        <output
          htmlFor="rss-lookback"
          aria-live="polite"
          className="flex items-baseline gap-1 font-bold text-primary tabular-nums"
        >
          <span className="text-[56px]/[1.1] tracking-[-0.03em]">{count}</span>
          <span className="text-u-title">개</span>
        </output>
        <p className="text-u-body text-ink">
          {days === 0
            ? "지금부터 올라오는 새 소식만 받아요"
            : days >= max
              ? "지금까지 올라온 소식 전부"
              : `최근 ${days}일 동안 올라온 소식`}
        </p>
      </div>
      {max > 0 && (
        <div className="flex flex-col gap-2">
          <input
            id="rss-lookback"
            type="range"
            min={0}
            max={max}
            value={days}
            disabled={busy}
            aria-valuetext={`${days}일, 소식 ${count}개`}
            onChange={(event) => setDays(event.target.valueAsNumber)}
            className="min-h-11 w-full accent-primary"
          />
          <div className="flex justify-between text-u-small text-ink-muted tabular-nums">
            <span>새로 올라오는 소식만</span>
            <span>가져올 수 있는 모든 소식</span>
          </div>
        </div>
      )}
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
    </SheetForm>
  );
}
