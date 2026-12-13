import { createHash } from "node:crypto";
import { GOOGLE_CHANNEL_PREFIX } from "@/lib/account/google-oidc";

const script = `
  const params = new URLSearchParams(location.search);
  history.replaceState(null, "", location.pathname);
  const state = params.get("state");
  if (state && /^[a-f0-9-]{36}$/.test(state)) {
    const channel = new BroadcastChannel(${JSON.stringify(GOOGLE_CHANNEL_PREFIX)} + state);
    channel.postMessage({ state, code: params.has("error") ? null : params.get("code") });
    channel.close();
  }
  window.close();
`;
const scriptHash = createHash("sha256").update(script).digest("base64");

export function GET(): Response {
  return new Response(
    `<!doctype html><html lang="ko"><meta charset="utf-8">
    <title>줍줍 로그인</title>
    <p>이 창을 닫고 줍줍으로 돌아가세요.</p>
    <script>${script}</script></html>`,
    {
      headers: {
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "no-store",
        "Content-Security-Policy": `default-src 'none'; script-src 'sha256-${scriptHash}'; frame-ancestors 'none'`,
        "Referrer-Policy": "no-referrer",
      },
    },
  );
}
