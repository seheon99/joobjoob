import { ChevronLeftIcon } from "@heroicons/react/24/outline";
import type { ReactNode } from "react";
import { Link } from "@/components/base/link";
import { LegalLinks } from "@/components/legal-links";

/**
 * The public documents: readable without signing in, and free of the reader's API calls, so opening one never
 * creates a guest token.
 */
export default function LegalLayout({ children }: { children: ReactNode }) {
  return (
    <div className="h-dvh overflow-y-auto">
      <div className="mx-auto w-full max-w-2xl px-5 pt-5 pb-[calc(2rem+env(safe-area-inset-bottom))] sm:px-8 sm:pt-10">
        <Link
          href="/"
          className="inline-flex items-center gap-1 text-sm font-medium text-ink-secondary"
        >
          <ChevronLeftIcon className="size-4" aria-hidden="true" />
          줍줍으로 돌아가기
        </Link>
        <article className="mt-6 text-[15px]/7 break-keep text-ink [&_a]:underline [&_a]:underline-offset-2 [&_h1]:text-3xl/tight [&_h1]:font-bold [&_h1]:tracking-[-0.03em] [&_h2]:mt-10 [&_h2]:mb-3 [&_h2]:text-lg [&_h2]:font-bold [&_h3]:mt-6 [&_h3]:mb-2 [&_h3]:font-bold [&_li]:mt-1 [&_ol]:list-decimal [&_ol]:pl-5 [&_p]:mt-3 [&_table]:mt-3 [&_table]:w-full [&_table]:border-collapse [&_table]:text-sm [&_td]:border [&_td]:border-hairline [&_td]:p-2 [&_td]:align-top [&_th]:border [&_th]:border-hairline [&_th]:bg-fill [&_th]:p-2 [&_th]:text-left [&_ul]:list-disc [&_ul]:pl-5">
          {children}
        </article>
        <LegalLinks className="mt-12 border-t border-hairline pt-6" />
      </div>
    </div>
  );
}
