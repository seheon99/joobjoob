/** `record` without the entry for article `id`. */
export function withoutEntry<T>(
  record: Record<string, T>,
  id: string,
): Record<string, T> {
  return Object.fromEntries(
    Object.entries(record).filter(([key]) => key !== id),
  );
}
