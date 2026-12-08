import { apiFetch } from "./api-fetch";

export async function subscribeRss(
  url: string,
  storage: Pick<Storage, "getItem" | "setItem">,
): Promise<{ url: string; title: string }> {
  const response = await apiFetch("/v1/rss-subscriptions", storage, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ url }),
  });
  const body = await response.json().catch(() => null);
  if (!response.ok)
    throw new Error(
      typeof body?.detail === "string"
        ? body.detail
        : "출처를 추가하지 못했어요.",
    );
  return { url: body.url, title: body.title };
}
