"use client";
import * as Headless from "@headlessui/react";
import type { FormEvent, ReactNode } from "react";

/** A sheet rising from the bottom: title, description, body, then 취소 and a primary submit button. */
export function BottomSheet({
  open,
  onClose,
  title,
  description,
  submitLabel,
  busy = false,
  onSubmit,
  children,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  description: ReactNode;
  submitLabel: string;
  busy?: boolean;
  onSubmit: (event: FormEvent<HTMLFormElement>) => void;
  children: ReactNode;
}) {
  return (
    <Headless.Dialog open={open} onClose={onClose} className="relative z-50">
      <Headless.DialogBackdrop
        transition
        className="fixed inset-0 bg-black/40 transition duration-200 data-closed:opacity-0 motion-reduce:transition-none"
      />
      <div className="fixed inset-0 flex items-end justify-center pt-[env(safe-area-inset-top)]">
        <Headless.DialogPanel
          transition
          as="form"
          onSubmit={onSubmit}
          className="flex w-full max-w-app flex-col gap-6 rounded-t-lg bg-canvas px-6 pt-2 pb-[max(24px,calc(env(safe-area-inset-bottom)+8px))] transition duration-200 ease-out data-closed:translate-y-full motion-reduce:transition-none"
        >
          <div
            aria-hidden="true"
            className="h-1 w-9 self-center rounded-full bg-hairline"
          />
          <div className="flex flex-col gap-1">
            <Headless.DialogTitle className="text-u-heading font-bold">
              {title}
            </Headless.DialogTitle>
            <Headless.Description className="text-u-small text-ink-secondary">
              {description}
            </Headless.Description>
          </div>
          {children}
          <div className="flex gap-2">
            <button
              type="button"
              onClick={onClose}
              className="min-h-14 flex-1 cursor-pointer rounded-md bg-fill text-base font-medium text-ink"
            >
              취소
            </button>
            <button
              type="submit"
              disabled={busy}
              className="min-h-14 flex-2 cursor-pointer rounded-md bg-primary text-base font-medium text-on-primary disabled:opacity-50"
            >
              {submitLabel}
            </button>
          </div>
        </Headless.DialogPanel>
      </div>
    </Headless.Dialog>
  );
}
