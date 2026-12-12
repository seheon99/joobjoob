import { ChevronLeftIcon } from "@heroicons/react/24/outline";
import type { ReactNode } from "react";
import { Link } from "@/components/base/link";

/** A screen's title, with its count, an optional back link and an optional trailing action. */
export function PageHeader({
  title,
  count,
  back,
  action,
}: {
  title: string;
  count?: number;
  back?: { href: string; label: string };
  action?: ReactNode;
}) {
  return (
    <header
      className={`flex flex-none items-center gap-2 pt-[calc(16px+env(safe-area-inset-top))] pr-6 pb-2 ${back ? "pl-3" : "pl-6"}`}
    >
      {back && (
        <Link
          href={back.href}
          aria-label={back.label}
          className="flex size-11 items-center justify-center text-foreground"
        >
          <ChevronLeftIcon className="size-6" />
        </Link>
      )}
      <h1 className="flex-1 text-2xl/[1.3] font-bold tracking-[-0.02em]">
        {title}
        {count !== undefined && (
          <span className="ml-1.5 font-normal tracking-normal text-muted">
            {count}
          </span>
        )}
      </h1>
      {action}
    </header>
  );
}
