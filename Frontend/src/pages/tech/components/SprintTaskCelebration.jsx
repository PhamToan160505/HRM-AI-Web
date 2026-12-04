import React, { useEffect } from 'react';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import { Rocket, Sparkles, Trophy, X, RotateCcw } from 'lucide-react';
import { EASE_OUT_STRONG, SPRING_CARD } from './sprintTaskMotion';

const TIER_SPARK_COLORS = {
  IN_PROGRESS: ['#2563EB', '#38BDF8', '#60A5FA', '#0F2557', '#3B82F6', '#93C5FD'],
  IN_REVIEW: ['#D97706', '#F59E0B', '#FBBF24', '#2563EB', '#818CF8', '#FCD34D'],
  DONE: ['#059669', '#10B981', '#34D399', '#F59E0B', '#2563EB', '#A7F3D0'],
};

const SPARK_ANGLES = [0, 60, 120, 180, 240, 300];

/**
 * Dấu tích xanh vẽ nét kiểu Trello (SVG pathLength 0 -> 1).
 */
export function AnimatedCheckBadge({ animateDraw = false, size = 18 }) {
  const prefersReduced = useReducedMotion();
  const shouldAnimate = animateDraw && !prefersReduced;

  return (
    <motion.span
      initial={shouldAnimate ? { scale: 0.85, opacity: 0 } : false}
      animate={{ scale: 1, opacity: 1 }}
      transition={{ duration: 0.28, ease: EASE_OUT_STRONG }}
      className="inline-flex items-center justify-center rounded-full bg-emerald-500 text-white shadow-xs shrink-0"
      style={{ width: size, height: size }}
      aria-hidden="true"
    >
      <svg width={size * 0.68} height={size * 0.68} viewBox="0 0 16 16" fill="none">
        <motion.path
          d="M3.2 8.4L6.5 11.6L12.8 4.8"
          stroke="currentColor"
          strokeWidth="2.4"
          strokeLinecap="round"
          strokeLinejoin="round"
          initial={shouldAnimate ? { pathLength: 0, opacity: 0.5 } : false}
          animate={{ pathLength: 1, opacity: 1 }}
          transition={{ duration: 0.42, delay: shouldAnimate ? 0.08 : 0, ease: EASE_OUT_STRONG }}
        />
      </svg>
    </motion.span>
  );
}

/**
 * Sóng vòng sáng + 6 tia spark ngắn bắn ra ngay khi thẻ hạ cánh vào cột mới (GPU transform + opacity).
 */
export function CardSparkBurst({ tier = 'IN_PROGRESS', active = false }) {
  const prefersReduced = useReducedMotion();
  if (!active || prefersReduced) return null;

  const colors = TIER_SPARK_COLORS[tier] || TIER_SPARK_COLORS.IN_PROGRESS;
  const ringColor =
    tier === 'DONE'
      ? 'border-emerald-400/80'
      : tier === 'IN_REVIEW'
        ? 'border-amber-400/80'
        : 'border-blue-400/80';

  return (
    <div className="pointer-events-none absolute inset-0 overflow-visible z-20" aria-hidden="true">
      {/* Vòng sáng lan tỏa */}
      <motion.div
        initial={{ opacity: 0.75, scale: 0.96 }}
        animate={{ opacity: 0, scale: 1.07 }}
        transition={{ duration: 0.48, ease: EASE_OUT_STRONG }}
        className={`absolute -inset-1 rounded-2xl border-2 ${ringColor}`}
      />
      {/* 6 tia spark tỏa quanh góc trên phải của thẻ */}
      <div className="absolute right-4 top-3">
        {SPARK_ANGLES.map((deg, idx) => {
          const rad = (deg * Math.PI) / 180;
          const dist = tier === 'DONE' ? 30 : 22;
          const tx = Math.cos(rad) * dist;
          const ty = Math.sin(rad) * dist;
          return (
            <motion.span
              key={deg}
              initial={{ opacity: 0.95, x: 0, y: 0, scale: 0.9 }}
              animate={{ opacity: 0, x: tx, y: ty, scale: 0.4 }}
              transition={{ duration: 0.46, delay: idx * 0.015, ease: EASE_OUT_STRONG }}
              className="absolute block w-1.5 h-1.5 rounded-full"
              style={{ backgroundColor: colors[idx % colors.length] }}
            />
          );
        })}
      </div>
    </div>
  );
}

/**
 * Bộ đếm số thẻ kiểu Odometer/Spring cho tiêu đề mỗi cột Kanban.
 */
export function AnimatedCountBadge({ count, className = '' }) {
  const prefersReduced = useReducedMotion();

  return (
    <span
      className={`relative inline-flex items-center justify-center min-w-[24px] h-6 px-2 rounded-full text-[11px] font-extrabold tabular-nums overflow-hidden ${className}`}
    >
      <AnimatePresence mode="popLayout" initial={false}>
        <motion.span
          key={count}
          initial={prefersReduced ? { opacity: 0 } : { y: -10, opacity: 0, scale: 0.9 }}
          animate={{ y: 0, opacity: 1, scale: 1 }}
          exit={prefersReduced ? { opacity: 0 } : { y: 10, opacity: 0, scale: 0.9 }}
          transition={{ duration: 0.22, ease: EASE_OUT_STRONG }}
          className="inline-block"
        >
          {count}
        </motion.span>
      </AnimatePresence>
    </span>
  );
}

