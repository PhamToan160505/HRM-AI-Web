import React from 'react';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import {
  X,
  FolderGit2,
  Sparkles,
  Clock,
  Calendar,
  ExternalLink,
  Play,
  Send,
  Plus,
  RotateCcw,
  CheckCircle2,
  MessageSquare,
  FileText,
  ArrowUpRight,
} from 'lucide-react';
import { formatDateVN, formatHours } from '../techHelpers';
import { AnimatedCheckBadge } from './SprintTaskCelebration';
import { EASE_OUT_STRONG, SPRING_MODAL } from './sprintTaskMotion';

const STATUS_BADGE_MAP = {
  TODO: { label: 'Chờ làm', cls: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang làm', cls: 'bg-blue-50 text-blue-800 border-blue-200' },
  IN_REVIEW: { label: 'Chờ duyệt (Quality Gate)', cls: 'bg-amber-50 text-amber-800 border-amber-300' },
  DONE: { label: 'Đã hoàn tất', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

const PRIORITY_BADGE_MAP = {
  URGENT: { label: 'Ưu tiên khẩn cấp', cls: 'bg-rose-50 text-rose-700 border-rose-200' },
  CRITICAL: { label: 'Ưu tiên khẩn cấp', cls: 'bg-rose-50 text-rose-700 border-rose-200' },
  HIGH: { label: 'Ưu tiên cao', cls: 'bg-amber-50 text-amber-800 border-amber-200' },
  MEDIUM: { label: 'Ưu tiên trung bình', cls: 'bg-blue-50 text-blue-700 border-blue-200' },
  LOW: { label: 'Ưu tiên thấp', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

/**
 * Popup chi tiết thẻ nhiệm vụ kiểu Trello (portal độc lập, z-[10000], chỉ đóng qua nút X / Đóng).
 */
export default function SprintTaskDetailModal({
  task,
  isBusy = false,
  onClose,
  onNavigateProject,
  onStartTask,
  onOpenSubmit,
  onRecallToInProgress,
  onQuickWorklog,
}) {
  const prefersReduced = useReducedMotion();
  if (typeof document === 'undefined') return null;

  const st = task ? STATUS_BADGE_MAP[task.status] || STATUS_BADGE_MAP.TODO : null;
  const prio = task ? PRIORITY_BADGE_MAP[(task.priority || 'MEDIUM').toUpperCase()] || PRIORITY_BADGE_MAP.MEDIUM : null;
  const loggedHrs = Number(task?.loggedHours || 0);
  const estHrs = Number(task?.estimatedHours || 0);
  const hasLogged = (task?.worklogCount || 0) > 0 || loggedHrs > 0;
  const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
  const ratio = estHrs > 0 ? Math.min(1, loggedHrs / estHrs) : hasLogged ? 1 : 0;

  return createPortal(
    <AnimatePresence>
      {task && (
        <motion.div
          key="task-detail-backdrop"
          data-tech-modal="true"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.2, ease: EASE_OUT_STRONG }}
          className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
        >
          <motion.div
            key={`task-detail-${task.id}`}
            role="dialog"
            aria-modal="true"
            aria-label={task.title}
            onClick={(e) => e.stopPropagation()}
            initial={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.95, y: 14 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.96, y: 10 }}
            transition={prefersReduced ? { duration: 0.15 } : SPRING_MODAL}
            className="bg-white rounded-2xl shadow-2xl w-full max-w-xl border border-slate-200 overflow-hidden my-auto"
          >
            {/* Header */}
            <div className="px-5 py-4 bg-gradient-to-r from-[#0F2557] to-[#1E3A8A] text-white flex items-start justify-between gap-3">
              <div className="space-y-1.5 min-w-0 flex-1">
                <div className="flex items-center gap-2 flex-wrap">
                  <button
                    type="button"
                    onClick={() => {
                      onClose?.();
                      onNavigateProject?.(task.projectId);
                    }}
                    className="inline-flex items-center gap-1 font-mono text-[11px] font-bold px-2 py-0.5 rounded-md bg-white/15 hover:bg-white/25 text-white border border-white/20 cursor-pointer"
                  >
                    <FolderGit2 size={11} />
                    <span>{task.projectCode}</span>
                    <ArrowUpRight size={11} />
                  </button>
                  {task.sprintCode && (
                    <span className="text-[11px] font-semibold px-2 py-0.5 rounded-md bg-white/10 text-blue-100 border border-white/15">
                      {task.sprintCode}
                    </span>
                  )}
                  {task.aiGenerated && (
                    <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-400/25 text-indigo-100 border border-indigo-300/30">
                      <Sparkles size={10} />
                      <span>AI gợi ý phân công</span>
                    </span>
                  )}
                </div>
                <h3 className="text-base font-extrabold leading-snug">{task.title}</h3>
                {task.milestoneTitle && (
                  <p className="text-[11px] text-blue-100/90">
                    Milestone: <strong className="text-white">{task.milestoneTitle}</strong>
                  </p>
                )}
              </div>
              <button
                type="button"
                onClick={onClose}
                className="p-1.5 rounded-lg text-white/75 hover:text-white hover:bg-white/10 cursor-pointer shrink-0"
                aria-label="Đóng chi tiết nhiệm vụ"
              >
                <X size={18} />
              </button>
            </div>

            {/* Body */}
            <div className="p-5 space-y-4 text-xs max-h-[72vh] overflow-y-auto">
              {/* Trạng thái + Ưu tiên + Hạn chót */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2 flex-wrap">
                  {task.status === 'DONE' && <AnimatedCheckBadge size={18} />}
                  <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${st.cls}`}>
                    {st.label}
                  </span>
                  <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${prio.cls}`}>
                    {prio.label}
                  </span>
                </div>
                {task.dueDate && (
                  <span className="inline-flex items-center gap-1.5 text-[11px] font-semibold text-slate-600 tabular-nums">
                    <Calendar size={13} className="text-slate-400" />
                    <span>Hạn hoàn thành: {formatDateVN(task.dueDate)}</span>
                  </span>
                )}
              </div>

              {/* Mô tả */}
              <div className="space-y-1.5">
                <span className="inline-flex items-center gap-1.5 text-[11px] font-bold text-slate-500 uppercase tracking-wide">
                  <FileText size={12} />
                  <span>Mô tả yêu cầu công việc</span>
                </span>
                <p className="rounded-xl bg-slate-50 border border-slate-200/80 p-3 text-slate-700 leading-relaxed whitespace-pre-line">
                  {task.description || 'Chưa có mô tả bổ sung cho nhiệm vụ này.'}
                </p>
              </div>

              {/* Thẻ tiến độ giờ công */}
              <div className="rounded-xl bg-slate-50 border border-slate-200/80 p-3.5 space-y-2">
                <div className="flex items-center justify-between gap-2 flex-wrap">
                  <div className="flex items-center gap-2">
                    <Clock size={14} className={isOverEstimate ? 'text-amber-600' : 'text-blue-600'} />
                    <span className="font-bold text-slate-800">Theo dõi giờ công thực tế</span>
                  </div>
                  <div className="flex items-center gap-2">
                    <span
                      className={`text-[11px] font-extrabold tabular-nums px-2 py-0.5 rounded-full border ${
                        isOverEstimate
                          ? 'bg-amber-50 text-amber-800 border-amber-200'
                          : hasLogged
                            ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                            : 'bg-white text-slate-700 border-slate-200'
                      }`}
                    >
                      Đã log {formatHours(loggedHrs)} / {formatHours(estHrs)}
                    </span>
                    {task.status === 'IN_PROGRESS' && onQuickWorklog && (
                      <button
                        type="button"
                        onClick={() => {
                          onClose?.();
                          onQuickWorklog(task);
                        }}
                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-[11px] font-bold cursor-pointer"
                      >
                        {hasLogged ? <Plus size={12} /> : <Clock size={12} />}
                        <span>{hasLogged ? 'Log thêm giờ' : 'Log Worklog'}</span>
                      </button>
                    )}
                  </div>
                </div>
                {estHrs > 0 && (
                  <div className="h-2 w-full rounded-full bg-slate-200/70 overflow-hidden">
                    <motion.div
                      initial={false}
                      animate={{ scaleX: Math.max(hasLogged ? 0.04 : 0, ratio) }}
                      transition={{ duration: 0.4, ease: EASE_OUT_STRONG }}
                      style={{ transformOrigin: 'left center' }}
                      className={`h-full w-full rounded-full ${
                        isOverEstimate ? 'bg-amber-500' : task.status === 'DONE' ? 'bg-emerald-500' : 'bg-blue-600'
                      }`}
                    />
                  </div>
                )}
                <p className="text-[11px] text-slate-500 tabular-nums">
                  {hasLogged
                    ? `Đã ghi nhận ${task.worklogCount || 1} lần worklog gắn trực tiếp vào Task này.`
                    : 'Chưa có worklog nào gắn trực tiếp vào Task này.'}
                </p>
              </div>

              {/* Lý do AI phân công */}
              {task.aiAssignmentReason && (
                <div className="rounded-xl bg-blue-50/75 border border-blue-200/80 p-3 text-[11.5px] text-blue-950 leading-relaxed">
                  <strong className="inline-flex items-center gap-1 text-blue-800 mr-1">
                    <Sparkles size={12} /> Lý do phân công:
                  </strong>
                  {task.aiAssignmentReason}
                </div>
              )}

              {/* Kết quả bàn giao & Ghi chú kỹ sư */}
              {(task.deliverableUrl || task.employeeNote) && (
                <div className="rounded-xl bg-white border border-slate-200 p-3 space-y-1.5">
                  <span className="text-[11px] font-bold text-slate-500 uppercase tracking-wide block">
                    Kết quả kỹ sư đã nộp
                  </span>
                  {task.deliverableUrl && (
                    <a
                      href={task.deliverableUrl}
                      target="_blank"
                      rel="noreferrer"
                      className="inline-flex items-center gap-1.5 text-xs font-bold text-blue-700 hover:underline break-all"
                    >
                      <ExternalLink size={13} className="shrink-0" />
                      <span>{task.deliverableUrl}</span>
                    </a>
                  )}
                  {task.employeeNote && (
                    <p className="text-[11.5px] text-slate-600 italic leading-relaxed">
                      Ghi chú: {task.employeeNote}
                    </p>
                  )}
                </div>
              )}

              {/* Phản hồi duyệt */}
              {task.reviewNote && (
                <div
                  className={`rounded-xl p-3 text-xs border leading-relaxed ${
                    task.status === 'DONE'
                      ? 'bg-emerald-50 border-emerald-200 text-emerald-950'
                      : 'bg-rose-50 border-rose-200 text-rose-950'
                  }`}
                >
                  <div className="font-bold flex items-center gap-1.5 mb-0.5">
                    <MessageSquare size={13} />
                    <span>Phản hồi duyệt ({task.reviewedByName || 'Tech Lead'}):</span>
                  </div>
                  <p>{task.reviewNote}</p>
                </div>
              )}
            </div>

            {/* Footer Actions */}
            <div className="px-5 py-3.5 bg-slate-50 border-t border-slate-200 flex flex-wrap items-center justify-between gap-2">
              <button
                type="button"
                onClick={onClose}
                className="px-4 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-100 text-xs font-bold text-slate-700 cursor-pointer"
              >
                Đóng
              </button>

              <div className="flex items-center gap-2 flex-wrap">
                {task.status === 'TODO' && (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => {
                      onClose?.();
                      onStartTask?.(task);
                    }}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold shadow-xs cursor-pointer disabled:opacity-50"
                  >
                    <Play size={13} />
                    <span>Bắt đầu làm</span>
                  </button>
                )}

                {task.status === 'IN_PROGRESS' && (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => {
                      onClose?.();
                      onOpenSubmit?.(task);
                    }}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer disabled:opacity-50"
                  >
                    <Send size={13} />
                    <span>Hoàn thành · Gửi duyệt</span>
                  </button>
                )}

                {task.status === 'IN_REVIEW' && (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={() => {
                      onClose?.();
                      onRecallToInProgress?.(task);
                    }}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-amber-50 hover:bg-amber-100 border border-amber-300 text-amber-900 text-xs font-bold cursor-pointer disabled:opacity-50"
                  >
                    <RotateCcw size={13} />
                    <span>Rút về Đang làm để sửa</span>
                  </button>
                )}

                {task.status === 'DONE' && (
                  <span className="inline-flex items-center gap-1.5 text-xs font-bold text-emerald-700 px-2">
                    <CheckCircle2 size={15} />
                    <span>Đã đồng bộ tiến độ Sprint</span>
                  </span>
                )}
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>,
    document.body
  );
}
