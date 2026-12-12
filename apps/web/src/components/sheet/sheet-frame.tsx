"use client";
import * as Headless from "@headlessui/react";
import type { ReactNode } from "react";

/** The frame of a sheet rising from the bottom: backdrop, panel and grab handle; the content goes in `children`. */
export function SheetFrame({
  open,
  onClose,
  children,
}: {
  open: boolean;
  onClose: () => void;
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
          className="flex w-full max-w-app flex-col gap-6 rounded-t-lg bg-canvas px-6 pt-2 pb-[max(24px,calc(env(safe-area-inset-bottom)+8px))] transition duration-200 ease-out data-closed:translate-y-full motion-reduce:transition-none"
        >
          <div
            aria-hidden="true"
            className="h-1 w-9 flex-none self-center rounded-full bg-hairline"
          />
          {children}
        </Headless.DialogPanel>
      </div>
    </Headless.Dialog>
  );
}
