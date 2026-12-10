/** The token store every API call reads the guest or account token from. */
export type ApiStorage = Pick<Storage, "getItem" | "setItem" | "removeItem">;

/** An article's stored state; Undo writes `RECEIVED` back. */
export type ArticleState = "RECEIVED" | "PICKED" | "DISCARDED";

export type PersonalAddress = {
  handle: string;
  address: string;
  displayName: string | null;
};

export type AddressState =
  | { kind: "issued"; address: PersonalAddress }
  | { kind: "none" }
  | { kind: "guest" };

export type SubscriptionState =
  | "REQUESTED"
  | "CONFIRMING"
  | "ACTIVE"
  | "NEEDS_ACTION"
  | "STALE"
  | "UNSUBSCRIBED";

/** A catalog newsletter with the caller's subscription state; `signup` is set while signing up by hand is needed. */
export type CatalogNewsletter = {
  id: string;
  name: string;
  description: string;
  signupUrl: string;
  state: SubscriptionState | null;
  lastError: string | null;
  signup: { url: string; address: string; displayName: string | null } | null;
};

export type SubscriptionAction = "RETRY" | "UNSUBSCRIBE";

/** A newsletter subscription with its newest letter's date and unsubscribe link, and what the user can do now. */
export type NewsletterSubscription = {
  kind: "NEWSLETTER";
  newsletterId: string;
  name: string;
  state: SubscriptionState;
  lastError: string | null;
  latestLetterAt: string | null;
  unsubscribeUrl: string | null;
  actions: SubscriptionAction[];
  signup: CatalogNewsletter["signup"];
};

/** A request for a newsletter outside the catalog; `newsletterId`/`name` point at the catalog entry once ADDED. */
export type NewsletterRequest = {
  kind: "REQUEST";
  id: string;
  nameOrUrl: string;
  status: "REQUESTED" | "ADDED" | "DECLINED";
  newsletterId: string | null;
  name: string | null;
  reason: string | null;
};

/** One item of the subscription list. */
export type SubscriptionListItem = NewsletterSubscription | NewsletterRequest;

/** Mail sent to the personal address that didn't become articles. */
export type Mail = {
  id: string;
  from: string;
  subject: string | null;
  receivedAt: string;
};

/** A mail with its bodies; `html` is shown only in a sandboxed frame, `text` as plain text. */
export type ReadMail = Mail & { html: string | null; text: string | null };

/** One of the caller's RSS subscriptions; `id` is the feed's. */
export type RssSubscription = { id: string; url: string; title: string };
