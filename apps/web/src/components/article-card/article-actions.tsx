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
      icon: <TrashIcon />,
      run: () => onChoose("discard"),
      hidden: !hasArticle,
    },
    {
      label: "직전 선택 되돌리기",
      icon: <ArrowUturnLeftIcon />,
      disabled: !canUndo,
      run: onUndo,
      hidden: !hasArticle && !canUndo,
    },
    {
      label: "챙기기",
      icon: <ArchiveBoxIcon />,
      run: () => onChoose("pick"),
      hidden: !hasArticle,
    },
  ].filter((a) => !a.hidden);
  if (!actions.length) return null;
  return (
    <fieldset
      aria-label="카드 선택"
      className="flex flex-none justify-center gap-4 px-6 pt-4 pb-2"
    >
      {actions.map((a) => (
        <button
          key={a.label}
          type="button"
          aria-label={a.label}
          title={a.label}
          disabled={a.disabled}
          onClick={a.run}
          className="flex size-14 cursor-pointer items-center justify-center rounded-full bg-fill text-ink-secondary disabled:cursor-default disabled:opacity-50 [&>svg]:size-6"
        >
          {a.icon}
        </button>
      ))}
    </fieldset>
  );
}
