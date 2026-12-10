import type { Metadata } from "next";
import "./reader.css";

export const metadata: Metadata = {
  title: "줍줍",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="ko">
      <body>{children}</body>
    </html>
  );
}
