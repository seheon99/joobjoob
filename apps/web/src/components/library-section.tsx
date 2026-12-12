import {
  ArchiveBoxIcon,
  CheckCircleIcon,
  ChevronRightIcon,
  TrashIcon,
} from "@heroicons/react/24/outline";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import type { Library, LibraryArticle } from "@/lib/reader/types";

const KINDS = [
  ["picked", "챙긴 소식", ArchiveBoxIcon],
  ["read", "읽은 소식", CheckCircleIcon],
  ["discarded", "버린 소식", TrashIcon],
] as const;

// The day is in the group's heading, so each row shows only the time.
const shortTime = (at: string) =>
  new Date(at).toLocaleTimeString("ko-KR", {
    hour: "numeric",
    minute: "2-digit",
  });

/** One day of the Library: its 챙긴, 읽은 and 버린 소식, each list only when it has articles. */
export function LibrarySection({
  label,
  lists,
}: {
  label: string;
  lists: Library;
}) {
  const count =
    lists.picked.length + lists.read.length + lists.discarded.length;
  return (
    <section aria-label={label} className="flex flex-col gap-1 pt-4">
      <h2 className="px-6 text-[15px]/[1.45] font-bold">
        {label}
        <span className="ml-1 font-normal text-muted">{count}</span>
      </h2>
      {KINDS.map(
        ([kind, title, Icon]) =>
          lists[kind].length > 0 && (
            <section key={kind} aria-label={title}>
              <h3 className="flex items-center gap-1 px-6 pt-2 pb-1 text-[13px]/[1.45] font-medium text-muted">
                <Icon className="size-4" aria-hidden="true" />
                {title}
                <span>{lists[kind].length}</span>
              </h3>
              <ul>
                {lists[kind].map((article: LibraryArticle) => (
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
                        <ChevronRightIcon
                          className="size-4"
                          aria-hidden="true"
                        />
                      </span>
                    }
                  />
                ))}
              </ul>
            </section>
          ),
      )}
    </section>
  );
}
