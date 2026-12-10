/** `init` with the token in the `Authorization` header, the way every API call carries it. */
export function authorize(init: RequestInit, token: string): RequestInit {
  const headers = new Headers(init.headers);
  headers.set("Authorization", `Bearer ${token}`);
  return { ...init, headers };
}
