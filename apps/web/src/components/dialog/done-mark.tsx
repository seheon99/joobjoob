import { CheckIcon } from "@heroicons/react/24/outline";

/** The green check a dialog or sheet shows when something worked. */
export function DoneMark() {
  return (
    <span
      aria-hidden="true"
      className="flex size-14 flex-none items-center justify-center rounded-full bg-positive/10 text-positive"
    >
      <CheckIcon className="size-7 stroke-2" />
    </span>
  );
}
