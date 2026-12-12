import type { ReactNode } from "react";

/** The personal address on a pale navy box, with one trailing icon button. */
export function AddressBox({
  address,
  action,
}: {
  address: ReactNode;
  action: ReactNode;
}) {
  return (
    <div className="flex items-center gap-2 self-stretch rounded-lg bg-[#e8eef6] py-3 pr-2 pl-3.5 text-left">
      <div className="flex min-w-0 flex-1 flex-col">
        <span className="text-[13px]/[1.45] text-secondary">내 주소</span>
        <span className="text-base/normal font-bold wrap-anywhere text-primary">
          {address}
        </span>
      </div>
      {action}
    </div>
  );
}
