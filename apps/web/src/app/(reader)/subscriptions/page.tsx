"use client";
import { ExclamationTriangleIcon } from "@heroicons/react/24/outline";
import { useState } from "react";
import { AccountSection } from "@/components/account-section";
import { AddressSection } from "@/components/address-section";
import { FeedImportSheet } from "@/components/feed-import-sheet";
import { LegalLinks } from "@/components/legal-links";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import { MailSection } from "@/components/mail-section";
import { NavCard } from "@/components/nav-card";
import { RssSubscribeFlow } from "@/components/rss-subscribe-flow";
import { RssUnsubscribeButton } from "@/components/rss-unsubscribe-button";
import { SubscriptionSection } from "@/components/subscription-section";
import { useRssPreview } from "@/hooks/use-rss-preview";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { urlHost } from "@/lib/url-host";

export default function Subscriptions() {
  const { subscriptions, error } = useRssSubscriptions();
  const [importing, setImporting] = useState(false);
  const [feedback, setFeedback] = useState("");
  const rss = useRssPreview();
  const [account, setAccount] = useState(0);

  return (
    <div className="flex flex-col gap-4 px-6 pt-2 pb-4">
      <NavCard
        href="/subscriptions/catalog"
        title="카탈로그에서 고르기"
        description="운영자가 고른 뉴스레터와 RSS"
      />
      <NavCard
        onClick={() => setImporting(true)}
        title="직접 가져오기"
        description="RSS나 Atom 피드 주소로 추가"
      />
      <FeedImportSheet
        open={importing}
        onClose={() => setImporting(false)}
        busy={rss.busy}
        onCheck={rss.check}
      />
      <RssSubscribeFlow preview={rss.preview} onClose={rss.clear} />
      {error && (
        <div
          role="alert"
          className="flex items-start gap-2 rounded-md border border-negative p-4"
        >
          <ExclamationTriangleIcon
            className="size-5 flex-none text-negative"
            aria-hidden="true"
          />
          <div className="flex flex-col gap-1">
            <p className="text-u-body font-medium text-negative">
              구독 목록을 불러오지 못했어요
            </p>
            <p className="text-u-small text-ink-secondary">{error.message}</p>
          </div>
        </div>
      )}
      <section className="flex flex-col gap-2 pt-2">
        <h2 className="text-u-small font-bold">
          구독 중인 피드
          <span className="ml-1 font-normal text-ink-muted">
            {subscriptions.length}
          </span>
        </h2>
        {subscriptions.length === 0 ? (
          <p className="px-1 py-8 text-center text-u-small text-ink-muted">
            등록한 출처가 없어요.
          </p>
        ) : (
          <ul className="-mx-6">
            {subscriptions.map(({ id, title, url }) => (
              <ListRow
                key={id}
                mark={<SourceMark name={title} />}
                title={title}
                description={urlHost(url)}
                trailing={
                  <RssUnsubscribeButton
                    id={id}
                    title={title}
                    onError={setFeedback}
                  />
                }
              />
            ))}
          </ul>
        )}
        <p role="status" className="text-u-small text-negative empty:hidden">
          {feedback}
        </p>
      </section>
      <SubscriptionSection key={`subscriptions-${account}`} />
      <AddressSection key={account} />
      <MailSection key={`mail-${account}`} />
      <AccountSection
        onChange={() => {
          setAccount((n) => n + 1);
          rss.clear();
        }}
      />
      <LegalLinks className="pt-4 pb-2" />
    </div>
  );
}
