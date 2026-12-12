import { CheckIcon } from "@heroicons/react/24/outline";
import { Heading } from "@/components/base/heading";
import { Text, TextLink } from "@/components/base/text";

export function EmptyState({
  loading,
  failed,
  articles,
}: {
  loading: boolean;
  failed: boolean;
  articles: number;
}) {
  const done = !loading && !failed && articles > 0;
  const empty = loading
    ? "새 소식을 불러오는 중이에요."
    : failed
      ? "소식을 불러오지 못했어요. 잠시 후 다시 시도해 주세요."
      : articles
        ? "모든 소식을 살펴봤어요."
        : "구독 설정에서 첫 피드를 등록해 주세요.";
  return (
    <div className="px-6 py-14 text-center text-muted">
      {done ? <CheckIcon className="mx-auto mb-5 block size-24" /> : null}
      <Heading className="text-xl! font-bold text-foreground!">{empty}</Heading>
      {!loading && !failed && !articles && (
        <Text className="mt-4">
          <TextLink href="/subscriptions">구독 설정으로 이동</TextLink>
        </Text>
      )}
    </div>
  );
}
