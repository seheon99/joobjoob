"use client";
import Script from "next/script";
import { useEffect, useRef, useState } from "react";
import { mutate } from "swr";
import { Button } from "@/components/base/button";
import { Subheading } from "@/components/base/heading";
import { Text } from "@/components/base/text";
import { apiFetch } from "@/lib/api/api-fetch";
import { logOut } from "@/lib/api/log-out";
import { signIn } from "@/lib/api/sign-in";
import { readerStore } from "@/stores/use-reader-store";

const GOOGLE_CLIENT_ID = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID;
const APPLE_CLIENT_ID = process.env.NEXT_PUBLIC_APPLE_CLIENT_ID;

declare global {
  interface Window {
    google?: {
      accounts: {
        id: {
          initialize(config: {
            client_id: string;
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
  }, []);

  async function run(action: () => Promise<void>, next: boolean) {
    try {
      await action();
      // Another user now: drop the previous one's cached responses and reader state, then refetch.
      readerStore.getState().reset();
      void mutate(() => true, undefined, { revalidate: true });
      setLinked(next);
      setFeedback("");
      onChange?.();
    } catch {
      setFeedback(next ? "로그인하지 못했어요." : "로그아웃하지 못했어요.");
    }
  }

  if (linked === null) return null;
  return (
    <section className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-secondary!">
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
                onReady={() => {
                  if (!window.google || !googleButton.current) return;
                  window.google.accounts.id.initialize({
                    client_id: GOOGLE_CLIENT_ID,
                    callback: ({ credential }) =>
                      void run(
                        () => signIn("google", credential, window.localStorage),
                        true,
                      ),
                  });
                  window.google.accounts.id.renderButton(googleButton.current, {
                    theme: "outline",
                    size: "large",
                  });
                }}
              />
              <div ref={googleButton} />
            </>
          )}
          {APPLE_CLIENT_ID && (
            <>
              <Script
                src="https://appleid.cdn-apple.com/appleauth/static/jsapi/appleid/1/ko_KR/appleid.auth.js"
                onReady={() =>
                  window.AppleID?.auth.init({
                    clientId: APPLE_CLIENT_ID,
                    scope: "name",
                    redirectURI: window.location.origin,
                    usePopup: true,
                  })
                }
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
                  }, true)
                }
              >
                Apple로 계속하기
              </Button>
            </>
          )}
        </>
      )}
      <Text role="status" className="text-sm! text-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
