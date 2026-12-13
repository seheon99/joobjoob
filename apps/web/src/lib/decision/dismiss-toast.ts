import { session } from "./session";

/** Hides the toast `id`, unless a newer one replaced it. */
export function dismissToast(id: number) {
  if (session.getState().toast?.id === id) session.setState({ toast: null });
}