const BANNER_STYLE = {
  IN_PROGRESS: {
    icon: Rocket,
    title: 'Bắt đầu tăng tốc!',
    wrapper: 'bg-white border-blue-200/90 shadow-blue-900/10',
    iconBox: 'bg-blue-600 text-white',
    bar: 'bg-blue-500',
    accentText: 'text-blue-700',
    durationMs: 2800,
  },
  IN_REVIEW: {
    icon: Sparkles,
    title: 'Tuyệt vời! Đã gửi duyệt Quality Gate',
    wrapper: 'bg-white border-amber-200/90 shadow-amber-900/10',
    iconBox: 'bg-amber-500 text-white',
    bar: 'bg-amber-500',
    accentText: 'text-amber-700',
    durationMs: 3600,
  },
  DONE: {
    icon: Trophy,
    title: 'Xuất sắc! Nhiệm vụ đã hoàn tất',
    wrapper: 'bg-white border-emerald-300 shadow-emerald-900/15',
    iconBox: 'bg-emerald-600 text-white',
    bar: 'bg-emerald-500',
    accentText: 'text-emerald-700',
    durationMs: 4600,
  },
  REWORK: {
    icon: RotateCcw,
    title: 'Nhiệm vụ cần bổ sung theo phản hồi duyệt',
    wrapper: 'bg-white border-rose-200 shadow-rose-900/10',
    iconBox: 'bg-rose-500 text-white',
    bar: 'bg-rose-500',
    accentText: 'text-rose-700',
    durationMs: 4200,
  },
};

/**
 * Banner chúc mừng nổi góc trên phải (tuyệt đối không chặn thao tác, tự tắt theo thanh tiến trình tuyến tính).
 */
export function CelebrationBanner({ banner, onDismiss }) {
  const prefersReduced = useReducedMotion();
  const cfg = banner ? BANNER_STYLE[banner.tier] || BANNER_STYLE.IN_PROGRESS : null;

  useEffect(() => {
    if (!banner || !cfg) return undefined;
    const timer = window.setTimeout(() => {
      onDismiss?.(banner.id);
    }, cfg.durationMs);
    return () => window.clearTimeout(timer);
  }, [banner, cfg, onDismiss]);

  if (typeof document === 'undefined') return null;

  return createPortal(
    <div className="pointer-events-none fixed top-20 right-5 z-[10040] w-full max-w-sm px-2 sm:px-0">
      <AnimatePresence mode="wait">
        {banner && cfg && (
          <motion.div
            key={banner.id}
            role="status"
            aria-live="polite"
            initial={prefersReduced ? { opacity: 0 } : { opacity: 0, x: 28, scale: 0.95 }}
            animate={{ opacity: 1, x: 0, scale: 1 }}
            exit={prefersReduced ? { opacity: 0 } : { opacity: 0, x: 28, scale: 0.96 }}
            transition={{ duration: 0.28, ease: EASE_OUT_STRONG }}
            className={`pointer-events-auto relative overflow-hidden rounded-2xl border shadow-xl p-3.5 ${cfg.wrapper}`}
          >
            <div className="flex items-start gap-3">
              <motion.div
                initial={prefersReduced ? false : { scale: 0.9, rotate: -10 }}
                animate={{ scale: 1, rotate: 0 }}
                transition={SPRING_CARD}
                className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 shadow-xs ${cfg.iconBox}`}
              >
                <cfg.icon size={17} />
              </motion.div>
              <div className="min-w-0 flex-1 pr-4">
                <p className={`text-xs font-extrabold leading-snug ${cfg.accentText}`}>{banner.heading || cfg.title}</p>
                {banner.taskTitle && (
                  <p className="text-xs font-bold text-slate-900 truncate mt-0.5">{banner.taskTitle}</p>
                )}
                {banner.subtitle && (
                  <p className="text-[11px] text-slate-600 leading-relaxed mt-0.5">{banner.subtitle}</p>
                )}
              </div>
              <button
                type="button"
                onClick={() => onDismiss?.(banner.id)}
                className="p-1 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer shrink-0"
                aria-label="Đóng thông báo chúc mừng"
              >
                <X size={14} />
              </button>
            </div>

            {/* Thanh tự động đóng (linear trung thực thời gian, chỉ animate scaleX GPU) */}
            {!prefersReduced && (
              <motion.div
                initial={{ scaleX: 1 }}
                animate={{ scaleX: 0 }}
                transition={{ duration: cfg.durationMs / 1000, ease: 'linear' }}
                style={{ transformOrigin: 'left center' }}
                className={`absolute bottom-0 left-0 right-0 h-1 ${cfg.bar}`}
              />
            )}
          </motion.div>
        )}
      </AnimatePresence>
    </div>,
    document.body
  );
}
