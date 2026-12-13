import type { ButtonHTMLAttributes } from "react";

/** A dialog action: outlined by default, navy when `primary`. */
export function DialogButton({
  primary = false,
  className = "",
  ...props
}: { primary?: boolean } & ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      type="button"
      {...props}
      className={`min-h-12 cursor-pointer rounded-full px-4 text-base font-medium disabled:cursor-default disabled:opacity-50 ${primary ? "bg-primary text-on-primary" : "border border-hairline bg-canvas text-ink"} ${className}`}
    />
  );
}
