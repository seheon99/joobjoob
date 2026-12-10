import { AppLayout } from "@/components/app-layout";

/** The reader's tabs, Feed and Library: everything here talks to the API as the stored (or a new guest) user. */
export default function ReaderLayout({ children }: LayoutProps<"/">) {
  return <AppLayout>{children}</AppLayout>;
}
