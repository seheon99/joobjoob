"use client";
import { Text } from "@/components/base/text";
import { LibrarySection } from "@/components/library-section";
import { useLibrary } from "@/hooks/use-library";
import { groupByDay } from "@/lib/group-by-day";

export default function Library() {
  const { picked, read, discarded, isLoading } = useLibrary();
  if (isLoading) return null;
  if (!picked.length && !read.length && !discarded.length)
    return (
      <Text className="px-6 py-12 text-center text-muted!">
        아직 보관한 소식이 없어요.
      </Text>
    );
  // Days first, newest on top; within a day, 챙긴, 읽은 and 버린 소식.
  const all = [...picked, ...read, ...discarded].sort((a, b) =>
    b.decidedAt.localeCompare(a.decidedAt),
  );
  return (
    <div className="flex flex-col gap-2 pt-2 pb-4">
      {groupByDay(all).map((day) => (
        <LibrarySection
          key={day.key}
          label={day.label}
          lists={{
            picked: day.articles.filter((a) => picked.includes(a)),
            read: day.articles.filter((a) => read.includes(a)),
            discarded: day.articles.filter((a) => discarded.includes(a)),
          }}
        />
      ))}
    </div>
  );
}
