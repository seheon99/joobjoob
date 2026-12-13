"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { useSWRConfig } from "swr";
import { onSessionEnded } from "@/lib/api/on-session-ended";
import { previewRss, type RssPreview } from "@/lib/api/preview-rss";
import { refreshRss } from "@/lib/api/refresh-rss";

/**
 * Checks an RSS feed before subscribing: `check` resolves to an error message, or "" once the preview is open.
 * A preview started by a user whose session then ended is dropped.
 */
export function useRssPreview() {
  const { mutate } = useSWRConfig();
  const [preview, setPreview] = useState<RssPreview | null>(null);
  const [busy, setBusy] = useState(false);
  const generation = useRef(0);
  const clear = useCallback(() => {
    generation.current += 1;
    setPreview(null);
  }, []);
  useEffect(() => onSessionEnded(clear), [clear]);

  async function check(url: string) {
    setBusy(true);
    setPreview(null);
    const started = generation.current;
    try {
      const result = await previewRss(url, window.localStorage);
      if (generation.current !== started) return "";
      if (result.subscribed) {
        void refreshRss(mutate);
        return "이미 구독 중인 RSS예요.";
      }
      setPreview(result);
      return "";
    } catch (cause) {
      return cause instanceof Error
        ? cause.message
        : "피드를 확인하지 못했어요.";
    } finally {
      setBusy(false);
    }
  }

  return { preview, busy, check, clear };
}
