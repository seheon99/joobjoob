"use client";
import { useState } from "react";
import useSWR from "swr";
import { EmailSignInForm } from "@/components/account/email-sign-in-form";
import { SignInButtons } from "@/components/account/sign-in-buttons";
import { getIdentities, IDENTITIES_KEY } from "@/lib/api/get-identities";
import { removeIdentity } from "@/lib/api/remove-identity";
import type { Identity } from "@/lib/api/types";

const LABEL = { google: "Google", apple: "Apple", email: "이메일" } as const;

/** An Account User's sign-in methods: link another, or unlink one while another remains. */
export function IdentitySection() {
  const { data, error, mutate } = useSWR(IDENTITIES_KEY, () =>
    getIdentities(window.localStorage),
  );
  const [addingEmail, setAddingEmail] = useState(false);
  const [feedback, setFeedback] = useState("");
  if (error)
    return <p className="text-u-small text-negative">{error.message}</p>;
  if (!data) return null;

  function remove(identity: Identity) {
    const name = identity.email ?? LABEL[identity.provider];
    if (!window.confirm(`${name} 로그인을 해제할까요?`)) return;
    setFeedback("");
    removeIdentity(identity.id, window.localStorage)
      .catch((failure) =>
        setFeedback(
          failure instanceof Error ? failure.message : "해제하지 못했어요.",
        ),
      )
      .finally(() => void mutate());
  }

  return (
    <section className="flex flex-col gap-2">
      <h2 className="text-u-small font-bold">로그인 방법</h2>
      <ul className="divide-y divide-divider">
        {data.map((identity) => (
          <li key={identity.id} className="flex min-h-12 items-center gap-3">
            <span className="min-w-0 flex-1 text-u-body wrap-anywhere">
              {identity.email ?? `${LABEL[identity.provider]} 계정`}
            </span>
            {data.length > 1 && (
              <button
                type="button"
                onClick={() => remove(identity)}
                className="min-h-10 flex-none cursor-pointer rounded-full bg-fill px-3 text-u-small font-medium text-ink-secondary"
              >
                해제
              </button>
            )}
          </li>
        ))}
      </ul>
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
      <SignInButtons
        link
        linked={data.map((identity) => identity.provider)}
        onSignedIn={() => void mutate()}
      />
      {addingEmail ? (
        <EmailSignInForm
          purpose="link"
          onDone={() => {
            setAddingEmail(false);
            void mutate();
          }}
        />
      ) : (
        <button
          type="button"
          onClick={() => setAddingEmail(true)}
          className="min-h-control cursor-pointer rounded-full border border-hairline text-u-label text-ink"
        >
          이메일 주소 연결
        </button>
      )}
    </section>
  );
}
