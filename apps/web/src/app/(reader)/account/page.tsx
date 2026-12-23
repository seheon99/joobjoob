"use client";
import { AccountActions } from "@/components/account/account-actions";
import { IdentitySection } from "@/components/account/identity-section";
import { NewsletterAddressSection } from "@/components/account/newsletter-address-section";
import { ProfileHeader } from "@/components/account/profile-header";
import { LegalLinks } from "@/components/legal-links";
import { useMe } from "@/hooks/use-me";

export default function Account() {
  const { me, error } = useMe();
  return (
    <div className="flex flex-1 flex-col gap-6 px-6 pt-2 pb-4">
      {error && (
        <p role="alert" className="text-u-small text-negative">
          {error.message}
        </p>
      )}
      {me && (
        <>
          {me.linked && <ProfileHeader me={me} />}
          {me.linked && <NewsletterAddressSection />}
          {me.linked && <IdentitySection />}
          <AccountActions linked={me.linked} />
        </>
      )}
      <LegalLinks className="mt-auto pt-4 pb-2" />
    </div>
  );
}
