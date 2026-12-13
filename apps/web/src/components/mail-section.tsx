"use client";
import { useEffect, useState } from "react";
import { Subheading } from "@/components/base/heading";
import { getMail, mailFrame, readMail } from "@/lib/api/mail";
import type { Mail, ReadMail } from "@/lib/api/types";
import { formatDate } from "@/lib/format-date";

/** The mail list: mail at the personal address that didn't become articles. Hidden while it's empty. */
export function MailSection() {
  const [mails, setMails] = useState<Mail[]>([]);
  const [open, setOpen] = useState<string | null>(null);
  const [body, setBody] = useState<ReadMail | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    getMail(window.localStorage)
      .then(setMails)
      .catch(() => {});
  }, []);

  function toggle(id: string) {
    setBody(null);
    setError("");
    if (open === id) {
      setOpen(null);
      return;
    }
    setOpen(id);
    readMail(id, window.localStorage)
      .then(setBody)
      .catch((cause: Error) => setError(cause.message));
  }

  if (!mails.length) return null;
  return (
    <section aria-label="받은 메일" className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-ink-secondary!">
        받은 메일{" "}
        <span className="font-medium text-ink-muted">{mails.length}</span>
      </Subheading>
      <ul className="divide-y divide-hairline rounded-lg border border-hairline">
        {mails.map((mail) => (
          <li key={mail.id}>
            <button
              type="button"
              aria-expanded={open === mail.id}
              onClick={() => toggle(mail.id)}
              className="flex w-full min-w-0 items-baseline gap-3 px-4 py-2.5 text-left text-sm"
            >
              <span className="min-w-0 flex-1 truncate">
                {mail.subject ?? "(제목 없음)"}
              </span>
              <span className="max-w-[40%] flex-none truncate text-xs text-ink-muted">
                {mail.from}
              </span>
              <span className="flex-none text-xs text-ink-muted">
                {formatDate(mail.receivedAt)}
              </span>
            </button>
            {open === mail.id && (
              <div className="px-4 pb-3">
                {error && <p className="text-xs text-negative">{error}</p>}
                {body?.id === mail.id && body.html != null ? (
                  // No allow-scripts or allow-same-origin: the mail can't run code or reach this page.
                  <iframe
                    title={mail.subject ?? "메일"}
                    sandbox="allow-popups allow-popups-to-escape-sandbox"
                    srcDoc={mailFrame(body.html)}
                    className="h-96 w-full rounded-md border border-hairline bg-white"
                  />
                ) : (
                  body?.id === mail.id && (
                    <p className="text-sm break-words whitespace-pre-wrap">
                      {body.text ?? "(본문 없음)"}
                    </p>
                  )
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
    </section>
  );
}
