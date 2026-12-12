"use client";
import { ChevronLeftIcon } from "@heroicons/react/24/outline";
import { useState } from "react";
import { Link } from "@/components/base/link";
import { CatalogSection } from "@/components/catalog-section";
import { NewsletterRequestSheet } from "@/components/newsletter-request-sheet";

export default function Catalog() {
  const [query, setQuery] = useState("");
  const [requesting, setRequesting] = useState(false);
  const [sent, setSent] = useState(false);
  return (
    <>
      <header className="flex flex-none items-center gap-2 pt-4 pr-6 pb-2 pl-3">
        <Link
          href="/subscriptions"
          aria-label="구독으로 돌아가기"
          className="flex size-11 items-center justify-center text-foreground"
        >
          <ChevronLeftIcon className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl/[1.3] font-bold tracking-[-0.02em]">
          카탈로그
        </h1>
      </header>
      <div className="flex flex-col gap-4 px-6 pt-2 pb-4">
        <p className="text-[13px]/[1.45] text-secondary">
          운영자가 고른 출처예요. 뉴스레터는 카탈로그에 있는 것만 구독할 수
          있어요.
        </p>
        <input
          type="search"
          aria-label="카탈로그 검색"
          placeholder="이름이나 주제로 찾기"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          className="min-h-12 rounded-lg border border-line bg-background px-4 py-2 text-base/normal placeholder:text-muted"
        />
        <CatalogSection query={query} />
        <button
          type="button"
          onClick={() => setRequesting(true)}
          className="cursor-pointer self-center text-[13px]/[1.45] text-primary underline"
        >
          찾는 뉴스레터가 없나요? 추가 요청하기
        </button>
        <p role="status" className="text-center text-[13px]/[1.45] text-muted">
          {sent && "요청을 보냈어요. 구독 화면에서 진행 상황을 볼 수 있어요."}
        </p>
      </div>
      <NewsletterRequestSheet
        open={requesting}
        onClose={() => setRequesting(false)}
        onSent={() => setSent(true)}
      />
    </>
  );
}
