"use client";
import {
  type FormEvent,
  useCallback,
  useEffect,
  useRef,
  useState,
} from "react";
import useSWR, { useSWRConfig } from "swr";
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
import { getRssCatalog, RSS_CATALOG_KEY } from "@/lib/api/get-rss-catalog";
import { RSS_SUBSCRIPTIONS_KEY } from "@/lib/api/get-rss-subscriptions";
import { onSessionEnded } from "@/lib/api/on-session-ended";
import { previewRss, type RssPreview } from "@/lib/api/preview-rss";
import { subscribeRss } from "@/lib/api/subscribe-rss";
import { unsubscribeRss } from "@/lib/api/unsubscribe-rss";

export default function Subscriptions() {
  const { mutate } = useSWRConfig();
  const { subscriptions, error } = useRssSubscriptions();
  const { data: catalog = [], error: catalogError } = useSWR(
    RSS_CATALOG_KEY,
    () => getRssCatalog(window.localStorage),
  );
  const [preview, setPreview] = useState<RssPreview | null>(null);
  const [days, setDays] = useState(0);
  const previewHeading = useRef<HTMLHeadingElement>(null);
  const count = preview?.articleAges.filter((age) => age <= days).length ?? 0;

  useEffect(() => {
    if (preview) previewHeading.current?.focus();
  }, [preview]);

  const [url, setUrl] = useState("");
  const [feedback, setFeedback] = useState("");
  const [busy, setBusy] = useState(false);
  const [account, setAccount] = useState(0);

  const accountGeneration = useRef(0);
  const clearAccountPreview = useCallback(() => {
    accountGeneration.current += 1;
    setPreview(null);
    setFeedback("");
  }, []);

  useEffect(() => onSessionEnded(clearAccountPreview), [clearAccountPreview]);

  function submitUrl(event: FormEvent) {
    event.preventDefault();
    void checkFeed(url.trim());
  }

  async function checkFeed(feedUrl: string) {
    setBusy(true);
    setPreview(null);
    setDays(0);
    setFeedback("피드를 확인하고 있어요.");
    const generation = accountGeneration.current;
    try {
      const result = await previewRss(feedUrl, window.localStorage);
      if (accountGeneration.current !== generation) return;
      if (result.subscribed) {
        setFeedback("이미 구독 중인 RSS예요.");
        void mutate(RSS_SUBSCRIPTIONS_KEY);
        return;
      }
      setPreview(result);
      setFeedback("");
    } catch (cause) {
      if (accountGeneration.current === generation) {
        setFeedback(
          cause instanceof Error ? cause.message : "피드를 확인하지 못했어요.",
        );
      }
    } finally {
      setBusy(false);
    }
  }

  async function refreshRss() {
    await Promise.all([
      mutate(RSS_SUBSCRIPTIONS_KEY),
      mutate((key) => Array.isArray(key) && key[0] === FEED_KEY),
    ]);
  }

  async function register() {
    if (!preview) return;
    setBusy(true);
    setFeedback("");
    try {
      await subscribeRss(preview.url, window.localStorage, {
        lookbackDays: days,
        expectedCount: count,
      });
      await refreshRss();
      setPreview(null);
      setUrl("");
      setFeedback("구독을 등록했어요.");
    } catch (cause) {
      setFeedback(
        cause instanceof Error ? cause.message : "출처를 추가하지 못했어요.",
      );
    } finally {
      setBusy(false);
    }
  }

  async function unsubscribe(id: string) {
    setBusy(true);
    setFeedback("");
    try {
      await unsubscribeRss(id, window.localStorage);
      await refreshRss();
      setFeedback("구독을 해지했어요.");
    } catch (cause) {
      setFeedback(
        cause instanceof Error
          ? cause.message
          : "RSS 구독을 해지하지 못했어요.",
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="flex flex-col gap-3">
      <form onSubmit={submitUrl}>
        <Field>
          <Label className="block px-1 pt-3 text-sm! font-bold! text-secondary!">
            RSS 피드 추가
          </Label>
          <div className="mt-2 flex gap-2">
            <Input
              id="feed-url"
              type="url"
              required
              disabled={busy}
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
              확인
            </Button>
          </div>
        </Field>
      </form>
      {preview && (
        <section className="flex flex-col gap-3 rounded-3xl border border-line bg-card p-4">
          <h3
            ref={previewHeading}
            tabIndex={-1}
            className="font-bold text-foreground"
          >
            {preview.title}
          </h3>
          {preview.maxLookbackDays > 0 && (
            <div className="flex flex-col gap-2">
              <label htmlFor="rss-lookback" className="text-sm text-foreground">
                과거 소식 가져올 기간
              </label>
              <input
                id="rss-lookback"
                type="range"
                min={0}
                max={preview.maxLookbackDays}
                value={days}
                disabled={busy}
                aria-valuetext={`${days}일`}
                onChange={(event) => setDays(event.target.valueAsNumber)}
                className="w-full accent-secondary"
              />
              <div className="flex justify-between text-sm text-muted">
                <span>{days}일 선택</span>
                <span>최대 {preview.maxLookbackDays}일</span>
              </div>
            </div>
          )}
          <Text aria-live="polite" className="text-sm! text-muted!">
            가져올 소식 {count}개
          </Text>
          <div className="flex flex-wrap gap-2">
            <Button disabled={busy} onClick={() => void register()}>
              구독하기
            </Button>
            <Button
              outline
              disabled={busy}
              onClick={() => void checkFeed(preview.url)}
            >
              다시 확인
            </Button>
            <Button plain disabled={busy} onClick={() => setPreview(null)}>
              취소
            </Button>
          </div>
        </section>
      )}
      <Text role="status" className="px-1 text-sm! text-muted! empty:hidden">
        {feedback}
      </Text>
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
                <Button
                  outline
                  disabled={busy}
                  aria-label={`${title} 구독 해지`}
                  onClick={() => void unsubscribe(id)}
                >
                  구독 해지
                </Button>
              </li>
            ))}
          </ul>
        )}
      </section>
      <AddressSection key={account} />
      <SubscriptionSection key={`subscriptions-${account}`} />
      <CatalogSection key={`catalog-${account}`} />
      {(catalog.length > 0 || catalogError) && (
        <section className="flex flex-col gap-3">
          <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
            추천 RSS
          </Subheading>
          {catalogError && (
            <Text className="px-1 text-xs! text-red-700!">
              추천 RSS를 불러오지 못했어요.
            </Text>
          )}
          {catalog.length > 0 && (
            <ul className="divide-y divide-line overflow-hidden rounded-3xl border border-line bg-card">
              {catalog.map((feed) => (
                <li
                  key={feed.url}
                  className="flex items-center gap-3 px-4 py-3.5"
                >
                  <div className="min-w-0 flex-1">
                    <strong className="block truncate text-base text-foreground">
                      {feed.title}
                    </strong>
                    {feed.description && (
                      <Text className="text-sm! text-muted!">
                        {feed.description}
                      </Text>
                    )}
                  </div>
                  {subscriptions.some(({ url }) => url === feed.url) ? (
                    <span className="flex-none text-xs text-muted">
                      구독 중
                    </span>
                  ) : (
                    <Button
                      outline
                      disabled={busy}
                      aria-label={`${feed.title} 구독 설정`}
                      onClick={() => void checkFeed(feed.url)}
                    >
                      구독
                    </Button>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
      <MailSection key={`mail-${account}`} />
      <AccountSection
        onChange={() => {
          setAccount((n) => n + 1);
          clearAccountPreview();
        }}
      />
      <LegalLinks className="pt-4 pb-2" />
    </section>
  );
}
