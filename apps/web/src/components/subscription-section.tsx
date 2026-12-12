"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/base/button";
import { Text } from "@/components/base/text";
import { STATE_LABEL } from "@/components/catalog-section";
import { getSubscriptions } from "@/lib/api/get-subscriptions";
import { markUnsubscribed } from "@/lib/api/mark-unsubscribed";
import { subscribeNewsletter } from "@/lib/api/subscribe-newsletter";
import type {
  NewsletterRequest,
  NewsletterSubscription,
  SubscriptionListItem,
} from "@/lib/api/types";
import { formatDate } from "@/lib/format-date";

const REQUEST_LABEL: Record<NewsletterRequest["status"], string> = {
  REQUESTED: "요청함",
  ADDED: "추가됨",
  DECLINED: "추가하지 않음",
};

/** The newsletter subscription list (state, latest letter date, actions) with the user's newsletter requests. */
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
      return true;
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
      return false;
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

  return (
    <section aria-label="내 구독" className="flex flex-col gap-2 empty:hidden">
      {items.length > 0 && (
        <>
          <h2 className="px-1 text-[13px]/[1.45] font-bold">
            구독 중인 뉴스레터
            <span className="ml-1 font-normal text-muted">{items.length}</span>
          </h2>
          <ul className="divide-y divide-divider overflow-hidden rounded-2xl border border-line">
            {items.map((item) =>
              item.kind === "REQUEST" ? (
                <li
                  key={item.id}
                  className="flex min-h-12 items-center gap-2 px-4 py-2"
                >
                  <div className="min-w-0 flex-1">
                    <strong className="block truncate text-base/normal font-medium">
                      {item.nameOrUrl}
                    </strong>
                    <Text className="text-[13px]/[1.45]! text-secondary!">
                      {REQUEST_LABEL[item.status]}
                      {item.reason && ` · ${item.reason}`}
                    </Text>
                  </div>
                  {item.status === "ADDED" && item.newsletterId && (
                    <Button
                      plain
                      className="flex-none"
                      href={`/subscriptions/catalog#newsletter-${item.newsletterId}`}
                    >
                      {item.name ?? "카탈로그"}에서 보기
                    </Button>
                  )}
                </li>
              ) : (
                <li
                  key={item.newsletterId}
                  className="flex min-h-12 items-center gap-2 px-4 py-2"
                >
                  <div className="min-w-0 flex-1">
                    <strong className="block truncate text-base/normal font-medium">
                      {item.name}
                    </strong>
                    <Text className="text-[13px]/[1.45]! text-secondary!">
                      {STATE_LABEL[item.state]}
                      {item.latestLetterAt &&
                        ` · 최근 레터 ${formatDate(item.latestLetterAt)}`}
                      {item.lastError && ` · ${item.lastError}`}
                    </Text>
                  </div>
                  {item.actions.includes("RETRY") && (
                    <button
                      type="button"
                      className="min-h-10 flex-none cursor-pointer rounded-lg bg-red-50 px-2 py-1 text-[13px]/[1.45] font-medium text-discard disabled:opacity-50"
                      disabled={busy !== null}
                      onClick={() => retry(item)}
                    >
                      다시 시도
                    </button>
                  )}
                  {item.actions.includes("UNSUBSCRIBE") &&
                    item.unsubscribeUrl && (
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
              ),
            )}
          </ul>
        </>
      )}
      <Text role="status" className="px-1 text-sm! text-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
