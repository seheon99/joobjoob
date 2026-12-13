"use client";
import useSWR from "swr";
import { ListRow } from "@/components/list/list-row";
import { SourceMark } from "@/components/list/source-mark";
import { RssUnsubscribeButton } from "@/components/rss-unsubscribe-button";
import { useRssSubscriptions } from "@/hooks/use-rss-subscriptions";
import { getRssCatalog, RSS_CATALOG_KEY } from "@/lib/api/get-rss-catalog";
import { urlHost } from "@/lib/url-host";

/** The recommended RSS feeds, narrowed by `query`: 구독 checks a feed, 구독 해지 drops a subscribed one. */
export function RssCatalogSection({
  query,
  busy,
  onSubscribe,
  onError,
}: {
  query: string;
  busy: boolean;
  onSubscribe: (url: string) => void;
  onError: (message: string) => void;
}) {
  const { data: catalog = [], error } = useSWR(RSS_CATALOG_KEY, () =>
    getRssCatalog(window.localStorage),
  );
  const { subscriptions } = useRssSubscriptions();
  const needle = query.trim().toLowerCase();
  const shown = catalog.filter(
    (feed) =>
      !needle ||
      feed.title.toLowerCase().includes(needle) ||
      (feed.description ?? "").toLowerCase().includes(needle),
  );
  if (error)
    return (
      <p className="text-u-small text-negative">
        추천 RSS를 불러오지 못했어요.
      </p>
    );
  return (
    <ul className="-mx-6">
      {shown.map((feed) => {
        const subscription = subscriptions.find(({ url }) => url === feed.url);
        return (
          <ListRow
            key={feed.url}
            mark={<SourceMark name={feed.title} />}
            title={feed.title}
            description={
              <>
                <span className="font-medium">RSS</span> · {urlHost(feed.url)}
                {feed.description && ` · ${feed.description}`}
              </>
            }
            trailing={
              subscription ? (
                <RssUnsubscribeButton
                  id={subscription.id}
                  title={feed.title}
                  url={feed.url}
                  onError={onError}
                />
              ) : (
                <button
                  type="button"
                  aria-label={`${feed.title} 구독 설정`}
                  disabled={busy}
                  onClick={() => onSubscribe(feed.url)}
                  className="min-h-10 flex-none cursor-pointer rounded-full bg-primary px-4 text-u-small font-medium text-on-primary disabled:opacity-50"
                >
                  구독
                </button>
              )
            }
          />
        );
      })}
    </ul>
  );
}
