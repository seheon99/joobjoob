import type { Metadata } from "next";
import { EmailLink } from "@/components/account/email-link";

export const metadata: Metadata = {
  title: "이메일 로그인 · 줍줍",
};

/** Where the mailed sign-in link lands: `/sign-in/email#token=…`. */
export default function EmailLinkPage() {
  return <EmailLink />;
}
