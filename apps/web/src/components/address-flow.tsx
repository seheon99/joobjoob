"use client";
import {
  ArrowPathIcon,
  DocumentDuplicateIcon,
} from "@heroicons/react/24/outline";
import { useEffect, useState } from "react";
import { Link } from "@/components/base/link";
import { AddressBox } from "@/components/dialog/address-box";
import { CenterDialog } from "@/components/dialog/center-dialog";
import { DialogButton } from "@/components/dialog/dialog-button";
import { DoneMark } from "@/components/dialog/done-mark";
import { SheetField } from "@/components/sheet/sheet-field";
import { getAddressOptions } from "@/lib/api/get-address-options";
import { issueAddress } from "@/lib/api/issue-address";
import { subscribeNewsletter } from "@/lib/api/subscribe-newsletter";
import type { CatalogNewsletter, PersonalAddress } from "@/lib/api/types";

const FRONT = /^[a-z0-9]{3,20}$/;
const DOMAIN = "joobjoob.seheon.kr";

/**
 * Making the personal address: pick a name and an ID, confirm the address (it can't be changed later),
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
  const [front, setFront] = useState("");
  const [backs, setBacks] = useState<string[]>([]);
  const [pick, setPick] = useState(0);
  const [round, setRound] = useState(0);
  const [issued, setIssued] = useState("");
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");
  const valid = FRONT.test(front);
  const back = backs[pick];

  useEffect(() => {
    if (open) {
      setStep("form");
      setFeedback("");
    }
  }, [open]);

  // biome-ignore lint/correctness/useExhaustiveDependencies: `round` asks for a fresh set of back parts once every offered one has been shown.
  useEffect(() => {
    setBacks([]);
    setPick(0);
    if (!FRONT.test(front)) return;
    const timer = setTimeout(() => {
      getAddressOptions(front, window.localStorage)
        .then((options) => {
          setBacks(options.backs);
          setDisplayName((current) => current || options.displayName);
        })
        .catch((error) =>
          setFeedback(error instanceof Error ? error.message : "실패했어요."),
        );
    }, 300);
    return () => clearTimeout(timer);
  }, [front, round]);

  function reroll() {
    if (pick + 1 < backs.length) setPick(pick + 1);
    else setRound((n) => n + 1);
  }

  async function create() {
    if (!back) return;
    setBusy(true);
    setFeedback("");
    try {
      const address = await issueAddress(
        front,
        back,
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

  const address = valid && back ? `${front}-${back}@${DOMAIN}` : null;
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
        description="뉴스레터를 받을 이메일 주소를 만들어 봐요."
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
          label="아이디"
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          placeholder="영문 소문자, 숫자 3~20자"
          maxLength={20}
          value={front}
          onChange={(e) =>
            setFront(e.target.value.toLowerCase().replace(/[^a-z0-9]/g, ""))
          }
        />
        <AddressBox
          address={
            address ? (
              <>
                {front}-{back}
                <br />@{DOMAIN}
              </>
            ) : (
              <span className="font-normal text-ink-muted">
                아이디를 입력하면 주소를 만들어 드려요
              </span>
            )
          }
          action={
            <button
              type="button"
              aria-label="다른 주소로 바꾸기"
              title="다른 주소로 바꾸기"
              disabled={!address}
              onClick={reroll}
              className="flex size-11 flex-none cursor-pointer items-center justify-center rounded-full text-primary disabled:opacity-40"
            >
              <ArrowPathIcon className="size-5" />
            </button>
          }
        />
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
            주소로 {newsletter ? "만들고 구독할까요?" : "만들까요?"} 주소를 한
            번 만든 뒤에는 바꿀 수 없어요.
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
              <DialogButton onClick={onClose}>뒤로가기</DialogButton>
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
