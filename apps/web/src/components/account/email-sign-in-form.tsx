"use client";
import { type FormEvent, useState } from "react";
import { ResendButton } from "@/components/account/resend-button";
import { switchAccount } from "@/lib/account/switch-account";
import { addEmailIdentity } from "@/lib/api/add-email-identity";
import { requestSignInEmail } from "@/lib/api/request-sign-in-email";
import { signInWithEmail } from "@/lib/api/sign-in-with-email";

/**
 * An email address, then the 6-digit code from the mail sent to it. The mailed link does the same as the code, on
 * whichever device opens it.
 */
export function EmailSignInForm({
  purpose,
  onDone,
}: {
  /** `link` adds the address to the signed-in account. */
  purpose: "sign-in" | "link";
  onDone?: () => void;
}) {
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  // The number of the mail sent, so a resend restarts the wait; 0 while asking for the address.
  const [sent, setSent] = useState(0);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");

  async function run(action: () => Promise<void>) {
    setBusy(true);
    setFeedback("");
    try {
      await action();
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
    } finally {
      setBusy(false);
    }
  }

  function send() {
    return run(async () => {
      await requestSignInEmail(email, window.localStorage);
      setSent((n) => n + 1);
    });
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!sent) return void send();
    void run(async () => {
      if (purpose === "sign-in") {
        await signInWithEmail({ email, code }, window.localStorage);
        switchAccount();
      } else {
        await addEmailIdentity({ email, code }, window.localStorage);
        setSent(0);
        setEmail("");
        setCode("");
      }
      onDone?.();
    });
  }

  const field =
    "min-h-12 rounded-sm border border-hairline bg-canvas px-4 py-2 text-u-body text-ink";
  const primary =
    "min-h-control cursor-pointer rounded-full bg-primary text-u-label text-on-primary disabled:opacity-50";
  return (
    <form onSubmit={submit} className="flex flex-col gap-2">
      {sent ? (
        <>
          <p className="text-u-small wrap-anywhere text-ink-secondary">
            {email} 로 메일을 보냈어요. 메일의 링크를 열거나 6자리 코드를 입력해
            주세요.
          </p>
          <label className="flex flex-col gap-2 text-u-small font-medium text-ink-secondary">
            6자리 코드
            <input
              key="code"
              name="code"
              type="text"
              inputMode="numeric"
              autoComplete="one-time-code"
              pattern="\d{6}"
              maxLength={6}
              required
              value={code}
              onChange={(e) => setCode(e.target.value)}
              className={`${field} tracking-[0.35em]`}
            />
          </label>
          <button type="submit" disabled={busy} className={primary}>
            {purpose === "sign-in" ? "로그인" : "연결하기"}
          </button>
          <div className="flex justify-center gap-4">
            <ResendButton key={sent} disabled={busy} onResend={send} />
            <button
              type="button"
              onClick={() => {
                setSent(0);
                setCode("");
                setFeedback("");
              }}
              className="min-h-11 cursor-pointer text-u-small text-ink-secondary"
            >
              다른 주소 쓰기
            </button>
          </div>
        </>
      ) : (
        <>
          <label className="flex flex-col gap-2 text-u-small font-medium text-ink-secondary">
            이메일
            <input
              key="email"
              name="email"
              type="email"
              autoComplete="email"
              required
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className={field}
            />
          </label>
          <button type="submit" disabled={busy} className={primary}>
            {purpose === "sign-in" ? "로그인 링크 받기" : "연결 링크 받기"}
          </button>
        </>
      )}
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
    </form>
  );
}
