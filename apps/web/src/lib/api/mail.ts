import { apiFetch } from "./api-fetch";

type ApiStorage = Pick<Storage, "getItem" | "setItem">;

/** Mail sent to the personal address that didn't become articles. */
export type Mail = {
  id: string;
  from: string;
  subject: string | null;
  receivedAt: string;
};

export async function getMail(storage: ApiStorage): Promise<Mail[]> {
  const response = await apiFetch("/v1/mail", storage);
  if (!response.ok) throw new Error("메일을 불러오지 못했어요.");
  return (await response.json()).mails;
}
