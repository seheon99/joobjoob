"use client";
import { useEffect, useState } from "react";
import { LibrarySection } from "@/components/library-section";
import { PageHeader } from "@/components/page-header";
import { useLibrary } from "@/hooks/use-library";
import { useLibraryDecision } from "@/lib/decision/use-library-decision";
import { groupByDay } from "@/lib/group-by-day";

const TABS = [
  ["picked", "챙긴 글"],
  ["discarded", "버린 글"],
] as const;

export default function Library() {
  const { picked, read, discarded, isLoading } = useLibrary();
  const { libraryDiscard, toast, dismissToast, discard, undo, expire } =
    useLibraryDecision();
  const [tab, setTab] = useState<(typeof TABS)[number][0]>("picked");
  useEffect(() => {
    if (!libraryDiscard) return;
    const delay = Math.max(0, libraryDiscard.expiresAt - Date.now());
    const timer = setTimeout(() => expire(libraryDiscard.id), delay);
    return () => clearTimeout(timer);
  }, [libraryDiscard, expire]);
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => dismissToast(toast.id), 3000);
    return () => clearTimeout(timer);
  }, [toast, dismissToast]);
  // Read articles were picked first, so 챙긴 글 lists them too, newest decision on top.
  const lists = {
    picked: [...picked, ...read].sort((a, b) =>
      b.decidedAt.localeCompare(a.decidedAt),
    ),
    discarded,
  };
  const shown = lists[tab];
  return (
    <>
      <PageHeader title="보관함" count={shown.length} />
      <div
        role="tablist"
        aria-label="보관함 필터"
        className="mt-2 flex flex-none gap-1 border-b border-divider px-6"
      >
        {TABS.map(([key, label]) => (
          <button
            key={key}
            type="button"
            role="tab"
            id={`library-tab-${key}`}
            aria-selected={tab === key}
            aria-controls="library-panel"
            onClick={() => setTab(key)}
            className="-mb-px min-h-12 flex-1 cursor-pointer border-b-2 border-transparent px-3 text-u-small font-medium text-ink-muted aria-selected:border-primary aria-selected:font-bold aria-selected:text-primary"
          >
            {label}
            <span className="ml-1 font-normal text-ink-muted">
              {lists[key].length}
            </span>
          </button>
        ))}
      </div>
      <div
        id="library-panel"
        role="tabpanel"
        aria-labelledby={`library-tab-${tab}`}
        className="flex min-h-0 flex-1 flex-col gap-2 overflow-y-auto pt-2 pb-4"
      >
        {!isLoading && !shown.length && (
          <p className="px-6 py-12 text-center text-ink-muted">
            {tab === "picked" ? "챙긴 글이 없어요." : "버린 글이 없어요."}
          </p>
        )}
        {groupByDay(shown).map((day) => (
          <LibrarySection
            key={day.key}
            label={day.label}
            articles={day.articles}
            onDiscard={tab === "picked" ? discard : undefined}
          />
        ))}
      </div>
      {toast && (
        <p
          role="alert"
          className="pointer-events-none absolute inset-x-0 bottom-24 mx-auto w-fit rounded-full bg-ink px-4 py-2 text-sm text-canvas shadow-lg"
        >
          {toast.message}
        </p>
      )}
      {libraryDiscard && tab === "picked" && (
        <div className="absolute inset-x-4 bottom-[calc(4.5rem+env(safe-area-inset-bottom))] z-30 mx-auto flex max-w-sm items-center justify-between gap-4 rounded-full bg-ink px-4 py-2 text-sm text-canvas shadow-lg">
          <span>버렸어요.</span>
          <button
            type="button"
            onClick={undo}
            className="min-h-10 px-2 font-bold text-canvas underline underline-offset-4"
          >
            되돌리기
          </button>
        </div>
      )}
    </>
  );
}
