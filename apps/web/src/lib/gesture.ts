import type { Decision } from "@/lib/reader/types";

export const SWIPE_TRIGGER = 80;

export function gestureAction(x: number, y: number): Decision | null {
  if (Math.abs(x) > Math.abs(y))
    return x <= -SWIPE_TRIGGER ? "discard" : x >= SWIPE_TRIGGER ? "pick" : null;
  return y <= -SWIPE_TRIGGER ? "hold" : null;
}
