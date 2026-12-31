"use client";
import { EllipsisHorizontalIcon, TrashIcon } from "@heroicons/react/24/outline";
import { type PointerEvent, useRef, useState } from "react";
import { SourceMark } from "@/components/list/source-mark";
import { isHorizontalSwipe } from "@/lib/is-horizontal-swipe";
import type { LibraryArticle } from "@/lib/reader/types";

const REVEAL = 48;
const REVEALED_OFFSET = 64;
const FULL_SWIPE = 112;
const EDGE_GUARD = 24;

export function LibraryArticleRow({
  article,
  onDiscard,
}: {
  article: LibraryArticle;
  onDiscard: (article: LibraryArticle) => void;
}) {
  const [offset, setOffset] = useState(0);
  const [menuOpen, setMenuOpen] = useState(false);
  const drag = useRef<{ x: number; y: number; horizontal: boolean } | null>(
    null,
  );
  const suppressClick = useRef(false);

  function down(event: PointerEvent<HTMLLIElement>) {
    if (event.pointerType === "mouse" && event.button !== 0) return;
    if (
      event.clientX <= EDGE_GUARD ||
      event.clientX >= innerWidth - EDGE_GUARD
    ) {
      drag.current = null;
      return;
    }
    drag.current = { x: event.clientX, y: event.clientY, horizontal: false };
  }

  function move(event: PointerEvent<HTMLLIElement>) {
    const start = drag.current;
    if (!start) return;
    const x = start.x - event.clientX;
    const y = event.clientY - start.y;
    if (!start.horizontal && (Math.abs(x) > 10 || Math.abs(y) > 10)) {
      if (!isHorizontalSwipe(x, y)) {
        drag.current = null;
        return;
      }
      start.horizontal = true;
      event.currentTarget.setPointerCapture?.(event.pointerId);
    }
    if (start.horizontal) setOffset(Math.min(0, Math.max(x, -FULL_SWIPE)));
  }

  function end(event: PointerEvent<HTMLLIElement>, cancelled = false) {
    const start = drag.current;
    drag.current = null;
    if (!start?.horizontal) return;
    const distance = start.x - event.clientX;
    suppressClick.current = true;
    setTimeout(() => {
      suppressClick.current = false;
    }, 120);
    if (!cancelled && distance >= FULL_SWIPE) {
      setOffset(0);
      onDiscard(article);
    } else {
      setOffset(!cancelled && distance >= REVEAL ? -REVEALED_OFFSET : 0);
    }
  }

  return (
    <li
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={(event) => end(event)}
      onPointerCancel={(event) => end(event, true)}
      className="relative touch-pan-y"
    >
      <div className="relative overflow-hidden">
        <button
          type="button"
          tabIndex={offset ? 0 : -1}
          aria-label={`버리기: ${article.title}`}
          onClick={() => {
            setOffset(0);
            onDiscard(article);
          }}
          className="absolute inset-y-0 right-0 flex w-16 items-center justify-center bg-swipe-discard text-on-decision"
        >
          <TrashIcon className="size-5" aria-hidden="true" />
        </button>
        <div
          style={{ transform: `translateX(${offset}px)` }}
          className="relative flex items-center gap-4 bg-canvas pl-6 transition-transform duration-150 [li+li_&]:border-t [li+li_&]:border-divider"
        >
          <SourceMark name={article.source.title} />
          <a
            href={article.url}
            target="_blank"
            rel="noopener noreferrer"
            draggable={false}
            onClick={(event) => {
              if (!suppressClick.current) return;
              event.preventDefault();
              event.stopPropagation();
            }}
            className="flex min-h-16 min-w-0 flex-1 items-center gap-3 py-3 pr-1 text-ink-muted"
          >
            <span className="flex min-w-0 flex-1 flex-col gap-0.5">
              <span className="text-u-body font-medium wrap-anywhere text-ink">
                {article.title}
              </span>
              <span className="text-u-small text-ink-secondary">
                {article.source.title}
              </span>
            </span>
          </a>
          <div className="relative pr-4">
            <button
              type="button"
              aria-label={`더 보기: ${article.title}`}
              aria-expanded={menuOpen}
              onClick={() => setMenuOpen((open) => !open)}
              className="flex size-10 items-center justify-center rounded-full hover:bg-ink/5"
            >
              <EllipsisHorizontalIcon className="size-5" aria-hidden="true" />
            </button>
          </div>
        </div>
      </div>
      {menuOpen && (
        <div className="absolute top-full right-0 z-20 min-w-32 rounded-lg border border-hairline bg-surface p-1 shadow-lg">
          <button
            type="button"
            onClick={() => {
              setMenuOpen(false);
              onDiscard(article);
            }}
            className="flex min-h-11 w-full items-center gap-2 rounded-md px-3 text-left text-u-small hover:bg-ink/5"
          >
            <TrashIcon className="size-4" aria-hidden="true" />
            버리기
          </button>
        </div>
      )}
    </li>
  );
}
