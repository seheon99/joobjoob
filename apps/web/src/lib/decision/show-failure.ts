import { session } from "./session";

/** Tells the user a write failed and its article went back to what the server holds. */
export function showFailure() {
  session.setState(({ toast }) => ({
    toast: { id: (toast?.id ?? 0) + 1, message: "저장하지 못해 되돌렸어요." },
  }));
}
