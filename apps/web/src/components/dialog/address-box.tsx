import type { ReactNode } from "react";

/** The personal address on a pale navy box, optionally with one trailing icon button. */
export function AddressBox({
  address,
  action,
}: {
  address: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className="flex items-center gap-2 self-stretch rounded-sm bg-primary-soft py-3 pr-2 pl-3.5 text-left">
      <div className="flex min-w-0 flex-1 flex-col">
        <span className="text-u-small text-ink-secondary">내 주소</span>
        <span className="text-u-body font-bold wrap-anywhere text-primary">
          {address}
        </span>
      </div>
      {action}
    </div>
  );
}
