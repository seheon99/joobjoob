"use client";
import * as Headless from "@headlessui/react";
import { XMarkIcon } from "@heroicons/react/24/outline";
import type { ReactNode } from "react";

/** A card in the middle of the screen: title, description, body, then right-aligned actions. */
export function CenterDialog({
  open,
  onClose,
  title,
  description,
  closable = false,
  centered = false,
  role = "dialog",
  icon,
  actions,
  children,
}: {
  open: boolean;
  onClose: () => void;
  title: ReactNode;
  description?: ReactNode;
  /** Shows an × in the corner. */
  closable?: boolean;
  /** Centres the text, for a dialog that reports a result. */
  centered?: boolean;
  role?: "dialog" | "alertdialog";
  /** Drawn above the title. */
  icon?: ReactNode;
  actions: ReactNode;
  children?: ReactNode;
}) {
  return (
    <Headless.Dialog
      open={open}
      onClose={onClose}
      role={role}
      className="relative z-50"
    >
      <Headless.DialogBackdrop
        transition
        className="fixed inset-0 bg-foreground/50 transition duration-150 data-closed:opacity-0 motion-reduce:transition-none"
      />
      <div className="fixed inset-0 flex items-center justify-center px-4 pt-[calc(16px+env(safe-area-inset-top))] pb-[calc(16px+env(safe-area-inset-bottom))]">
        <Headless.DialogPanel
          transition
          className={`relative flex w-full max-w-97 flex-col gap-4 rounded-2xl border border-divider bg-background p-6 shadow-[0_10px_30px_rgba(17,24,39,0.15)] transition duration-150 data-closed:scale-95 data-closed:opacity-0 motion-reduce:transition-none ${centered ? "items-center text-center" : ""}`}
        >
          {closable && (
            <button
              type="button"
              aria-label="닫기"
              onClick={onClose}
              className="absolute top-2 right-2 flex size-11 cursor-pointer items-center justify-center rounded-lg text-muted"
            >
              <XMarkIcon className="size-5" />
            </button>
          )}
          {icon}
          <div className={`flex flex-col gap-1 ${closable ? "pr-8" : ""}`}>
            <Headless.DialogTitle className="text-xl/[1.4] font-bold">
              {title}
            </Headless.DialogTitle>
            {description && (
              <Headless.Description className="text-[13px]/[1.45] text-secondary">
                {description}
              </Headless.Description>
            )}
          </div>
          {children}
          <div className="flex justify-end gap-2 self-stretch pt-2">
            {actions}
          </div>
        </Headless.DialogPanel>
      </div>
    </Headless.Dialog>
  );
}
