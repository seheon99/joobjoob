"use client";
import { ArchiveBoxIcon, TrashIcon } from "@heroicons/react/24/outline";
import { Text } from "@/components/base/text";
import { LibrarySection } from "@/components/library-section";
import { libraryGroups } from "@/stores/library-groups";
import { useReaderStore } from "@/stores/use-reader-store";

export default function Library() {
  const decided = useReaderStore((s) => s.decided);
  const { picked, discarded } = libraryGroups(decided);
  if (!picked.length && !discarded.length)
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
        entries={picked}
      />
      <LibrarySection
        title="버린 소식"
        Icon={TrashIcon}
        entries={discarded}
        compact
      />
    </div>
  );
}
