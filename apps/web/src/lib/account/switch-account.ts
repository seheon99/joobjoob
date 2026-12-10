import { mutate } from "swr";
import { switchUser } from "@/lib/decision/switch-user";

/** Another user now: start a new Decision session, then drop and refetch the previous user's cached responses. */
export function switchAccount() {
  switchUser();
  void mutate(() => true, undefined, { revalidate: true });
}
