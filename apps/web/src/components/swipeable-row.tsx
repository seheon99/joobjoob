"use client";
import { EllipsisHorizontalIcon, TrashIcon } from "@heroicons/react/24/outline";
import {
  type PointerEvent,
  type MouseEvent as ReactMouseEvent,
  type ReactNode,
  useRef,
  useState,
} from "react";
import { isHorizontalSwipe } from "@/lib/is-horizontal-swipe";

const REVEAL = 48;
const REVEALED_OFFSET = 64;
const FULL_SWIPE = 112;
const EDGE_GUARD = 24;

/** A row with the Library's guarded swipe, reveal action, and More menu. */
export function SwipeableRow({
  sourceName,
  actionLabel,
  actionAccessibleName,
  fullSwipeActivates = true,
  actionHref,
  disabled = false,
  onAction,
  children,
}: {
  sourceName: string;
  actionLabel: string;
  actionAccessibleName?: string;
  fullSwipeActivates?: boolean;
  actionHref?: string;
  disabled?: boolean;
  onAction: () => void;
  children: ReactNode;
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
    if (!cancelled && fullSwipeActivates && distance >= FULL_SWIPE) {
      setOffset(0);
      onAction();
    } else {
      setOffset(!cancelled && distance >= REVEAL ? -REVEALED_OFFSET : 0);
    }
  }

  function activate(event?: ReactMouseEvent<HTMLAnchorElement>) {
    if (
      suppressClick.current &&
      !event?.currentTarget.hasAttribute("data-swipe-action")
    ) {
      event?.preventDefault();
      event?.stopPropagation();
      return;
    }
    onAction();
  }

  const accessibleName = actionAccessibleName ?? `${sourceName} ${actionLabel}`;
  return (
    <li
      onPointerDown={down}
      onPointerMove={move}
      onPointerUp={(event) => end(event)}
      onPointerCancel={(event) => end(event, true)}
      onClickCapture={(event) => {
        if (!suppressClick.current || !(event.target instanceof Element))
          return;
        const anchor = event.target.closest("a");
        if (!anchor || anchor.hasAttribute("data-swipe-action")) return;
        event.preventDefault();
        event.stopPropagation();
      }}
      className="relative touch-pan-y"
    >
      <div className="relative overflow-hidden">
        {actionHref ? (
          offset < 0 && (
            <a
              href={actionHref}
              target="_blank"
              rel="noopener noreferrer"
              aria-label={accessibleName}
              data-swipe-action=""
              onClick={activate}
              className="absolute inset-y-0 right-0 flex w-16 items-center justify-center bg-swipe-discard text-on-decision"
            >
              {actionLabel}
            </a>
          )
        ) : (
          <button
            type="button"
            tabIndex={offset ? 0 : -1}
            aria-hidden={!offset}
            aria-label={accessibleName}
            disabled={disabled}
            onClick={() => {
              setOffset(0);
              onAction();
            }}
            className="absolute inset-y-0 right-0 flex w-16 items-center justify-center bg-swipe-discard text-on-decision disabled:opacity-50"
          >
            <TrashIcon className="size-5" aria-hidden="true" />
          </button>
        )}
        <div
          style={{ transform: `translateX(${offset}px)` }}
          className="relative flex items-center gap-4 bg-canvas pl-6 transition-transform duration-150 [li+li_&]:border-t [li+li_&]:border-divider"
        >
          {children}
          <div className="relative pr-4">
            <button
              type="button"
              aria-label={`더 보기: ${sourceName}`}
              aria-expanded={menuOpen}
              disabled={disabled}
              onClick={() => setMenuOpen((open) => !open)}
              className="flex size-10 items-center justify-center rounded-full hover:bg-ink/5 disabled:opacity-50"
            >
              <EllipsisHorizontalIcon className="size-5" aria-hidden="true" />
            </button>
          </div>
        </div>
      </div>
      {menuOpen && (
        <div className="absolute top-full right-0 z-20 min-w-32 rounded-lg border border-hairline bg-surface p-1 shadow-lg">
          {actionHref ? (
            <a
              href={actionHref}
              target="_blank"
              rel="noopener noreferrer"
              aria-label={accessibleName}
              data-swipe-action=""
              onClick={activate}
              className="flex min-h-11 w-full items-center gap-2 rounded-md px-3 text-left text-u-small hover:bg-ink/5"
            >
              {actionLabel}
            </a>
          ) : (
            <button
              type="button"
              disabled={disabled}
              onClick={() => {
                setMenuOpen(false);
                onAction();
              }}
              className="flex min-h-11 w-full items-center gap-2 rounded-md px-3 text-left text-u-small hover:bg-ink/5 disabled:opacity-50"
            >
              <TrashIcon className="size-4" aria-hidden="true" />
              {actionLabel}
            </button>
          )}
        </div>
      )}
    </li>
  );
}
