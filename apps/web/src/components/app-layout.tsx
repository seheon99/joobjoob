"use client";
import {
  ArchiveBoxIcon,
  Cog6ToothIcon,
  InboxIcon,
  RssIcon,
} from "@heroicons/react/24/outline";
import { usePathname } from "next/navigation";
import { type ReactNode, useEffect } from "react";
import { Heading } from "@/components/base/heading";
import { Link } from "@/components/base/link";
import { useLibrary } from "@/hooks/use-library";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { switchAccount } from "@/lib/account/switch-account";
import { onSessionEnded } from "@/lib/api/on-session-ended";
import { useFeed } from "@/lib/decision/use-feed";

const tabs = [
  ["/", "받은 항목", InboxIcon],
  ["/library", "보관함", ArchiveBoxIcon],
  ["/subscriptions", "구독", RssIcon],
] as const;

export function AppLayout({ children }: { children: ReactNode }) {
  const path = usePathname();
  // Pages under a tab (the catalog under 구독) keep that tab current.
  const activeTab = tabs.findLast(
    ([href]) => path === href || (href !== "/" && path.startsWith(`${href}/`)),
  )?.[0];
  const { feed } = useFeed();
  const { subscriptions } = useRssSubscriptions();
  useEffect(
    () =>
      // The session ended and a new guest took over: drop the previous user's decisions and cached responses.
      onSessionEnded(switchAccount),
    [],
  );
  useEffect(() => {
    // The feed now lives on the server; drop reader state older builds persisted.
    try {
      for (const key of [
        "joobjoob-reader-v1",
        "seug-reader-v1",
        "moa-reader-v1",
      ])
        window.localStorage.removeItem(key);
    } catch {}
  }, []);
  const { picked } = useLibrary();
  const header =
    path === "/library"
      ? (["보관함", picked.length] as const)
      : path === "/subscriptions"
        ? (["구독", subscriptions.length] as const)
        : path === "/"
          ? (["받은 항목", feed.length] as const)
          : null;

  return (
    <div className="mx-auto flex h-dvh w-full max-w-105 flex-col">
      {header && (
        <header className="flex flex-none items-center gap-2 px-6 pt-4 pb-2">
          <Heading className="flex-1 text-2xl/[1.3]! font-bold! tracking-[-0.02em] text-foreground!">
            {header[0]}
            <span className="ml-1.5 font-normal tracking-normal text-muted">
              {header[1]}
            </span>
          </Heading>
          {path === "/" && (
            <Link
              href="/subscriptions"
              aria-label="구독 설정"
              className="flex size-10 items-center justify-center rounded-full bg-accent text-foreground"
            >
              <Cog6ToothIcon className="size-5" />
            </Link>
          )}
        </header>
      )}
      <main
        className={`flex min-h-0 w-full flex-1 flex-col ${path === "/" ? "" : "overflow-y-auto"}`}
      >
        {children}
      </main>
      <nav
        aria-label="주 메뉴"
        className="flex flex-none border-t border-divider bg-background px-2 pt-1.5 pb-[max(20px,env(safe-area-inset-bottom))]"
      >
        {tabs.map(([href, label, Icon]) => (
          <Link
            key={href}
            href={href}
            aria-current={path === href ? "page" : undefined}
            data-active={activeTab === href || undefined}
            className="flex min-h-13 flex-1 flex-col items-center justify-center gap-1 text-xs/[1.3] font-medium text-muted data-active:font-bold data-active:text-primary data-active:[&>svg]:stroke-2"
          >
            <Icon className="size-6" />
            {label}
          </Link>
        ))}
      </nav>
    </div>
  );
}
