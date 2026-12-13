"use client";
import useSWR from "swr";
import { getMe, ME_KEY } from "@/lib/api/get-me";

/** The caller; refetched when the account switches. */
export function useMe() {
  const { data, error } = useSWR(ME_KEY, () => getMe(window.localStorage));
  return { me: data, error: error as Error | undefined };
}
