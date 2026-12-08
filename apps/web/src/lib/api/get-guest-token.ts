import type { ApiStorage } from "./types";

export const TOKEN_KEY = "joobjoob:token";

let pending: Promise<string> | null = null;

export function getGuestToken(storage: ApiStorage): Promise<string> {
  const stored = storage.getItem(TOKEN_KEY);
  if (stored) return Promise.resolve(stored);
  // One request per tab even when several calls race on first open.
  pending ??= (async () => {
    try {
      const response = await fetch("/v1/guest-tokens", { method: "POST" });
      if (!response.ok) throw new Error("게스트 토큰을 받지 못했어요.");
      const { token }: { token: string } = await response.json();
      storage.setItem(TOKEN_KEY, token);
      return token;
    } finally {
      pending = null;
    }
  })();
  return pending;
}
