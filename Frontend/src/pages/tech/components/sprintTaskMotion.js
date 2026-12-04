import confetti from 'canvas-confetti';

export const EASE_OUT_STRONG = [0.23, 1, 0.32, 1];
export const SPRING_CARD = { type: 'spring', stiffness: 420, damping: 30, mass: 0.9 };
export const SPRING_MODAL = { type: 'spring', stiffness: 380, damping: 30 };

const TIER_PALETTES = {
  IN_PROGRESS: ['#0F2557', '#2563EB', '#38BDF8', '#93C5FD'],
  IN_REVIEW: ['#D97706', '#F59E0B', '#FBBF24', '#2563EB', '#6366F1'],
  DONE: ['#059669', '#10B981', '#34D399', '#0F2557', '#2563EB', '#F59E0B', '#8B5CF6'],
};

function getOriginFromElement(el, fallback = { x: 0.5, y: 0.45 }) {
  if (!el || typeof el.getBoundingClientRect !== 'function') return fallback;
  const rect = el.getBoundingClientRect();
  const vw = window.innerWidth || 1280;
  const vh = window.innerHeight || 720;
  const x = Math.min(0.92, Math.max(0.08, (rect.left + rect.width / 2) / vw));
  const y = Math.min(0.85, Math.max(0.15, (rect.top + Math.min(rect.height * 0.35, 110)) / vh));
  return { x, y };
}

/**
 * Kích hoạt pháo giấy 3 tầng bằng canvas-confetti (im lặng, mượt 60fps, tự tắt khi reduced-motion).
 */
export function fireStageCelebration(tier, originEl = null, { enabled = true, reducedMotion = false } = {}) {
  if (!enabled || reducedMotion || typeof window === 'undefined') return;
  const origin = getOriginFromElement(originEl);

  try {
    if (tier === 'IN_PROGRESS') {
      confetti({
        particleCount: 22,
        spread: 52,
        startVelocity: 24,
        gravity: 1.05,
        ticks: 110,
        scalar: 0.78,
        colors: TIER_PALETTES.IN_PROGRESS,
        origin,
        disableForReducedMotion: true,
        zIndex: 10050,
      });
      return;
    }

    if (tier === 'IN_REVIEW') {
      confetti({
        particleCount: 44,
        spread: 68,
        startVelocity: 30,
        gravity: 0.95,
        ticks: 150,
        scalar: 0.9,
        colors: TIER_PALETTES.IN_REVIEW,
        origin,
        disableForReducedMotion: true,
        zIndex: 10050,
      });
      return;
    }

    if (tier === 'DONE') {
      // Đợt 1: bùng nổ từ đúng cột Đã hoàn tất
      confetti({
        particleCount: 65,
        spread: 78,
        startVelocity: 36,
        gravity: 0.9,
        ticks: 210,
        scalar: 1,
        colors: TIER_PALETTES.DONE,
        origin,
        disableForReducedMotion: true,
        zIndex: 10050,
      });

      // Đợt 2 (170ms sau): 2 pháo hoa chéo kiểu Trello từ 2 bên góc dưới
      window.setTimeout(() => {
        confetti({
          particleCount: 34,
          angle: 60,
          spread: 58,
          startVelocity: 40,
          origin: { x: 0.12, y: 0.72 },
          colors: TIER_PALETTES.DONE,
          disableForReducedMotion: true,
          zIndex: 10050,
        });
        confetti({
          particleCount: 34,
          angle: 120,
          spread: 58,
          startVelocity: 40,
          origin: { x: 0.88, y: 0.72 },
          colors: TIER_PALETTES.DONE,
          disableForReducedMotion: true,
          zIndex: 10050,
        });
      }, 170);
    }
  } catch {
    // Không làm gián đoạn thao tác nếu trình duyệt chặn canvas
  }
}
