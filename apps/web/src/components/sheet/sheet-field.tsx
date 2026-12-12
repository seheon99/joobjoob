import type { InputHTMLAttributes, ReactNode } from "react";

/** A labelled text input for a bottom sheet. */
export function SheetField({
  label,
  hint,
  ...input
}: {
  label: string;
  hint?: ReactNode;
} & InputHTMLAttributes<HTMLInputElement>) {
  return (
    <label className="flex flex-col gap-2">
      <span className="text-[13px]/[1.45] font-medium text-secondary">
        {label}
        {hint && <span className="ml-1 font-normal text-muted">{hint}</span>}
      </span>
      <input
        {...input}
        className="min-h-12 rounded-lg border border-line bg-background px-4 py-2 text-base/normal text-foreground placeholder:text-muted"
      />
    </label>
  );
}
