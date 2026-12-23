"use client";
import { EmailSignInForm } from "@/components/account/email-sign-in-form";
import { SignInButtons } from "@/components/account/sign-in-buttons";

/** Every way to sign in: Google and Apple above, the emailed sign-in link below. */
export function SignInOptions({ onSignedIn }: { onSignedIn?: () => void }) {
  return (
    <div className="flex flex-col gap-4">
      <SignInButtons onSignedIn={onSignedIn} />
      <p className="flex items-center gap-3 text-u-small text-ink-muted before:h-px before:flex-1 before:bg-divider after:h-px after:flex-1 after:bg-divider">
        또는
      </p>
      <EmailSignInForm purpose="sign-in" onDone={onSignedIn} />
    </div>
  );
}
