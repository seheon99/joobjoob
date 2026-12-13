"use client";
import useSWR from "swr";
import { ADDRESS_KEY, getAddress } from "@/lib/api/get-address";

/** The personal address, or why there is none; `set` replaces it after issuing or renaming. */
export function useAddress() {
  const { data, error, mutate } = useSWR(ADDRESS_KEY, () =>
    getAddress(window.localStorage),
  );
  return {
    address: data,
    error: error as Error | undefined,
    set: (next: NonNullable<typeof data>) =>
      void mutate(next, { revalidate: false }),
  };
}
