"use client";
import { useEffect, useState } from "react";

const WAIT_SECONDS = 60;

/** 다시 보내기, available 60 seconds after it appears: the server refuses sooner. Remount it to restart the wait. */
export function ResendButton({
  disabled,
  onResend,
}: {
  disabled: boolean;
  onResend: () => void;
}) {
  const [left, setLeft] = useState(WAIT_SECONDS);
  useEffect(() => {
    if (left === 0) return;
    const timer = setTimeout(() => setLeft(left - 1), 1000);
    return () => clearTimeout(timer);
  }, [left]);
  return (
    <button
      type="button"
      disabled={disabled || left > 0}
      onClick={onResend}
      className="min-h-11 cursor-pointer text-u-small text-ink-secondary disabled:text-ink-muted"
    >
      {left > 0 ? `다시 보내기 (${left}초)` : "다시 보내기"}
    </button>
  );
}
