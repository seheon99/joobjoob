"use client";
import { type FormEvent, useEffect, useState } from "react";
import { Button } from "@/components/base/button";
import { Field, Label } from "@/components/base/fieldset";
import { Subheading } from "@/components/base/heading";
import { Input } from "@/components/base/input";
import { Text } from "@/components/base/text";
import { STATE_LABEL } from "@/components/catalog-section";
import { createNewsletterRequest } from "@/lib/api/create-newsletter-request";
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

/** The subscription list (state, latest letter date, actions) with the user's newsletter requests and a form to add one. */
export function SubscriptionSection() {
  const [items, setItems] = useState<SubscriptionListItem[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const [feedback, setFeedback] = useState("");
  const [nameOrUrl, setNameOrUrl] = useState("");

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

  async function request(event: FormEvent) {
    event.preventDefault();
    const sent = await run("request", () =>
      createNewsletterRequest(nameOrUrl.trim(), window.localStorage),
    );
    if (sent) {
      setNameOrUrl("");
      setFeedback("요청을 보냈어요.");
    }
  }

  return (
    <section aria-label="내 구독" className="flex flex-col gap-3">
      {items.length > 0 && (
        <>
          <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
            내 구독{" "}
            <span className="font-medium text-muted">{items.length}</span>
          </Subheading>
          <ul className="divide-y divide-line overflow-hidden rounded-3xl border border-line bg-card">
            {items.map((item) =>
              item.kind === "REQUEST" ? (
                <li
                  key={item.id}
                  className="flex items-center gap-3 px-4 py-3.5"
                >
                  <div className="min-w-0 flex-1">
                    <strong className="block truncate text-base text-foreground">
                      {item.nameOrUrl}
                    </strong>
                    <Text className="text-xs! text-muted!">
                      {REQUEST_LABEL[item.status]}
                      {item.reason && ` · ${item.reason}`}
                    </Text>
                  </div>
                  {item.status === "ADDED" && item.newsletterId && (
                    <Button
                      plain
                      className="flex-none"
                      href={`#newsletter-${item.newsletterId}`}
                    >
                      {item.name ?? "카탈로그"}에서 보기
                    </Button>
                  )}
                </li>
              ) : (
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
      <form onSubmit={request}>
        <Field>
          <Label className="block px-1 pt-3 text-sm! font-bold! text-secondary!">
            뉴스레터 요청
          </Label>
          <div className="mt-2 flex gap-2">
            <Input
              required
              maxLength={500}
              placeholder="카탈로그에 없는 뉴스레터 이름이나 주소"
              value={nameOrUrl}
              onChange={(e) => setNameOrUrl(e.target.value)}
              className="min-w-0 flex-1"
            />
            <Button
              disabled={busy !== null}
              type="submit"
              className="flex-none [--btn-bg:var(--color-secondary)]! [--btn-border:var(--color-secondary)]!"
            >
              요청
            </Button>
          </div>
        </Field>
      </form>
      <Text role="status" className="px-1 text-sm! text-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
