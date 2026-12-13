import { apiUrl } from "./api-url";
import { authorize } from "./authorize";

/**
 * Whether `token`'s session no longer works, after `path` answered 401. A 401 can also refuse what was sent (say, a
 * bad ID token), so the session itself is asked.
 */
export async function hasSessionEnded(
  path: string,
  token: string,
): Promise<boolean> {
  if (path === "/v1/me") return true;
  const me = await fetch(apiUrl("/v1/me"), authorize({}, token));
  return me.status === 401;
}
