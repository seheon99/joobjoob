import { ChevronRightIcon } from "@heroicons/react/24/outline";
import type { ReactNode } from "react";
import { Link } from "@/components/base/link";

const card =
  "flex min-h-14 w-full cursor-pointer items-center gap-2 rounded-md bg-fill px-4 py-2 text-left text-ink";

/** A grey card that leads to another page (`href`) or opens a sheet (`onClick`). */
export function NavCard({
  title,
  description,
  href,
  onClick,
}: {
  title: string;
  description: ReactNode;
  href?: string;
  onClick?: () => void;
}) {
  const body = (
    <>
      <span className="flex flex-1 flex-col">
        <span className="text-u-body font-medium">{title}</span>
        <span className="text-u-small text-ink-secondary">{description}</span>
      </span>
      <ChevronRightIcon className="size-4 flex-none" aria-hidden="true" />
    </>
  );
  return href ? (
    <Link href={href} className={card}>
      {body}
    </Link>
  ) : (
    <button type="button" onClick={onClick} className={card}>
      {body}
    </button>
  );
}
