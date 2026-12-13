const TONES = [
  "bg-[#e3ecf7] text-[#23466e]",
  "bg-[#f6e7da] text-[#7a3f14]",
  "bg-[#e2f0e6] text-[#275c36]",
  "bg-[#efe6f5] text-[#5b3478]",
  "bg-[#f5e3e3] text-[#7a2a2a]",
  "bg-fill text-ink-secondary",
];

/** A source's first letter on a tile whose tone stays the same for the same name. */
export function SourceMark({
  name,
  large = false,
}: {
  name: string;
  /** 48px with an 18px letter, for a sheet's header; 40px otherwise. */
  large?: boolean;
}) {
  const trimmed = name.trim();
  let hash = 0;
  for (const char of trimmed)
    hash = (hash * 31 + (char.codePointAt(0) ?? 0)) | 0;
  return (
    <span
      aria-hidden="true"
      className={`flex flex-none ${large ? "text-[18px]/none size-12" : "text-[15px]/none size-10"} items-center justify-center rounded-tile font-bold ${TONES[Math.abs(hash) % TONES.length]}`}
    >
      {trimmed.charAt(0)}
    </span>
  );
}
