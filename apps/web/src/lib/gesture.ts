import type { Decision } from "@/lib/reader/types";
import { isHorizontalSwipe } from "./is-horizontal-swipe";

export const SWIPE_TRIGGER = 80;

export function gestureAction(x: number, y: number): Decision | null {
  if (isHorizontalSwipe(x, y))
    return x <= -SWIPE_TRIGGER ? "discard" : x >= SWIPE_TRIGGER ? "pick" : null;
  return null;
}
