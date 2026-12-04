import React from 'react';
import { useDraggable } from '@dnd-kit/core';
import { motion, useReducedMotion } from 'framer-motion';
import {
  Play,
  Send,
  Clock,
  Plus,
  Sparkles,
  ExternalLink,
  Calendar,
  GripVertical,
  MessageSquare,
  CheckCircle2,
  FolderGit2,
  AlertCircle,
} from 'lucide-react';
import { formatDateVN, formatHours } from '../techHelpers';
import { AnimatedCheckBadge, CardSparkBurst } from './SprintTaskCelebration';
import { EASE_OUT_STRONG, SPRING_CARD } from './sprintTaskMotion';

const PRIORITY_STYLE = {
  URGENT: { stripe: 'bg-rose-500', pill: 'bg-rose-50 text-rose-700 border-rose-200', label: 'Khẩn cấp' },
  CRITICAL: { stripe: 'bg-rose-600', pill: 'bg-rose-50 text-rose-700 border-rose-200', label: 'Khẩn cấp' },
  HIGH: { stripe: 'bg-amber-500', pill: 'bg-amber-50 text-amber-800 border-amber-200', label: 'Cao' },
  MEDIUM: { stripe: 'bg-blue-500', pill: 'bg-blue-50 text-blue-700 border-blue-200', label: 'Trung bình' },
  LOW: { stripe: 'bg-slate-300', pill: 'bg-slate-100 text-slate-600 border-slate-200', label: 'Thấp' },
};

function isOverdueTask(task) {
  if (!task?.dueDate || task.status === 'DONE') return false;
  const todayIso = new Date().toISOString().slice(0, 10);
  return String(task.dueDate).slice(0, 10) < todayIso;
}

