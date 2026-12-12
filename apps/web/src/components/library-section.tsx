import { ChevronRightIcon } from "@heroicons/react/24/outline";
import type { ComponentType, SVGProps } from "react";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import { groupByDay } from "@/lib/group-by-day";
import type { LibraryArticle } from "@/lib/reader/types";

// The day is in the group's heading, so each row shows only the time.
const shortTime = (at: string) =>
  new Date(at).toLocaleTimeString("ko-KR", {
    hour: "numeric",
    minute: "2-digit",
  });

export function LibrarySection({
  title,
  Icon,
  articles,
  empty,
}: {
  title: string;
  Icon: ComponentType<SVGProps<SVGSVGElement>>;
  articles: LibraryArticle[];
  /** Shown in place of the list when it has no articles. */
  empty: string;
}) {
  return (
    <section aria-label={title} className="flex flex-col gap-2 pt-4">
      <h2 className="flex items-center gap-1 px-6 text-[13px]/[1.45] font-bold">
        <Icon className="size-4" aria-hidden="true" />
        {title}
        <span className="font-normal text-muted">{articles.length}</span>
      </h2>
      {!articles.length ? (
        <p className="px-6 text-[13px]/[1.45] text-muted">{empty}</p>
      ) : (
        groupByDay(articles).map((day) => (
          <section key={day.key} aria-label={day.label}>
            <h3 className="px-6 pt-2 pb-1 text-xs/[1.45] font-medium text-muted">
              {day.label}
            </h3>
            <ul>
              {day.articles.map((article) => (
                <ListRow
                  key={article.id}
                  href={article.url}
                  mark={<SourceMark name={article.source.title} />}
                  title={article.title}
                  description={article.source.title}
                  trailing={
                    <span className="flex flex-none items-center gap-1">
                      <time className="text-[13px]/[1.45] tabular-nums">
                        {shortTime(article.decidedAt)}
                      </time>
                      <ChevronRightIcon className="size-4" aria-hidden="true" />
                    </span>
                  }
                />
              ))}
            </ul>
          </section>
        ))
      )}
    </section>
  );
}
