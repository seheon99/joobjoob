"use client";
import { usePathname } from "next/navigation";
import useSWR from "swr";
import { getLibrary, LIBRARY_KEY } from "@/lib/api/get-library";

/**
 * The Library's three lists as the server holds them, read each time /library opens.
 * Off /library nothing is fetched, and decisions never write to this cache.
 */
export function useLibrary() {
  const onLibrary = usePathname() === "/library";
  const { data, isLoading } = useSWR(onLibrary ? LIBRARY_KEY : null, () =>
    getLibrary(window.localStorage),
  );
  return {
    picked: data?.picked ?? [],
    read: data?.read ?? [],
    discarded: data?.discarded ?? [],
    isLoading,
  };
}
