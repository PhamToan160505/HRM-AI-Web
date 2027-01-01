import React, { useEffect } from 'react';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion, useReducedMotion } from 'framer-motion';
import {
  X,
  Sparkles,
  Clock,
  Calendar,
  ExternalLink,
  CheckCircle2,
  RotateCcw,
  Pencil,
  Trash2,
  MessageSquare,
  FileText,
  ArrowRight,
  Flag,
  UserCheck,
  AlertTriangle,
  ShieldCheck,
} from 'lucide-react';
import { formatDateVN, formatDateTimeVN, formatHours, PROJECT_ROLE_LABELS } from '../techHelpers';
import { EASE_OUT_STRONG, SPRING_MODAL } from './sprintTaskMotion';

const STATUS_BADGE_MAP = {
  TODO: { label: 'Chờ làm', cls: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang làm', cls: 'bg-blue-50 text-blue-800 border-blue-200' },
  IN_REVIEW: { label: 'Chờ duyệt (Quality Gate)', cls: 'bg-amber-50 text-amber-800 border-amber-300' },
  DONE: { label: 'Hoàn tất', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

const PRIORITY_BADGE_MAP = {
  LOW: { label: 'Thấp', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
  MEDIUM: { label: 'Trung bình', cls: 'bg-sky-50 text-sky-700 border-sky-200' },
  HIGH: { label: 'Cao', cls: 'bg-orange-50 text-orange-700 border-orange-200' },
  CRITICAL: { label: 'Khẩn cấp', cls: 'bg-rose-50 text-rose-700 border-rose-200 font-bold' },
  URGENT: { label: 'Khẩn cấp', cls: 'bg-rose-50 text-rose-700 border-rose-200 font-bold' },
};

function getInitials(name) {
  if (!name) return '?';
  const parts = String(name).trim().split(/\s+/);
  if (parts.length === 1) return parts[0].slice(0, 1).toUpperCase();
  return `${parts[0][0] || ''}${parts[parts.length - 1][0] || ''}`.toUpperCase();
}

function isOverdueTask(task) {
  if (!task?.dueDate || task.status === 'DONE') return false;
  const todayIso = new Date().toISOString().slice(0, 10);
  return String(task.dueDate).slice(0, 10) < todayIso;
}

/**
 * Popup chi tiết Task kiểu Trello trên trang Chi tiết dự án.
 * Tuân thủ chặt: chỉ theo dõi tiến độ + duyệt Quality Gate ở cột IN_REVIEW + Sửa/Xóa khi Sprint chưa khóa.
 * Không chứa nút Bắt đầu / Gửi duyệt; kỹ sư xem task của mình có nút chuyển sang Tab Quản lý Task cá nhân.
 */
export default function ProjectTaskDetailModal({
  task,
  isSprintEditable = false,
  canManageAgile = false,
  canReviewThisTask = false,
  isMyTask = false,
  canOpenMyTasksTab = false,
  busyId = null,
  onClose,
  onApproveReview,
  onRejectReview,
  onEditTask,
  onDeleteTask,
  onGoToMyTasks,
}) {
  const prefersReduced = useReducedMotion();

  useEffect(() => {
    if (!task) return;
    const handleKeyDown = (e) => {
      if (e.key === 'Escape') {
        onClose?.();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [task, onClose]);

  if (typeof document === 'undefined') return null;

  const st = task ? STATUS_BADGE_MAP[task.status] || STATUS_BADGE_MAP.TODO : null;
  const prioKey = task ? String(task.priority || 'MEDIUM').toUpperCase() : 'MEDIUM';
  const prio = PRIORITY_BADGE_MAP[prioKey] || PRIORITY_BADGE_MAP.MEDIUM;
  const loggedHrs = Number(task?.loggedHours || 0);
  const estHrs = Number(task?.estimatedHours || 0);
  const hasLogged = (task?.worklogCount || 0) > 0 || loggedHrs > 0;
  const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
  const ratio = estHrs > 0 ? Math.min(1, loggedHrs / estHrs) : hasLogged ? 1 : 0;
  const overdue = task ? isOverdueTask(task) : false;
  const roleLabel =
    task?.assigneeRole && PROJECT_ROLE_LABELS[task.assigneeRole]
      ? PROJECT_ROLE_LABELS[task.assigneeRole].shortLabel
      : task?.requiredRole && PROJECT_ROLE_LABELS[task.requiredRole]
        ? PROJECT_ROLE_LABELS[task.requiredRole].shortLabel
        : task?.requiredRole || null;
  const milestoneColor = task?._milestoneColor || null;
  const isReviewBusy = task && busyId === `rev-${task.id}`;
  const isDeleteBusy = task && busyId === `del-task-${task.id}`;

  return createPortal(
    <AnimatePresence>
      {task && (
        <motion.div
          key="project-task-detail-backdrop"
          data-tech-modal="true"
          initial={{ opacity: 0 }}
          animate={{ opacity: 1 }}
          exit={{ opacity: 0 }}
          transition={{ duration: 0.18, ease: EASE_OUT_STRONG }}
          className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
        >
          <motion.div
            key={`project-task-detail-${task.id}`}
            role="dialog"
            aria-modal="true"
            aria-label={task.title}
            onClick={(e) => e.stopPropagation()}
            initial={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.96, y: 12 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.97, y: 8 }}
            transition={prefersReduced ? { duration: 0.15 } : SPRING_MODAL}
            className="bg-white rounded-2xl shadow-2xl w-full max-w-xl border border-slate-200 overflow-hidden my-auto"
          >
            {/* Header Navy */}
            <div className="px-5 py-4 bg-gradient-to-r from-[#0F2557] to-[#1E3A8A] text-white flex items-start justify-between gap-3">
              <div className="space-y-1.5 min-w-0 flex-1">
                <div className="flex items-center gap-1.5 flex-wrap">
                  {task._sprintCode && (
                    <span className="font-mono text-[10.5px] font-bold px-2 py-0.5 rounded-md bg-white/15 text-white border border-white/20">
                      {task._sprintCode}
                    </span>
                  )}
                  {task._milestoneTitle && (
                    <span className="inline-flex items-center gap-1 text-[10.5px] font-semibold px-2 py-0.5 rounded-md bg-white/10 text-blue-50 border border-white/20 max-w-[260px]">
                      <span
                        className={`w-2 h-2 rounded-full shrink-0 ${milestoneColor?.dot || 'bg-sky-300'}`}
                      />
                      <span className="truncate">{task._milestoneTitle}</span>
                    </span>
                  )}
                  {task.aiGenerated && (
                    <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-400/25 text-indigo-100 border border-indigo-300/30">
                      <Sparkles size={10} />
                      <span>AI đề xuất</span>
                    </span>
                  )}
                </div>
                <h3 className="text-base font-extrabold leading-snug">{task.title}</h3>
                {task._sprintName && (
                  <p className="text-[11px] text-blue-100/85 truncate">{task._sprintName}</p>
                )}
              </div>
              <button
                type="button"
                onClick={onClose}
                className="p-1.5 rounded-lg text-white/75 hover:text-white hover:bg-white/15 cursor-pointer shrink-0"
                aria-label="Đóng chi tiết Task"
              >
                <X size={18} />
              </button>
            </div>

            {/* Body */}
            <div className="p-5 space-y-4 text-xs max-h-[70vh] overflow-y-auto">
              {/* Trạng thái + Ưu tiên + Hạn chót */}
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2 flex-wrap">
                  <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${st.cls}`}>
                    {st.label}
                  </span>
                  <span className={`text-[11px] font-semibold px-2.5 py-0.5 rounded-full border ${prio.cls}`}>
                    Ưu tiên: {prio.label}
                  </span>
                </div>
                {task.dueDate && (
                  <span
                    className={`inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full border tabular-nums ${
                      overdue
                        ? 'bg-rose-50 text-rose-700 border-rose-200'
                        : 'bg-slate-50 text-slate-600 border-slate-200'
                    }`}
                  >
                    {overdue ? <AlertTriangle size={12} /> : <Calendar size={12} className="text-slate-400" />}
                    <span>
                      {overdue ? `Quá hạn (${formatDateVN(task.dueDate)})` : `Hạn: ${formatDateVN(task.dueDate)}`}
                    </span>
                  </span>
                )}
              </div>

              {/* Người phụ trách & Milestone */}
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                <div className="rounded-xl bg-slate-50 border border-slate-200/80 p-3 flex items-center gap-2.5">
                  <div
                    className={`w-9 h-9 rounded-full flex items-center justify-center text-[11px] font-extrabold shrink-0 ${
                      task.assigneeName
                        ? 'bg-[#0F2557] text-white'
                        : 'bg-slate-200 text-slate-500 border border-dashed border-slate-300'
                    }`}
                  >
                    {task.assigneeName ? getInitials(task.assigneeName) : '?'}
                  </div>
                  <div className="min-w-0">
                    <p className="text-[10.5px] font-semibold text-slate-500 flex items-center gap-1">
                      <UserCheck size={11} className="text-blue-600" />
                      <span>Người phụ trách</span>
                    </p>
                    <p className="text-xs font-extrabold text-slate-900 truncate">
                      {task.assigneeName || 'Chưa phân công'}
                    </p>
                    {roleLabel && (
                      <p className="text-[10.5px] text-slate-500 truncate">{roleLabel}</p>
                    )}
                  </div>
                </div>

                <div className="rounded-xl bg-slate-50 border border-slate-200/80 p-3 flex items-center gap-2.5">
                  <div className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 border ${milestoneColor?.pill || 'bg-blue-50 text-blue-700 border-blue-200'}`}>
                    <Flag size={15} />
                  </div>
                  <div className="min-w-0">
                    <p className="text-[10.5px] font-semibold text-slate-500">Thuộc Milestone</p>
                    <p className="text-xs font-extrabold text-slate-900 truncate" title={task._milestoneTitle || ''}>
                      {task._milestoneTitle || 'Không xác định'}
                    </p>
                    {task.requiredRole && PROJECT_ROLE_LABELS[task.requiredRole] && (
                      <p className="text-[10.5px] text-slate-500 truncate">
                        Vai trò cần: {PROJECT_ROLE_LABELS[task.requiredRole].shortLabel}
                      </p>
                    )}
                  </div>
                </div>
              </div>

              {/* Mô tả */}
              <div className="space-y-1.5">
                <span className="inline-flex items-center gap-1.5 text-[11px] font-bold text-slate-500 uppercase tracking-wide">
                  <FileText size={12} />
                  <span>Mô tả yêu cầu công việc</span>
                </span>
                <p className="rounded-xl bg-slate-50 border border-slate-200/80 p-3 text-slate-700 leading-relaxed whitespace-pre-line">
                  {task.description || 'Chưa có mô tả chi tiết cho Task này.'}
                </p>
              </div>

              {/* Theo dõi giờ công thực tế */}
              <div className="rounded-xl bg-slate-50 border border-slate-200/80 p-3.5 space-y-2">
                <div className="flex items-center justify-between gap-2 flex-wrap">
                  <div className="flex items-center gap-2">
                    <Clock size={14} className={isOverEstimate ? 'text-amber-600' : 'text-blue-600'} />
                    <span className="font-bold text-slate-800">Tiến độ giờ công thực tế</span>
                  </div>
                  <span
                    className={`text-[11px] font-extrabold tabular-nums px-2 py-0.5 rounded-full border ${
                      isOverEstimate
                        ? 'bg-amber-50 text-amber-800 border-amber-300'
                        : hasLogged
                          ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          : 'bg-white text-slate-700 border-slate-200'
                    }`}
                  >
                    Đã log {formatHours(loggedHrs)} / {formatHours(estHrs)}
                  </span>
                </div>
                {estHrs > 0 && (
                  <div className="h-2 w-full rounded-full bg-slate-200/80 overflow-hidden">
                    <motion.div
                      initial={false}
                      animate={{ scaleX: Math.max(hasLogged ? 0.04 : 0, ratio) }}
                      transition={{ duration: 0.35, ease: EASE_OUT_STRONG }}
                      style={{ transformOrigin: 'left center' }}
                      className={`h-full w-full rounded-full ${
                        isOverEstimate ? 'bg-amber-500' : task.status === 'DONE' ? 'bg-emerald-500' : 'bg-blue-600'
                      }`}
                    />
                  </div>
                )}
                <p className="text-[11px] text-slate-500 tabular-nums">
                  {hasLogged
                    ? `Đã ghi nhận ${task.worklogCount || 1} lần Worklog gắn trực tiếp vào Task này.${
                        isOverEstimate ? ' Lưu ý: Số giờ đã log đang vượt dự toán.' : ''
                      }`
                    : 'Chưa có bản ghi Worklog nào cho Task này.'}
                </p>
              </div>

              {/* Lý do AI phân công */}
              {task.aiAssignmentReason && (
                <div className="rounded-xl bg-blue-50/75 border border-blue-200/80 p-3 text-[11.5px] text-blue-950 leading-relaxed">
                  <strong className="inline-flex items-center gap-1 text-blue-800 mr-1">
                    <Sparkles size={12} /> Lý do AI phân công:
                  </strong>
                  {task.aiAssignmentReason}
                </div>
              )}

              {/* Kết quả kỹ sư nộp */}
              {(task.deliverableUrl || task.employeeNote) && (
                <div className="rounded-xl bg-white border border-slate-200 p-3 space-y-1.5">
                  <span className="text-[11px] font-bold text-slate-500 uppercase tracking-wide block">
                    Kết quả kỹ sư bàn giao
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
                      Báo cáo: &ldquo;{task.employeeNote}&rdquo;
                    </p>
                  )}
                </div>
              )}

              {/* Nhận xét duyệt Quality Gate */}
              {task.reviewNote && (
                <div
                  className={`rounded-xl border p-3 space-y-1 ${
                    task.status === 'DONE'
                      ? 'bg-emerald-50/75 border-emerald-200 text-emerald-950'
                      : 'bg-rose-50/75 border-rose-200 text-rose-950'
                  }`}
                >
                  <div className="flex items-center justify-between gap-2 flex-wrap">
                    <span className="inline-flex items-center gap-1.5 text-[11px] font-bold">
                      <MessageSquare size={12} />
                      <span>
                        Nhận xét duyệt ({task.reviewedByName || 'Tech Lead'})
                      </span>
                    </span>
                    {task.reviewedAt && (
                      <span className="text-[10.5px] opacity-75 tabular-nums">
                        {formatDateTimeVN(task.reviewedAt)}
                      </span>
                    )}
                  </div>
                  <p className="text-[11.5px] leading-relaxed">{task.reviewNote}</p>
                </div>
              )}

              {/* Nhắc quy tắc 4 mắt cho người quản lý nhưng trùng assignee */}
              {isSprintEditable && task.status === 'IN_REVIEW' && canManageAgile && !canReviewThisTask && (
                <div className="rounded-xl bg-amber-50 border border-amber-200 p-3 flex items-start gap-2 text-[11.5px] text-amber-900">
                  <ShieldCheck size={15} className="text-amber-600 shrink-0 mt-0.5" />
                  <span>
                    Theo <strong>nguyên tắc 4 mắt (Quality Gate)</strong>, bạn không tự duyệt Task do chính mình thực hiện.
                    Vui lòng chờ <strong>Trưởng phòng</strong> hoặc <strong>Giám đốc Công nghệ</strong> phê duyệt.
                  </span>
                </div>
              )}
            </div>

            {/* Footer hành động */}
            <div className="px-5 py-3.5 bg-slate-50 border-t border-slate-200 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 flex-wrap">
                {canManageAgile && isSprintEditable && (
                  <>
                    <button
                      type="button"
                      onClick={() => onEditTask?.(task)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white hover:bg-blue-50 text-slate-700 hover:text-blue-800 border border-slate-200 hover:border-blue-200 text-xs font-bold cursor-pointer"
                    >
                      <Pencil size={13} />
                      <span>Sửa Task</span>
                    </button>
                    <button
                      type="button"
                      disabled={isDeleteBusy}
                      onClick={() => onDeleteTask?.(task)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white hover:bg-rose-50 text-rose-700 border border-rose-200 text-xs font-bold cursor-pointer disabled:opacity-50"
                    >
                      <Trash2 size={13} />
                      <span>Xóa Task</span>
                    </button>
                  </>
                )}

                {isMyTask && isSprintEditable && task.status !== 'DONE' && canOpenMyTasksTab && (
                  <button
                    type="button"
                    onClick={() => onGoToMyTasks?.()}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold cursor-pointer"
                  >
                    <span>Mở tại Tab Quản lý Task của tôi</span>
                    <ArrowRight size={13} />
                  </button>
                )}
              </div>

              <div className="flex items-center gap-2 flex-wrap ml-auto">
                {isSprintEditable && task.status === 'IN_REVIEW' && canReviewThisTask && (
                  <>
                    <button
                      type="button"
                      disabled={isReviewBusy}
                      onClick={() => onRejectReview?.(task)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 text-xs font-bold cursor-pointer disabled:opacity-50"
                    >
                      <RotateCcw size={13} />
                      <span>Trả lại sửa</span>
                    </button>
                    <button
                      type="button"
                      disabled={isReviewBusy}
                      onClick={() => onApproveReview?.(task)}
                      className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer disabled:opacity-50"
                    >
                      <CheckCircle2 size={14} />
                      <span>Duyệt DONE</span>
                    </button>
                  </>
                )}
                <button
                  type="button"
                  onClick={onClose}
                  className="px-3.5 py-1.5 rounded-xl bg-slate-200/80 hover:bg-slate-300/80 text-slate-800 text-xs font-bold cursor-pointer"
                >
                  Đóng
                </button>
              </div>
            </div>
          </motion.div>
        </motion.div>
      )}
    </AnimatePresence>,
    document.body
  );
}
