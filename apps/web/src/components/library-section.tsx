import { ChevronRightIcon } from "@heroicons/react/24/outline";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import type { LibraryArticle } from "@/lib/reader/types";
import { LibraryArticleRow } from "./library-article-row";

/** One day of a Library tab: its label and count, then its articles. */
export function LibrarySection({
  label,
  articles,
  onDiscard,
}: {
  label: string;
  articles: LibraryArticle[];
  onDiscard?: (article: LibraryArticle) => void;
}) {
  return (
    <section aria-label={label} className="flex flex-col gap-2 pt-4">
      <h2 className="flex items-center gap-1 px-6 text-u-small font-bold">
        {label}
        <span className="font-normal text-ink-muted">{articles.length}</span>
      </h2>
      <ul>
        {articles.map((article) =>
          onDiscard ? (
            <LibraryArticleRow
              key={article.id}
              article={article}
              onDiscard={onDiscard}
            />
          ) : (
            <ListRow
              key={article.id}
              href={article.url}
              mark={<SourceMark name={article.source.title} />}
              title={article.title}
              description={article.source.title}
              trailing={
                <ChevronRightIcon
                  className="size-4 flex-none"
                  aria-hidden="true"
                />
              }
            />
          ),
        )}
      </ul>
    </section>
  );
}
