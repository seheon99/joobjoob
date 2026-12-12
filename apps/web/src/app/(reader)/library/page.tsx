"use client";
import { useState } from "react";
import { LibrarySection } from "@/components/library-section";
import { PageHeader } from "@/components/page-header";
import { useLibrary } from "@/hooks/use-library";
import { groupByDay } from "@/lib/group-by-day";

const TABS = [
  ["picked", "챙긴 글"],
  ["discarded", "버린 글"],
] as const;

export default function Library() {
  const { picked, read, discarded, isLoading } = useLibrary();
  const [tab, setTab] = useState<(typeof TABS)[number][0]>("picked");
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
          />
        ))}
      </div>
    </>
  );
}
