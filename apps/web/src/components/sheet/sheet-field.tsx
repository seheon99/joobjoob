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
      <span className="text-u-small font-medium text-ink-secondary">
        {label}
        {hint && (
          <span className="ml-1 font-normal text-ink-muted">{hint}</span>
        )}
      </span>
      <input
        {...input}
        className="min-h-12 rounded-sm border border-hairline bg-canvas px-4 py-2 text-u-body text-ink placeholder:text-ink-muted"
      />
    </label>
  );
}
