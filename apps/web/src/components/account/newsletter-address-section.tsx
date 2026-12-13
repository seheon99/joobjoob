"use client";
import { useState } from "react";
import { AddressRows } from "@/components/account/address-rows";
import { AddressFlow } from "@/components/address-flow";
import { useAddress } from "@/hooks/use-address";

/** Where an Account User's newsletters arrive: the address once issued, or a card to make one. */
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
        <div className="mt-1 flex flex-col gap-3 rounded-sm bg-fill p-4">
          <div className="flex flex-col gap-1">
            <p className="text-u-body font-medium">아직 내 주소가 없어요</p>
            <p className="text-u-small text-ink-secondary">
              뉴스레터는 내 주소로 받아요. 주소를 만들면 카탈로그의 뉴스레터를
              구독할 수 있어요.
            </p>
          </div>
          <button
            type="button"
            onClick={() => setCreating(true)}
            className="min-h-12 cursor-pointer rounded-sm bg-primary text-u-label text-on-primary"
          >
            내 주소 만들기
          </button>
        </div>
      )}
      <AddressFlow
        open={creating}
        onClose={() => setCreating(false)}
        onIssued={(issued) => set({ kind: "issued", address: issued })}
      />
    </section>
  );
}
