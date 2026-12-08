import { apiFetch } from "./api-fetch";
import type { ApiStorage, Mail } from "./types";

export async function getMail(storage: ApiStorage): Promise<Mail[]> {
  const response = await apiFetch("/v1/mail", storage);
  if (!response.ok) throw new Error("메일을 불러오지 못했어요.");
  return (await response.json()).mails;
}
