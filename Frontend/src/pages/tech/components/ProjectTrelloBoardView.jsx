import React, { useMemo, useState } from 'react';
import {
  DndContext,
  DragOverlay,
  KeyboardSensor,
  PointerSensor,
  closestCorners,
  useDraggable,
  useDroppable,
  useSensor,
  useSensors,
} from '@dnd-kit/core';
import {
  Calendar,
  CheckCircle2,
  Clock,
  Columns4,
  ExternalLink,
  GripVertical,
  Lock,
  MessageSquare,
  Minimize2,
  Pencil,
  Plus,
  RotateCcw,
  Sparkles,
  Trash2,
} from 'lucide-react';
import { formatDateVN, formatHours } from '../techHelpers';

const COLUMNS = [
  {
    key: 'TODO',
    label: 'Chờ làm',
    dot: 'bg-slate-400',
    shell: 'bg-slate-50/90 border-slate-200/90',
    headerText: 'text-slate-800',
    countCls: 'bg-slate-200/80 text-slate-700',
    collapsedBg: 'bg-slate-50/80 border-slate-200/80',
  },
  {
    key: 'IN_PROGRESS',
    label: 'Đang làm',
    dot: 'bg-blue-600',
    shell: 'bg-blue-50/40 border-blue-200/80',
    headerText: 'text-[#0F2557]',
    countCls: 'bg-blue-100 text-blue-800',
    collapsedBg: 'bg-blue-50/35 border-blue-200/70',
    validOver: 'border-rose-500 bg-rose-50/80 ring-2 ring-rose-400/40',
    dropHint: 'Thả vào đây để trả lại chỉnh sửa',
    dropPill: 'border-rose-300 bg-white text-rose-700',
  },
  {
    key: 'IN_REVIEW',
    label: 'Chờ duyệt',
    dot: 'bg-amber-500',
    shell: 'bg-amber-50/45 border-amber-200/90',
    headerText: 'text-amber-900',
    countCls: 'bg-amber-100 text-amber-800',
    collapsedBg: 'bg-amber-50/35 border-amber-200/70',
  },
  {
    key: 'DONE',
    label: 'Hoàn tất',
    dot: 'bg-emerald-500',
    shell: 'bg-emerald-50/40 border-emerald-200/80',
    headerText: 'text-emerald-900',
    countCls: 'bg-emerald-100 text-emerald-800',
    collapsedBg: 'bg-emerald-50/40 border-emerald-200/80',
    validOver: 'border-emerald-500 bg-emerald-50/85 ring-2 ring-emerald-400/45',
    dropHint: 'Thả vào đây để duyệt DONE',
    dropPill: 'border-emerald-300 bg-white text-emerald-800',
  },
];

