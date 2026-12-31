import { SourceMark } from "@/components/list/source-mark";
import type { LibraryArticle } from "@/lib/reader/types";
import { SwipeableRow } from "./swipeable-row";

/** A Library article row with the Library's discard interaction. */
export function LibraryArticleRow({
  article,
  onDiscard,
}: {
  article: LibraryArticle;
  onDiscard: (article: LibraryArticle) => void;
}) {
  return (
    <SwipeableRow
      sourceName={article.title}
      actionLabel="버리기"
      actionAccessibleName={`버리기: ${article.title}`}
      onAction={() => onDiscard(article)}
    >
      <SourceMark name={article.source.title} />
      <a
        href={article.url}
        target="_blank"
        rel="noopener noreferrer"
        draggable={false}
        className="flex min-h-16 min-w-0 flex-1 items-center gap-3 py-3 pr-1 text-ink-muted"
      >
        <span className="flex min-w-0 flex-1 flex-col gap-0.5">
          <span className="text-u-body font-medium wrap-anywhere text-ink">
            {article.title}
          </span>
          <span className="text-u-small text-ink-secondary">
            {article.source.title}
          </span>
        </span>
      </a>
    </SwipeableRow>
  );
}
