"use client";
import type { ComponentProps } from "react";
import { SheetForm } from "./sheet-form";
import { SheetFrame } from "./sheet-frame";

/** A bottom sheet holding a form: see `SheetForm`. */
export function BottomSheet({
  open,
  ...form
}: { open: boolean } & ComponentProps<typeof SheetForm>) {
  return (
    <SheetFrame open={open} onClose={form.onClose}>
      <SheetForm {...form} />
    </SheetFrame>
  );
}