const PRIORITY_STYLE = {
  CRITICAL: { stripe: 'bg-rose-600', pill: 'bg-rose-50 text-rose-700 border-rose-200 font-bold', label: 'Khẩn cấp' },
  URGENT: { stripe: 'bg-rose-600', pill: 'bg-rose-50 text-rose-700 border-rose-200 font-bold', label: 'Khẩn cấp' },
  HIGH: { stripe: 'bg-orange-500', pill: 'bg-orange-50 text-orange-700 border-orange-200', label: 'Cao' },
  MEDIUM: { stripe: 'bg-sky-500', pill: 'bg-sky-50 text-sky-700 border-sky-200', label: 'Trung bình' },
  LOW: { stripe: 'bg-slate-300', pill: 'bg-slate-100 text-slate-600 border-slate-200', label: 'Thấp' },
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

function sumColumnHours(list) {
  let est = 0;
  let logged = 0;
  for (const t of list) {
    est += Number(t.estimatedHours || 0);
    logged += Number(t.loggedHours || 0);
  }
  return { est, logged };
}

function ProjectTrelloCardBody({
  task,
  isOverlay = false,
  canDragForReview = false,
  canMutateSprint = false,
  isSprintEditable = false,
  canManageAgile = false,
  canReviewThisTask = false,
  busyId = null,
  onOpenDetail,
  onApproveReview,
  onRejectReview,
  onEditTask,
  onDeleteTask,
}) {
  const prioKey = String(task.priority || 'MEDIUM').toUpperCase();
  const prio = PRIORITY_STYLE[prioKey] || PRIORITY_STYLE.MEDIUM;
  const isDone = task.status === 'DONE';
  const isInReview = task.status === 'IN_REVIEW';
  const overdue = isOverdueTask(task);
  const loggedHrs = Number(task.loggedHours || 0);
  const estHrs = Number(task.estimatedHours || 0);
  const hasLogged = (task.worklogCount || 0) > 0 || loggedHrs > 0;
  const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
  const ratio = estHrs > 0 ? Math.min(1, loggedHrs / estHrs) : hasLogged ? 1 : 0;
  const msColor = task._milestoneColor || null;
  const isDeleteBusy = busyId === `del-task-${task.id}`;
  const isReviewBusy = busyId === `rev-${task.id}`;

  return (
    <div
      role={isOverlay ? undefined : 'button'}
      tabIndex={isOverlay ? undefined : 0}
      onClick={() => {
        if (!isOverlay) onOpenDetail?.(task);
      }}
      onKeyDown={(e) => {
        if (!isOverlay && (e.key === 'Enter' || e.key === ' ')) {
          e.preventDefault();
          onOpenDetail?.(task);
        }
      }}
      className={`group relative overflow-hidden rounded-xl bg-white border transition ${
        isOverlay
          ? 'border-blue-400 shadow-2xl ring-2 ring-blue-500/25 cursor-grabbing rotate-[0.8deg]'
          : isInReview
            ? 'border-amber-300/90 hover:border-amber-400 shadow-2xs hover:shadow-sm cursor-pointer'
            : 'border-slate-200/90 hover:border-blue-300 shadow-2xs hover:shadow-sm cursor-pointer'
      }`}
    >
      {/* Dải màu ưu tiên 3px bên trái */}
      <div className={`absolute left-0 top-0 bottom-0 w-[3px] ${isDone ? 'bg-emerald-500' : prio.stripe}`} />

      <div className="pl-3 pr-2.5 py-2.5 space-y-2">
        {/* Hàng 1: Nhãn Milestone + Ưu tiên + AI + Actions / Grip / Check */}
        <div className="flex items-start justify-between gap-1.5">
          <div className="flex items-center gap-1 flex-wrap min-w-0">
            {task._milestoneTitle && (
              <span
                title={`Milestone: ${task._milestoneTitle}`}
                className={`inline-flex items-center gap-1 text-[10px] font-bold px-1.5 py-0.5 rounded-md border max-w-[165px] ${
                  msColor?.pill || 'bg-blue-50 text-blue-800 border-blue-200'
                }`}
              >
                <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${msColor?.dot || 'bg-blue-600'}`} />
                <span className="truncate">{task._milestoneTitle}</span>
              </span>
            )}
            <span className={`text-[10px] px-1.5 py-0.5 rounded-md border ${prio.pill}`}>
              {prio.label}
            </span>
            {task.aiGenerated && (
              <span
                title={
                  task.aiAssignmentReason
                    ? `AI đề xuất: ${task.aiAssignmentReason}`
                    : 'Task được tạo từ đề xuất AI Copilot'
                }
                className="inline-flex items-center gap-0.5 text-[10px] font-bold px-1.5 py-0.5 rounded-md bg-indigo-50 text-indigo-700 border border-indigo-200/80"
              >
                <Sparkles size={9} />
                <span>AI</span>
              </span>
            )}
          </div>

          <div className="flex items-center gap-0.5 shrink-0">
            {!isOverlay && canMutateSprint && (
              <div className="flex items-center gap-0.5 opacity-100 sm:opacity-0 sm:group-hover:opacity-100 sm:focus-within:opacity-100 transition-opacity">
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    onEditTask?.(task);
                  }}
                  title="Sửa Task"
                  aria-label={`Sửa Task ${task.title}`}
                  className="p-1 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-md cursor-pointer"
                >
                  <Pencil size={12} />
                </button>
                <button
                  type="button"
                  disabled={isDeleteBusy}
                  onClick={(e) => {
                    e.stopPropagation();
                    onDeleteTask?.(task);
                  }}
                  title="Xóa Task"
                  aria-label={`Xóa Task ${task.title}`}
                  className="p-1 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-md cursor-pointer disabled:opacity-50"
                >
                  <Trash2 size={12} />
                </button>
              </div>
            )}
            {canDragForReview ? (
              <span
                title="Kéo sang Hoàn tất để duyệt DONE hoặc kéo về Đang làm để trả lại sửa"
                className="text-amber-500/80 group-hover:text-amber-700 pl-0.5"
              >
                <GripVertical size={13} />
              </span>
            ) : isDone ? (
              <CheckCircle2 size={14} className="text-emerald-600 shrink-0 ml-0.5" />
            ) : null}
          </div>
        </div>

        {/* Hàng 2: Tiêu đề Task */}
        <h4 className="text-[12.5px] font-bold text-slate-900 leading-snug line-clamp-2 group-hover:text-[#0F2557] transition-colors">
          {task.title}
        </h4>

        {/* Hàng 3: Avatar + Tên người phụ trách + Hạn chót */}
        <div className="flex items-center justify-between gap-2 text-[11px]">
          <div className="flex items-center gap-1.5 min-w-0">
            <span
              className={`w-6 h-6 rounded-full flex items-center justify-center text-[9.5px] font-extrabold shrink-0 ${
                task.assigneeName
                  ? 'bg-[#0F2557] text-white'
                  : 'bg-slate-200 text-slate-500 border border-dashed border-slate-300'
              }`}
              title={task.assigneeName || 'Chưa phân công'}
            >
              {task.assigneeName ? getInitials(task.assigneeName) : '?'}
            </span>
            <span className="truncate font-semibold text-slate-700">
              {task.assigneeName || 'Chưa phân công'}
            </span>
          </div>
          {task.dueDate && (
            <span
              className={`inline-flex items-center gap-0.5 shrink-0 tabular-nums font-semibold text-[10.5px] ${
                overdue ? 'text-rose-600' : 'text-slate-400'
              }`}
              title={overdue ? 'Task đã quá hạn hoàn thành' : 'Hạn hoàn thành'}
            >
              <Calendar size={10} />
              <span>{formatDateVN(task.dueDate).slice(0, 5)}</span>
            </span>
          )}
        </div>

        {/* Hàng 4: Tiến độ giờ công + Link PR / Nhận xét */}
        <div className="space-y-1">
          <div className="flex items-center justify-between gap-2 text-[10.5px] tabular-nums">
            <span
              className={`inline-flex items-center gap-1 font-bold ${
                isOverEstimate ? 'text-amber-700' : hasLogged ? 'text-emerald-700' : 'text-slate-500'
              }`}
            >
              <Clock size={10.5} />
              <span>
                {hasLogged ? `${formatHours(loggedHrs)} / ${formatHours(estHrs)}` : `${formatHours(estHrs)} dự toán`}
              </span>
            </span>
            <div className="flex items-center gap-2 text-slate-400">
              {task.deliverableUrl && (
                <a
                  href={task.deliverableUrl}
                  target="_blank"
                  rel="noreferrer"
                  onClick={(e) => e.stopPropagation()}
                  title="Mở Link PR / Kết quả bàn giao"
                  className="inline-flex items-center gap-0.5 text-blue-600 hover:text-blue-800 font-bold"
                >
                  <span>PR</span>
                  <ExternalLink size={10} />
                </a>
              )}
              {task.reviewNote && (
                <span
                  title={`Nhận xét duyệt (${task.reviewedByName || 'Tech Lead'}): ${task.reviewNote}`}
                  className={`inline-flex items-center gap-0.5 font-semibold ${
                    isDone ? 'text-emerald-600' : 'text-rose-600'
                  }`}
                >
                  <MessageSquare size={10.5} />
                </span>
              )}
            </div>
          </div>
          {estHrs > 0 && hasLogged && (
            <div className="h-1 w-full rounded-full bg-slate-100 overflow-hidden">
              <div
                className={`h-full rounded-full transition-all duration-300 ${
                  isOverEstimate ? 'bg-amber-500' : isDone ? 'bg-emerald-500' : 'bg-blue-600'
                }`}
                style={{ width: `${Math.max(4, Math.round(ratio * 100))}%` }}
              />
            </div>
          )}
        </div>

        {/* Hàng hành động Quality Gate CHỈ ở cột Chờ duyệt (IN_REVIEW) */}
        {!isOverlay && isInReview && isSprintEditable && canReviewThisTask && (
          <div className="pt-2 border-t border-amber-100 flex items-center gap-1.5">
            <button
              type="button"
              disabled={isReviewBusy}
              onClick={(e) => {
                e.stopPropagation();
                onApproveReview?.(task);
              }}
              className="flex-1 inline-flex items-center justify-center gap-1 px-2 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer disabled:opacity-50"
            >
              <CheckCircle2 size={12} />
              <span>Duyệt DONE</span>
            </button>
            <button
              type="button"
              disabled={isReviewBusy}
              onClick={(e) => {
                e.stopPropagation();
                onRejectReview?.(task);
              }}
              className="inline-flex items-center justify-center gap-1 px-2 py-1.5 rounded-lg bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 text-[11px] font-bold cursor-pointer disabled:opacity-50"
            >
              <RotateCcw size={11} />
              <span>Trả sửa</span>
            </button>
          </div>
        )}
        {!isOverlay && isInReview && isSprintEditable && canManageAgile && !canReviewThisTask && (
          <div
            title="Theo nguyên tắc 4 mắt (Quality Gate), bạn không tự duyệt Task do chính mình thực hiện. Trưởng phòng hoặc Giám đốc Công nghệ sẽ phê duyệt."
            className="pt-1.5 border-t border-amber-100 text-[10.5px] font-semibold text-amber-800 flex items-center gap-1"
          >
            <Clock size={11} className="shrink-0" />
            <span className="truncate">Chờ Trưởng phòng / GĐ duyệt</span>
          </div>
        )}
      </div>
    </div>
  );
}

function DraggableReviewCard({ task, canDragForReview, ...rest }) {
  const { attributes, listeners, setNodeRef, isDragging } = useDraggable({
    id: `task-${task.id}`,
    disabled: !canDragForReview,
    data: { task },
  });

  if (!canDragForReview) {
    return <ProjectTrelloCardBody task={task} canDragForReview={false} {...rest} />;
  }

  return (
    <div
      ref={setNodeRef}
      {...attributes}
      {...listeners}
      className={isDragging ? 'opacity-30' : 'touch-none'}
    >
      <ProjectTrelloCardBody task={task} canDragForReview {...rest} />
    </div>
  );
}

function TrelloColumn({
  column,
  tasks,
  isDraggingReview,
  canMutateSprint,
  isSprintEditable,
  canManageAgile,
  checkCanReview,
  busyId,
  onOpenDetail,
  onApproveReview,
  onRejectReview,
  onEditTask,
  onDeleteTask,
  onQuickAddTask,
  gridInside = false,
}) {
  const isDropEnabled =
    isDraggingReview && (column.key === 'DONE' || column.key === 'IN_PROGRESS');
  const { setNodeRef, isOver } = useDroppable({
    id: column.key,
    disabled: !isDropEnabled,
  });

  const { est, logged } = useMemo(() => sumColumnHours(tasks), [tasks]);
  const hoursLabel =
    tasks.length === 0
      ? null
      : logged > 0
        ? `${formatHours(logged)}/${formatHours(est)}`
        : formatHours(est);

  const isValidDropHighlight = isDropEnabled && isOver;
  const isInvalidTodoHint = isDraggingReview && column.key === 'TODO';

  return (
    <div
      ref={setNodeRef}
      className={`rounded-2xl border p-2.5 flex flex-col min-w-0 transition ${
        isValidDropHighlight
          ? column.validOver
          : isDropEnabled
            ? `${column.shell} border-dashed`
            : isInvalidTodoHint
              ? `${column.shell} opacity-65`
              : column.shell
      }`}
    >
      {/* Header cột */}
      <div className="px-1 pb-2.5 flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 min-w-0">
          <span className={`w-2 h-2 rounded-full shrink-0 ${column.dot}`} />
          <h5 className={`text-xs font-extrabold truncate ${column.headerText}`}>{column.label}</h5>
          <span className={`text-[10.5px] font-extrabold px-1.5 py-0.5 rounded-full tabular-nums ${column.countCls}`}>
            {tasks.length}
          </span>
        </div>
        {hoursLabel && (
          <span className="text-[10.5px] font-bold text-slate-500 tabular-nums shrink-0" title="Tổng giờ đã log / giờ ước tính trong cột">
            {hoursLabel}
          </span>
        )}
      </div>

      {/* Hint khi đang kéo thẻ IN_REVIEW */}
      {isDropEnabled && (
        <div
          className={`mb-2 px-2.5 py-1.5 rounded-lg border border-dashed text-[10.5px] font-bold text-center ${column.dropPill}`}
        >
          {column.dropHint}
        </div>
      )}
      {isInvalidTodoHint && (
        <div className="mb-2 px-2 py-1 rounded-lg bg-slate-100 text-[10px] font-semibold text-slate-500 text-center">
          Chỉ duyệt sang Hoàn tất hoặc trả về Đang làm
        </div>
      )}

      {/* Danh sách thẻ */}
      <div
        className={
          gridInside
            ? 'grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-2.5 max-h-[680px] overflow-y-auto pr-0.5'
            : 'space-y-2 max-h-[680px] overflow-y-auto pr-0.5 flex-1'
        }
      >
        {tasks.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-200/90 bg-white/55 px-3 py-5 text-center text-[11px] text-slate-400">
            {column.key === 'TODO'
              ? 'Chưa có Task chờ làm'
              : column.key === 'IN_PROGRESS'
                ? 'Không có Task đang thực hiện'
                : column.key === 'IN_REVIEW'
                  ? 'Không có Task chờ duyệt'
                  : 'Chưa có Task hoàn tất'}
          </div>
        ) : (
          tasks.map((t) => {
            const canReviewThis = Boolean(checkCanReview?.(t));
            const canDragThis =
              column.key === 'IN_REVIEW' && isSprintEditable && canReviewThis;
            return (
              <DraggableReviewCard
                key={t.id}
                task={t}
                canDragForReview={canDragThis}
                canMutateSprint={canMutateSprint}
                isSprintEditable={isSprintEditable}
                canManageAgile={canManageAgile}
                canReviewThisTask={canReviewThis}
                busyId={busyId}
                onOpenDetail={onOpenDetail}
                onApproveReview={onApproveReview}
                onRejectReview={onRejectReview}
                onEditTask={onEditTask}
                onDeleteTask={onDeleteTask}
              />
            );
          })
        )}
      </div>

      {/* Nút "+ Thêm Task" kiểu Trello ở chân cột Chờ làm */}
      {column.key === 'TODO' && canMutateSprint && (
        <button
          type="button"
          onClick={() => onQuickAddTask?.()}
          className="mt-2 w-full inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl border border-dashed border-slate-300 bg-white/70 hover:bg-blue-50 hover:border-blue-300 text-slate-600 hover:text-[#0F2557] text-xs font-bold transition cursor-pointer"
        >
          <Plus size={13} />
          <span>Thêm Task</span>
        </button>
      )}
    </div>
  );
}

/**
 * Bảng Trello 4 cột cho Sprint đang chọn trên TechProjectDetailPage:
 * - Cột Chờ làm / Đang làm / Hoàn tất chỉ xem (không kéo-thả).
 * - Chỉ riêng thẻ ở cột Chờ duyệt (IN_REVIEW) được cấp trên kéo sang Hoàn tất (mở form duyệt DONE)
 *   hoặc kéo về Đang làm (mở form lý do trả lại sửa).
 * - Khi Sprint hoàn tất 100% (3 cột đầu = 0 thẻ), tự động thu gọn 3 cột trống bên trái
 *   và mở rộng cột Hoàn tất thành lưới 2-3 cột cho gọn mắt (kèm nút mở đủ 4 cột).
 */
export default function ProjectTrelloBoardView({
  tasks = [],
  canMutateSprint = false,
  isSprintEditable = false,
  canManageAgile = false,
  checkCanReview,
  busyId = null,
  onOpenDetail,
  onApproveReview,
  onRejectReview,
  onEditTask,
  onDeleteTask,
  onQuickAddTask,
  onInvalidDrop,
}) {
  const [activeDragTask, setActiveDragTask] = useState(null);
  const [forceFullFourColumns, setForceFullFourColumns] = useState(false);

  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(KeyboardSensor)
  );

  const grouped = useMemo(() => {
    const map = { TODO: [], IN_PROGRESS: [], IN_REVIEW: [], DONE: [] };
    for (const t of tasks) {
      const key = map[t.status] ? t.status : 'TODO';
      map[key].push(t);
    }
    return map;
  }, [tasks]);

  const isAllDoneInView =
    grouped.TODO.length === 0 &&
    grouped.IN_PROGRESS.length === 0 &&
    grouped.IN_REVIEW.length === 0 &&
    grouped.DONE.length > 0;

  const isCompactAllDone = isAllDoneInView && !forceFullFourColumns && !activeDragTask;

  const handleDragStart = (event) => {
    const t = event.active?.data?.current?.task || null;
    setActiveDragTask(t);
  };

  const handleDragEnd = (event) => {
    const draggedTask = event.active?.data?.current?.task || activeDragTask;
    const overId = event.over?.id ? String(event.over.id) : null;
    setActiveDragTask(null);
    if (!draggedTask || !overId) return;
    if (overId === 'DONE') {
      onApproveReview?.(draggedTask);
    } else if (overId === 'IN_PROGRESS') {
      onRejectReview?.(draggedTask);
    } else if (overId === 'TODO') {
      onInvalidDrop?.(
        'Task đang chờ duyệt chỉ có thể kéo sang "Hoàn tất" để duyệt DONE hoặc kéo về "Đang làm" để yêu cầu chỉnh sửa.'
      );
    }
  };

  return (
    <div className="space-y-2.5">
      {/* Thanh chú thích ngắn & nút chuyển đổi gọn cột khi 100% DONE */}
      <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-500 px-0.5">
        <div className="flex items-center gap-2 flex-wrap">
          <span className="inline-flex items-center gap-1 font-medium text-slate-600">
            <Lock size={11} className="text-slate-400" />
            <span>Chờ làm · Đang làm · Hoàn tất chỉ để theo dõi.</span>
          </span>
          {isSprintEditable && canManageAgile && (
            <span className="text-amber-800 font-semibold">
              Cột Chờ duyệt hỗ trợ bấm nút hoặc kéo sang Hoàn tất / Đang làm.
            </span>
          )}
        </div>
        {isAllDoneInView && (
          <button
            type="button"
            onClick={() => setForceFullFourColumns((v) => !v)}
            className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 font-bold cursor-pointer"
          >
            {forceFullFourColumns ? (
              <>
                <Minimize2 size={12} />
                <span>Thu gọn cột trống</span>
              </>
            ) : (
              <>
                <Columns4 size={12} />
                <span>Mở đủ 4 cột</span>
              </>
            )}
          </button>
        )}
      </div>

      <DndContext
        sensors={sensors}
        collisionDetection={closestCorners}
        onDragStart={handleDragStart}
        onDragEnd={handleDragEnd}
        onDragCancel={() => setActiveDragTask(null)}
      >
        {isCompactAllDone ? (
          <div className="flex flex-col lg:flex-row gap-3 items-stretch">
            {/* 3 cột trống thu gọn thanh mảnh */}
            <div className="grid grid-cols-3 lg:flex lg:gap-2.5 gap-2 shrink-0">
              {COLUMNS.slice(0, 3).map((col) => (
                <div
                  key={col.key}
                  className={`rounded-2xl border p-2.5 lg:w-[104px] flex lg:flex-col items-center justify-between lg:justify-start gap-1.5 ${col.collapsedBg}`}
                  title={`${col.label}: 0 thẻ`}
                >
                  <div className="flex lg:flex-col items-center gap-1.5 text-center">
                    <span className={`w-2 h-2 rounded-full shrink-0 ${col.dot}`} />
                    <span className={`text-[11px] font-extrabold leading-tight ${col.headerText}`}>
                      {col.label}
                    </span>
                  </div>
                  <span className={`text-[10.5px] font-extrabold px-2 py-0.5 rounded-full tabular-nums ${col.countCls}`}>
                    0
                  </span>
                  {col.key === 'TODO' && canMutateSprint && (
                    <button
                      type="button"
                      onClick={() => onQuickAddTask?.()}
                      title="Thêm Task mới"
                      className="hidden lg:inline-flex mt-auto items-center justify-center w-full py-1.5 rounded-xl border border-dashed border-slate-300 bg-white/80 hover:bg-blue-50 text-slate-600 hover:text-[#0F2557] text-[10.5px] font-bold cursor-pointer"
                    >
                      <Plus size={12} />
                      <span>Task</span>
                    </button>
                  )}
                </div>
              ))}
            </div>

            {/* Cột Hoàn tất mở rộng lưới 2-3 cột */}
            <div className="flex-1 min-w-0">
              <TrelloColumn
                column={COLUMNS[3]}
                tasks={grouped.DONE}
                isDraggingReview={false}
                canMutateSprint={canMutateSprint}
                isSprintEditable={isSprintEditable}
                canManageAgile={canManageAgile}
                checkCanReview={checkCanReview}
                busyId={busyId}
                onOpenDetail={onOpenDetail}
                onApproveReview={onApproveReview}
                onRejectReview={onRejectReview}
                onEditTask={onEditTask}
                onDeleteTask={onDeleteTask}
                onQuickAddTask={onQuickAddTask}
                gridInside
              />
            </div>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-4 gap-3 items-start">
            {COLUMNS.map((col) => (
              <TrelloColumn
                key={col.key}
                column={col}
                tasks={grouped[col.key] || []}
                isDraggingReview={Boolean(activeDragTask)}
                canMutateSprint={canMutateSprint}
                isSprintEditable={isSprintEditable}
                canManageAgile={canManageAgile}
                checkCanReview={checkCanReview}
                busyId={busyId}
                onOpenDetail={onOpenDetail}
                onApproveReview={onApproveReview}
                onRejectReview={onRejectReview}
                onEditTask={onEditTask}
                onDeleteTask={onDeleteTask}
                onQuickAddTask={onQuickAddTask}
              />
            ))}
          </div>
        )}

        <DragOverlay dropAnimation={null}>
          {activeDragTask ? (
            <div className="w-[270px] pointer-events-none">
              <ProjectTrelloCardBody
                task={activeDragTask}
                isOverlay
                canDragForReview
              />
            </div>
          ) : null}
        </DragOverlay>
      </DndContext>
    </div>
  );
}
