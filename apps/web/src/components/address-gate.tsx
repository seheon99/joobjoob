"use client";
import { GateSheet } from "@/components/sheet/gate-sheet";
import { topicParticle } from "@/lib/topic-particle";

/** Tells an Account User without a personal address that `newsletter` needs one, and offers to make it. */
export function AddressGate({
  newsletter,
  onClose,
  onCreate,
}: {
  /** The newsletter's name; null keeps the sheet closed. */
  newsletter: string | null;
  onClose: () => void;
  onCreate: () => void;
}) {
  return (
    <GateSheet
      open={newsletter !== null}
      onClose={onClose}
      title="뉴스레터를 받을 주소가 필요해요"
      description={`${newsletter ?? ""}${newsletter ? topicParticle(newsletter) : ""} 내 주소로 와요. 주소를 만들면 이어서 구독해 드릴게요.`}
    >
      <button
        type="button"
        onClick={onCreate}
        className="min-h-14 cursor-pointer rounded-md bg-primary text-u-label text-on-primary"
      >
        내 주소 만들기
      </button>
    </GateSheet>
  );
}
