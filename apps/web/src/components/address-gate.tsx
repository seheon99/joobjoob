"use client";
import { GateSheet } from "@/components/sheet/gate-sheet";

/** Tells an Account User without a personal address that newsletters need one, and offers to make it. */
export function AddressGate({
  open,
  onClose,
  onCreate,
}: {
  open: boolean;
  onClose: () => void;
  onCreate: () => void;
}) {
  return (
    <GateSheet
      open={open}
      onClose={onClose}
      title="이메일 만들기"
      description="메일을 받아 볼 이메일 주소를 만들어야 합니다."
    >
      <button
        type="button"
        onClick={onCreate}
        className="min-h-14 cursor-pointer rounded-full bg-primary text-u-label text-on-primary"
      >
        이메일 주소 만들기
      </button>
    </GateSheet>
  );
}
