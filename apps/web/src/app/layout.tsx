import type { Metadata, Viewport } from "next";
import "./reader.css";

export const metadata: Metadata = {
  title: "줍줍",
};

/** Draw under the notch and home indicator; the shell pads itself with the safe-area insets. */
export const viewport: Viewport = { viewportFit: "cover" };

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html lang="ko">
      <body>{children}</body>
    </html>
  );
}
