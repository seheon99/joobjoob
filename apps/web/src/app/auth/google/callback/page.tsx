import type { Metadata } from "next";
import { GOOGLE_CHANNEL_PREFIX } from "@/lib/account/google-oidc";

export const dynamic = "force-dynamic";

export const metadata: Metadata = {
  title: "줍줍 로그인",
};

export default function GoogleCallback() {
  return (
    <>
      <p>이 창을 닫고 줍줍으로 돌아가세요.</p>
      <script
        src="/google-oidc-callback.js"
        data-channel-prefix={GOOGLE_CHANNEL_PREFIX}
        defer
      />
    </>
  );
}
