"use client";
import { useEffect, useEffectEvent, useState } from "react";
import { Text } from "@/components/base/text";
import { useFeed } from "@/lib/decision/use-feed";
import type { Decision } from "@/lib/reader/types";
import { ArticleActions } from "./article-actions";
import { EmptyState } from "./empty-state";
import { SwipeCard } from "./swipe-card";

export function ArticleCard() {
  const {
    feed,
    hasRssSubscriptions,
    choose,
    undo,
    canUndo,
    toast,
    dismissToast,
    error,
    isLoading,
  } = useFeed();
  const [message, setMessage] = useState("");
  const [announcement, setAnnouncement] = useState(0);
  const article = feed[0];
  function act(action: Decision, expectedId = article?.id) {
    const title = feed.find((a) => a.id === expectedId)?.title ?? "";
    if (expectedId === undefined || !choose(action, expectedId)) return;
    setAnnouncement((id) => id + 1);
    setMessage(
      `${
        {
          discard: "버렸어요.",
          pick: "챙겼어요.",
        }[action]
      } ${title}`,
    );
  }
  function undoLast() {
    undo();
    setMessage("직전 선택을 되돌렸어요.");
  }
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => dismissToast(toast.id), 3000);
    return () => clearTimeout(timer);
  }, [toast, dismissToast]);
  const onKey = useEffectEvent((e: KeyboardEvent) => {
    if (
      e.target instanceof HTMLElement &&
      e.target.closest("input, textarea, select, [contenteditable]")
    )
      return;
    if (
      e.altKey ||
      e.shiftKey ||
      (e.ctrlKey && e.key !== "z") ||
      (e.metaKey && e.key !== "z")
    )
      return;
    const action = (
      {
        ArrowLeft: "discard",
        ArrowRight: "pick",
      } as const
    )[e.key as "ArrowLeft"];
    if (action && article) {
      e.preventDefault();
      act(action);
    } else if ((e.ctrlKey || e.metaKey) && e.key === "z" && canUndo) {
      e.preventDefault();
      undoLast();
    }
  });
  useEffect(() => {
    const key = (e: KeyboardEvent) => onKey(e);
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  }, []);
  return (
    <div className="relative flex min-h-0 w-full flex-1 flex-col">
      {article ? (
        <div className="flex min-h-0 flex-1 flex-col px-6 pt-2">
          <div className="relative isolate mb-3 min-h-0 flex-1">
            {feed.slice(0, 2).map((a, i) => (
              <SwipeCard key={a.id} article={a} behind={i > 0} onChoose={act} />
            ))}
          </div>
        </div>
      ) : (
        <EmptyState
          loading={isLoading}
          failed={!!error}
          hasRssSubscriptions={hasRssSubscriptions}
        />
      )}
      <ArticleActions
        hasArticle={!!article}
        canUndo={canUndo}
        onChoose={act}
        onUndo={undoLast}
      />
      <p role="status" className="sr-only">
        {message || (isLoading ? "새 소식을 확인하고 있어요." : "")}
        <span> 선택 {announcement}</span>
      </p>
      {toast && (
        <p
          role="alert"
          className="pointer-events-none absolute inset-x-0 bottom-24 mx-auto w-fit rounded-full bg-ink px-4 py-2 text-sm text-canvas shadow-lg"
        >
          {toast.message}
        </p>
      )}
      {error && article && (
        <Text className="min-h-5 px-6 text-center text-xs! text-ink-muted!">
          {error.message}
        </Text>
      )}
    </div>
  );
}
