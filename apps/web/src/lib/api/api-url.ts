/**
 * The URL of an API path. The API is served from its own origin (`NEXT_PUBLIC_API_URL`, inlined at build time);
 * unset, paths stay relative to the web's origin.
 */
export function apiUrl(path: string): string {
  return `${process.env.NEXT_PUBLIC_API_URL ?? ""}${path}`;
}
