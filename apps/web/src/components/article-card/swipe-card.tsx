"use client";
import { ArchiveBoxIcon, TrashIcon } from "@heroicons/react/24/outline";
import { type PointerEvent, useEffect, useRef, useState } from "react";
import { gestureAction, SWIPE_TRIGGER } from "@/lib/gesture";
import { vibrate } from "@/lib/haptic";
import type { Article, Decision } from "@/lib/reader/types";
import { SwipeHint } from "./swipe-hint";

const DRAG_START = 10;
const FLY_MS = 200;

export function SwipeCard({
  article,
  onChoose,
}: {
  article: Article;
  onChoose: (action: Decision, id: string) => void;
}) {
  const [offset, setOffset] = useState({ x: 0, y: 0 });
  const drag = useRef<{
    x: number;
    y: number;
    moved: boolean;
    id: string;
  } | null>(null);
  const suppress = useRef(false);
  const [leaving, setLeaving] = useState(false);
  const armed = gestureAction(offset.x, offset.y);
  const horizontal = Math.abs(offset.x) > Math.abs(offset.y);
  useEffect(() => {
    if (armed) vibrate();
  }, [armed]);
  const reveal = horizontal
    ? Math.min(Math.abs(offset.x) / SWIPE_TRIGGER, 1)
    : 0;
  const settling = !offset.x && !offset.y;
  function down(e: PointerEvent<HTMLElement>) {
    if (leaving || (e.pointerType === "mouse" && e.button !== 0)) return;
    drag.current = { x: e.clientX, y: e.clientY, moved: false, id: article.id };
    e.currentTarget.setPointerCapture(e.pointerId);
  }
  function move(e: PointerEvent<HTMLElement>) {
    if (!drag.current) return;
    const x = e.clientX - drag.current.x,
      y = e.clientY - drag.current.y;
    if (Math.hypot(x, y) > DRAG_START) {
      drag.current.moved = true;
      setOffset({ x, y });
    }
  }
  function end(e: PointerEvent<HTMLElement>, cancel = false) {
    const start = drag.current;
    if (!start) return;
    drag.current = null;
    if (start.moved || cancel) {
      suppress.current = true;
      setTimeout(() => {
        suppress.current = false;
      }, 100);
    }
    const x = e.clientX - start.x,
      y = e.clientY - start.y;
    const action = cancel ? null : gestureAction(x, y);
    if (!action) return setOffset({ x: 0, y: 0 });
    const k = (Math.max(innerWidth, innerHeight) * 1.2) / Math.hypot(x, y);
    setLeaving(true);
    setOffset({ x: x * k, y: y * k });
    setTimeout(() => {
      onChoose(action, start.id);
      setLeaving(false);
      setOffset({ x: 0, y: 0 });
    }, FLY_MS);
  }
  return (
    <div className="relative flex min-h-0 flex-1 pb-3">
      <div
        aria-hidden="true"
        className="absolute inset-x-4 bottom-0 h-12 rounded-lg border border-hairline bg-fill"
      />
      <div
        aria-hidden="true"
        className="absolute inset-x-2 bottom-1.5 h-12 rounded-lg border border-hairline bg-surface"
      />
      {/* biome-ignore lint/a11y/useKeyWithClickEvents: the title link is the keyboard path to the original */}
      <article
        onPointerDown={down}
        onPointerMove={move}
        onPointerUp={(e) => end(e)}
        onPointerCancel={(e) => end(e, true)}
        style={{
          transform: `translate(${offset.x}px, ${offset.y}px) rotate(${offset.x / 20}deg)`,
        }}
        className={`relative grid min-h-0 flex-1 cursor-grab touch-none grid-cols-1 grid-rows-[auto_minmax(0,1fr)_auto] gap-y-4 overflow-hidden rounded-lg border border-hairline bg-surface p-6 select-none ${
          leaving
            ? "transition-transform duration-200 ease-in motion-reduce:transition-none"
            : offset.x || offset.y
              ? ""
              : "transition-transform duration-300 ease-out motion-reduce:transition-none"
        }`}
        onClick={() => {
          if (!suppress.current)
            window.open(article.url, "_blank", "noopener,noreferrer");
        }}
      >
        <h2 className="font-content text-c-title wrap-anywhere">
          <a
            href={article.url}
            target="_blank"
            rel="noopener noreferrer"
            draggable={false}
            onClick={(e) => {
              e.stopPropagation();
              if (suppress.current) e.preventDefault();
            }}
          >
            {article.title}
          </a>
        </h2>
        <p className="min-h-0 overflow-hidden mask-b-from-70% font-content text-c-body wrap-anywhere text-ink-secondary">
          {article.summary}
        </p>
        <footer className="flex items-baseline justify-between gap-2 text-u-small text-ink-muted tabular-nums">
          {article.ad && (
            <span className="flex-none rounded-xs bg-fill px-2 font-medium text-ink-secondary">
              광고
            </span>
          )}
          <span className="min-w-0 flex-1 truncate font-medium text-ink-secondary">
            {article.source.title}
          </span>
          <time className="flex-none whitespace-nowrap">
            {article.publishedAt
              ? new Date(article.publishedAt).toLocaleDateString("ko-KR")
              : "날짜 정보 없음"}
          </time>
        </footer>
        <SwipeHint
          icon={<ArchiveBoxIcon />}
          label="챙기기"
          className="text-swipe-pick"
          rotate={-12}
          reveal={horizontal && offset.x > 0 ? reveal : 0}
          settling={settling}
        />
        <SwipeHint
          icon={<TrashIcon />}
          label="버리기"
          className="text-swipe-discard"
          rotate={12}
          reveal={horizontal && offset.x < 0 ? reveal : 0}
          settling={settling}
        />
      </article>
    </div>
  );
}
