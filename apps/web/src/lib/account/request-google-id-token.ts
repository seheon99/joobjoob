import { getSignInNonce } from "@/lib/api/get-sign-in-nonce";
import { GOOGLE_CALLBACK_PATH, GOOGLE_CHANNEL_PREFIX } from "./google-oidc";

export async function requestGoogleIdToken(
  clientId: string,
  signal: AbortSignal,
): Promise<string> {
  const state = crypto.randomUUID();
  const verifier = Array.from(
    crypto.getRandomValues(new Uint8Array(32)),
    (byte) => byte.toString(16).padStart(2, "0"),
  ).join("");
  const channel = new BroadcastChannel(GOOGLE_CHANNEL_PREFIX + state);
  // Open synchronously while the click still grants permission to open a window.
  const popup = window.open(
    "about:blank",
    "_blank",
    "popup,width=500,height=650",
  );

  let timeout: number | undefined;
  try {
    if (!popup) throw new Error("Google authorization window was blocked");
    popup.opener = null;

    const digest = await crypto.subtle.digest(
      "SHA-256",
      new TextEncoder().encode(verifier),
    );
    const challenge = btoa(String.fromCharCode(...new Uint8Array(digest)))
      .replaceAll("+", "-")
      .replaceAll("/", "_")
      .replace(/=+$/, "");
    const nonce = await getSignInNonce(window.localStorage);
    signal.throwIfAborted();

    const authorization = new URL(
      "https://accounts.google.com/o/oauth2/v2/auth",
    );
    authorization.search = new URLSearchParams({
      client_id: clientId,
      redirect_uri: window.location.origin + GOOGLE_CALLBACK_PATH,
      response_type: "code",
      scope: "openid email profile",
      prompt: "select_account",
      nonce,
      state,
      code_challenge: challenge,
      code_challenge_method: "S256",
    }).toString();

    // A provider can sever window.opener and make the window handle report closed.
    // Use a same-origin channel keyed by state and let a new click cancel this attempt.
    const code = await new Promise<string>((resolve, reject) => {
      channel.onmessage = ({ data }) => {
        if (data?.state !== state) return;
        if (typeof data.code === "string" && data.code) resolve(data.code);
        else reject(new Error("Google authorization did not return a code"));
      };
      timeout = window.setTimeout(
        () => reject(new Error("Google authorization timed out")),
        300_000,
      );
      signal.addEventListener("abort", () => reject(signal.reason), {
        once: true,
      });
      popup.location.replace(authorization.toString());
    });

    const response = await fetch("/auth/google/exchange", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code, verifier }),
      signal,
    });
    if (!response.ok) throw new Error("Google code exchange failed");
    const { idToken }: { idToken: string } = await response.json();
    return idToken;
  } finally {
    window.clearTimeout(timeout);
    channel.close();
    popup?.close();
  }
}
