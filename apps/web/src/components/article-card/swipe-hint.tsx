import type { ReactNode } from "react";

// A worn-ink texture masked over the stamp so it reads as pressed by hand.
const GRAIN =
  "radial-gradient(circle at 20% 30%, transparent 0 0.8px, #000 1.4px), radial-gradient(circle at 65% 70%, transparent 0 0.7px, #000 1.2px), linear-gradient(100deg, rgba(0,0,0,0.7), #000 35%, rgba(0,0,0,0.85) 80%, rgba(0,0,0,0.6))";

/** The tint and rubber stamp a card shows while it is dragged toward 버리기 or 챙기기. */
export function SwipeHint({
  icon,
  label,
  className,
  rotate,
  reveal,
  settling,
}: {
  icon: ReactNode;
  label: string;
  /** Text colour of the stamp and, through currentColor, of the tint. */
  className: string;
  rotate: number;
  /** 0 when the card rests, 1 once the drag reaches the trigger distance. */
  reveal: number;
  settling: boolean;
}) {
  const fade = settling
    ? "transition-opacity duration-200 ease-out motion-reduce:transition-none"
    : "";
  return (
    <div
      aria-hidden="true"
      className={`pointer-events-none absolute inset-0 ${className}`}
    >
      <div
        style={{ opacity: reveal }}
        className={`absolute inset-0 bg-current/12 ${fade}`}
      />
      <div className="absolute inset-0 flex items-center justify-center">
        <span
          style={{
            opacity: Math.min(reveal * 1.4, 0.88),
            transform: `rotate(${rotate}deg) scale(${1.5 - 0.5 * reveal})`,
            maskImage: GRAIN,
            maskSize: "7px 6px, 11px 9px, 100% 100%",
            maskComposite: "intersect",
          }}
          className={`flex items-center gap-2 rounded-xs border-3 border-current px-4 py-1.5 text-[28px]/[1.3] font-bold tracking-[0.08em] mix-blend-multiply outline-[1.5px] outline-offset-3 outline-current [&>svg]:size-8 ${settling ? "transition-[opacity,transform] duration-200 ease-[cubic-bezier(.3,1.6,.6,1)] motion-reduce:transition-none" : ""}`}
        >
          {icon}
          {label}
        </span>
      </div>
    </div>
  );
}
