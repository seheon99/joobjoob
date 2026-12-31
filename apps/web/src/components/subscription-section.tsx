"use client";
import { useEffect, useState } from "react";
import { Link } from "@/components/base/link";
import { STATE_LABEL } from "@/components/catalog-section";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import { SwipeableRow } from "@/components/swipeable-row";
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

  const smallButton =
    "flex min-h-10 flex-none cursor-pointer items-center rounded-full bg-fill px-3 text-u-small font-medium text-ink-secondary disabled:opacity-50";
  return (
    <section aria-label="내 구독" className="flex flex-col gap-2 empty:hidden">
      {items.length > 0 && (
        <>
          <h2 className="text-u-small font-bold">
            구독 중인 뉴스레터
            <span className="ml-1 font-normal text-ink-muted">
              {items.length}
            </span>
          </h2>
          <ul className="-mx-6">
            {items.map((item) =>
              item.kind === "REQUEST" ? (
                <ListRow
                  key={item.id}
                  mark={<SourceMark name={item.nameOrUrl} />}
                  title={item.nameOrUrl}
                  description={
                    <>
                      {REQUEST_LABEL[item.status]}
                      {item.reason && ` · ${item.reason}`}
                    </>
                  }
                  trailing={
                    item.status === "ADDED" &&
                    item.newsletterId && (
                      <Link
                        className={smallButton}
                        href={`/subscriptions/catalog#newsletter-${item.newsletterId}`}
                      >
                        카탈로그에서 보기
                      </Link>
                    )
                  }
                />
              ) : item.actions.includes("UNSUBSCRIBE") &&
                item.unsubscribeUrl ? (
                <SwipeableRow
                  key={item.newsletterId}
                  sourceName={item.name}
                  actionLabel="구독 해지"
                  fullSwipeActivates={false}
                  actionHref={item.unsubscribeUrl}
                  disabled={busy !== null}
                  onAction={() => unsubscribed(item)}
                >
                  <SourceMark name={item.name} />
                  <div className="flex min-h-12 min-w-0 flex-1 items-center gap-3 py-3 pr-1">
                    <div className="flex min-w-0 flex-1 flex-col gap-0.5">
                      <div className="flex min-w-0 items-center gap-2 text-u-body font-medium wrap-anywhere text-ink">
                        {item.name}
                        {item.actions.includes("RETRY") && (
                          <span className="flex-none rounded-xs bg-negative/10 px-1.5 text-u-small font-medium text-negative">
                            오류
                          </span>
                        )}
                      </div>
                      <div className="text-u-small text-ink-secondary">
                        {STATE_LABEL[item.state]}
                        {item.latestLetterAt &&
                          ` · 최근 레터 ${formatDate(item.latestLetterAt)}`}
                        {item.lastError && ` · ${item.lastError}`}
                      </div>
                    </div>
                    {item.actions.includes("RETRY") && (
                      <button
                        type="button"
                        className={smallButton}
                        disabled={busy !== null}
                        onClick={() => retry(item)}
                      >
                        다시 시도
                      </button>
                    )}
                  </div>
                </SwipeableRow>
              ) : (
                <ListRow
                  key={item.newsletterId}
                  mark={<SourceMark name={item.name} />}
                  title={
                    <span className="flex min-w-0 items-center gap-2">
                      {item.name}
                      {item.actions.includes("RETRY") && (
                        <span className="flex-none rounded-xs bg-negative/10 px-1.5 text-u-small font-medium text-negative">
                          오류
                        </span>
                      )}
                    </span>
                  }
                  description={
                    <>
                      {STATE_LABEL[item.state]}
                      {item.latestLetterAt &&
                        ` · 최근 레터 ${formatDate(item.latestLetterAt)}`}
                      {item.lastError && ` · ${item.lastError}`}
                    </>
                  }
                  trailing={
                    item.actions.includes("RETRY") ? (
                      <button
                        type="button"
                        className={smallButton}
                        disabled={busy !== null}
                        onClick={() => retry(item)}
                      >
                        다시 시도
                      </button>
                    ) : (
                      item.actions.includes("UNSUBSCRIBE") &&
                      item.unsubscribeUrl && (
                        <a
                          className={smallButton}
                          href={item.unsubscribeUrl}
                          target="_blank"
                          rel="noopener noreferrer"
                          onClick={() => unsubscribed(item)}
                        >
                          구독 해지
                        </a>
                      )
                    )
                  }
                />
              ),
            )}
          </ul>
        </>
      )}
      <p role="status" className="text-u-small text-ink-muted empty:hidden">
        {feedback}
      </p>
    </section>
  );
}