function CardBody({
  task,
  isOverlay = false,
  isDraggable = false,
  isBusy = false,
  celebrateTier = null,
  reworkPulse = false,
  onOpenDetail,
  onStartTask,
  onOpenSubmit,
  onQuickWorklog,
  onNavigateProject,
}) {
  const prefersReduced = useReducedMotion();
  const priorityKey = (task.priority || 'MEDIUM').toUpperCase();
  const prio = PRIORITY_STYLE[priorityKey] || PRIORITY_STYLE.MEDIUM;
  const loggedHrs = Number(task.loggedHours || 0);
  const estHrs = Number(task.estimatedHours || 0);
  const hasLogged = (task.worklogCount || 0) > 0 || loggedHrs > 0;
  const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
  const ratio = estHrs > 0 ? Math.min(1, loggedHrs / estHrs) : hasLogged ? 1 : 0;
  const overdue = isOverdueTask(task);
  const isDone = task.status === 'DONE';
  const hasReworkFeedback = Boolean(task.reviewNote) && !isDone;
  const showShimmer = Boolean(celebrateTier) && !isOverlay && !prefersReduced;

  return (
    <div
      onClick={() => {
        if (!isOverlay) onOpenDetail?.(task);
      }}
      className={`group relative overflow-hidden rounded-2xl bg-white border select-none ${
        isOverlay
          ? 'border-blue-400 shadow-2xl ring-2 ring-blue-500/25 cursor-grabbing'
          : reworkPulse
            ? 'border-rose-300 ring-2 ring-rose-400/30 shadow-sm kanban-card-interactive cursor-pointer'
            : celebrateTier === 'DONE'
              ? 'border-emerald-300 ring-2 ring-emerald-400/25 shadow-sm kanban-card-interactive cursor-pointer'
              : celebrateTier === 'IN_REVIEW'
                ? 'border-amber-300 ring-2 ring-amber-400/25 shadow-sm kanban-card-interactive cursor-pointer'
                : celebrateTier === 'IN_PROGRESS'
                  ? 'border-blue-300 ring-2 ring-blue-400/25 shadow-sm kanban-card-interactive cursor-pointer'
                  : 'border-slate-200/90 shadow-2xs hover:border-blue-300 kanban-card-interactive cursor-pointer'
      }`}
    >
      {/* Dải màu ưu tiên bên trái (3px) */}
      <div className={`absolute left-0 top-0 bottom-0 w-1 ${isDone ? 'bg-emerald-500' : prio.stripe}`} />

      {/* Vệt ánh sáng shimmer lướt chéo mặt thẻ khi vừa chuyển trạng thái chúc mừng */}
      {showShimmer && (
        <div
          aria-hidden="true"
          className={`pointer-events-none absolute inset-y-0 left-0 w-1/2 kanban-shimmer-sweep ${
            celebrateTier === 'DONE'
              ? 'bg-gradient-to-r from-transparent via-emerald-200/55 to-transparent'
              : celebrateTier === 'IN_REVIEW'
                ? 'bg-gradient-to-r from-transparent via-amber-200/55 to-transparent'
                : 'bg-gradient-to-r from-transparent via-blue-200/50 to-transparent'
          }`}
        />
      )}

      <div className="pl-3.5 pr-3 py-3 space-y-2.5">
        {/* Hàng trên: Mã dự án + Sprint + AI + Drag handle / Checkmark */}
        <div className="flex items-center justify-between gap-1.5">
          <div className="flex items-center gap-1.5 flex-wrap min-w-0">
            <button
              type="button"
              onClick={(e) => {
                e.stopPropagation();
                onNavigateProject?.(task.projectId);
              }}
              title={task.projectName || task.projectCode}
              className="inline-flex items-center gap-1 font-mono text-[10px] font-bold px-1.5 py-0.5 rounded-md bg-blue-50 text-[#0F2557] border border-blue-200/80 hover:bg-blue-100 cursor-pointer"
            >
              <FolderGit2 size={10} />
              <span>{task.projectCode}</span>
            </button>
            {task.sprintCode && (
              <span className="text-[10px] font-bold px-1.5 py-0.5 rounded-md bg-slate-100 text-slate-600 border border-slate-200/70">
                {task.sprintCode}
              </span>
            )}
            {task.aiGenerated && (
              <span
                title="AI đề xuất phân công theo năng lực"
                className="inline-flex items-center gap-0.5 text-[10px] font-bold px-1.5 py-0.5 rounded-md bg-indigo-50 text-indigo-700 border border-indigo-200/80"
              >
                <Sparkles size={9} />
                <span>AI</span>
              </span>
            )}
          </div>

          <div className="flex items-center gap-1 shrink-0">
            {isDone ? (
              <AnimatedCheckBadge animateDraw={celebrateTier === 'DONE'} size={19} />
            ) : isDraggable ? (
              <span
                className="text-slate-300 group-hover:text-slate-500 transition-colors"
                title="Kéo thả thẻ sang cột khác"
              >
                <GripVertical size={14} />
              </span>
            ) : null}
          </div>
        </div>

        {/* Tiêu đề & Milestone */}
        <div className="space-y-1">
          <h4 className="text-[13px] font-extrabold text-slate-900 leading-snug line-clamp-2 group-hover:text-[#0F2557] transition-colors">
            {task.title}
          </h4>
          {task.milestoneTitle && (
            <p className="text-[11px] text-slate-500 truncate" title={task.milestoneTitle}>
              {task.milestoneTitle}
            </p>
          )}
        </div>

        {/* Cảnh báo phản hồi trả về chỉnh sửa (nếu có) */}
        {hasReworkFeedback && (
          <div className="flex items-start gap-1.5 px-2.5 py-1.5 rounded-xl bg-rose-50 border border-rose-200/90 text-[10.5px] text-rose-800 leading-snug">
            <AlertCircle size={12} className="text-rose-600 shrink-0 mt-0.5" />
            <span className="line-clamp-2">
              <strong>Cần chỉnh sửa:</strong> {task.reviewNote}
            </span>
          </div>
        )}

        {/* Thanh tiến độ giờ công mini (chỉ dùng scaleX GPU) */}
        {(task.status === 'IN_PROGRESS' || hasLogged || estHrs > 0) && (
          <div className="space-y-1">
            <div className="flex items-center justify-between text-[10.5px] tabular-nums">
              <span
                className={`inline-flex items-center gap-1 font-bold ${
                  isOverEstimate
                    ? 'text-amber-700'
                    : hasLogged
                      ? 'text-emerald-700'
                      : 'text-slate-500'
                }`}
              >
                <Clock size={11} />
                <span>
                  {hasLogged || task.status === 'IN_PROGRESS'
                    ? `${formatHours(loggedHrs)} / ${formatHours(estHrs)}`
                    : `${formatHours(estHrs)} dự toán`}
                </span>
              </span>
              {task.dueDate && (
                <span
                  className={`inline-flex items-center gap-1 font-semibold ${
                    overdue ? 'text-rose-600' : 'text-slate-400'
                  }`}
                >
                  <Calendar size={10} />
                  <span>{formatDateVN(task.dueDate)}</span>
                </span>
              )}
            </div>
            {(task.status === 'IN_PROGRESS' || hasLogged) && estHrs > 0 && (
              <div className="h-1.5 w-full rounded-full bg-slate-100 overflow-hidden">
                <motion.div
                  initial={false}
                  animate={{ scaleX: Math.max(0.03, ratio) }}
                  transition={{ duration: 0.35, ease: EASE_OUT_STRONG }}
                  style={{ transformOrigin: 'left center' }}
                  className={`h-full w-full rounded-full ${
                    isOverEstimate
                      ? 'bg-amber-500'
                      : isDone
                        ? 'bg-emerald-500'
                        : 'bg-blue-600'
                  }`}
                />
              </div>
            )}
          </div>
        )}

        {/* Meta strip: Ưu tiên + Link PR + Phản hồi duyệt */}
        <div className="flex items-center justify-between gap-2 flex-wrap">
          <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${prio.pill}`}>
            {prio.label}
          </span>
          <div className="flex items-center gap-2 text-[10.5px] text-slate-400">
            {task.deliverableUrl && (
              <a
                href={task.deliverableUrl}
                target="_blank"
                rel="noreferrer"
                onClick={(e) => e.stopPropagation()}
                title="Mở Link PR / Kết quả đã nộp"
                className="inline-flex items-center gap-0.5 text-blue-600 hover:text-blue-800 font-bold"
              >
                <span>PR</span>
                <ExternalLink size={10} />
              </a>
            )}
            {task.reviewNote && isDone && (
              <span
                title={`Phản hồi duyệt (${task.reviewedByName || 'Tech Lead'}): ${task.reviewNote}`}
                className="inline-flex items-center gap-0.5 text-emerald-600 font-semibold"
              >
                <MessageSquare size={11} />
                <span>Đã duyệt</span>
              </span>
            )}
          </div>
        </div>

        {/* Chân thẻ: Hành động nhanh 1 chạm */}
        {!isOverlay && (
          <div
            className="pt-2 border-t border-slate-100 flex items-center justify-between gap-1.5 flex-wrap"
            onClick={(e) => e.stopPropagation()}
          >
            {task.status === 'TODO' && (
              <button
                type="button"
                disabled={isBusy}
                onClick={() => onStartTask?.(task)}
                className="w-full inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-[11px] font-bold shadow-2xs cursor-pointer disabled:opacity-50"
              >
                <Play size={12} />
                <span>{isBusy ? 'Đang chuyển...' : 'Bắt đầu làm'}</span>
              </button>
            )}

            {task.status === 'IN_PROGRESS' && (
              <>
                {onQuickWorklog && (
                  <button
                    type="button"
                    onClick={() => onQuickWorklog(task)}
                    className={`inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl text-[11px] font-bold cursor-pointer ${
                      hasLogged
                        ? 'bg-blue-50 hover:bg-blue-100 text-blue-800 border border-blue-200/80'
                        : 'bg-slate-100 hover:bg-slate-200 text-slate-700'
                    }`}
                  >
                    {hasLogged ? <Plus size={12} /> : <Clock size={12} />}
                    <span>{hasLogged ? 'Log thêm' : 'Log giờ'}</span>
                  </button>
                )}
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={() => onOpenSubmit?.(task)}
                  className="flex-1 inline-flex items-center justify-center gap-1 px-2.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold shadow-2xs cursor-pointer disabled:opacity-50"
                >
                  <Send size={11} />
                  <span>Gửi duyệt</span>
                </button>
              </>
            )}

            {task.status === 'IN_REVIEW' && (
              <span className="inline-flex items-center gap-1.5 text-[11px] font-bold text-amber-700">
                <Clock size={12} />
                <span>Chờ Tech Lead / Quản lý duyệt</span>
              </span>
            )}

            {task.status === 'DONE' && (
              <span className="inline-flex items-center gap-1.5 text-[11px] font-bold text-emerald-700">
                <CheckCircle2 size={13} />
                <span>Đã đồng bộ tiến độ Sprint</span>
              </span>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

/**
 * Thẻ Kanban có hỗ trợ kéo-thả (@dnd-kit) + layout spring (framer-motion) + hiệu ứng spark/shake.
 */
export default function SprintTaskKanbanCard({
  task,
  index = 0,
  staggerMount = false,
  isBusy = false,
  isShaking = false,
  celebrateTier = null,
  reworkPulse = false,
  onOpenDetail,
  onStartTask,
  onOpenSubmit,
  onQuickWorklog,
  onNavigateProject,
}) {
  const prefersReduced = useReducedMotion();
  const isDraggable = task.status !== 'DONE' && !isBusy;

  const { attributes, listeners, setNodeRef, isDragging } = useDraggable({
    id: String(task.id),
    disabled: !isDraggable,
    data: { task },
  });

  const cappedDelay = staggerMount && !prefersReduced ? Math.min(index, 5) * 0.035 : 0;

  return (
    <motion.div
      ref={setNodeRef}
      layout={prefersReduced ? false : 'position'}
      initial={prefersReduced ? { opacity: 0 } : { opacity: 0, y: 10, scale: 0.96 }}
      animate={
        isShaking && !prefersReduced
          ? {
              opacity: 1,
              y: 0,
              scale: 1,
              x: [0, -8, 8, -5, 5, -2, 0],
              transition: { duration: 0.38, ease: EASE_OUT_STRONG },
            }
          : {
              opacity: isDragging ? 0.35 : 1,
              y: 0,
              scale: 1,
              x: 0,
              transition: { ...SPRING_CARD, delay: cappedDelay },
            }
      }
      exit={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.94, transition: { duration: 0.16, ease: EASE_OUT_STRONG } }}
      className={`relative touch-none ${isDraggable ? 'cursor-grab active:cursor-grabbing' : ''}`}
      {...(isDraggable ? { ...attributes, ...listeners } : {})}
    >
      {/* Sóng lan tỏa & tia spark khi thẻ vừa hạ cánh sang trạng thái mới */}
      <CardSparkBurst tier={celebrateTier || 'IN_PROGRESS'} active={Boolean(celebrateTier)} />

      {isDragging ? (
        <div className="rounded-2xl border-2 border-dashed border-blue-300 bg-blue-50/35 p-3 opacity-80">
          <div className="space-y-1.5">
            <div className="h-3 w-24 rounded bg-blue-200/60" />
            <p className="text-xs font-bold text-blue-900/60 line-clamp-2">{task.title}</p>
          </div>
        </div>
      ) : (
        <CardBody
          task={task}
          isDraggable={isDraggable}
          isBusy={isBusy}
          celebrateTier={celebrateTier}
          reworkPulse={reworkPulse}
          onOpenDetail={onOpenDetail}
          onStartTask={onStartTask}
          onOpenSubmit={onOpenSubmit}
          onQuickWorklog={onQuickWorklog}
          onNavigateProject={onNavigateProject}
        />
      )}
    </motion.div>
  );
}

/**
 * Bản xem trước bám con trỏ 1:1 bên trong DragOverlay (nghiêng nhẹ 2.2deg, phóng 1.03x).
 */
export function SprintTaskDragOverlayCard({ task }) {
  const prefersReduced = useReducedMotion();
  if (!task) return null;

  return (
    <motion.div
      initial={prefersReduced ? false : { scale: 1, rotate: 0 }}
      animate={prefersReduced ? { scale: 1 } : { scale: 1.03, rotate: 2.2 }}
      transition={{ duration: 0.16, ease: EASE_OUT_STRONG }}
      className="w-[280px] sm:w-[300px] pointer-events-none"
    >
      <CardBody task={task} isOverlay isDraggable />
    </motion.div>
  );
}
