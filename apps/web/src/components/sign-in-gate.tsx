"use client";
import { SignInOptions } from "@/components/account/sign-in-options";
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
      title="로그인"
      description="뉴스레터를 받아보려면 로그인을 해야합니다."
    >
      <div className="flex flex-col gap-3">
        <SignInOptions onSignedIn={onSignedIn} />
        <LegalLinks />
      </div>
    </GateSheet>
  );
}
