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
        className="fixed inset-0 bg-foreground/40 transition duration-200 data-closed:opacity-0 motion-reduce:transition-none"
      />
      <div className="fixed inset-0 flex items-end justify-center pt-[env(safe-area-inset-top)]">
        <Headless.DialogPanel
          transition
          className="flex w-full max-w-105 flex-col items-center gap-6 rounded-t-3xl bg-background px-6 pt-2 pb-[max(24px,calc(env(safe-area-inset-bottom)+8px))] text-center transition duration-200 ease-out data-closed:translate-y-full motion-reduce:transition-none"
        >
          <div aria-hidden="true" className="h-1 w-9 rounded-full bg-line" />
          <DoneMark />
          <div className="flex flex-col gap-1">
            <Headless.DialogTitle className="text-xl/[1.4] font-bold">
              {title}
            </Headless.DialogTitle>
            <Headless.Description className="text-[13px]/[1.45] text-secondary">
              {description}
            </Headless.Description>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="min-h-14 w-full cursor-pointer rounded-2xl bg-primary text-base font-medium text-white"
          >
            확인
          </button>
        </Headless.DialogPanel>
      </div>
    </Headless.Dialog>
  );
}
