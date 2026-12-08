"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/base/button";
import { Subheading } from "@/components/base/heading";
import { Text } from "@/components/base/text";
import { STATE_LABEL } from "@/components/catalog-section";
import { subscribeNewsletter } from "@/lib/api/newsletters";
import {
  getSubscriptions,
  markUnsubscribed,
  type NewsletterSubscription,
  type SubscriptionListItem,
} from "@/lib/api/subscriptions";
import { formatDate } from "@/lib/format-date";

/** The subscription list: state, latest letter date and the actions each subscription allows. Hidden while empty. */
export function SubscriptionSection() {
  const [items, setItems] = useState<SubscriptionListItem[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const [feedback, setFeedback] = useState("");

  function reload() {
    getSubscriptions(window.localStorage)
      .then(setItems)
      .catch(() => {});
  }

  useEffect(reload, []);

  async function run(id: string, action: () => Promise<unknown>) {
    setBusy(id);
    setFeedback("");
    try {
      await action();
      reload();
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
    } finally {
      setBusy(null);
    }
  }

  function retry(item: NewsletterSubscription) {
    void run(item.newsletterId, () =>
      subscribeNewsletter(item.newsletterId, window.localStorage),
    );
  }

  // The link opens the publisher's page itself; this only records that the user went there.
  function unsubscribed(item: NewsletterSubscription) {
    void run(item.newsletterId, () =>
      markUnsubscribed(item.newsletterId, window.localStorage),
    );
  }

  if (!items.length) return null;
  return (
    <section aria-label="내 구독" className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
        내 구독 <span className="font-medium text-muted">{items.length}</span>
      </Subheading>
      <ul className="divide-y divide-line overflow-hidden rounded-3xl border border-line bg-card">
        {items.map((item) => (
          <li
            key={item.newsletterId}
            className="flex items-center gap-3 px-4 py-3.5"
          >
            <div className="min-w-0 flex-1">
              <strong className="block truncate text-base text-foreground">
                {item.name}
              </strong>
              <Text className="text-xs! text-muted!">
                {STATE_LABEL[item.state]}
                {item.latestLetterAt &&
                  ` · 최근 레터 ${formatDate(item.latestLetterAt)}`}
                {item.lastError && ` · ${item.lastError}`}
              </Text>
            </div>
            {item.actions.includes("RETRY") && (
              <Button
                outline
                className="flex-none"
                disabled={busy !== null}
                onClick={() => retry(item)}
              >
                다시 시도
              </Button>
            )}
            {item.actions.includes("UNSUBSCRIBE") && item.unsubscribeUrl && (
              <Button
                plain
                className="flex-none"
                href={item.unsubscribeUrl}
                target="_blank"
                rel="noopener noreferrer"
                onClick={() => unsubscribed(item)}
              >
                구독 해지
              </Button>
            )}
          </li>
        ))}
      </ul>
      <Text role="status" className="px-1 text-sm! text-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
