"use client";
import { useState } from "react";
import { CatalogSection } from "@/components/catalog-section";
import { NewsletterRequestSheet } from "@/components/newsletter-request-sheet";
import { PageHeader } from "@/components/page-header";
import { DoneSheet } from "@/components/sheet/done-sheet";
import { objectParticle } from "@/lib/object-particle";

export default function Catalog() {
  const [query, setQuery] = useState("");
  const [requesting, setRequesting] = useState(false);
  const [sent, setSent] = useState<string | null>(null);
  return (
    <>
      <PageHeader
        title="카탈로그"
        back={{ href: "/subscriptions", label: "구독으로 돌아가기" }}
      />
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
      </div>
      <NewsletterRequestSheet
        open={requesting}
        onClose={() => setRequesting(false)}
        onSent={setSent}
      />
      <DoneSheet
        open={sent !== null}
        onClose={() => setSent(null)}
        title="추가 요청을 보냈어요!"
        description={
          <>
            <span className="font-medium text-foreground">{sent}</span>
            {sent && objectParticle(sent)} 검토한 뒤 빠른 시일 안에 카탈로그에
            추가할게요.
          </>
        }
      />
    </>
  );
}
