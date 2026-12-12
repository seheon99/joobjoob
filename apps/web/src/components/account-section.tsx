"use client";
import Script from "next/script";
import { useEffect, useRef, useState } from "react";
import { Button } from "@/components/base/button";
import { Subheading } from "@/components/base/heading";
import { Text } from "@/components/base/text";
import { switchAccount } from "@/lib/account/switch-account";
import { apiFetch } from "@/lib/api/api-fetch";
import { getSignInNonce } from "@/lib/api/get-sign-in-nonce";
import { logOut } from "@/lib/api/log-out";
import { onSessionEnded } from "@/lib/api/on-session-ended";
import { signIn } from "@/lib/api/sign-in";
import { withdraw } from "@/lib/api/withdraw";

const GOOGLE_CLIENT_ID = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID;
const APPLE_CLIENT_ID = process.env.NEXT_PUBLIC_APPLE_CLIENT_ID;

declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize(config: {
            client_id: string;
            nonce: string;
            callback: (response: { credential: string }) => void;
          }): void;
          renderButton(parent: HTMLElement, options: object): void;
        };
      };
    };
    AppleID?: {
      auth: {
        init(config: {
          clientId: string;
          scope: string;
          redirectURI: string;
          nonce: string;
          usePopup: boolean;
        }): void;
        signIn(): Promise<{ authorization: { id_token: string } }>;
      };
    };
  }
}

/** Google/Apple sign-in for guests and logout for Account Users; buttons appear only when client IDs are set. */
export function AccountSection({
  onChange,
}: {
  /** Called after signing in or out, so sections that depend on the account reload. */
  onChange?: () => void;
}) {
  const [linked, setLinked] = useState<boolean | null>(null);
  const [feedback, setFeedback] = useState("");
  const googleButton = useRef<HTMLDivElement>(null);

  useEffect(() => {
    apiFetch("/v1/me", window.localStorage)
      .then((response) => (response.ok ? response.json() : null))
      .then((me: { linked: boolean } | null) => setLinked(me?.linked ?? null))
      .catch(() => {});
    // Signed out elsewhere (expired, revoked, or withdrawn on another device): now a new guest.
    return onSessionEnded(() => setLinked(false));
  }, []);

  function confirmWithdrawal() {
    const message = linked
      ? "탈퇴하면 구독, 소식, 선택 기록과 개인 주소가 모두 삭제되고 되돌릴 수 없어요. 탈퇴할까요?"
      : "이 기기에서 쓰던 구독, 소식, 선택 기록이 서버에서 모두 삭제되고 되돌릴 수 없어요. 삭제할까요?";
    if (!window.confirm(message)) return;
    void run(
      () => withdraw(window.localStorage),
      false,
      linked ? "탈퇴하지 못했어요." : "삭제하지 못했어요.",
    );
  }

  // Each ID token must carry a fresh nonce from the server, so every attempt is prepared with a new one.
  async function prepareGoogle() {
    if (!GOOGLE_CLIENT_ID || !window.google || !googleButton.current) return;
    const nonce = await getSignInNonce(window.localStorage);
    window.google.accounts.id.initialize({
      client_id: GOOGLE_CLIENT_ID,
      nonce,
      callback: ({ credential }) =>
        void run(
          () => signIn("google", credential, window.localStorage),
          true,
        ).then((ok) => {
          if (!ok) void prepareGoogle().catch(failPreparing);
        }),
    });
    window.google.accounts.id.renderButton(googleButton.current, {
      theme: "outline",
      size: "large",
    });
  }

  async function prepareApple() {
    if (!APPLE_CLIENT_ID || !window.AppleID) return;
    const nonce = await getSignInNonce(window.localStorage);
    window.AppleID.auth.init({
      clientId: APPLE_CLIENT_ID,
      scope: "name",
      redirectURI: window.location.origin,
      nonce,
      usePopup: true,
    });
  }

  function failPreparing() {
    setFeedback("로그인을 준비하지 못했어요.");
  }

  /** Resolves to whether `action` succeeded; `failure` is shown when it didn't. */
  async function run(
    action: () => Promise<void>,
    next: boolean,
    failure = next ? "로그인하지 못했어요." : "로그아웃하지 못했어요.",
  ): Promise<boolean> {
    try {
      await action();
      switchAccount();
      setLinked(next);
      setFeedback("");
      onChange?.();
      return true;
    } catch {
      setFeedback(failure);
      return false;
    }
  }

  if (linked === null) return null;
  return (
    <section className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-ink-secondary!">
        계정
      </Subheading>
      {linked ? (
        <Button
          outline
          onClick={() => void run(() => logOut(window.localStorage), false)}
        >
          로그아웃
        </Button>
      ) : (
        <>
          {GOOGLE_CLIENT_ID && (
            <>
              <Script
                src="https://accounts.google.com/gsi/client"
                onReady={() => void prepareGoogle().catch(failPreparing)}
              />
              <div ref={googleButton} />
            </>
          )}
          {APPLE_CLIENT_ID && (
            <>
              <Script
                src="https://appleid.cdn-apple.com/appleauth/static/jsapi/appleid/1/ko_KR/appleid.auth.js"
                onReady={() => void prepareApple().catch(failPreparing)}
              />
              <Button
                outline
                onClick={() =>
                  void run(async () => {
                    const response = await window.AppleID?.auth.signIn();
                    if (!response) throw new Error("Apple JS not loaded");
                    await signIn(
                      "apple",
                      response.authorization.id_token,
                      window.localStorage,
                    );
                  }, true).then((ok) => {
                    if (!ok) void prepareApple().catch(failPreparing);
                  })
                }
              >
                Apple로 계속하기
              </Button>
            </>
          )}
        </>
      )}
      <Button plain onClick={confirmWithdrawal}>
        {linked ? "회원 탈퇴" : "내 데이터 삭제"}
      </Button>
      <Text role="status" className="text-sm! text-ink-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
