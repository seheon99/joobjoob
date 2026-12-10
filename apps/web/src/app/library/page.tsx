"use client";
import {
  ArchiveBoxIcon,
  CheckCircleIcon,
  TrashIcon,
} from "@heroicons/react/24/outline";
import { Text } from "@/components/base/text";
import { LibrarySection } from "@/components/library-section";
import { useLibrary } from "@/hooks/use-library";

export default function Library() {
  const { picked, read, discarded, isLoading } = useLibrary();
  if (isLoading) return null;
  if (!picked.length && !read.length && !discarded.length)
    return (
      <Text className="px-3 py-12 text-center text-muted!">
        아직 보관한 소식이 없어요.
      </Text>
    );
  return (
    <div className="flex flex-col gap-4 pb-2">
      <LibrarySection
        title="챙긴 소식"
        Icon={ArchiveBoxIcon}
        articles={picked}
        empty="챙긴 소식이 없어요."
      />
      <LibrarySection
        title="읽은 소식"
        Icon={CheckCircleIcon}
        articles={read}
        empty="읽은 소식이 없어요."
      />
      <LibrarySection
        title="버린 소식"
        Icon={TrashIcon}
        articles={discarded}
        empty="버린 소식이 없어요."
        compact
      />
    </div>
  );
}
