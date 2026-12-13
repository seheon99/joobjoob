"use client";
import { SignInButtons } from "@/components/account/sign-in-buttons";
import { LegalLinks } from "@/components/legal-links";
import { GateSheet } from "@/components/sheet/gate-sheet";

/** Asks a guest who tried to subscribe to a newsletter to sign in first. */
export function SignInGate({
  open,
  onClose,
  onSignedIn,
}: {
  open: boolean;
  onClose: () => void;
  onSignedIn: () => void;
}) {
  return (
    <GateSheet
      open={open}
      onClose={onClose}
      title="뉴스레터는 로그인 후 받을 수 있어요"
      description="로그인한 다음 뉴스레터를 받을 내 주소를 만들면 바로 구독할 수 있어요. 지금까지 챙긴 소식은 그대로 옮겨져요."
    >
      <div className="flex flex-col gap-3">
        <SignInButtons onSignedIn={onSignedIn} />
        <LegalLinks />
      </div>
    </GateSheet>
  );
}
