"use client";
import { usePathname } from "next/navigation";
import useSWR from "swr";
import { getLibrary, LIBRARY_KEY } from "@/lib/api/get-library";
import { useLibraryDecision } from "@/lib/decision/use-library-decision";

/**
 * The Library's three lists as the server holds them, read each time /library opens.
 * Off /library nothing is fetched, and decisions never write to this cache.
 */
export function useLibrary() {
  const onLibrary = usePathname() === "/library";
  const { data, isLoading } = useSWR(onLibrary ? LIBRARY_KEY : null, () =>
    getLibrary(window.localStorage),
  );
  const { hiddenIds, hiddenArticles, restoredArticles } = useLibraryDecision();
  const hidden = new Set(hiddenIds);
  const restored = new Set(restoredArticles.map(({ id }) => id));
  const pickedById = new Map(
    (data?.picked ?? [])
      .filter(({ id }) => !hidden.has(id))
      .map((article) => [article.id, article]),
  );
  for (const article of restoredArticles)
    pickedById.set(article.id, {
      ...article,
      decidedAt: new Date().toISOString(),
    });
  const discardedById = new Map(
    (data?.discarded ?? [])
      .filter(({ id }) => !pickedById.has(id))
      .map((article) => [article.id, article]),
  );
  for (const article of hiddenArticles)
    discardedById.set(article.id, {
      ...article,
      decidedAt: new Date().toISOString(),
    });
  return {
    picked: [...pickedById.values()],
    read: (data?.read ?? []).filter(
      ({ id }) => !hidden.has(id) && !restored.has(id),
    ),
    discarded: [...discardedById.values()],
    isLoading,
  };
}
