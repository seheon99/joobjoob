"use client";
import { ExclamationTriangleIcon } from "@heroicons/react/24/outline";
import { useState } from "react";
import { AccountSection } from "@/components/account-section";
import { AddressSection } from "@/components/address-section";
import { FeedImportSheet } from "@/components/feed-import-sheet";
import { LegalLinks } from "@/components/legal-links";
import { MailSection } from "@/components/mail-section";
import { NavCard } from "@/components/nav-card";
import { SubscriptionSection } from "@/components/subscription-section";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";

const host = (url: string) => {
  try {
    return new URL(url).host;
  } catch {
    return url;
  }
};

export default function Subscriptions() {
  const { subscriptions, error } = useRssSubscriptions();
  const [importing, setImporting] = useState(false);
  const [account, setAccount] = useState(0);

  return (
    <div className="flex flex-col gap-4 px-6 pt-2 pb-4">
      <NavCard
        href="/subscriptions/catalog"
        title="카탈로그에서 고르기"
        description="운영자가 고른 뉴스레터"
      />
      <NavCard
        onClick={() => setImporting(true)}
        title="직접 가져오기"
        description="RSS나 Atom 피드 주소로 추가"
      />
      <FeedImportSheet open={importing} onClose={() => setImporting(false)} />
      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-2xl border border-discard p-4"
        >
          <ExclamationTriangleIcon
            className="size-5 flex-none text-discard"
            aria-hidden="true"
          />
          <div className="flex flex-col gap-1">
            <p className="text-base/normal font-medium text-discard">
              구독 목록을 불러오지 못했어요
            </p>
            <p className="text-[13px]/[1.45] text-secondary">{error.message}</p>
          </div>
        </div>
      )}
      <section className="flex flex-col gap-2 pt-2">
        <h2 className="px-1 text-[13px]/[1.45] font-bold">
          구독 중인 피드
          <span className="ml-1 font-normal text-muted">
            {subscriptions.length}
          </span>
        </h2>
        {subscriptions.length === 0 ? (
          <p className="px-1 py-8 text-center text-[13px]/[1.45] text-muted">
            등록한 출처가 없어요.
          </p>
        ) : (
          <ul className="divide-y divide-divider overflow-hidden rounded-2xl border border-line">
            {subscriptions.map(({ id, title, url }) => (
              <li key={id} className="flex min-h-12 flex-col px-4 py-2">
                <span className="text-base/normal font-medium">{title}</span>
                <span className="truncate text-[13px]/[1.45] text-secondary">
                  {host(url)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </section>
      <SubscriptionSection key={`subscriptions-${account}`} />
      <AddressSection key={account} />
      <MailSection key={`mail-${account}`} />
      <AccountSection onChange={() => setAccount((n) => n + 1)} />
      <LegalLinks className="pt-4 pb-2" />
    </div>
  );
}
