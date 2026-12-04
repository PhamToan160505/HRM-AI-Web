import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import {
  DndContext,
  DragOverlay,
  KeyboardSensor,
  PointerSensor,
  closestCorners,
  useDroppable,
  useSensor,
  useSensors,
} from '@dnd-kit/core';
import { AnimatePresence, MotionConfig, motion, useReducedMotion } from 'framer-motion';
import {
  CheckSquare,
  Play,
  Send,
  Clock,
  Sparkles,
  ExternalLink,
  Search,
  Loader2,
  X,
  CheckCircle2,
  FolderGit2,
  AlertCircle,
  AlertTriangle,
  Plus,
  LayoutGrid,
  List,
  Lock,
  Filter,
  Sparkle,
  ChevronDown,
  Layers,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import useRealtimeSync from '../../../hooks/useRealtimeSync';
import { formatDateVN, formatHours, isValidHttpUrl } from '../techHelpers';
import SprintTaskKanbanCard, { SprintTaskDragOverlayCard } from './SprintTaskKanbanCard';
import SprintTaskDetailModal from './SprintTaskDetailModal';
import {
  AnimatedCheckBadge,
  AnimatedCountBadge,
  CelebrationBanner,
} from './SprintTaskCelebration';
import { EASE_OUT_STRONG, SPRING_MODAL, fireStageCelebration } from './sprintTaskMotion';

const COLUMNS = [
  {
    key: 'TODO',
    label: 'Chờ làm',
    shortHint: 'Thả vào đây để tạm đưa về hàng chờ',
    emptyText: 'Không có nhiệm vụ chờ nhận',
    dot: 'bg-slate-400',
    shell: 'bg-slate-50/90 border-slate-200/90',
    headerText: 'text-slate-800',
    countCls: 'bg-slate-200/80 text-slate-700',
    validOver: 'border-slate-400 bg-slate-100/90 ring-2 ring-slate-300/70',
    dropPill: 'border-slate-300 bg-white/90 text-slate-700',
  },
  {
    key: 'IN_PROGRESS',
    label: 'Đang làm',
    shortHint: 'Thả vào đây để bắt đầu triển khai',
    emptyText: 'Kéo thẻ từ "Chờ làm" vào đây để bắt đầu',
    dot: 'bg-blue-600',
    shell: 'bg-blue-50/45 border-blue-200/80',
    headerText: 'text-[#0F2557]',
    countCls: 'bg-blue-100 text-blue-800',
    validOver: 'border-blue-500 bg-blue-50/95 ring-2 ring-blue-400/50',
    dropPill: 'border-blue-300 bg-white/95 text-blue-800',
  },
  {
    key: 'IN_REVIEW',
    label: 'Chờ duyệt (Quality Gate)',
    shortHint: 'Thả vào đây để mở form báo cáo & gửi duyệt',
    emptyText: 'Chưa có nhiệm vụ đang chờ duyệt',
    dot: 'bg-amber-500',
    shell: 'bg-amber-50/45 border-amber-200/80',
    headerText: 'text-amber-900',
    countCls: 'bg-amber-100 text-amber-800',
    validOver: 'border-amber-500 bg-amber-50/95 ring-2 ring-amber-400/50',
    dropPill: 'border-amber-300 bg-white/95 text-amber-900',
  },
  {
    key: 'DONE',
    label: 'Đã hoàn tất',
    shortHint: 'Cột này tự cập nhật sau khi Tech Lead / Quản lý duyệt',
    emptyText: 'Các nhiệm vụ được duyệt sẽ xuất hiện tại đây',
    dot: 'bg-emerald-500',
    shell: 'bg-emerald-50/45 border-emerald-200/80',
    headerText: 'text-emerald-900',
    countCls: 'bg-emerald-100 text-emerald-800',
    validOver: 'border-emerald-500 bg-emerald-50/95 ring-2 ring-emerald-400/50',
    dropPill: 'border-emerald-300 bg-white/95 text-emerald-800',
  },
];

const STATUS_META = {
  TODO: { label: 'Chờ làm', badge: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang làm', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  IN_REVIEW: { label: 'Chờ Tech Lead duyệt', badge: 'bg-amber-50 text-amber-800 border-amber-300' },
  DONE: { label: 'Đã hoàn tất', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

const VIEW_STORAGE_KEY = 'hrm_sprint_tasks_view_mode';
const EFFECTS_STORAGE_KEY = 'hrm_sprint_tasks_effects';

const STATUS_SORT_RANK = {
  IN_PROGRESS: 0,
  TODO: 1,
  IN_REVIEW: 2,
  DONE: 3,
};

function sortTasksUnfinishedFirst(list) {
  return [...list].sort((a, b) => {
    const ra = STATUS_SORT_RANK[a.status] ?? 9;
    const rb = STATUS_SORT_RANK[b.status] ?? 9;
    if (ra !== rb) return ra - rb;
    const da = a.dueDate ? String(a.dueDate) : '9999-12-31';
    const db = b.dueDate ? String(b.dueDate) : '9999-12-31';
    if (da !== db) return da.localeCompare(db);
    return (b.id || 0) - (a.id || 0);
  });
}

function groupTasksBySprint(taskList, { newestFirstForCompleted = true } = {}) {
  const map = new Map();
  for (const t of taskList) {
    const key = `${t.projectId || 0}::${t.sprintId || t.sprintCode || 'NO_SPRINT'}`;
    if (!map.has(key)) {
      map.set(key, {
        key,
        projectId: t.projectId,
        projectCode: t.projectCode || '',
        projectName: t.projectName || '',
        sprintId: t.sprintId || null,
        sprintCode: t.sprintCode || 'Khác',
        sprintName: t.sprintName || '',
        tasks: [],
      });
    }
    map.get(key).tasks.push(t);
  }

  const groups = Array.from(map.values()).map((g) => {
    const sorted = sortTasksUnfinishedFirst(g.tasks);
    const doneCount = sorted.filter((t) => t.status === 'DONE').length;
    const openCount = sorted.length - doneCount;
    const minOpenDue =
      sorted
        .filter((t) => t.status !== 'DONE' && t.dueDate)
        .map((t) => String(t.dueDate))
        .sort()[0] || '9999-12-31';
    const maxDue =
      sorted
        .map((t) => (t.dueDate ? String(t.dueDate) : '0000-01-01'))
        .sort()
        .pop() || '0000-01-01';
    const maxReviewedAt =
      sorted
        .map((t) => (t.reviewedAt ? String(t.reviewedAt) : ''))
        .sort()
        .pop() || '';
    return {
      ...g,
      tasks: sorted,
      doneCount,
      openCount,
      allDone: openCount === 0 && sorted.length > 0,
      minOpenDue,
      maxDue,
      maxReviewedAt,
    };
  });

  groups.sort((a, b) => {
    // Nhóm Sprint còn việc chưa hoàn tất luôn đứng trên, nhóm đã hoàn tất 100% đẩy xuống dưới
    if (a.allDone !== b.allDone) return a.allDone ? 1 : -1;
    if (!a.allDone) {
      if (a.minOpenDue !== b.minOpenDue) return a.minOpenDue.localeCompare(b.minOpenDue);
      return (a.sprintCode || '').localeCompare(b.sprintCode || '');
    }
    if (newestFirstForCompleted) {
      if (a.maxReviewedAt !== b.maxReviewedAt) return b.maxReviewedAt.localeCompare(a.maxReviewedAt);
      if (a.maxDue !== b.maxDue) return b.maxDue.localeCompare(a.maxDue);
    }
    return (b.sprintCode || '').localeCompare(a.sprintCode || '');
  });

  return groups;
}

/**
 * Đánh giá tính hợp lệ của thao tác kéo-thả giữa 2 cột theo quy trình Quality Gate 4 bước & Nguyên tắc 4 mắt.
 */
function evaluateDropTransition(fromStatus, toStatus) {
  if (!fromStatus || !toStatus || fromStatus === toStatus) {
    return { allowed: false, sameColumn: true };
  }
  if (fromStatus === 'DONE') {
    return {
      allowed: false,
      lockLabel: 'Đã chốt hoàn tất',
      reason: 'Nhiệm vụ đã được duyệt Hoàn tất và đồng bộ tiến độ Sprint nên không thể kéo ngược trạng thái.',
    };
  }
  if (toStatus === 'DONE') {
    return {
      allowed: false,
      lockLabel: 'Chờ Tech Lead duyệt',
      reason:
        'Theo Quality Gate & Nguyên tắc 4 mắt, bạn không thể tự kéo Task sang "Đã hoàn tất". Hãy gửi sang "Chờ duyệt" để Tech Lead hoặc Quản lý phê duyệt.',
    };
  }
  if (fromStatus === 'TODO' && toStatus === 'IN_REVIEW') {
    return {
      allowed: false,
      lockLabel: 'Cần qua Đang làm',
      reason: 'Quy trình Quality Gate yêu cầu chuyển Task sang "Đang làm" trước khi gửi duyệt hoàn thành.',
    };
  }
  if (fromStatus === 'IN_REVIEW' && toStatus === 'TODO') {
    return {
      allowed: false,
      lockLabel: 'Rút về Đang làm trước',
      reason: 'Task đang chờ duyệt chỉ có thể rút về cột "Đang làm" để chỉnh sửa.',
    };
  }
  return { allowed: true };
}

function KanbanColumn({
  column,
  tasks,
  activeDragTask,
  registerColumnEl,
  staggerMount,
  busyId,
  shakingTaskId,
  celebratingMap,
  reworkPulseMap,
  collapsedDoneSprints,
  onToggleDoneSprint,
  onOpenDetail,
  onStartTask,
  onOpenSubmit,
  onQuickWorklog,
  onNavigateProject,
}) {
  const { setNodeRef, isOver } = useDroppable({ id: column.key });
  const prefersReduced = useReducedMotion();

  const dropEval = activeDragTask ? evaluateDropTransition(activeDragTask.status, column.key) : null;
  const isValidTarget = Boolean(activeDragTask && dropEval?.allowed);
  const isBlockedTarget = Boolean(activeDragTask && !dropEval?.allowed && !dropEval?.sameColumn);

  const doneSprintGroups = useMemo(
    () => (column.key === 'DONE' ? groupTasksBySprint(tasks, { newestFirstForCompleted: true }) : []),
    [column.key, tasks]
  );

  const combinedRef = useCallback(
    (node) => {
      setNodeRef(node);
      registerColumnEl?.(column.key, node);
    },
    [setNodeRef, registerColumnEl, column.key]
  );

  return (
    <section
      ref={combinedRef}
      aria-label={`Cột ${column.label}`}
      className={`flex flex-col rounded-2xl border p-3 min-w-[285px] xl:min-w-0 snap-start transition-colors duration-200 ${
        isOver && isValidTarget
          ? column.validOver
          : isOver && isBlockedTarget
            ? 'border-rose-300 bg-rose-50/70 ring-2 ring-rose-300/50'
            : column.shell
      }`}
    >
      {/* Tiêu đề cột */}
      <div className="flex items-center justify-between gap-2 px-1 pb-2.5 mb-2 border-b border-slate-200/70">
        <div className="flex items-center gap-2 min-w-0">
          <span className={`w-2.5 h-2.5 rounded-full shrink-0 ${column.dot}`} />
          <h3 className={`text-xs font-extrabold truncate ${column.headerText}`}>{column.label}</h3>
        </div>
        <div className="flex items-center gap-1.5 shrink-0">
          {isBlockedTarget && dropEval?.lockLabel && (
            <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-white/90 border border-slate-200 text-[10px] font-bold text-slate-500">
              <Lock size={10} />
              <span className="hidden sm:inline">{dropEval.lockLabel}</span>
            </span>
          )}
          <AnimatedCountBadge count={tasks.length} className={column.countCls} />
        </div>
      </div>

      {/* Gợi ý vùng thả khi đang kéo thẻ sang cột hợp lệ hoặc bị khóa */}
      <AnimatePresence initial={false}>
        {isOver && isValidTarget && (
          <motion.div
            key="valid-drop-hint"
            initial={prefersReduced ? { opacity: 0 } : { opacity: 0, y: -6, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, scale: 0.96 }}
            transition={{ duration: 0.16, ease: EASE_OUT_STRONG }}
            className={`mb-2.5 px-3 py-2 rounded-xl border border-dashed text-[11px] font-bold text-center ${column.dropPill}`}
          >
            {column.shortHint}
          </motion.div>
        )}
        {isOver && isBlockedTarget && (
          <motion.div
            key="blocked-drop-hint"
            initial={prefersReduced ? { opacity: 0 } : { opacity: 0, y: -6, scale: 0.96 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, scale: 0.96 }}
            transition={{ duration: 0.16, ease: EASE_OUT_STRONG }}
            className="mb-2.5 px-3 py-2 rounded-xl border border-dashed border-rose-300 bg-white/95 text-[11px] font-bold text-rose-700 flex items-center justify-center gap-1.5"
          >
            <Lock size={12} className="shrink-0" />
            <span>{dropEval?.lockLabel || 'Không hợp lệ theo Quality Gate'}</span>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Danh sách thẻ trong cột — mở rộng tự nhiên theo trang, không cắt thẻ & không tạo cuộn lồng nhau */}
      <div className="flex-1 space-y-2.5 min-h-[160px]">
        {tasks.length === 0 ? (
          <motion.div
            key="empty"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.18 }}
            className={`rounded-xl border border-dashed p-6 text-center space-y-1.5 ${
              isValidTarget
                ? 'border-blue-300 bg-white/80 text-blue-700'
                : 'border-slate-200/90 bg-white/55 text-slate-400'
            }`}
          >
            <CheckSquare size={18} className="mx-auto opacity-60" />
            <p className="text-[11px] font-semibold leading-relaxed">
              {isValidTarget ? column.shortHint : column.emptyText}
            </p>
          </motion.div>
        ) : column.key === 'DONE' ? (
          /* Cột Đã hoàn tất: nhóm các thẻ theo từng Sprint để dễ theo dõi khi có nhiều Sprint */
          <div className="space-y-3">
            {doneSprintGroups.map((group) => {
              const isCollapsed = Boolean(collapsedDoneSprints?.[group.key]);
              return (
                <div key={group.key} className="space-y-2">
                  <button
                    type="button"
                    onClick={() => onToggleDoneSprint?.(group.key)}
                    className="w-full flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-xl bg-white/85 hover:bg-white border border-emerald-200/80 text-left transition-colors cursor-pointer"
                  >
                    <div className="flex items-center gap-1.5 min-w-0">
                      <span className="font-mono text-[10px] font-extrabold px-1.5 py-0.5 rounded-md bg-emerald-600 text-white shrink-0">
                        {group.sprintCode}
                      </span>
                      <span
                        className="text-[11px] font-bold text-emerald-950 truncate"
                        title={group.sprintName || `${group.projectCode} · ${group.sprintCode}`}
                      >
                        {group.sprintName || group.projectCode}
                      </span>
                    </div>
                    <div className="flex items-center gap-1 shrink-0">
                      <span className="text-[10px] font-extrabold px-1.5 py-0.5 rounded-full bg-emerald-100 text-emerald-800 tabular-nums">
                        {group.tasks.length}
                      </span>
                      <ChevronDown
                        size={13}
                        className={`text-emerald-700 transition-transform duration-200 ${
                          isCollapsed ? '-rotate-90' : 'rotate-0'
                        }`}
                      />
                    </div>
                  </button>

                  {!isCollapsed && (
                    <div className="space-y-2.5">
                      <AnimatePresence mode="popLayout" initial={false}>
                        {group.tasks.map((task, idx) => (
                          <SprintTaskKanbanCard
                            key={task.id}
                            task={task}
                            index={idx}
                            staggerMount={staggerMount}
                            isBusy={busyId === task.id}
                            isShaking={shakingTaskId === task.id}
                            celebrateTier={celebratingMap[task.id] || null}
                            reworkPulse={Boolean(reworkPulseMap[task.id])}
                            onOpenDetail={onOpenDetail}
                            onStartTask={onStartTask}
                            onOpenSubmit={onOpenSubmit}
                            onQuickWorklog={onQuickWorklog}
                            onNavigateProject={onNavigateProject}
                          />
                        ))}
                      </AnimatePresence>
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        ) : (
          <AnimatePresence mode="popLayout" initial={false}>
            {tasks.map((task, idx) => (
              <SprintTaskKanbanCard
                key={task.id}
                task={task}
                index={idx}
                staggerMount={staggerMount}
                isBusy={busyId === task.id}
                isShaking={shakingTaskId === task.id}
                celebrateTier={celebratingMap[task.id] || null}
                reworkPulse={Boolean(reworkPulseMap[task.id])}
                onOpenDetail={onOpenDetail}
                onStartTask={onStartTask}
                onOpenSubmit={onOpenSubmit}
                onQuickWorklog={onQuickWorklog}
                onNavigateProject={onNavigateProject}
              />
            ))}
          </AnimatePresence>
        )}
      </div>
    </section>
  );
}

/**
 * Module S3 (Engineer Dashboard): Tab "Nhiệm vụ Sprint" trên MyTechProjectsPage.jsx.
 * Giao diện Bảng Kanban 4 cột tương tác kiểu Trello (kèm chế độ xem Danh sách), kéo-thả mượt tuân thủ Quality Gate 4 bước,
 * và hệ thống 3 tầng hiệu ứng chúc mừng sinh động đồng bộ real-time.
 */
export default function MySprintTasksTab({ onQuickWorklog, onTasksCountChange, refreshSignal = 0 }) {
  const navigate = useNavigate();
  const toast = useToast();
  const prefersReduced = useReducedMotion();

  const [tasks, setTasks] = useState([]);
  const [loading, setLoading] = useState(true);
  const [viewMode, setViewMode] = useState(() => {
    try {
      const saved = localStorage.getItem(VIEW_STORAGE_KEY);
      return saved === 'list' ? 'list' : 'kanban';
    } catch {
      return 'kanban';
    }
  });
  const [effectsEnabled, setEffectsEnabled] = useState(() => {
    try {
      const saved = localStorage.getItem(EFFECTS_STORAGE_KEY);
      return saved === null ? true : saved === 'true';
    } catch {
      return true;
    }
  });

  const [statusFilter, setStatusFilter] = useState('');
  const [projectFilter, setProjectFilter] = useState('');
  const [keyword, setKeyword] = useState('');
  const [busyId, setBusyId] = useState(null);

  // Trạng thái kéo-thả & phản hồi tương tác
  const [activeDragTask, setActiveDragTask] = useState(null);
  const [shakingTaskId, setShakingTaskId] = useState(null);
  const [celebratingMap, setCelebratingMap] = useState({});
  const [reworkPulseMap, setReworkPulseMap] = useState({});
  const [celebrationBanner, setCelebrationBanner] = useState(null);
  const [initialMountDone, setInitialMountDone] = useState(false);
  const [collapsedDoneSprints, setCollapsedDoneSprints] = useState({});
  const [collapsedListSprints, setCollapsedListSprints] = useState({});

  // Modal Chi tiết thẻ & Modal Gửi duyệt Quality Gate
  const [detailTaskId, setDetailTaskId] = useState(null);
  const [submitModal, setSubmitModal] = useState(null);
  const [deliverableUrl, setDeliverableUrl] = useState('');
  const [deliverableUrlError, setDeliverableUrlError] = useState('');
  const [employeeNote, setEmployeeNote] = useState('');

  const onTasksCountChangeRef = useRef(onTasksCountChange);
  onTasksCountChangeRef.current = onTasksCountChange;

  const columnElsRef = useRef({});
  const prevStatusMapRef = useRef(new Map());
  const hasHydratedRef = useRef(false);
  const localActionIdsRef = useRef(new Set());
  const effectsEnabledRef = useRef(effectsEnabled);
  effectsEnabledRef.current = effectsEnabled;
  const prefersReducedRef = useRef(prefersReduced);
  prefersReducedRef.current = prefersReduced;

  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
    useSensor(KeyboardSensor)
  );

  const registerColumnEl = useCallback((colKey, node) => {
    if (node) columnElsRef.current[colKey] = node;
  }, []);

  const triggerCardHighlight = useCallback((taskId, tier) => {
    setCelebratingMap((prev) => ({ ...prev, [taskId]: tier }));
    window.setTimeout(() => {
      setCelebratingMap((prev) => {
        if (!prev[taskId]) return prev;
        const next = { ...prev };
        delete next[taskId];
        return next;
      });
    }, 1400);
  }, []);

  const triggerReworkPulse = useCallback((taskId) => {
    setReworkPulseMap((prev) => ({ ...prev, [taskId]: true }));
    window.setTimeout(() => {
      setReworkPulseMap((prev) => {
        if (!prev[taskId]) return prev;
        const next = { ...prev };
        delete next[taskId];
        return next;
      });
    }, 3200);
  }, []);

  const triggerShake = useCallback((taskId) => {
    setShakingTaskId(taskId);
    window.setTimeout(() => {
      setShakingTaskId((curr) => (curr === taskId ? null : curr));
    }, 480);
  }, []);

  const launchCelebration = useCallback(
    (tier, task, custom = {}) => {
      const originEl = columnElsRef.current[tier] || null;
      fireStageCelebration(tier, originEl, {
        enabled: effectsEnabledRef.current,
        reducedMotion: Boolean(prefersReducedRef.current),
      });
      if (task?.id) {
        triggerCardHighlight(task.id, tier);
      }
      if (effectsEnabledRef.current) {
        setCelebrationBanner({
          id: `${tier}-${task?.id || 'batch'}-${Date.now()}`,
          tier,
          heading: custom.heading,
          taskTitle: task?.title || '',
          subtitle: custom.subtitle,
        });
      }
    },
    [triggerCardHighlight]
  );

  const loadTasks = useCallback(
    async (silent = false) => {
      try {
        if (!silent) setLoading(true);
        const res = await api.get('/api/tech-sales/my-tasks');
        const list = res.data?.data || [];

        // Phát hiện tự động các thay đổi trạng thái từ Real-time (VD: Tech Lead vừa duyệt DONE hoặc trả về sửa)
        if (hasHydratedRef.current) {
          const newlyApproved = [];
          const newlyReturned = [];
          for (const t of list) {
            const prevStatus = prevStatusMapRef.current.get(t.id);
            if (!prevStatus || prevStatus === t.status) continue;
            if (localActionIdsRef.current.has(t.id)) continue;

            if (t.status === 'DONE' && prevStatus !== 'DONE') {
              newlyApproved.push(t);
            } else if (prevStatus === 'IN_REVIEW' && t.status === 'IN_PROGRESS') {
              newlyReturned.push(t);
            }
          }

          if (newlyApproved.length > 0) {
            const lead = newlyApproved[0];
            launchCelebration('DONE', lead, {
              heading:
                newlyApproved.length > 1
                  ? `Xuất sắc! ${newlyApproved.length} nhiệm vụ vừa được duyệt Hoàn tất!`
                  : 'Xuất sắc! Nhiệm vụ đã được duyệt Hoàn tất!',
              subtitle:
                newlyApproved.length > 1
                  ? 'Tiến độ Milestone & Sprint của bạn vừa tự động cập nhật.'
                  : `${lead.reviewedByName ? `${lead.reviewedByName} đã duyệt đạt` : 'Đã qua Quality Gate'} — Tiến độ Milestone & Sprint vừa tự động tăng!`,
            });
            for (let i = 1; i < newlyApproved.length; i++) {
              triggerCardHighlight(newlyApproved[i].id, 'DONE');
            }
          } else if (newlyReturned.length > 0) {
            const returned = newlyReturned[0];
            triggerReworkPulse(returned.id);
            setCelebrationBanner({
              id: `REWORK-${returned.id}-${Date.now()}`,
              tier: 'REWORK',
              taskTitle: returned.title,
              subtitle: returned.reviewNote
                ? `Phản hồi duyệt: ${returned.reviewNote}`
                : 'Tech Lead vừa chuyển nhiệm vụ về Đang làm để bổ sung.',
            });
          }
        }

        const nextMap = new Map();
        for (const t of list) nextMap.set(t.id, t.status);
        prevStatusMapRef.current = nextMap;
        hasHydratedRef.current = true;

        setTasks(list);
        onTasksCountChangeRef.current?.(list.filter((t) => t.status !== 'DONE').length, list.length);
      } catch {
        if (!silent) setTasks([]);
      } finally {
        if (!silent) {
          setLoading(false);
          window.setTimeout(() => setInitialMountDone(true), 350);
        }
      }
    },
    [launchCelebration, triggerCardHighlight, triggerReworkPulse]
  );

  useEffect(() => {
    loadTasks();
  }, [loadTasks]);

  useEffect(() => {
    if (refreshSignal > 0) {
      loadTasks(true);
    }
  }, [refreshSignal, loadTasks]);

  useRealtimeSync(() => loadTasks(true), {
    events: ['hrm:tech-sync', 'hrm:notification'],
    paused: Boolean(submitModal || activeDragTask),
  });

  const handleChangeViewMode = (mode) => {
    setViewMode(mode);
    if (mode === 'kanban') setStatusFilter('');
    try {
      localStorage.setItem(VIEW_STORAGE_KEY, mode);
    } catch {
      // ignore
    }
  };

  const handleToggleEffects = () => {
    setEffectsEnabled((prev) => {
      const next = !prev;
      try {
        localStorage.setItem(EFFECTS_STORAGE_KEY, String(next));
      } catch {
        // ignore
      }
      if (!next) setCelebrationBanner(null);
      return next;
    });
  };

  const projectOptions = useMemo(() => {
    const map = new Map();
    for (const t of tasks) {
      if (!t.projectId) continue;
      const key = `${t.projectId}::${t.sprintCode || ''}`;
      if (!map.has(key)) {
        map.set(key, {
          key,
          projectId: t.projectId,
          sprintCode: t.sprintCode || '',
          label: `${t.projectCode}${t.sprintCode ? ` · ${t.sprintCode}` : ''}`,
        });
      }
    }
    return Array.from(map.values());
  }, [tasks]);

  const baseFiltered = useMemo(() => {
    const kw = keyword.trim().toLowerCase();
    return tasks.filter((t) => {
      if (projectFilter) {
        const taskKey = `${t.projectId}::${t.sprintCode || ''}`;
        if (taskKey !== projectFilter) return false;
      }
      if (!kw) return true;
      return (
        t.title?.toLowerCase().includes(kw) ||
        t.projectCode?.toLowerCase().includes(kw) ||
        t.projectName?.toLowerCase().includes(kw) ||
        t.milestoneTitle?.toLowerCase().includes(kw) ||
        t.sprintCode?.toLowerCase().includes(kw)
      );
    });
  }, [tasks, projectFilter, keyword]);

  const listFiltered = useMemo(() => {
    if (!statusFilter) return baseFiltered;
    return baseFiltered.filter((t) => t.status === statusFilter);
  }, [baseFiltered, statusFilter]);

  const listSprintGroups = useMemo(
    () => groupTasksBySprint(listFiltered, { newestFirstForCompleted: true }),
    [listFiltered]
  );

  const toggleDoneSprint = useCallback((groupKey) => {
    setCollapsedDoneSprints((prev) => ({ ...prev, [groupKey]: !prev[groupKey] }));
  }, []);

  const toggleListSprint = useCallback((groupKey) => {
    setCollapsedListSprints((prev) => ({ ...prev, [groupKey]: !prev[groupKey] }));
  }, []);

  const tasksByColumn = useMemo(() => {
    const grouped = { TODO: [], IN_PROGRESS: [], IN_REVIEW: [], DONE: [] };
    for (const t of baseFiltered) {
      if (grouped[t.status]) grouped[t.status].push(t);
      else grouped.TODO.push(t);
    }
    return grouped;
  }, [baseFiltered]);

  const stats = useMemo(() => {
    const total = baseFiltered.length;
    const done = tasksByColumn.DONE.length;
    const inReview = tasksByColumn.IN_REVIEW.length;
    const inProgress = tasksByColumn.IN_PROGRESS.length;
    const todo = tasksByColumn.TODO.length;
    const totalLogged = baseFiltered.reduce((sum, t) => sum + Number(t.loggedHours || 0), 0);
    const totalEst = baseFiltered.reduce((sum, t) => sum + Number(t.estimatedHours || 0), 0);
    const donePercent = total > 0 ? Math.round((done * 100) / total) : 0;
    return { total, done, inReview, inProgress, todo, totalLogged, totalEst, donePercent };
  }, [baseFiltered, tasksByColumn]);

  const detailTask = useMemo(
    () => (detailTaskId ? tasks.find((t) => t.id === detailTaskId) || null : null),
    [tasks, detailTaskId]
  );

  const openSubmitModalFor = useCallback((task) => {
    setSubmitModal(task);
    setDeliverableUrl(task.deliverableUrl || '');
    setDeliverableUrlError('');
    setEmployeeNote(task.employeeNote || '');
  }, []);

  const updateStatus = useCallback(
    async (task, nextStatus, extra = {}) => {
      if (!task || task.status === nextStatus) return;
      const prevStatus = task.status;
      const snapshot = tasks;

      localActionIdsRef.current.add(task.id);
      setBusyId(task.id);

      // Optimistic update cho chuyển động bay cột tức thì
      const nextTasks = tasks.map((item) =>
        item.id === task.id
          ? {
              ...item,
              status: nextStatus,
              deliverableUrl: extra.deliverableUrl !== undefined ? extra.deliverableUrl : item.deliverableUrl,
              employeeNote: extra.employeeNote !== undefined ? extra.employeeNote : item.employeeNote,
            }
          : item
      );
      setTasks(nextTasks);
      prevStatusMapRef.current.set(task.id, nextStatus);

      try {
        await api.put(`/api/tech-sales/tasks/${task.id}/status`, {
          status: nextStatus,
          deliverableUrl: extra.deliverableUrl ?? task.deliverableUrl ?? null,
          employeeNote: extra.employeeNote ?? task.employeeNote ?? null,
        });

        setSubmitModal(null);

        if (prevStatus === 'TODO' && nextStatus === 'IN_PROGRESS') {
          launchCelebration('IN_PROGRESS', task, {
            heading: 'Bắt đầu tăng tốc!',
            subtitle: 'Nhiệm vụ đã sang cột Đang làm — nhớ log worklog khi triển khai nhé.',
          });
        } else if (nextStatus === 'IN_REVIEW') {
          launchCelebration('IN_REVIEW', task, {
            heading: 'Tuyệt vời! Đã gửi duyệt Quality Gate',
            subtitle: 'Tech Lead / Quản lý đã nhận thông báo kiểm duyệt. Khi duyệt xong tiến độ Sprint sẽ tự tăng!',
          });
        } else if (prevStatus === 'IN_REVIEW' && nextStatus === 'IN_PROGRESS') {
          toast?.show('Đã rút về Đang làm', `Bạn có thể chỉnh sửa và gửi duyệt lại "${task.title}".`, 'info');
        } else if (prevStatus === 'IN_PROGRESS' && nextStatus === 'TODO') {
          toast?.show('Đã chuyển về Chờ làm', `"${task.title}" đã được đưa về hàng chờ.`, 'info');
        }

        await loadTasks(true);
      } catch (err) {
        // Rollback trạng thái cũ nếu Backend từ chối
        setTasks(snapshot);
        prevStatusMapRef.current.set(task.id, prevStatus);
        triggerShake(task.id);
        toast?.show('Không thể cập nhật trạng thái', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
      } finally {
        setBusyId(null);
        window.setTimeout(() => localActionIdsRef.current.delete(task.id), 900);
      }
    },
    [tasks, launchCelebration, loadTasks, toast, triggerShake]
  );

  const handleDragStart = (event) => {
    const task = event.active?.data?.current?.task || tasks.find((t) => String(t.id) === String(event.active?.id));
    setActiveDragTask(task || null);
  };

  const handleDragCancel = () => {
    setActiveDragTask(null);
  };

  const handleDragEnd = (event) => {
    const draggedTask =
      event.active?.data?.current?.task || tasks.find((t) => String(t.id) === String(event.active?.id));
    const targetCol = event.over?.id ? String(event.over.id) : null;
    setActiveDragTask(null);

    if (!draggedTask || !targetCol || draggedTask.status === targetCol) return;

    const check = evaluateDropTransition(draggedTask.status, targetCol);
    if (!check.allowed) {
      triggerShake(draggedTask.id);
      if (check.reason) {
        toast?.show('Chưa thể chuyển sang cột này', check.reason, 'warning');
      }
      return;
    }

    if (draggedTask.status === 'IN_PROGRESS' && targetCol === 'IN_REVIEW') {
      openSubmitModalFor(draggedTask);
      return;
    }

    updateStatus(draggedTask, targetCol);
  };

  if (loading) {
    return (
      <div className="bg-white rounded-2xl border border-slate-200 p-10 flex items-center justify-center gap-2 text-xs text-slate-500">
        <Loader2 size={16} className="animate-spin text-blue-600" />
        <span>Đang tải bảng Quản lý Task được phân công...</span>
      </div>
    );
  }

  return (
    <MotionConfig reducedMotion="user">
      <div className="space-y-4">
        {/* Banner chúc mừng 3 tầng (Portal nổi góc trên phải, không chặn thao tác) */}
        <CelebrationBanner
          banner={celebrationBanner}
          onDismiss={(id) => setCelebrationBanner((curr) => (curr && curr.id === id ? null : curr))}
        />

        {/* Thanh Sprint Pulse & Tổng quan tiến độ cá nhân */}
        <div className="bg-white rounded-2xl border border-slate-200/90 shadow-2xs p-4 space-y-3">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <div className="w-10 h-10 rounded-xl bg-[#0F2557] text-white flex items-center justify-center shrink-0 shadow-xs">
                <CheckSquare size={18} />
              </div>
              <div className="min-w-0">
                <div className="flex items-center gap-2 flex-wrap">
                  <h3 className="text-sm font-extrabold text-slate-900">Quản lý Task</h3>
                  <span className="text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-emerald-50 text-emerald-800 border border-emerald-200 tabular-nums">
                    {stats.done}/{stats.total} hoàn tất ({stats.donePercent}%)
                  </span>
                </div>
                <p className="text-[11px] text-slate-500 mt-0.5">
                  Kéo thả thẻ giữa các cột hoặc bấm thao tác nhanh — tự động đồng bộ Quality Gate &amp; tiến độ Sprint.
                </p>
              </div>
            </div>

            <div className="flex items-center gap-2 flex-wrap">
              {/* Tổng giờ công đã log */}
              <div className="hidden sm:flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-50 border border-slate-200/80 text-[11px] font-bold text-slate-700 tabular-nums">
                <Clock size={13} className="text-blue-600" />
                <span>
                  Giờ công: <strong className="text-[#0F2557]">{formatHours(stats.totalLogged)}</strong> /{' '}
                  {formatHours(stats.totalEst)}
                </span>
              </div>

              {/* Nút bật/tắt hiệu ứng ăn mừng */}
              <button
                type="button"
                onClick={handleToggleEffects}
                title={
                  effectsEnabled
                    ? 'Đang bật hiệu ứng pháo giấy & chúc mừng (bấm để tắt)'
                    : 'Đang tắt hiệu ứng chúc mừng (bấm để bật lại)'
                }
                className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border text-[11px] font-bold cursor-pointer transition-colors ${
                  effectsEnabled && !prefersReduced
                    ? 'bg-indigo-50/80 border-indigo-200 text-indigo-800 hover:bg-indigo-100'
                    : 'bg-slate-50 border-slate-200 text-slate-500 hover:text-slate-700'
                }`}
              >
                <Sparkle size={12} />
                <span>{effectsEnabled && !prefersReduced ? 'Hiệu ứng: Bật' : 'Hiệu ứng: Tắt'}</span>
              </button>

              {/* Công tắc chuyển chế độ Bảng Kanban <-> Danh sách (layoutId pill) */}
              <div className="inline-flex items-center bg-slate-100 p-1 rounded-xl border border-slate-200/80">
                {[
                  { id: 'kanban', label: 'Bảng Kanban', icon: LayoutGrid },
                  { id: 'list', label: 'Danh sách', icon: List },
                ].map((opt) => {
                  const active = viewMode === opt.id;
                  const Icon = opt.icon;
                  return (
                    <button
                      key={opt.id}
                      type="button"
                      onClick={() => handleChangeViewMode(opt.id)}
                      className={`relative inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg text-[11px] font-bold cursor-pointer ${
                        active ? 'text-[#0F2557]' : 'text-slate-500 hover:text-slate-800'
                      }`}
                    >
                      {active && (
                        <motion.span
                          layoutId="sprintTasksViewPill"
                          transition={{ type: 'spring', stiffness: 460, damping: 32 }}
                          className="absolute inset-0 bg-white rounded-lg shadow-2xs border border-slate-200/70"
                        />
                      )}
                      <Icon size={13} className="relative z-10" />
                      <span className="relative z-10">{opt.label}</span>
                    </button>
                  );
                })}
              </div>
            </div>
          </div>

          {/* Thanh tiến độ tổng thể (GPU scaleX) */}
          <div className="space-y-1.5">
            <div className="h-2 w-full rounded-full bg-slate-100 overflow-hidden">
              <motion.div
                initial={false}
                animate={{ scaleX: stats.total > 0 ? Math.max(stats.done > 0 ? 0.03 : 0, stats.done / stats.total) : 0 }}
                transition={{ duration: 0.45, ease: EASE_OUT_STRONG }}
                style={{ transformOrigin: 'left center' }}
                className="h-full w-full rounded-full bg-gradient-to-r from-[#0F2557] via-blue-600 to-emerald-500"
              />
            </div>
            <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-500 tabular-nums">
              <div className="flex items-center gap-3 flex-wrap">
                <span className="inline-flex items-center gap-1.5">
                  <span className="w-2 h-2 rounded-full bg-slate-400" />
                  Chờ làm: <strong className="text-slate-800">{stats.todo}</strong>
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <span className="w-2 h-2 rounded-full bg-blue-600" />
                  Đang làm: <strong className="text-blue-800">{stats.inProgress}</strong>
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <span className="w-2 h-2 rounded-full bg-amber-500" />
                  Chờ duyệt: <strong className="text-amber-800">{stats.inReview}</strong>
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <span className="w-2 h-2 rounded-full bg-emerald-500" />
                  Hoàn tất: <strong className="text-emerald-700">{stats.done}</strong>
                </span>
              </div>
              {stats.done === stats.total && stats.total > 0 && (
                <span className="inline-flex items-center gap-1 font-bold text-emerald-700">
                  <CheckCircle2 size={13} />
                  <span>Hoàn thành toàn bộ nhiệm vụ được giao!</span>
                </span>
              )}
            </div>
          </div>

          {/* Thanh Tìm kiếm & Lọc Dự án / Sprint */}
          <div className="flex flex-wrap items-center gap-2.5 pt-2 border-t border-slate-100">
            <div className="relative flex-1 min-w-[220px]">
              <Search size={14} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
              <input
                value={keyword}
                onChange={(e) => setKeyword(e.target.value)}
                placeholder="Tìm theo tên Task, mã dự án, Sprint, Milestone..."
                className="w-full pl-8 pr-8 py-2 rounded-xl border border-slate-200 bg-slate-50/70 focus:bg-white text-xs outline-none focus:border-blue-500"
              />
              {keyword && (
                <button
                  type="button"
                  onClick={() => setKeyword('')}
                  className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600 cursor-pointer"
                  aria-label="Xóa từ khóa tìm kiếm"
                >
                  <X size={13} />
                </button>
              )}
            </div>

            {projectOptions.length > 1 && (
              <div className="relative flex items-center">
                <Filter size={13} className="absolute left-3 text-slate-400 pointer-events-none" />
                <select
                  value={projectFilter}
                  onChange={(e) => setProjectFilter(e.target.value)}
                  className="pl-8 pr-7 py-2 rounded-xl border border-slate-200 bg-slate-50/70 focus:bg-white text-xs font-semibold text-slate-700 outline-none focus:border-blue-500 cursor-pointer"
                >
                  <option value="">Tất cả Dự án / Sprint</option>
                  {projectOptions.map((opt) => (
                    <option key={opt.key} value={opt.key}>
                      {opt.label}
                    </option>
                  ))}
                </select>
              </div>
            )}

            {(keyword || projectFilter || statusFilter) && (
              <button
                type="button"
                onClick={() => {
                  setKeyword('');
                  setProjectFilter('');
                  setStatusFilter('');
                }}
                className="text-xs font-bold text-blue-700 hover:underline px-1 cursor-pointer"
              >
                Xóa bộ lọc
              </button>
            )}
          </div>
        </div>

        {/* Nội dung chính: Bảng Kanban 4 cột kiểu Trello HOẶC Danh sách chi tiết */}
        {tasks.length === 0 ? (
          <div className="bg-white rounded-2xl border border-dashed border-slate-200 p-10 text-center space-y-2">
            <CheckSquare size={28} className="mx-auto text-slate-300" />
            <p className="text-sm font-bold text-slate-700">Bạn chưa có Task nào được phân công</p>
            <p className="text-xs text-slate-500">
              Khi Tech Lead hoặc Quản lý chia Milestone thành Task, công việc của bạn sẽ tự động xuất hiện tại đây.
            </p>
          </div>
        ) : viewMode === 'kanban' ? (
          <DndContext
            sensors={sensors}
            collisionDetection={closestCorners}
            onDragStart={handleDragStart}
            onDragCancel={handleDragCancel}
            onDragEnd={handleDragEnd}
          >
            <div className="flex xl:grid xl:grid-cols-4 gap-3.5 overflow-x-auto xl:overflow-visible pb-2 xl:pb-0 snap-x snap-mandatory items-stretch">
              {COLUMNS.map((col) => (
                <KanbanColumn
                  key={col.key}
                  column={col}
                  tasks={tasksByColumn[col.key] || []}
                  activeDragTask={activeDragTask}
                  registerColumnEl={registerColumnEl}
                  staggerMount={!initialMountDone}
                  busyId={busyId}
                  shakingTaskId={shakingTaskId}
                  celebratingMap={celebratingMap}
                  reworkPulseMap={reworkPulseMap}
                  collapsedDoneSprints={collapsedDoneSprints}
                  onToggleDoneSprint={toggleDoneSprint}
                  onOpenDetail={(task) => setDetailTaskId(task.id)}
                  onStartTask={(task) => updateStatus(task, 'IN_PROGRESS')}
                  onOpenSubmit={openSubmitModalFor}
                  onQuickWorklog={onQuickWorklog}
                  onNavigateProject={(pid) => navigate(`/employee/my-projects/${pid}`)}
                />
              ))}
            </div>

            <DragOverlay dropAnimation={{ duration: 220, easing: 'cubic-bezier(0.23, 1, 0.32, 1)' }}>
              {activeDragTask ? <SprintTaskDragOverlayCard task={activeDragTask} /> : null}
            </DragOverlay>
          </DndContext>
        ) : (
          /* Chế độ Danh sách chi tiết (giữ nguyên toàn bộ thao tác & thêm lọc KPI) */
          <div className="space-y-3">
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 tabular-nums">
              {[
                { key: 'TODO', label: 'Chờ làm', val: stats.todo, tone: 'text-slate-800 border-slate-200 bg-white' },
                { key: 'IN_PROGRESS', label: 'Đang làm', val: stats.inProgress, tone: 'text-blue-800 border-blue-200 bg-blue-50/40' },
                { key: 'IN_REVIEW', label: 'Chờ duyệt (Quality Gate)', val: stats.inReview, tone: 'text-amber-800 border-amber-200 bg-amber-50/50' },
                { key: 'DONE', label: 'Đã hoàn tất', val: stats.done, tone: 'text-emerald-800 border-emerald-200 bg-emerald-50/50' },
              ].map((box) => (
                <button
                  key={box.key}
                  type="button"
                  onClick={() => setStatusFilter((prev) => (prev === box.key ? '' : box.key))}
                  className={`p-3 rounded-xl border text-left transition cursor-pointer ${box.tone} ${
                    statusFilter === box.key ? 'ring-2 ring-[#1E3A8A]' : 'hover:border-blue-300'
                  }`}
                >
                  <span className="text-[11px] font-semibold opacity-80 block">{box.label}</span>
                  <p className="text-xl font-extrabold mt-0.5">{box.val}</p>
                </button>
              ))}
            </div>

            {listSprintGroups.length === 0 ? (
              <div className="bg-white rounded-2xl border border-dashed border-slate-200 p-10 text-center space-y-2">
                <CheckSquare size={26} className="mx-auto text-slate-300" />
                <p className="text-sm font-bold text-slate-700">Không có nhiệm vụ nào khớp bộ lọc hiện tại</p>
              </div>
            ) : (
              <div className="space-y-4">
                {listSprintGroups.map((group) => {
                  const isCollapsed = Boolean(collapsedListSprints[group.key]);
                  return (
                    <section
                      key={group.key}
                      className={`rounded-2xl border overflow-hidden ${
                        group.allDone
                          ? 'border-emerald-200/90 bg-emerald-50/30'
                          : 'border-blue-200/80 bg-slate-50/60'
                      }`}
                    >
                      {/* Tiêu đề nhóm Sprint (có thể thu gọn/mở rộng) */}
                      <button
                        type="button"
                        onClick={() => toggleListSprint(group.key)}
                        className={`w-full px-4 py-3 flex flex-wrap items-center justify-between gap-2 text-left transition-colors cursor-pointer ${
                          group.allDone
                            ? 'bg-emerald-50/80 hover:bg-emerald-100/60 border-b border-emerald-200/70'
                            : 'bg-white hover:bg-blue-50/40 border-b border-slate-200/80'
                        }`}
                      >
                        <div className="flex items-center gap-2.5 min-w-0 flex-wrap">
                          <span
                            className={`inline-flex items-center gap-1 font-mono text-[11px] font-extrabold px-2.5 py-0.5 rounded-lg ${
                              group.allDone ? 'bg-emerald-600 text-white' : 'bg-[#0F2557] text-white'
                            }`}
                          >
                            <Layers size={11} />
                            <span>{group.sprintCode}</span>
                          </span>
                          <span className="text-xs font-extrabold text-slate-900 truncate max-w-[420px]">
                            {group.sprintName || `${group.projectCode} · ${group.sprintCode}`}
                          </span>
                          {group.projectCode && (
                            <span className="font-mono text-[10.5px] font-bold px-2 py-0.5 rounded-md bg-blue-50 text-[#0F2557] border border-blue-200/80">
                              {group.projectCode}
                            </span>
                          )}
                        </div>

                        <div className="flex items-center gap-2 shrink-0 tabular-nums">
                          {group.allDone ? (
                            <span className="inline-flex items-center gap-1 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-emerald-100 text-emerald-800 border border-emerald-200">
                              <CheckCircle2 size={12} />
                              <span>
                                {group.doneCount}/{group.tasks.length} hoàn tất
                              </span>
                            </span>
                          ) : (
                            <span className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-blue-50 text-blue-800 border border-blue-200">
                              <span>{group.openCount} chưa xong</span>
                              <span className="text-slate-300">·</span>
                              <span className="text-emerald-700">
                                {group.doneCount}/{group.tasks.length} hoàn tất
                              </span>
                            </span>
                          )}
                          <ChevronDown
                            size={15}
                            className={`text-slate-500 transition-transform duration-200 ${
                              isCollapsed ? '-rotate-90' : 'rotate-0'
                            }`}
                          />
                        </div>
                      </button>

                      {!isCollapsed && (
                        <div className="p-3 space-y-2.5">
                          <AnimatePresence mode="popLayout" initial={false}>
                            {group.tasks.map((t) => {
                              const st = STATUS_META[t.status] || STATUS_META.TODO;
                              const loggedHrs = Number(t.loggedHours || 0);
                              const estHrs = Number(t.estimatedHours || 0);
                              const hasLogged = (t.worklogCount || 0) > 0 || loggedHrs > 0;
                              const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
                              return (
                                <motion.div
                                  key={t.id}
                                  layout={prefersReduced ? false : 'position'}
                                  initial={prefersReduced ? { opacity: 0 } : { opacity: 0, y: 8 }}
                                  animate={{ opacity: 1, y: 0 }}
                                  exit={{ opacity: 0, scale: 0.97 }}
                                  transition={{ duration: 0.2, ease: EASE_OUT_STRONG }}
                                  onClick={() => setDetailTaskId(t.id)}
                                  className="bg-white rounded-2xl border border-slate-200 p-4 shadow-2xs hover:border-blue-300 kanban-card-interactive space-y-2.5 cursor-pointer"
                                >
                                  <div className="flex flex-wrap items-start justify-between gap-3">
                                    <div className="space-y-1 min-w-0 flex-1">
                                      <div className="flex items-center gap-2 flex-wrap">
                                        {t.status === 'DONE' && (
                                          <AnimatedCheckBadge animateDraw={celebratingMap[t.id] === 'DONE'} size={17} />
                                        )}
                                        <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${st.badge}`}>
                                          {st.label}
                                        </span>
                                        <button
                                          type="button"
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            navigate(`/employee/my-projects/${t.projectId}`);
                                          }}
                                          className="inline-flex items-center gap-1 font-mono text-[11px] font-bold px-2 py-0.5 rounded bg-blue-50 text-[#0F2557] border border-blue-200 hover:bg-blue-100 cursor-pointer"
                                        >
                                          <FolderGit2 size={11} />
                                          <span>{t.projectCode}</span>
                                        </button>
                                        {t.sprintCode && (
                                          <span className="text-[11px] font-semibold text-slate-600">
                                            {t.sprintCode} · {t.milestoneTitle}
                                          </span>
                                        )}
                                        {t.aiGenerated && (
                                          <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                                            <Sparkles size={10} />
                                            AI gợi ý phân công
                                          </span>
                                        )}
                                      </div>
                                      <h4 className="text-sm font-extrabold text-slate-900">{t.title}</h4>
                                      {t.description && <p className="text-xs text-slate-600">{t.description}</p>}
                                    </div>

                                    <div className="text-right text-xs text-slate-500 shrink-0 tabular-nums space-y-1">
                                      {hasLogged ? (
                                        <div className="flex flex-col items-end gap-0.5">
                                          <span
                                            className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full border text-[11px] font-bold ${
                                              isOverEstimate
                                                ? 'bg-amber-50 text-amber-800 border-amber-300'
                                                : 'bg-emerald-50 text-emerald-800 border-emerald-200'
                                            }`}
                                          >
                                            <Clock size={11} />
                                            <span>
                                              Đã log {formatHours(loggedHrs)} / {formatHours(estHrs)}
                                            </span>
                                          </span>
                                          <span className="text-[10px] text-slate-400">
                                            {t.worklogCount || 1} lần ghi · Hạn: {formatDateVN(t.dueDate)}
                                          </span>
                                        </div>
                                      ) : (
                                        <div className="flex flex-col items-end gap-0.5">
                                          {t.status === 'IN_PROGRESS' ? (
                                            <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full border text-[11px] font-bold bg-slate-100 text-slate-700 border-slate-200">
                                              <Clock size={11} />
                                              <span>Đã log 0h / {formatHours(estHrs)}</span>
                                            </span>
                                          ) : (
                                            <p className="font-bold text-[#0F2557]">{t.estimatedHours} giờ</p>
                                          )}
                                          <p className="text-[11px]">Hạn: {formatDateVN(t.dueDate)}</p>
                                        </div>
                                      )}
                                    </div>
                                  </div>

                                  {t.aiAssignmentReason && (
                                    <p className="text-[11px] text-blue-900 bg-blue-50/70 border border-blue-100 rounded-lg px-3 py-1.5">
                                      <strong>Lý do phân công:</strong> {t.aiAssignmentReason}
                                    </p>
                                  )}

                                  {t.reviewNote && (
                                    <div
                                      className={`rounded-lg px-3 py-2 text-xs border ${
                                        t.status === 'DONE'
                                          ? 'bg-emerald-50 border-emerald-200 text-emerald-900'
                                          : 'bg-rose-50 border-rose-200 text-rose-900'
                                      }`}
                                    >
                                      <strong>Phản hồi duyệt ({t.reviewedByName || 'Tech Lead'}):</strong> {t.reviewNote}
                                    </div>
                                  )}

                                  <div
                                    className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-slate-100"
                                    onClick={(e) => e.stopPropagation()}
                                  >
                                    <div className="flex items-center gap-3 text-[11px] text-slate-500">
                                      {t.deliverableUrl && (
                                        <a
                                          href={t.deliverableUrl}
                                          target="_blank"
                                          rel="noreferrer"
                                          className="inline-flex items-center gap-1 text-blue-700 font-semibold hover:underline"
                                        >
                                          <span>Link PR / Kết quả đã nộp</span>
                                          <ExternalLink size={11} />
                                        </a>
                                      )}
                                      {t.employeeNote && <span className="italic">Ghi chú: {t.employeeNote}</span>}
                                    </div>

                                    <div className="flex items-center gap-2 flex-wrap">
                                      {t.status === 'TODO' && (
                                        <button
                                          type="button"
                                          disabled={busyId === t.id}
                                          onClick={() => updateStatus(t, 'IN_PROGRESS')}
                                          className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold cursor-pointer"
                                        >
                                          <Play size={13} />
                                          <span>Bắt đầu làm</span>
                                        </button>
                                      )}

                                      {t.status === 'IN_PROGRESS' && (
                                        <>
                                          {onQuickWorklog && (
                                            <button
                                              type="button"
                                              onClick={() => onQuickWorklog(t)}
                                              className={`inline-flex items-center gap-1 px-3 py-1.5 rounded-xl text-xs font-bold cursor-pointer transition ${
                                                hasLogged
                                                  ? 'bg-blue-50 hover:bg-blue-100 text-blue-800 border border-blue-200'
                                                  : 'bg-slate-100 hover:bg-slate-200 text-slate-700'
                                              }`}
                                            >
                                              {hasLogged ? <Plus size={13} /> : <Clock size={13} />}
                                              <span>{hasLogged ? 'Log thêm giờ' : 'Log Worklog'}</span>
                                            </button>
                                          )}
                                          <button
                                            type="button"
                                            disabled={busyId === t.id}
                                            onClick={() => openSubmitModalFor(t)}
                                            className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold cursor-pointer"
                                          >
                                            <Send size={13} />
                                            <span>Hoàn thành · Gửi duyệt</span>
                                          </button>
                                        </>
                                      )}

                                      {t.status === 'IN_REVIEW' && (
                                        <span className="inline-flex items-center gap-1 text-xs font-bold text-amber-700">
                                          <Clock size={13} />
                                          <span>Đang chờ Quản lý / Tech Lead duyệt</span>
                                        </span>
                                      )}

                                      {t.status === 'DONE' && (
                                        <span className="inline-flex items-center gap-1 text-xs font-bold text-emerald-700">
                                          <CheckCircle2 size={14} />
                                          <span>Đã đồng bộ tiến độ Sprint</span>
                                        </span>
                                      )}
                                    </div>
                                  </div>
                                </motion.div>
                              );
                            })}
                          </AnimatePresence>
                        </div>
                      )}
                    </section>
                  );
                })}
              </div>
            )}
          </div>
        )}

        {/* Popup Chi tiết thẻ kiểu Trello */}
        <SprintTaskDetailModal
          task={detailTask}
          isBusy={Boolean(detailTask && busyId === detailTask.id)}
          onClose={() => setDetailTaskId(null)}
          onNavigateProject={(pid) => navigate(`/employee/my-projects/${pid}`)}
          onStartTask={(task) => updateStatus(task, 'IN_PROGRESS')}
          onOpenSubmit={openSubmitModalFor}
          onRecallToInProgress={(task) => updateStatus(task, 'IN_PROGRESS')}
          onQuickWorklog={onQuickWorklog}
        />

        {/* Modal Gửi duyệt Task (Quality Gate -> IN_REVIEW) */}
        {typeof document !== 'undefined' &&
          createPortal(
            <AnimatePresence>
              {submitModal && (
                <motion.div
                  key="submit-review-backdrop"
                  data-tech-modal="true"
                  initial={{ opacity: 0 }}
                  animate={{ opacity: 1 }}
                  exit={{ opacity: 0 }}
                  transition={{ duration: 0.18, ease: EASE_OUT_STRONG }}
                  className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
                >
                  <motion.div
                    key={`submit-review-${submitModal.id}`}
                    role="dialog"
                    aria-modal="true"
                    onClick={(e) => e.stopPropagation()}
                    initial={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.95, y: 12 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={prefersReduced ? { opacity: 0 } : { opacity: 0, scale: 0.96, y: 8 }}
                    transition={prefersReduced ? { duration: 0.14 } : SPRING_MODAL}
                    className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden"
                  >
                    <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                      <div>
                        <h3 className="text-sm font-extrabold text-slate-900">Báo cáo hoàn thành &amp; Gửi duyệt</h3>
                        <p className="text-[11px] text-slate-500">
                          {submitModal.projectCode} · {submitModal.sprintCode}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => setSubmitModal(null)}
                        className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                      >
                        <X size={17} />
                      </button>
                    </div>
                    <form
                      noValidate
                      onSubmit={(e) => {
                        e.preventDefault();
                        const cleanUrl = deliverableUrl.trim();
                        if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                          const msg =
                            'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.';
                          setDeliverableUrlError(msg);
                          toast?.show('Đường link chưa hợp lệ', msg, 'error');
                          return;
                        }
                        setDeliverableUrlError('');
                        updateStatus(submitModal, 'IN_REVIEW', { deliverableUrl: cleanUrl, employeeNote });
                      }}
                      className="p-5 space-y-3 text-xs"
                    >
                      <p className="font-bold text-slate-900">{submitModal.title}</p>
                      <div className="space-y-1.5">
                        <label className="block font-bold text-slate-700">Link Pull Request / Kết quả bàn giao</label>
                        <input
                          type="url"
                          maxLength={500}
                          value={deliverableUrl}
                          onChange={(e) => {
                            const next = e.target.value;
                            setDeliverableUrl(next);
                            if (deliverableUrlError && isValidHttpUrl(next)) {
                              setDeliverableUrlError('');
                            }
                          }}
                          onBlur={() => {
                            const cleanUrl = deliverableUrl.trim();
                            if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                              setDeliverableUrlError(
                                'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.'
                              );
                            } else {
                              setDeliverableUrlError('');
                            }
                          }}
                          placeholder="https://github.com/company/repo/pull/..."
                          aria-invalid={Boolean(deliverableUrlError)}
                          className={`w-full px-3 py-2 rounded-xl border outline-none transition ${
                            deliverableUrlError
                              ? 'bg-rose-50/40 border-rose-400 text-rose-900 focus:bg-white focus:border-rose-500 focus:ring-2 focus:ring-rose-500/15'
                              : 'border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15'
                          }`}
                        />
                        {deliverableUrlError && (
                          <p role="alert" className="text-[11px] font-medium text-rose-600 flex items-start gap-1 leading-snug">
                            <AlertCircle size={12} className="shrink-0 mt-0.5 text-rose-500" />
                            <span>{deliverableUrlError}</span>
                          </p>
                        )}
                        {!deliverableUrl.trim() && (
                          <p className="text-[11px] text-amber-800 bg-amber-50/90 border border-amber-200 rounded-lg px-2.5 py-1.5 flex items-start gap-1.5 leading-relaxed">
                            <AlertTriangle size={12} className="shrink-0 mt-0.5 text-amber-600" />
                            <span>
                              Cảnh báo: Bạn đang để trống đường link bàn giao (GitHub PR / Figma / Test Report / Staging). Bạn vẫn có thể gửi duyệt, nhưng nên đính kèm đường link hợp lệ (http(s)://...) để Tech Lead kiểm tra nhanh hơn.
                            </span>
                          </p>
                        )}
                      </div>
                      <div>
                        <label className="block font-bold text-slate-700 mb-1">Ghi chú kết quả cho Tech Lead</label>
                        <textarea
                          rows={3}
                          value={employeeNote}
                          onChange={(e) => setEmployeeNote(e.target.value)}
                          placeholder="Đã triển khai xong, chạy unit test đạt 100%..."
                          className="w-full px-3 py-2 rounded-xl border border-slate-300"
                        />
                      </div>
                      <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                        <button
                          type="button"
                          onClick={() => setSubmitModal(null)}
                          className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                        >
                          Hủy
                        </button>
                        <button
                          type="submit"
                          disabled={busyId === submitModal.id}
                          className="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white font-bold cursor-pointer"
                        >
                          Gửi duyệt hoàn tất
                        </button>
                      </div>
                    </form>
                  </motion.div>
                </motion.div>
              )}
            </AnimatePresence>,
            document.body
          )}
      </div>
    </MotionConfig>
  );
}
