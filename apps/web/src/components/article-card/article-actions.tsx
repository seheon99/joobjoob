"use client";
import {
  ArchiveBoxIcon,
  ArrowUturnLeftIcon,
  TrashIcon,
} from "@heroicons/react/24/outline";
import type { Decision } from "@/lib/reader/types";

export function ArticleActions({
  hasArticle,
  canUndo,
  onChoose,
  onUndo,
}: {
  hasArticle: boolean;
  canUndo: boolean;
  onChoose: (action: Decision) => void;
  onUndo: () => void;
}) {
  const actions = [
    {
      label: "버리기",
      short: "버리기",
      icon: <TrashIcon />,
      run: () => onChoose("discard"),
      hidden: !hasArticle,
    },
    {
      label: "직전 선택 되돌리기",
      short: "되돌리기",
      icon: <ArrowUturnLeftIcon />,
      disabled: !canUndo,
      run: onUndo,
      hidden: !hasArticle && !canUndo,
    },
    {
      label: "챙기기",
      short: "챙기기",
      icon: <ArchiveBoxIcon />,
      run: () => onChoose("pick"),
      hidden: !hasArticle,
    },
  ].filter((a) => !a.hidden);
  if (!actions.length) return null;
  return (
    <div className="flex flex-none flex-col">
      <fieldset
        aria-label="카드 선택"
        className="flex justify-center gap-6 px-6 pt-3 pb-1"
      >
        {actions.map((a) => (
          <span key={a.label} className="flex flex-col items-center gap-1">
            <button
              type="button"
              aria-label={a.label}
              title={a.label}
              disabled={a.disabled}
              onClick={a.run}
              className="peer flex size-14 cursor-pointer items-center justify-center rounded-full bg-fill text-ink-secondary disabled:cursor-default disabled:opacity-50 [&>svg]:size-6"
            >
              {a.icon}
            </button>
            <span
              aria-hidden="true"
              className="text-u-small font-medium text-ink-secondary peer-disabled:opacity-50"
            >
              {a.short}
            </span>
          </span>
        ))}
      </fieldset>
      {/* Only where a keyboard is likely: a wide screen with a pointer that hovers. */}
      <p className="mb-1 hidden text-center text-u-small text-ink-muted [@media(min-width:600px)_and_(hover:hover)]:block">
        ← 버리기 · ⌘Z 되돌리기 · → 챙기기
      </p>
    </div>
  );
}
