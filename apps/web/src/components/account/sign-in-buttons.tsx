"use client";
import Script from "next/script";
import { useRef, useState } from "react";
import { AppleMark } from "@/components/account/apple-mark";
import { switchAccount } from "@/lib/account/switch-account";
import { getSignInNonce } from "@/lib/api/get-sign-in-nonce";
import { signIn } from "@/lib/api/sign-in";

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

/**
 * Google and Apple sign-in, stacked at the same width when both are configured.
 * Apple matches the height and icon placement of Google's rendered button.
 */
export function SignInButtons({
  onSignedIn,
}: {
  /** Called once the guest is an Account User; cached responses are already refetching. */
  onSignedIn?: () => void;
}) {
  const [feedback, setFeedback] = useState("");
  const googleButton = useRef<HTMLDivElement>(null);

  // Each ID token must carry a fresh nonce from the server, so every attempt is prepared with a new one.
  async function prepareGoogle() {
    const parent = googleButton.current;
    if (!GOOGLE_CLIENT_ID || !window.google || !parent) return;
    const nonce = await getSignInNonce(window.localStorage);
    window.google.accounts.id.initialize({
      client_id: GOOGLE_CLIENT_ID,
      nonce,
      callback: ({ credential }) =>
        void run(() => signIn("google", credential, window.localStorage)).then(
          (ok) => {
            if (!ok) void prepareGoogle().catch(failPreparing);
          },
        ),
    });
    window.google.accounts.id.renderButton(parent, {
      theme: "outline",
      size: "large",
      text: "continue_with",
      shape: "pill",
      locale: "ko",
      width: parent.offsetWidth,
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

  /** Resolves to whether signing in worked. */
  async function run(action: () => Promise<void>): Promise<boolean> {
    try {
      await action();
      switchAccount();
      setFeedback("");
      onSignedIn?.();
      return true;
    } catch {
      setFeedback("로그인하지 못했어요.");
      return false;
    }
  }

  return (
    <div
      // Google's large button is 40px tall and supports widths up to 400px.
      className={`flex w-full flex-col gap-2 ${GOOGLE_CLIENT_ID ? "mx-auto max-w-[400px]" : ""}`}
    >
      {GOOGLE_CLIENT_ID && (
        <>
          <Script
            src="https://accounts.google.com/gsi/client"
            onReady={() => void prepareGoogle().catch(failPreparing)}
          />
          <div ref={googleButton} className="flex min-h-10 justify-center" />
        </>
      )}
      {APPLE_CLIENT_ID && (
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
                await signIn(
                  "apple",
                  response.authorization.id_token,
                  window.localStorage,
                );
              }).then((ok) => {
                if (!ok) void prepareApple().catch(failPreparing);
              })
            }
            className="relative flex min-h-10 cursor-pointer items-center justify-center rounded-full border border-black bg-black px-9 text-sm font-medium tracking-[0.25px] text-white"
          >
            <AppleMark className="absolute top-1/2 left-3 size-[18px] -translate-y-1/2" />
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
