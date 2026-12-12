import { ChevronRightIcon } from "@heroicons/react/24/outline";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import type { LibraryArticle } from "@/lib/reader/types";

/** One day of a Library tab: its label and count, then its articles. */
export function LibrarySection({
  label,
  articles,
}: {
  label: string;
  articles: LibraryArticle[];
}) {
  return (
    <section aria-label={label} className="flex flex-col gap-2 pt-4">
      <h2 className="flex items-center gap-1 px-6 text-[13px]/[1.45] font-bold">
        {label}
        <span className="font-normal text-muted">{articles.length}</span>
      </h2>
      <ul>
        {articles.map((article) => (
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
        ))}
      </ul>
    </section>
  );
}
