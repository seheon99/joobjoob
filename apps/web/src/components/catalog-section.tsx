"use client";
import { useEffect, useState } from "react";
import { Button } from "@/components/base/button";
import { Subheading } from "@/components/base/heading";
import { Text } from "@/components/base/text";
import { getCatalog } from "@/lib/api/get-catalog";
import { subscribeNewsletter } from "@/lib/api/subscribe-newsletter";
import type { CatalogNewsletter, SubscriptionState } from "@/lib/api/types";

export const STATE_LABEL: Record<SubscriptionState, string> = {
  REQUESTED: "신청 중",
  CONFIRMING: "확인 중",
  ACTIVE: "구독 중",
  NEEDS_ACTION: "조치 필요",
  STALE: "소식 없음",
  UNSUBSCRIBED: "구독 해지",
};

/** The newsletter catalog: subscribe or retry, and copy the signup details when signing up by hand is needed. */
export function CatalogSection() {
  const [newsletters, setNewsletters] = useState<CatalogNewsletter[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const [feedback, setFeedback] = useState("");

  useEffect(() => {
    getCatalog(window.localStorage)
      .then(setNewsletters)
      .catch(() => {});
  }, []);

  async function subscribe(id: string) {
    setBusy(id);
    setFeedback("");
    try {
      const updated = await subscribeNewsletter(id, window.localStorage);
      setNewsletters((all) => all.map((n) => (n.id === id ? updated : n)));
    } catch (error) {
      setFeedback(
        error instanceof Error ? error.message : "구독하지 못했어요.",
      );
    } finally {
      setBusy(null);
    }
  }

  function copy(label: string, value: string) {
    void navigator.clipboard
      .writeText(value)
      .then(() => setFeedback(`${label}을(를) 복사했어요.`));
  }

  if (!newsletters.length) return null;
  return (
    <section className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
        뉴스레터
      </Subheading>
      <ul className="divide-y divide-line overflow-hidden rounded-3xl border border-line bg-card">
        {newsletters.map((newsletter) => (
          <li
            key={newsletter.id}
            id={`newsletter-${newsletter.id}`}
            className="flex flex-col gap-2 px-4 py-3.5"
          >
            <div className="flex items-center gap-3">
              <div className="min-w-0 flex-1">
                <strong className="block truncate text-base text-foreground">
                  {newsletter.name}
                </strong>
                <Text className="text-sm! text-muted!">
                  {newsletter.description}
                </Text>
              </div>
              {newsletter.state === "ACTIVE" ? (
                <span className="flex-none text-xs text-muted">
                  {STATE_LABEL.ACTIVE}
                </span>
              ) : (
                <Button
                  outline
                  className="flex-none"
                  disabled={busy !== null}
                  onClick={() => void subscribe(newsletter.id)}
                >
                  {newsletter.state === null ? "구독" : "다시 시도"}
                </Button>
              )}
            </div>
            {newsletter.state !== null && newsletter.state !== "ACTIVE" && (
              <Text className="text-xs! text-muted!">
                {STATE_LABEL[newsletter.state]}
                {newsletter.state === "NEEDS_ACTION" &&
                  " · 받은 메일에서 확인 메일을 열거나 아래 정보로 직접 가입해 주세요."}
              </Text>
            )}
            {newsletter.signup && (
              <dl className="flex flex-col gap-1.5 rounded-2xl bg-stone-100 p-3 text-sm">
                {(
                  [
                    ["가입 주소", newsletter.signup.url],
                    ["이메일", newsletter.signup.address],
                    ["이름", newsletter.signup.displayName],
                  ] as const
                ).map(
                  ([label, value]) =>
                    value && (
                      <div key={label} className="flex items-center gap-2">
                        <dt className="w-16 flex-none text-xs text-muted">
                          {label}
                        </dt>
                        <dd className="min-w-0 flex-1 truncate font-mono">
                          {value}
                        </dd>
                        <Button
                          plain
                          className="flex-none"
                          aria-label={`${label} 복사`}
                          onClick={() => copy(label, value)}
                        >
                          복사
                        </Button>
                      </div>
                    ),
                )}
              </dl>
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
