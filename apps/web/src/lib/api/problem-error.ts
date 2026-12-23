/** The server's user-facing `detail` of a refused request, or `fallback`. */
export async function problemError(
  response: Response,
  fallback: string,
): Promise<Error> {
  const body = await response.json().catch(() => null);
  return new Error(typeof body?.detail === "string" ? body.detail : fallback);
}
