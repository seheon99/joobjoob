"use client";
import { type FormEvent, useState } from "react";
import { mutate } from "swr";
import { AccountSection } from "@/components/account-section";
import { AddressSection } from "@/components/address-section";
import { Avatar } from "@/components/base/avatar";
import { Button } from "@/components/base/button";
import { Field, Label } from "@/components/base/fieldset";
import { Subheading } from "@/components/base/heading";
import { Input } from "@/components/base/input";
import { Text } from "@/components/base/text";
import { CatalogSection } from "@/components/catalog-section";
import { LegalLinks } from "@/components/legal-links";
import { MailSection } from "@/components/mail-section";
import { SubscriptionSection } from "@/components/subscription-section";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { FEED_KEY } from "@/lib/api/get-feed";
import { RSS_SUBSCRIPTIONS_KEY } from "@/lib/api/get-rss-subscriptions";
import { subscribeRss } from "@/lib/api/subscribe-rss";

export default function Subscriptions() {
  const { subscriptions, error } = useRssSubscriptions();
  const [url, setUrl] = useState("");
  const [feedback, setFeedback] = useState("");
  const [busy, setBusy] = useState(false);
  const [account, setAccount] = useState(0);

  async function register(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFeedback("피드를 확인하고 있어요.");
    try {
      await subscribeRss(url.trim(), window.localStorage);
      void mutate(FEED_KEY);
      void mutate(RSS_SUBSCRIPTIONS_KEY);
      setUrl("");
      setFeedback("구독을 등록했어요.");
    } catch (cause) {
      setFeedback(
        cause instanceof Error
          ? cause.message
          : "출처를 추가하지 못했어요. RSS 주소를 확인하고 다시 시도해 주세요.",
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="flex flex-col gap-3">
      <form onSubmit={register}>
        <Field>
          <Label className="block px-1 pt-3 text-sm! font-bold! text-secondary!">
            RSS 피드 추가
          </Label>
          <div className="mt-2 flex gap-2">
            <Input
              id="feed-url"
              type="url"
              required
              placeholder="RSS 또는 Atom 링크 붙여넣기"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              className="min-w-0 flex-1"
            />
            <Button
              disabled={busy}
              type="submit"
              className="flex-none [--btn-bg:var(--color-secondary)]! [--btn-border:var(--color-secondary)]!"
            >
              추가
            </Button>
          </div>
        </Field>
        <Text role="status" className="pt-2 text-sm! text-muted! empty:hidden">
          {feedback}
        </Text>
      </form>
      <section className="flex flex-col gap-3">
        <Subheading className="flex items-baseline justify-between px-1 pt-3 text-sm! font-bold! text-secondary!">
          RSS <span>{subscriptions.length}</span>
        </Subheading>
        {error && (
          <Text className="px-1 text-xs! text-red-700!">{error.message}</Text>
        )}
        {subscriptions.length === 0 && (
          <Text className="px-3 py-12 text-center text-muted!">
            등록한 출처가 없어요.
          </Text>
        )}
        {subscriptions.length > 0 && (
          <ul className="divide-y divide-line overflow-hidden rounded-3xl border border-line bg-card">
            {subscriptions.map(({ id, title }) => (
              <li key={id} className="flex items-center gap-3 px-4 py-3.5">
                <Avatar
                  initials={title.trim().charAt(0)}
                  className="size-9 bg-stone-200 font-bold text-foreground"
                />
                <strong className="block min-w-0 flex-1 truncate text-base text-foreground">
                  {title}
                </strong>
              </li>
            ))}
          </ul>
        )}
      </section>
      <AddressSection key={account} />
      <SubscriptionSection key={`subscriptions-${account}`} />
      <CatalogSection key={`catalog-${account}`} />
      <MailSection key={`mail-${account}`} />
      <AccountSection onChange={() => setAccount((n) => n + 1)} />
      <LegalLinks className="pt-4 pb-2" />
    </section>
  );
}
