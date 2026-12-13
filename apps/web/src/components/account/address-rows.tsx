"use client";
import { PencilIcon } from "@heroicons/react/24/outline";
import { type FormEvent, useState } from "react";
import { BottomSheet } from "@/components/sheet/bottom-sheet";
import { SheetField } from "@/components/sheet/sheet-field";
import { renameAddress } from "@/lib/api/rename-address";
import type { PersonalAddress } from "@/lib/api/types";

/** The issued personal address with a copy button, and the display name letters are sent under with a sheet to change it. */
export function AddressRows({
  address,
  onRenamed,
}: {
  address: PersonalAddress;
  onRenamed: (address: PersonalAddress) => void;
}) {
  const [renaming, setRenaming] = useState(false);
  const [displayName, setDisplayName] = useState("");
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");

  function rename(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    renameAddress(displayName, window.localStorage)
      .then((renamed) => {
        onRenamed(renamed);
        setRenaming(false);
        setFeedback(
          renamed.displayName ? "이름을 바꿨어요." : "이름을 지웠어요.",
        );
      })
      .catch((error) =>
        setFeedback(error instanceof Error ? error.message : "실패했어요."),
      )
      .finally(() => setBusy(false));
  }

  const row = "flex min-h-12 items-center gap-3 py-3";
  const label = "text-u-small text-ink-muted";
  return (
    <>
      <ul>
        <li className={row}>
          <span className="flex min-w-0 flex-1 flex-col">
            <span className={label}>이메일 주소</span>
            <span className="text-u-body font-medium wrap-anywhere">
              {address.address}
            </span>
          </span>
          <button
            type="button"
            onClick={() =>
              void navigator.clipboard
                .writeText(address.address)
                .then(() => setFeedback("주소를 복사했어요."))
            }
            className="min-h-10 flex-none cursor-pointer rounded-full bg-fill px-3 text-u-small font-medium text-ink-secondary"
          >
            복사
          </button>
        </li>
        <li className={`${row} border-t border-divider`}>
          <span className="flex min-w-0 flex-1 flex-col">
            <span className={label}>보내는 이름</span>
            <span className="flex min-w-0 items-center gap-1">
              <span
                className={`text-u-body font-medium wrap-anywhere ${address.displayName ? "" : "text-ink-muted"}`}
              >
                {address.displayName ?? "이름 없음"}
              </span>
              <button
                type="button"
                aria-label="보내는 이름 바꾸기"
                title="보내는 이름 바꾸기"
                onClick={() => {
                  setDisplayName(address.displayName ?? "");
                  setRenaming(true);
                }}
                className="-my-2.5 -ml-2.5 flex size-11 flex-none cursor-pointer items-center justify-center rounded-full text-ink-muted"
              >
                <PencilIcon className="size-4" />
              </button>
            </span>
          </span>
        </li>
      </ul>
      <p role="status" className="text-u-small text-ink-muted empty:hidden">
        {feedback}
      </p>
      <BottomSheet
        open={renaming}
        onClose={() => setRenaming(false)}
        title="보내는 이름"
        description="뉴스레터를 신청할 때 이 이름을 함께 보내요. 비워 두면 이름 없이 보내요."
        submitLabel="저장"
        busy={busy}
        onSubmit={rename}
      >
        <SheetField
          label="이름"
          maxLength={100}
          value={displayName}
          onChange={(e) => setDisplayName(e.target.value)}
        />
      </BottomSheet>
    </>
  );
}
