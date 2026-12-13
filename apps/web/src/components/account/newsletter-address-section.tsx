"use client";
import { useState } from "react";
import { AddressRows } from "@/components/account/address-rows";
import { AddressFlow } from "@/components/address-flow";
import { useAddress } from "@/hooks/use-address";

/** Where an Account User's newsletters arrive: the address once issued, or a button to make one. */
export function NewsletterAddressSection() {
  const { address, set } = useAddress();
  const [creating, setCreating] = useState(false);
  if (!address || address.kind === "guest") return null;
  return (
    <section className="flex flex-col gap-2">
      <h2 className="text-u-small font-bold">뉴스레터 받기</h2>
      {address.kind === "issued" ? (
        <AddressRows
          address={address.address}
          onRenamed={(renamed) => set({ kind: "issued", address: renamed })}
        />
      ) : (
        <button
          type="button"
          onClick={() => setCreating(true)}
          className="min-h-12 cursor-pointer rounded-full bg-primary text-u-label text-on-primary"
        >
          주소 만들기
        </button>
      )}
      <AddressFlow
        open={creating}
        onClose={() => setCreating(false)}
        onIssued={(issued) => set({ kind: "issued", address: issued })}
      />
    </section>
  );
}
