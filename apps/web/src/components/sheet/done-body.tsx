"use client";
import * as Headless from "@headlessui/react";
import type { ReactNode } from "react";
import { Link } from "@/components/base/link";
import { DoneMark } from "@/components/dialog/done-mark";

/** A sheet's content reporting that something worked: a check, a title, then 확인 (or 돌아가기 and `next`). */
export function DoneBody({
  onClose,
  title,
  description,
  next,
}: {
  onClose: () => void;
  title: string;
  description?: ReactNode;
  /** A primary link onward; 확인 closing the sheet becomes 돌아가기 beside it. */
  next?: { href: string; label: string };
}) {
  return (
    <div className="flex flex-col items-center gap-6 text-center">
      <DoneMark />
      <div className="flex flex-col gap-1">
        <Headless.DialogTitle className="text-u-heading font-bold">
          {title}
        </Headless.DialogTitle>
        {description && (
          <Headless.Description className="text-u-small text-ink-secondary">
            {description}
          </Headless.Description>
        )}
      </div>
      <div className="flex gap-2 self-stretch">
        <button
          type="button"
          onClick={onClose}
          className={`min-h-14 flex-1 cursor-pointer rounded-full text-base font-medium ${next ? "bg-fill text-ink" : "bg-primary text-on-primary"}`}
        >
          {next ? "돌아가기" : "확인"}
        </button>
        {next && (
          <Link
            href={next.href}
            onClick={onClose}
            className="flex min-h-14 flex-2 items-center justify-center rounded-full bg-primary text-base font-medium text-on-primary"
          >
            {next.label}
          </Link>
        )}
      </div>
    </div>
  );
}
