"use client";
import { type FormEvent, useState } from "react";
import { BottomSheet } from "@/components/sheet/bottom-sheet";
import { SheetField } from "@/components/sheet/sheet-field";
import { createNewsletterRequest } from "@/lib/api/create-newsletter-request";

/** 추가 요청: ask for a newsletter the catalog doesn't have. */
export function NewsletterRequestSheet({
  open,
  onClose,
  onSent,
}: {
  open: boolean;
  onClose: () => void;
  /** Called with the requested newsletter's name. */
  onSent: (name: string) => void;
}) {
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [feedback, setFeedback] = useState("");
  const [busy, setBusy] = useState(false);

  async function send(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setFeedback("");
    try {
      // The API keeps one free-text field; the address, when given, follows the name.
      await createNewsletterRequest(
        [name.trim(), url.trim()].filter(Boolean).join(" "),
        window.localStorage,
      );
      onSent(name.trim());
      setName("");
      setUrl("");
      onClose();
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <BottomSheet
      open={open}
      onClose={onClose}
      title="추가 요청"
      description="보고 싶은 뉴스레터를 알려 주세요. 검토한 뒤 빠른 시일 안에 추가할게요."
      submitLabel="요청 보내기"
      busy={busy}
      onSubmit={send}
    >
      <div className="flex flex-col gap-4">
        <SheetField
          label="뉴스레터 이름"
          required
          maxLength={250}
          value={name}
          onChange={(e) => setName(e.target.value)}
        />
        <SheetField
          label="구독 페이지 주소"
          hint="선택"
          type="url"
          inputMode="url"
          maxLength={249}
          value={url}
          onChange={(e) => setUrl(e.target.value)}
        />
        <p role="status" className="text-[13px]/[1.45] text-muted empty:hidden">
          {feedback}
        </p>
      </div>
    </BottomSheet>
  );
}
