"use client";
import type { ComponentProps } from "react";
import { DoneBody } from "./done-body";
import { SheetFrame } from "./sheet-frame";

/** A bottom sheet reporting that something worked: see `DoneBody`. */
export function DoneSheet({
  open,
  ...body
}: { open: boolean } & ComponentProps<typeof DoneBody>) {
  return (
    <SheetFrame open={open} onClose={body.onClose}>
      <DoneBody {...body} />
    </SheetFrame>
  );
}
