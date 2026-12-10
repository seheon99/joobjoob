export const TOKEN_KEY = "joobjoob:token";

/** The guest or account token already in `storage`, without requesting one. */
export function storedToken(storage: Pick<Storage, "getItem">) {
  return storage.getItem(TOKEN_KEY);
}
