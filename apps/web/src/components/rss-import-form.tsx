"use client";
import { type FormEvent, useState } from "react";
import { useSWRConfig } from "swr";
import { SourceMark } from "@/components/list/source-mark";
import { SheetForm } from "@/components/sheet/sheet-form";
import { previewRss, type RssPreview } from "@/lib/api/preview-rss";
import { refreshRss } from "@/lib/api/refresh-rss";
import { RssImportConflict, subscribeRss } from "@/lib/api/subscribe-rss";
import { urlHost } from "@/lib/url-host";

/** The sheet content for subscribing to a checked RSS feed: choose how many articles to import, then subscribe. */
export function RssImportForm({
  preview,
  onClose,
  onSubscribed,
}: {
  preview: RssPreview;
  onClose: () => void;
  /** Called with the number of articles imported. */
  onSubscribed: (importedArticleCount: number) => void;
}) {
  const { mutate } = useSWRConfig();
  const [selectedArticleCount, setSelectedArticleCount] = useState(0);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const [availableArticleCount, setAvailableArticleCount] = useState(
    preview.availableArticleCount,
  );
  const [alreadySubscribed, setAlreadySubscribed] = useState(false);

  async function subscribe(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFeedback("");
    try {
      await subscribeRss(
        preview.url,
        window.localStorage,
        selectedArticleCount,
      );
      await refreshRss(mutate);
      onSubscribed(selectedArticleCount);
    } catch (cause) {
      setFeedback(
        cause instanceof Error ? cause.message : "출처를 추가하지 못했어요.",
      );
      if (cause instanceof RssImportConflict) {
        try {
          const updated = await previewRss(preview.url, window.localStorage);
          setSelectedArticleCount(0);
          setAvailableArticleCount(updated.availableArticleCount);
          setAlreadySubscribed(updated.subscribed);
          if (updated.subscribed) {
            setFeedback("이미 구독 중인 RSS예요.");
            await refreshRss(mutate);
          }
        } catch (previewError) {
          setFeedback(
            previewError instanceof Error
              ? previewError.message
              : "피드를 다시 확인하지 못했어요.",
          );
        }
      }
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
      submitLabel={
        selectedArticleCount > 0
          ? `${selectedArticleCount}개 받고 구독하기`
          : "구독하기"
      }
      busy={busy || alreadySubscribed}
      onSubmit={subscribe}
    >
      <div className="flex flex-col items-center gap-1 rounded-md bg-primary-soft px-4 py-6 text-center">
        <label
          htmlFor="rss-import-count"
          className="text-u-small font-medium text-ink-secondary"
        >
          가져올 이전 소식
        </label>
        <output
          htmlFor="rss-import-count"
          aria-live="polite"
          className="flex items-baseline gap-1 font-bold text-primary tabular-nums"
        >
          <span className="text-[56px]/[1.1] tracking-[-0.03em]">
            {selectedArticleCount}
          </span>
          <span className="text-u-title">개</span>
        </output>
        <p className="text-u-body text-ink">
          {selectedArticleCount === 0
            ? "지금부터 올라오는 새 소식만 받아요"
            : selectedArticleCount === availableArticleCount
              ? "가져올 수 있는 모든 소식"
              : "가장 최근에 올라온 소식부터 받아요"}
        </p>
      </div>
      {availableArticleCount > 0 && (
        <div className="flex flex-col gap-2">
          <input
            id="rss-import-count"
            type="range"
            min={0}
            max={availableArticleCount}
            value={selectedArticleCount}
            disabled={busy}
            aria-valuetext={`소식 ${selectedArticleCount}개`}
            onChange={(event) =>
              setSelectedArticleCount(event.target.valueAsNumber)
            }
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
