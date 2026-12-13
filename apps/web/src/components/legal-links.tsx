import { Link } from "@/components/base/link";

/** Links to the terms of service and the privacy policy, for every place a visitor should be able to find them. */
export function LegalLinks({ className = "" }: { className?: string }) {
  return (
    <nav
      aria-label="약관 및 정책"
      className={`flex justify-center gap-4 text-xs text-ink-muted ${className}`}
    >
      <Link href="/terms" className="underline underline-offset-2">
        이용약관
      </Link>
      <Link href="/privacy" className="font-bold underline underline-offset-2">
        개인정보 처리방침
      </Link>
    </nav>
  );
}
