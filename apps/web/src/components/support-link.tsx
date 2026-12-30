import { CONTACT_EMAIL } from "@/lib/legal/operator";

/** The operator's contact address, shown as text and as a mail link: it needs no sign-in. */
export function SupportLink() {
  return (
    <a
      href={`mailto:${CONTACT_EMAIL}`}
      className="flex min-h-11 items-center px-2 text-u-small text-ink-muted underline underline-offset-2"
    >
      {CONTACT_EMAIL}
    </a>
  );
}
