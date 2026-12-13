"use client";
import { useState } from "react";
import { SignInButtons } from "@/components/account/sign-in-buttons";
import { switchAccount } from "@/lib/account/switch-account";
import { logOut } from "@/lib/api/log-out";
import { withdraw } from "@/lib/api/withdraw";

/**
 * The 계정 section: a guest signs in with Google or Apple, an Account User logs out.
 * Both can delete everything they have on the server.
 */
export function AccountActions({ linked }: { linked: boolean }) {
  const [feedback, setFeedback] = useState("");

  async function run(action: () => Promise<void>, failure: string) {
    try {
      await action();
      switchAccount();
      setFeedback("");
    } catch {
      setFeedback(failure);
    }
  }

  function confirmWithdrawal() {
    const message = linked
      ? "계정을 삭제하면 구독, 소식, 선택 기록과 내 주소가 모두 삭제되고 되돌릴 수 없어요. 삭제할까요?"
      : "이 기기에서 쓰던 구독, 소식, 선택 기록이 서버에서 모두 삭제되고 되돌릴 수 없어요. 삭제할까요?";
    if (!window.confirm(message)) return;
    void run(
      () => withdraw(window.localStorage),
      linked ? "계정을 삭제하지 못했어요." : "삭제하지 못했어요.",
    );
  }

  return (
    <section className={`flex flex-col ${linked ? "gap-2" : "gap-3"}`}>
      <h2 className="text-u-small font-bold">계정</h2>
      {linked ? (
        <button
          type="button"
          onClick={() =>
            void run(
              () => logOut(window.localStorage),
              "로그아웃하지 못했어요.",
            )
          }
          className="min-h-12 cursor-pointer rounded-sm border border-hairline text-u-label text-ink"
        >
          로그아웃
        </button>
      ) : (
        <>
          <div className="flex flex-col gap-1">
            <p className="text-u-body font-medium">게스트로 쓰고 있어요</p>
            <p className="text-u-small text-ink-secondary">
              로그인하면 뉴스레터를 받을 내 주소를 만들 수 있어요. 지금까지 챙긴
              소식과 구독은 계정으로 옮겨져요.
            </p>
          </div>
          <SignInButtons />
        </>
      )}
      <button
        type="button"
        onClick={confirmWithdrawal}
        className="min-h-11 cursor-pointer self-center text-u-small text-negative"
      >
        {linked ? "계정 삭제" : "내 데이터 삭제"}
      </button>
      <p role="status" className="text-u-small text-negative empty:hidden">
        {feedback}
      </p>
    </section>
  );
}
