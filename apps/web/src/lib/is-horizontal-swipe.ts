/** Whether horizontal movement dominates vertical movement. */
export function isHorizontalSwipe(x: number, y: number): boolean {
  return Math.abs(x) > Math.abs(y);
}
