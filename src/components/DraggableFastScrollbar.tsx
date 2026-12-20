import React, { useCallback, useEffect, useRef, useState } from 'react';

interface DraggableFastScrollbarProps {
  /** Ref to the scrollable element (div with overflow-y-auto). */
  scrollContainerRef: React.RefObject<HTMLDivElement | null>;
  /** Optional label shown in the floating badge while actively dragging (e.g. heading name). */
  activeLabel?: string;
  /** Increment when content size changes dynamically so thumb metrics stay accurate. */
  contentKey?: string | number;
  className?: string;
}

/**
 * Minimal, accessible draggable fast scrollbar anchored to the right edge of Deck Notes.
 * - Uses pointer capture so dragging continues smoothly even if pointer leaves the rail.
 * - Keeps a generous 28px interactive grab zone around a slim 4–6px thumb.
 * - Uses `user-select: none` and `touch-action: none` strictly on the scrollbar rail itself
 *   so text selection, editing, tables, and images inside the scroll content are never interrupted.
 */
export function DraggableFastScrollbar({
  scrollContainerRef,
  activeLabel,
  contentKey,
  className = '',
}: DraggableFastScrollbarProps) {
  const trackRef = useRef<HTMLDivElement | null>(null);
  const [metrics, setMetrics] = useState({
    visible: false,
    thumbTop: 0,
    thumbHeight: 36,
    percent: 0,
  });
  const [isDragging, setIsDragging] = useState(false);
  const [isHovered, setIsHovered] = useState(false);
  const dragOffsetRef = useRef<number>(0);

  const recompute = useCallback(() => {
    const el = scrollContainerRef.current;
    const track = trackRef.current;
    if (!el || !track) return;

    const scrollHeight = el.scrollHeight;
    const clientHeight = el.clientHeight;
    const trackHeight = track.clientHeight || clientHeight;

    if (scrollHeight <= clientHeight + 4 || trackHeight <= 0) {
      setMetrics((prev) => (prev.visible ? { ...prev, visible: false, percent: 0, thumbTop: 0 } : prev));
      return;
    }

    const minThumb = Math.min(trackHeight, Math.max(44, trackHeight * 0.1));
    const thumbHeight = Math.min(trackHeight, Math.max(minThumb, (clientHeight / scrollHeight) * trackHeight));
    const scrollRange = Math.max(1, scrollHeight - clientHeight);
    const thumbRange = Math.max(0, trackHeight - thumbHeight);
    const ratio = Math.min(1, Math.max(0, el.scrollTop / scrollRange));

    setMetrics({
      visible: true,
      thumbHeight,
      thumbTop: ratio * thumbRange,
      percent: Math.round(ratio * 100),
    });
  }, [scrollContainerRef]);

  useEffect(() => {
    const el = scrollContainerRef.current;
    if (!el) return;

    let raf = 0;
    const schedule = () => {
      cancelAnimationFrame(raf);
      raf = requestAnimationFrame(recompute);
    };

    recompute();
    el.addEventListener('scroll', schedule, { passive: true });
    window.addEventListener('resize', schedule);

    const resizeObserver =
      typeof ResizeObserver !== 'undefined' ? new ResizeObserver(schedule) : null;
    if (resizeObserver) {
      resizeObserver.observe(el);
      if (el.firstElementChild) resizeObserver.observe(el.firstElementChild);
    }

    const mutationObserver =
      typeof MutationObserver !== 'undefined' ? new MutationObserver(schedule) : null;
    if (mutationObserver) {
      mutationObserver.observe(el, { childList: true, subtree: true, characterData: false });
    }

    return () => {
      cancelAnimationFrame(raf);
      el.removeEventListener('scroll', schedule);
      window.removeEventListener('resize', schedule);
      resizeObserver?.disconnect();
      mutationObserver?.disconnect();
    };
  }, [scrollContainerRef, recompute, contentKey]);

  const scrollToTrackY = useCallback(
    (clientY: number, grabOffsetPx: number) => {
      const el = scrollContainerRef.current;
      const track = trackRef.current;
      if (!el || !track) return;
      const rect = track.getBoundingClientRect();
      const trackHeight = rect.height;
      if (trackHeight <= 0) return;

      const minThumb = Math.min(trackHeight, Math.max(44, trackHeight * 0.1));
      const thumbHeight = Math.min(
        trackHeight,
        Math.max(minThumb, (el.clientHeight / Math.max(1, el.scrollHeight)) * trackHeight),
      );
      const thumbRange = Math.max(1, trackHeight - thumbHeight);
      const nextThumbTop = Math.min(
        thumbRange,
        Math.max(0, clientY - rect.top - grabOffsetPx),
      );
      const ratio = nextThumbTop / thumbRange;
      el.scrollTop = ratio * Math.max(0, el.scrollHeight - el.clientHeight);
    },
    [scrollContainerRef],
  );

  const handleTrackPointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    // Left button or touch only
    if (e.button !== 0 && e.pointerType === 'mouse') return;
    e.preventDefault();
    e.stopPropagation();

    const track = trackRef.current;
    if (!track) return;
    const rect = track.getBoundingClientRect();
    const yInTrack = e.clientY - rect.top;
    const hitThumb =
      yInTrack >= metrics.thumbTop - 8 && yInTrack <= metrics.thumbTop + metrics.thumbHeight + 8;

    dragOffsetRef.current = hitThumb ? yInTrack - metrics.thumbTop : metrics.thumbHeight / 2;
    if (!hitThumb) {
      scrollToTrackY(e.clientY, dragOffsetRef.current);
    }

    setIsDragging(true);
    try {
      e.currentTarget.setPointerCapture(e.pointerId);
    } catch {
      // Safe fallback if synthetic pointer doesn't support capture
    }
  };

  const handleTrackPointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isDragging) return;
    e.preventDefault();
    e.stopPropagation();
    scrollToTrackY(e.clientY, dragOffsetRef.current);
  };

  const handleTrackPointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!isDragging) return;
    e.stopPropagation();
    setIsDragging(false);
    try {
      e.currentTarget.releasePointerCapture(e.pointerId);
    } catch {
      // Ignore if already released
    }
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    const el = scrollContainerRef.current;
    if (!el) return;
    const step = el.clientHeight * 0.75;
    if (e.key === 'ArrowDown' || e.key === 'PageDown') {
      e.preventDefault();
      el.scrollBy({ top: e.key === 'ArrowDown' ? 120 : step, behavior: 'auto' });
    } else if (e.key === 'ArrowUp' || e.key === 'PageUp') {
      e.preventDefault();
      el.scrollBy({ top: e.key === 'ArrowUp' ? -120 : -step, behavior: 'auto' });
    } else if (e.key === 'Home') {
      e.preventDefault();
      el.scrollTo({ top: 0, behavior: 'auto' });
    } else if (e.key === 'End') {
      e.preventDefault();
      el.scrollTo({ top: el.scrollHeight, behavior: 'auto' });
    }
  };

  const expanded = isDragging || isHovered;

  return (
    <div
      ref={trackRef}
      role="scrollbar"
      aria-label="Fast note scrollbar"
      aria-orientation="vertical"
      aria-valuemin={0}
      aria-valuemax={100}
      aria-valuenow={metrics.percent}
      tabIndex={metrics.visible ? 0 : -1}
      data-testid="deck-notes-fast-scrollbar"
      onPointerDown={handleTrackPointerDown}
      onPointerMove={handleTrackPointerMove}
      onPointerUp={handleTrackPointerUp}
      onPointerCancel={handleTrackPointerUp}
      onPointerEnter={() => setIsHovered(true)}
      onPointerLeave={() => setIsHovered(false)}
      onKeyDown={handleKeyDown}
      className={`absolute top-2 bottom-2 right-0.5 z-20 w-9 sm:w-8 select-none touch-none cursor-grab active:cursor-grabbing flex justify-end outline-none focus-visible:ring-2 rounded-full transition-opacity duration-150 ${
        metrics.visible ? 'opacity-100' : 'opacity-0 pointer-events-none'
      } ${className}`}
      style={{
        WebkitUserSelect: 'none',
        userSelect: 'none',
        touchAction: 'none',
      }}
    >
      {/* Minimal vertical track line */}
      <div
        className="absolute top-0 bottom-0 right-2 rounded-full transition-all duration-150"
        style={{
          width: expanded ? 5 : 3,
          backgroundColor: 'var(--rush-scrollbar-track)',
        }}
      />

      {/* Draggable thumb */}
      <div
        data-testid="deck-notes-fast-scrollbar-thumb"
        className="relative right-1.5 rounded-full transition-[width,background-color] duration-150 will-change-transform flex items-center"
        style={{
          width: expanded ? 9 : 6,
          height: metrics.thumbHeight,
          transform: `translate3d(0, ${metrics.thumbTop}px, 0)`,
          backgroundColor: expanded
            ? 'var(--rush-scrollbar-thumb-hover)'
            : 'var(--rush-scrollbar-thumb)',
          boxShadow: isDragging ? '0 2px 10px rgba(0,0,0,0.22)' : 'none',
        }}
      >
        {/* Minimal live scroll indicator shown only while dragging */}
        {isDragging && (
          <div
            className="absolute right-4 whitespace-nowrap px-2.5 py-1 rounded-lg text-xs font-medium tabular-nums shadow-md pointer-events-none"
            style={{
              backgroundColor: 'var(--rush-surface)',
              color: 'var(--rush-on-surface)',
              border: '1px solid var(--rush-border)',
            }}
          >
            {activeLabel ? `${activeLabel} · ` : ''}
            {metrics.percent}%
          </div>
        )}
      </div>
    </div>
  );
}
