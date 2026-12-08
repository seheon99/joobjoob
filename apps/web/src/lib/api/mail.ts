import { apiFetch } from "./api-fetch";
import type { ApiStorage, Mail, ReadMail } from "./types";

export async function getMail(storage: ApiStorage): Promise<Mail[]> {
  const response = await apiFetch("/v1/mail", storage);
  if (!response.ok) throw new Error("메일을 불러오지 못했어요.");
  return (await response.json()).mails;
}

export async function readMail(
  id: string,
  storage: ApiStorage,
): Promise<ReadMail> {
  const response = await apiFetch(
    `/v1/mail/${encodeURIComponent(id)}`,
    storage,
  );
  if (!response.ok) throw new Error("메일을 열지 못했어요.");
  return response.json();
}

/**
 * The document for a sandboxed iframe (no scripts, no same origin) showing mail HTML: links open in a new tab,
 * which implies noopener, and send no referrer.
 */
export function mailFrame(html: string): string {
  return `<base target="_blank"><meta name="referrer" content="no-referrer">${html}`;
}
