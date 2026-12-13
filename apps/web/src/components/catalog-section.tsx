"use client";
import { useEffect, useState } from "react";
import { AddressFlow } from "@/components/address-flow";
import { AddressGate } from "@/components/address-gate";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import { SignInGate } from "@/components/sign-in-gate";
import { SignupDetails } from "@/components/signup-details";
import { getAddress } from "@/lib/api/get-address";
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

/** The newsletter catalog, narrowed by `query`: subscribe or retry, and copy the signup details when signing up by hand is needed. */
export function CatalogSection({ query }: { query: string }) {
  const [newsletters, setNewsletters] = useState<CatalogNewsletter[]>([]);
  const [busy, setBusy] = useState<string | null>(null);
  const [feedback, setFeedback] = useState("");
  // A first subscription waits on signing in (a guest) or on making the personal address (an Account User without one).
  const [gate, setGate] = useState<{
    step: "sign-in" | "address" | "create";
    newsletter: CatalogNewsletter;
  } | null>(null);

  useEffect(() => {
    getCatalog(window.localStorage)
      .then(setNewsletters)
      .catch(() => {});
  }, []);

  function replace(updated: CatalogNewsletter) {
    setNewsletters((all) =>
      all.map((n) => (n.id === updated.id ? updated : n)),
    );
  }

  /** `signedIn` is set right after signing in from the gate: then a missing address goes straight to making one. */
  async function subscribe(newsletter: CatalogNewsletter, signedIn = false) {
    const id = newsletter.id;
    setBusy(id);
    setFeedback("");
    try {
      // A first subscription needs a personal address, and making one needs an account.
      if (newsletter.state === null) {
        const address = await getAddress(window.localStorage);
        if (address.kind === "guest") {
          setGate({ step: "sign-in", newsletter });
          return;
        }
        if (address.kind === "none") {
          setGate({ step: signedIn ? "create" : "address", newsletter });
          return;
        }
      }
      const updated = await subscribeNewsletter(id, window.localStorage);
      replace(updated);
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

  const needle = query.trim().toLowerCase();
  const shown = newsletters.filter(
    (n) =>
      !needle ||
      n.name.toLowerCase().includes(needle) ||
      n.description.toLowerCase().includes(needle),
  );
  return (
    <>
      <ul className="-mx-6">
        {shown.map((newsletter) => (
          <ListRow
            key={newsletter.id}
            mark={<SourceMark name={newsletter.name} />}
            title={
              <span id={`newsletter-${newsletter.id}`}>{newsletter.name}</span>
            }
            description={
              <>
                <span className="font-medium">뉴스레터</span>
                {newsletter.description && ` · ${newsletter.description}`}
                {newsletter.state !== null &&
                  newsletter.state !== "ACTIVE" &&
                  ` · ${STATE_LABEL[newsletter.state]}`}
                {newsletter.state === "NEEDS_ACTION" &&
                  " · 받은 메일에서 확인 메일을 열거나 아래 정보로 직접 가입해 주세요."}
                {newsletter.signup && (
                  <SignupDetails signup={newsletter.signup} onCopy={copy} />
                )}
              </>
            }
            trailing={
              newsletter.state === "ACTIVE" ? (
                <span className="flex-none text-u-small text-ink-muted">
                  {STATE_LABEL.ACTIVE}
                </span>
              ) : (
                <button
                  type="button"
                  disabled={busy !== null}
                  onClick={() => void subscribe(newsletter)}
                  className="min-h-10 flex-none cursor-pointer rounded-sm bg-primary px-4 text-u-small font-medium text-on-primary disabled:opacity-50"
                >
                  {newsletter.state === null ? "구독" : "다시 시도"}
                </button>
              )
            }
          />
        ))}
      </ul>
      {newsletters.length > 0 && !shown.length && (
        <p className="py-8 text-center text-u-small text-ink-muted">
          찾는 뉴스레터가 없어요.
        </p>
      )}
      <p role="status" className="text-u-small text-ink-muted empty:hidden">
        {feedback}
      </p>
      <SignInGate
        open={gate?.step === "sign-in"}
        onClose={() => setGate(null)}
        onSignedIn={() => {
          // Signed in now: carry on with the subscription, which makes the address first when there is none.
          const next = gate?.newsletter;
          setGate(null);
          // The account may already have subscriptions of its own.
          getCatalog(window.localStorage)
            .then((all) => {
              setNewsletters(all);
              const fresh = all.find((n) => n.id === next?.id);
              if (fresh?.state === null) void subscribe(fresh, true);
            })
            .catch(() => {});
        }}
      />
      <AddressGate
        newsletter={gate?.step === "address" ? gate.newsletter.name : null}
        onClose={() => setGate(null)}
        onCreate={() => gate && setGate({ ...gate, step: "create" })}
      />
      <AddressFlow
        open={gate?.step === "create"}
        newsletter={gate?.newsletter}
        onClose={() => setGate(null)}
        onSubscribed={replace}
      />
    </>
  );
}
