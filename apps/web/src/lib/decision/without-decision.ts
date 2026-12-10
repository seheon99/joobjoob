import type { DecideStep } from "./session";

/** `decided` without the article `id`. */
export function withoutDecision(
  decided: Record<string, DecideStep>,
  id: string,
) {
  return Object.fromEntries(
    Object.entries(decided).filter(([key]) => key !== id),
  );
}
