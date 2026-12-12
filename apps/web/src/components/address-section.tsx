"use client";
import { type FormEvent, useEffect, useState } from "react";
import { Button } from "@/components/base/button";
import { Field, Label } from "@/components/base/fieldset";
import { Subheading } from "@/components/base/heading";
import { Input } from "@/components/base/input";
import { Radio, RadioField, RadioGroup } from "@/components/base/radio";
import { Text } from "@/components/base/text";
import { getAddress } from "@/lib/api/get-address";
import { getAddressOptions } from "@/lib/api/get-address-options";
import { issueAddress } from "@/lib/api/issue-address";
import { renameAddress } from "@/lib/api/rename-address";
import type { AddressState } from "@/lib/api/types";

const FRONT = /^[a-z0-9]{3,20}$/;

/** Issues the Account User's personal address once, then shows it with a copy button and an editable display name. */
export function AddressSection() {
  const [state, setState] = useState<AddressState | null>(null);
  const [front, setFront] = useState("");
  const [backs, setBacks] = useState<string[]>([]);
  const [back, setBack] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState("");

  useEffect(() => {
    getAddress(window.localStorage)
      .then((next) => {
        setState(next);
        if (next.kind === "issued") {
          setDisplayName(next.address.displayName ?? "");
        }
      })
      .catch(() => {});
  }, []);

  async function run(action: () => Promise<void>) {
    setBusy(true);
    try {
      await action();
    } catch (error) {
      setFeedback(error instanceof Error ? error.message : "실패했어요.");
    } finally {
      setBusy(false);
    }
  }

  function offer(event: FormEvent) {
    event.preventDefault();
    if (!FRONT.test(front)) {
      setFeedback("앞부분은 영어 소문자와 숫자로 3~20자예요.");
      return;
    }
    void run(async () => {
      const options = await getAddressOptions(front, window.localStorage);
      setBacks(options.backs);
      setBack(options.backs[0] ?? "");
      setDisplayName((current) => current || options.displayName);
      setFeedback("");
    });
  }

  function issue() {
    void run(async () => {
      const address = await issueAddress(
        front,
        back,
        displayName,
        window.localStorage,
      );
      setState({ kind: "issued", address });
      setDisplayName(address.displayName ?? "");
      setFeedback("주소를 만들었어요.");
    });
  }

  function rename(event: FormEvent) {
    event.preventDefault();
    void run(async () => {
      const address = await renameAddress(displayName, window.localStorage);
      setState({ kind: "issued", address });
      setDisplayName(address.displayName ?? "");
      setFeedback(
        address.displayName ? "이름을 바꿨어요." : "이름을 지웠어요.",
      );
    });
  }

  if (state === null) return null;
  return (
    <section className="flex flex-col gap-3">
      <Subheading className="px-1 pt-3 text-sm! font-bold! text-ink-secondary!">
        뉴스레터 주소
      </Subheading>
      {state.kind === "guest" && (
        <Text className="px-1 text-sm!">
          뉴스레터를 받으려면 먼저 Google 또는 Apple 계정을 연결해 주세요.
        </Text>
      )}
      {state.kind === "none" && (
        <>
          <form onSubmit={offer}>
            <Field>
              <Label className="block px-1 text-sm!">주소 앞부분</Label>
              <div className="mt-2 flex gap-2">
                <Input
                  required
                  autoComplete="off"
                  placeholder="영어 소문자와 숫자 3~20자"
                  value={front}
                  onChange={(e) => {
                    setFront(e.target.value);
                    setBacks([]);
                  }}
                  className="min-w-0 flex-1"
                />
                <Button
                  outline
                  disabled={busy}
                  type="submit"
                  className="flex-none"
                >
                  {backs.length ? "다시 만들기" : "후보 보기"}
                </Button>
              </div>
            </Field>
          </form>
          {backs.length > 0 && (
            <>
              <RadioGroup
                value={back}
                onChange={setBack}
                aria-label="주소 뒷부분"
              >
                {backs.map((option) => (
                  <RadioField key={option}>
                    <Radio value={option} />
                    <Label className="font-mono">
                      {front}-{option}@joobjoob.seheon.kr
                    </Label>
                  </RadioField>
                ))}
              </RadioGroup>
              <Field>
                <Label className="block px-1 text-sm!">표시 이름 (선택)</Label>
                <Input
                  className="mt-2"
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                />
              </Field>
              <Text className="px-1 text-sm! text-ink-muted!">
                주소는 한 번 만들면 바꿀 수 없어요.
              </Text>
              <Button disabled={busy || !back} onClick={issue}>
                이 주소로 만들기
              </Button>
            </>
          )}
        </>
      )}
      {state.kind === "issued" && (
        <>
          <div className="flex items-center gap-2">
            <Text className="min-w-0 flex-1 truncate px-1 font-mono">
              {state.address.address}
            </Text>
            <Button
              outline
              className="flex-none"
              onClick={() =>
                void navigator.clipboard
                  .writeText(state.address.address)
                  .then(() => setFeedback("주소를 복사했어요."))
              }
            >
              복사
            </Button>
          </div>
          <form onSubmit={rename}>
            <Field>
              <Label className="block px-1 text-sm!">표시 이름</Label>
              <div className="mt-2 flex gap-2">
                <Input
                  placeholder="비워 두면 이름 없이 보내요"
                  value={displayName}
                  onChange={(e) => setDisplayName(e.target.value)}
                  className="min-w-0 flex-1"
                />
                <Button
                  outline
                  disabled={busy}
                  type="submit"
                  className="flex-none"
                >
                  저장
                </Button>
              </div>
            </Field>
          </form>
        </>
      )}
      <Text role="status" className="text-sm! text-ink-muted! empty:hidden">
        {feedback}
      </Text>
    </section>
  );
}
