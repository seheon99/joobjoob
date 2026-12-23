"use client";
import { useEffect, useState } from "react";
import { Link } from "@/components/base/link";
import { switchAccount } from "@/lib/account/switch-account";
import { addEmailIdentity } from "@/lib/api/add-email-identity";
import { previewSignInLink } from "@/lib/api/preview-sign-in-link";
import { signInWithEmail } from "@/lib/api/sign-in-with-email";
import type { SignInLink } from "@/lib/api/types";

/**
 * Asks before using a sign-in link, naming its address: mail scanners that open links don't spend it, and nobody is
 * signed in to someone else's address without seeing it.
 */
export function EmailLink() {
  const [token, setToken] = useState("");
  const [link, setLink] = useState<SignInLink>();
  const [failure, setFailure] = useState("");
  const [done, setDone] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let current = true;
    // The token is in the fragment, which only the browser sees.
    function read() {
      const found = new URLSearchParams(window.location.hash.slice(1)).get(
        "token",
      );
      setToken(found ?? "");
      setLink(undefined);
      setDone("");
      setFailure(found ? "" : "로그인 링크가 올바르지 않아요.");
      if (!found) return;
      previewSignInLink(found, window.localStorage)
        .then((preview) => {
          if (current) setLink(preview);
        })
        .catch((error: Error) => {
          if (current) setFailure(error.message);
        });
    }
    read();
    // Another link opened in this tab changes only the fragment.
    window.addEventListener("hashchange", read);
    return () => {
      current = false;
      window.removeEventListener("hashchange", read);
    };
  }, []);

  async function confirm(purpose: SignInLink["purpose"]) {
    setBusy(true);
    setFailure("");
    try {
      if (purpose === "LINK") {
        await addEmailIdentity({ linkToken: token }, window.localStorage);
        setDone("이메일을 연결했어요.");
      } else {
        await signInWithEmail({ linkToken: token }, window.localStorage);
        setDone("로그인했어요.");
      }
      switchAccount();
    } catch (error) {
      setFailure(error instanceof Error ? error.message : "실패했어요.");
    } finally {
      setBusy(false);
    }
  }

  const linking = link?.purpose === "LINK";
  return (
    <main className="mx-auto flex min-h-dvh w-full max-w-app flex-col justify-center gap-4 px-6 text-center break-keep">
      <h1 className="text-u-heading font-bold">
        {linking ? "이메일 연결" : "이메일 로그인"}
      </h1>
      {done ? (
        <p role="status" className="text-u-body">
          {done}
        </p>
      ) : (
        link && (
          <>
            <p className="text-u-body wrap-anywhere text-ink-secondary">
              <strong>{link.email}</strong>
              <br />
              {linking
                ? "이 주소를 내 계정에 연결할까요?"
                : "이 주소로 로그인할까요?"}
            </p>
            <button
              type="button"
              disabled={busy}
              onClick={() => void confirm(link.purpose)}
              className="min-h-14 cursor-pointer rounded-full bg-primary text-u-label text-on-primary disabled:opacity-50"
            >
              {linking ? "연결하기" : "로그인"}
            </button>
          </>
        )
      )}
      <p role="alert" className="text-u-body text-negative empty:hidden">
        {failure}
      </p>
      {failure && !link && (
        <p className="text-u-small text-ink-secondary">
          계정에 이메일을 연결하는 중이라면, 메일을 요청한 화면에서 6자리 코드를
          입력해 주세요.
        </p>
      )}
      <Link
        href="/account"
        className="text-u-label text-ink-secondary underline underline-offset-2"
      >
        내 정보로 가기
      </Link>
    </main>
  );
}
