import type { ReactNode } from "react";

/**
 * A list row: a leading mark, a title over a description, and whatever trails them.
 * Rows after the first draw a divider that starts past the mark; put them in a `<ul>` without padding.
 */
export function ListRow({
  mark,
  title,
  description,
  trailing,
  href,
}: {
  mark: ReactNode;
  title: ReactNode;
  description: ReactNode;
  trailing?: ReactNode;
  /** Opens in a new tab; the whole row becomes the link. */
  href?: string;
}) {
  const body = (
    <>
      {mark}
      <div className="flex min-h-12 min-w-0 flex-1 items-center gap-3 py-3 pr-6 [li+li_&]:border-t [li+li_&]:border-divider">
        <div className="flex min-w-0 flex-1 flex-col gap-0.5">
          <div className="text-u-body font-medium wrap-anywhere text-ink">
            {title}
          </div>
          <div className="text-u-small text-ink-secondary">{description}</div>
        </div>
        {trailing}
      </div>
    </>
  );
  const row = "flex items-center gap-4 pl-6";
  return (
    <li>
      {href ? (
        <a
          href={href}
          target="_blank"
          rel="noopener noreferrer"
          className={`${row} text-ink-muted transition-colors duration-100 hover:bg-ink/4 active:bg-ink/8`}
        >
          {body}
        </a>
      ) : (
        <div className={row}>{body}</div>
      )}
    </li>
  );
}
