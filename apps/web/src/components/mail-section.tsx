"use client";
import { useEffect, useState } from "react";
import { Subheading } from "@/components/base/heading";
import { getMail } from "@/lib/api/mail";
import type { Mail } from "@/lib/api/types";
import { formatDate } from "@/lib/format-date";

/** The mail list: mail at the personal address that didn't become articles. Hidden while it's empty. */
export function MailSection() {
  const [mails, setMails] = useState<Mail[]>([]);

  useEffect(() => {
    getMail(window.localStorage)
      .then(setMails)
      .catch(() => {});
  }, []);

  if (!mails.length) return null;
  return (
    <section aria-label="받은 메일" className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
        받은 메일 <span className="font-medium text-muted">{mails.length}</span>
      </Subheading>
      <ul className="divide-y divide-line rounded-3xl border border-line">
        {mails.map((mail) => (
          <li
            key={mail.id}
            className="flex min-w-0 items-baseline gap-3 px-4 py-2.5 text-sm"
          >
            <span className="min-w-0 flex-1 truncate">
              {mail.subject ?? "(제목 없음)"}
            </span>
            <span className="max-w-[40%] flex-none truncate text-xs text-muted">
              {mail.from}
            </span>
            <span className="flex-none text-xs text-muted">
              {formatDate(mail.receivedAt)}
            </span>
          </li>
        ))}
      </ul>
    </section>
  );
}
