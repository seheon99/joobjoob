"use client";
import { DocumentDuplicateIcon } from "@heroicons/react/24/outline";
import { useEffect, useRef, useState } from "react";
import { Link } from "@/components/base/link";
import { AddressBox } from "@/components/dialog/address-box";
import { CenterDialog } from "@/components/dialog/center-dialog";
import { DialogButton } from "@/components/dialog/dialog-button";
import { DoneMark } from "@/components/dialog/done-mark";
import { SheetField } from "@/components/sheet/sheet-field";
import { getAddressSuggestion } from "@/lib/api/get-address-suggestion";
import { issueAddress } from "@/lib/api/issue-address";
import { subscribeNewsletter } from "@/lib/api/subscribe-newsletter";
import type { CatalogNewsletter, PersonalAddress } from "@/lib/api/types";

const HANDLE = /^[a-z0-9]{3,20}$/;

/**
 * Making the personal address: pick a name and handle, confirm it (it can't be changed later),
 * then create it, and subscribe to `newsletter` in the same go when there is one.
 */
export function AddressFlow({
  open,
  newsletter,
  onClose,
  onIssued,
  onSubscribed,
}: {
  open: boolean;
  /** The newsletter to subscribe to once the address exists. */
  newsletter?: CatalogNewsletter | null;
  onClose: () => void;
  onIssued?: (address: PersonalAddress) => void;
  onSubscribed?: (updated: CatalogNewsletter) => void;
}) {
  const [step, setStep] = useState<"form" | "confirm" | "done">("form");
  const [displayName, setDisplayName] = useState("");
  const [handle, setHandle] = useState("");
  const [issued, setIssued] = useState("");
  const [suggestion, setSuggestion] = useState<{
    handle: string;
    address: string;
  } | null>(null);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const suggestionRequest = useRef(0);
  const valid = HANDLE.test(handle);

  useEffect(() => {
    if (open) {
      setStep("form");
      setFeedback("");
    }
  }, [open]);

  useEffect(() => {
    const request = ++suggestionRequest.current;
    setSuggestion(null);
    if (!valid) return;
    const timer = setTimeout(() => {
      getAddressSuggestion(handle, window.localStorage)
        .then((suggestion) => {
          if (request !== suggestionRequest.current) return;
          setSuggestion({ handle, address: suggestion.address });
          setDisplayName((current) => current || suggestion.displayName);
          setFeedback("");
        })
        .catch(
          (error) =>
            request === suggestionRequest.current &&
            setFeedback(error instanceof Error ? error.message : "실패했어요."),
        );
    }, 300);
    return () => clearTimeout(timer);
  }, [handle, valid]);

  async function create() {
    if (!valid) return;
    setBusy(true);
    setFeedback("");
    try {
      const address = await issueAddress(
        handle,
        displayName,
        window.localStorage,
      );
      setIssued(address.address);
      onIssued?.(address);
      if (newsletter)
        onSubscribed?.(
          await subscribeNewsletter(newsletter.id, window.localStorage),
        );
      setStep("done");
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
      setStep("form");
    } finally {
      setBusy(false);
    }
  }

  const address =
    valid && suggestion?.handle === handle ? suggestion.address : null;
  const createLabel = newsletter ? "주소 만들고 구독하기" : "주소 만들기";
  const status = (
    <p role="status" className="text-u-small text-negative empty:hidden">
      {feedback}
    </p>
  );
  return (
    <>
      <CenterDialog
        open={open && step === "form"}
        onClose={onClose}
        closable
        title="뉴스레터 주소"
        actions={
          <>
            <DialogButton onClick={onClose}>취소</DialogButton>
            <DialogButton
              primary
              disabled={!address}
              onClick={() => setStep("confirm")}
            >
              {createLabel}
            </DialogButton>
          </>
        }
      >
        <SheetField
          label="이름"
          maxLength={100}
          value={displayName}
          onChange={(e) => setDisplayName(e.target.value)}
        />
        <SheetField
          label="주소 이름"
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          placeholder="영문 소문자, 숫자 3~20자"
          maxLength={20}
          value={handle}
          onChange={(e) =>
            setHandle(e.target.value.toLowerCase().replace(/[^a-z0-9]/g, ""))
          }
        />
        {address ? (
          <p className="text-u-small text-ink-secondary" role="status">
            {address}
          </p>
        ) : null}
        {status}
      </CenterDialog>
      <CenterDialog
        open={open && step === "confirm"}
        onClose={() => setStep("form")}
        role="alertdialog"
        title="메일 주소 확인"
        description={
          <>
            <span className="font-bold wrap-anywhere text-primary">
              {address}
            </span>{" "}
            주소를 만들게요. {newsletter ? "만들고 구독할까요?" : "만들까요?"}{" "}
            주소를 한 번 만든 뒤에는 바꿀 수 없어요.
          </>
        }
        actions={
          <>
            <DialogButton onClick={() => setStep("form")}>취소</DialogButton>
            <DialogButton primary disabled={busy} onClick={() => void create()}>
              {createLabel}
            </DialogButton>
          </>
        }
      />
      <CenterDialog
        open={open && step === "done"}
        onClose={onClose}
        centered
        icon={<DoneMark />}
        title={newsletter ? "주소를 만들고 구독했어요!" : "주소를 만들었어요!"}
        description={
          newsletter
            ? "새 편지가 이 주소로 오면 받은 항목에 쌓여요."
            : "이제 카탈로그의 뉴스레터를 구독할 수 있어요."
        }
        actions={
          newsletter ? (
            <>
              <DialogButton onClick={onClose}>돌아가기</DialogButton>
              <Link
                href="/subscriptions"
                className="flex min-h-12 items-center rounded-full bg-primary px-4 text-base font-medium text-on-primary"
              >
                구독 목록 보기
              </Link>
            </>
          ) : (
            <>
              <DialogButton onClick={onClose}>확인</DialogButton>
              <Link
                href="/subscriptions/catalog"
                className="flex min-h-12 items-center rounded-full bg-primary px-4 text-base font-medium text-on-primary"
              >
                카탈로그 보기
              </Link>
            </>
          )
        }
      >
        <AddressBox
          address={
            <>
              {issued.split("@")[0]}
              <wbr />@{issued.split("@")[1]}
            </>
          }
          action={
            <button
              type="button"
              aria-label="주소 복사"
              title="주소 복사"
              onClick={() => void navigator.clipboard.writeText(issued)}
              className="flex size-11 flex-none cursor-pointer items-center justify-center rounded-full text-primary"
            >
              <DocumentDuplicateIcon className="size-5" />
            </button>
          }
        />
      </CenterDialog>
    </>
  );
}
