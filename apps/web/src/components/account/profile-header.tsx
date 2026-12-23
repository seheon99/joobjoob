import { EnvelopeIcon, UserIcon } from "@heroicons/react/24/outline";
import { AppleMark } from "@/components/account/apple-mark";
import { GoogleMark } from "@/components/account/google-mark";
import type { Me } from "@/lib/api/types";

const PROVIDER = {
  google: { label: "Google 계정으로", Mark: GoogleMark },
  apple: { label: "Apple 계정으로", Mark: AppleMark },
  email: { label: "이메일로", Mark: EnvelopeIcon },
} as const;

/** An Account User's initial, profile name and the provider they signed in with. */
export function ProfileHeader({ me }: { me: Me }) {
  const provider = me.provider ? PROVIDER[me.provider] : null;
  return (
    <section className="flex items-center gap-4">
      <span
        aria-hidden="true"
        className="flex size-14 flex-none items-center justify-center rounded-full bg-primary-soft text-u-heading text-primary"
      >
        {me.name ? [...me.name][0] : <UserIcon className="size-7" />}
      </span>
      <span className="flex min-w-0 flex-col">
        {/* Apple ID tokens carry no name. */}
        <span className="text-u-heading wrap-anywhere">
          {me.name ?? "내 계정"}
        </span>
        {provider && (
          <span className="flex items-center gap-1 text-u-small text-ink-secondary">
            <provider.Mark className="size-3.5" />
            {provider.label} 로그인함
          </span>
        )}
      </span>
    </section>
  );
}
