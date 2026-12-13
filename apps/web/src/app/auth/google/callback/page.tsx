import type { Metadata } from "next";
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
export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "줍줍 로그인",
};

export default function GoogleCallback() {
  return (
    <>
      <p>이 창을 닫고 줍줍으로 돌아가세요.</p>
      {/* biome-ignore lint/security/noDangerouslySetInnerHtml: The fixed script runs before hydration and reads the query locally. */}
      <script dangerouslySetInnerHTML={{ __html: script }} />
    </>
  );
}
