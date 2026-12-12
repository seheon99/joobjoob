import { Button } from "@/components/base/button";
import type { CatalogNewsletter } from "@/lib/api/types";

/** The details to sign up to a newsletter by hand, each with a copy button. */
export function SignupDetails({
  signup,
  onCopy,
}: {
  signup: NonNullable<CatalogNewsletter["signup"]>;
  onCopy: (label: string, value: string) => void;
}) {
  return (
    <dl className="mt-2 flex flex-col gap-1.5 rounded-2xl bg-accent p-3 text-sm text-foreground">
      {(
        [
          ["가입 주소", signup.url],
          ["이메일", signup.address],
          ["이름", signup.displayName],
        ] as const
      ).map(
        ([label, value]) =>
          value && (
            <div key={label} className="flex items-center gap-2">
              <dt className="w-16 flex-none text-xs text-muted">{label}</dt>
              <dd className="min-w-0 flex-1 truncate font-mono">{value}</dd>
              <Button
                plain
                className="flex-none"
                aria-label={`${label} 복사`}
                onClick={() => onCopy(label, value)}
              >
                복사
              </Button>
            </div>
          ),
      )}
    </dl>
  );
}
