import type { Metadata } from "next";
import "./reader.css";
import { AppLayout } from "@/components/app-layout";
export const metadata: Metadata = {
  title: "줍줍",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="ko">
      <body>
        <AppLayout>{children}</AppLayout>
      </body>
    </html>
  );
}
