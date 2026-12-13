"use client";
import * as Headless from "@headlessui/react";
import type { ReactNode } from "react";
import { SheetFrame } from "./sheet-frame";

/** A sheet that stops an action until something is done first: title, description, the way forward, then 나중에 하기. */
export function GateSheet({
  open,
  onClose,
  title,
  description,
  children,
}: {
  open: boolean;
  /** 나중에 하기 calls this. */
  onClose: () => void;
  title: string;
  description: ReactNode;
  children: ReactNode;
}) {
  return (
    <SheetFrame open={open} onClose={onClose}>
      <div className="flex flex-col gap-1">
        <Headless.DialogTitle className="text-u-heading font-bold">
          {title}
        </Headless.DialogTitle>
        <Headless.Description className="text-u-body text-ink-secondary">
          {description}
        </Headless.Description>
      </div>
      {children}
      <button
        type="button"
        onClick={onClose}
        className="min-h-11 cursor-pointer self-center text-u-label text-ink-secondary"
      >
        나중에 하기
      </button>
    </SheetFrame>
  );
}
