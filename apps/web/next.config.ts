import type { NextConfig } from "next";
import { GOOGLE_CALLBACK_PATH } from "./src/lib/account/google-oidc";

const nextConfig: NextConfig = {
  output: "standalone",
  async headers() {
    return [
      {
        source: GOOGLE_CALLBACK_PATH,
        headers: [
          { key: "Cache-Control", value: "no-store" },
          { key: "Content-Security-Policy", value: "frame-ancestors 'none'" },
          { key: "Referrer-Policy", value: "no-referrer" },
        ],
      },
      // The sign-in link's landing page: nothing may frame its confirm button.
      {
        source: "/sign-in/email",
        headers: [
          { key: "Content-Security-Policy", value: "frame-ancestors 'none'" },
          { key: "Referrer-Policy", value: "no-referrer" },
        ],
      },
    ];
  },
};

export default nextConfig;
