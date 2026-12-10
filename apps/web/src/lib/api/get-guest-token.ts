import { apiUrl } from "./api-url";
import { storedToken, TOKEN_KEY } from "./stored-token";
import type { ApiStorage } from "./types";

export { TOKEN_KEY };

let pending: Promise<string> | null = null;

export function getGuestToken(storage: ApiStorage): Promise<string> {
  const stored = storedToken(storage);
  if (stored) return Promise.resolve(stored);
  // One request per tab even when several calls race on first open.
  pending ??= (async () => {
    try {
      const response = await fetch(apiUrl("/v1/guest-tokens"), {
        method: "POST",
      });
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
