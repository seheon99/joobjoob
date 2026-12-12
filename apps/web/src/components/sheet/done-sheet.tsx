"use client";
import * as Headless from "@headlessui/react";
import type { ReactNode } from "react";
import { DoneMark } from "@/components/dialog/done-mark";

/** A bottom sheet reporting that something worked, closed with 확인. */
export function DoneSheet({
  open,
  onClose,
  title,
  description,
}: {
  open: boolean;
  onClose: () => void;
  title: string;
  description: ReactNode;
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
          className="flex w-full max-w-app flex-col items-center gap-6 rounded-t-lg bg-canvas px-6 pt-2 pb-[max(24px,calc(env(safe-area-inset-bottom)+8px))] text-center transition duration-200 ease-out data-closed:translate-y-full motion-reduce:transition-none"
        >
          <div
            aria-hidden="true"
            className="h-1 w-9 rounded-full bg-hairline"
          />
          <DoneMark />
          <div className="flex flex-col gap-1">
            <Headless.DialogTitle className="text-u-heading font-bold">
              {title}
            </Headless.DialogTitle>
            <Headless.Description className="text-u-small text-ink-secondary">
              {description}
            </Headless.Description>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="min-h-14 w-full cursor-pointer rounded-md bg-primary text-base font-medium text-on-primary"
          >
            확인
          </button>
        </Headless.DialogPanel>
      </div>
    </Headless.Dialog>
  );
}
