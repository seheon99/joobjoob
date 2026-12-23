"use client";
import Script from "next/script";
import { useEffect, useRef, useState } from "react";
import { AppleMark } from "@/components/account/apple-mark";
import { GoogleMark } from "@/components/account/google-mark";
import { requestGoogleIdToken } from "@/lib/account/request-google-id-token";
import { switchAccount } from "@/lib/account/switch-account";
import { addSocialIdentity } from "@/lib/api/add-social-identity";
import { getSignInNonce } from "@/lib/api/get-sign-in-nonce";
import { signIn } from "@/lib/api/sign-in";

const GOOGLE_CLIENT_ID = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID;
const APPLE_CLIENT_ID = process.env.NEXT_PUBLIC_APPLE_CLIENT_ID;

declare global {
  interface Window {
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

/**
 * Google and Apple sign-in, stacked at the same width when both are configured.
 * Both controls use the standard design-system control height.
 */
export function SignInButtons({
  onSignedIn,
  link = false,
  linked = [],
}: {
  /** Called once the guest is an Account User; cached responses are already refetching. */
  onSignedIn?: () => void;
  /** Adds the account to the signed-in one instead of signing in. */
  link?: boolean;
  /** Providers already linked, whose buttons are left out. */
  linked?: string[];
}) {
  const [feedback, setFeedback] = useState("");
  const googleAttempt = useRef<AbortController>(null);
  const [finishingGoogle, setFinishingGoogle] = useState(false);

  const showGoogle = GOOGLE_CLIENT_ID && !linked.includes("google");
  const showApple = APPLE_CLIENT_ID && !linked.includes("apple");
  const action = link ? addSocialIdentity : signIn;
  const failure = link ? "연결하지 못했어요." : "로그인하지 못했어요.";

  useEffect(() => () => googleAttempt.current?.abort(), []);

  async function signInWithGoogle() {
    if (!GOOGLE_CLIENT_ID || finishingGoogle) return;
    googleAttempt.current?.abort();
    const attempt = new AbortController();
    googleAttempt.current = attempt;
    setFeedback("");

    try {
      const idToken = await requestGoogleIdToken(
        GOOGLE_CLIENT_ID,
        attempt.signal,
      );
      if (attempt.signal.aborted) return;
      setFinishingGoogle(true);
      await run(() => action("google", idToken, window.localStorage));
    } catch {
      if (!attempt.signal.aborted) setFeedback(failure);
    } finally {
      if (googleAttempt.current === attempt) {
        googleAttempt.current = null;
        setFinishingGoogle(false);
      }
    }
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

  /** Resolves to whether signing in worked. */
  async function run(perform: () => Promise<void>): Promise<boolean> {
    try {
      await perform();
      // Linking keeps the same user, so nothing cached is another's.
      if (!link) switchAccount();
      setFeedback("");
      onSignedIn?.();
      return true;
    } catch (error) {
      setFeedback(link && error instanceof Error ? error.message : failure);
      return false;
    }
  }

  return (
    <div
      className={`flex w-full flex-col gap-2 ${GOOGLE_CLIENT_ID ? "mx-auto max-w-[400px]" : ""}`}
    >
      {showGoogle && (
        <button
          type="button"
          disabled={finishingGoogle}
          onClick={() => void signInWithGoogle()}
          className="flex min-h-control cursor-pointer items-center justify-center gap-2 rounded-full border border-hairline bg-surface px-4 text-u-label text-ink"
        >
          <GoogleMark className="size-icon-md shrink-0" />
          Google 계정으로 계속하기
        </button>
      )}
      {showApple && (
        <>
          <Script
            src="https://appleid.cdn-apple.com/appleauth/static/jsapi/appleid/1/ko_KR/appleid.auth.js"
            onReady={() => void prepareApple().catch(failPreparing)}
          />
          <button
            type="button"
            onClick={() =>
              void run(async () => {
                const response = await window.AppleID?.auth.signIn();
                if (!response) throw new Error("Apple JS not loaded");
                await action(
                  "apple",
                  response.authorization.id_token,
                  window.localStorage,
                );
              }).then((ok) => {
                if (!ok) void prepareApple().catch(failPreparing);
              })
            }
            className="flex min-h-control cursor-pointer items-center justify-center gap-2 rounded-full border border-hairline bg-surface px-4 text-u-label text-ink"
          >
            <AppleMark className="size-icon-md shrink-0" />
            Apple로 계속하기
          </button>
        </>
      )}
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
    </div>
  );
}
