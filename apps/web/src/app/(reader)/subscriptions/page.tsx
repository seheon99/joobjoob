"use client";
import { useState } from "react";
import { FeedImportSheet } from "@/components/feed-import-sheet";
import { MailSection } from "@/components/mail-section";
import { NavCard } from "@/components/nav-card";
import { RssSubscribeFlow } from "@/components/rss-subscribe-flow";
import { RssSubscriptionsSection } from "@/components/rss-subscriptions-section";
import { SubscriptionSection } from "@/components/subscription-section";
import { useRssPreview } from "@/hooks/use-rss-preview";

export default function Subscriptions() {
  const [importing, setImporting] = useState(false);
  const rss = useRssPreview();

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
      <RssSubscriptionsSection />
      <SubscriptionSection />
      <MailSection />
    </div>
  );
}
