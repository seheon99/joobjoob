"use client";
import * as Headless from "@headlessui/react";
import type { FormEvent, ReactNode } from "react";

/** A sheet's form: title (with an optional tile), description, body, then 취소 and a primary submit button. */
export function SheetForm({
  onClose,
  title,
  description,
  submitLabel,
  mark,
  busy = false,
  onSubmit,
  children,
}: {
  /** 취소 calls this. */
  onClose: () => void;
  title: string;
  description: ReactNode;
  submitLabel: string;
  /** A tile drawn beside the title. */
  mark?: ReactNode;
  busy?: boolean;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
  children: ReactNode;
}) {
  return (
    <form onSubmit={onSubmit} className="flex flex-col gap-6">
      <div className="flex items-center gap-4">
        {mark}
        <div className="flex min-w-0 flex-1 flex-col gap-1">
          <Headless.DialogTitle className="text-u-heading font-bold">
            {title}
          </Headless.DialogTitle>
          <Headless.Description className="text-u-small text-ink-secondary">
            {description}
          </Headless.Description>
        </div>
      </div>
      {children}
      <div className="flex gap-2">
        <button
          type="button"
          onClick={onClose}
          className="min-h-14 flex-1 cursor-pointer rounded-full bg-fill text-base font-medium text-ink"
        >
          취소
        </button>
        <button
          type="submit"
          disabled={busy}
          className="min-h-14 flex-2 cursor-pointer rounded-full bg-primary text-base font-medium text-on-primary disabled:opacity-50"
        >
          {submitLabel}
        </button>
      </div>
    </form>
  );
}
