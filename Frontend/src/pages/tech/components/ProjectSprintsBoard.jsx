import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useLocation, useNavigate } from 'react-router-dom';
import {
  Layers,
  Sparkles,
  Plus,
  Flag,
  CheckCircle2,
  Send,
  Clock,
  ListChecks,
  Trash2,
  ExternalLink,
  AlertTriangle,
  UserCheck,
  Loader2,
  X,
  RotateCcw,
  Pencil,
  Lock,
  Search,
  LayoutGrid,
  List,
  Calendar,
  Filter,
  ArrowRight,
} from 'lucide-react';
import api from '../../../services/api';
import { useAuth } from '../../../context/AuthContext';
import { useToast } from '../../../components/common/Toast';
import useRealtimeSync from '../../../hooks/useRealtimeSync';
import { formatDateVN, formatHours, PROJECT_ROLES } from '../techHelpers';
import AiTaskSuggestionModal from './AiTaskSuggestionModal';
import AiSprintTasksSuggestionModal from './AiSprintTasksSuggestionModal';
import ProjectTrelloBoardView from './ProjectTrelloBoardView';
import ProjectTaskDetailModal from './ProjectTaskDetailModal';
import {
  EditSprintModal,
  SaveSprintMilestoneModal,
  ConfirmDeleteAgileItemModal,
  ImpactWarningBox,
} from './SprintCrudImpactModals';

const SPRINT_STATUS_META = {
  PLANNED: { label: 'Kế hoạch', dot: 'bg-slate-400', badge: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang triển khai', dot: 'bg-blue-500', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  HANDED_OVER_TO_SALES: { label: 'Đã bàn giao KD', dot: 'bg-indigo-500', badge: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  SUBMITTED_TO_CLIENT: { label: 'Đã gửi khách hàng', dot: 'bg-sky-500', badge: 'bg-sky-50 text-sky-800 border-sky-200' },
  CLIENT_ACCEPTED: { label: 'Khách đã nghiệm thu', dot: 'bg-emerald-500', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  REWORK_REQUIRED: { label: 'Cần sửa lại (Rework)', dot: 'bg-rose-500', badge: 'bg-rose-50 text-rose-800 border-rose-200' },
};

const TASK_STATUS_META = {
  TODO: { label: 'Chờ làm', badge: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang làm', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  IN_REVIEW: { label: 'Chờ duyệt', badge: 'bg-amber-50 text-amber-800 border-amber-300' },
  DONE: { label: 'Hoàn tất', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

const PRIORITY_BADGE = {
  LOW: 'bg-slate-100 text-slate-600',
  MEDIUM: 'bg-sky-50 text-sky-700',
  HIGH: 'bg-orange-50 text-orange-700',
  CRITICAL: 'bg-rose-100 text-rose-800 font-bold',
};

const MILESTONE_PALETTE = [
  { dot: 'bg-blue-600', pill: 'bg-blue-50 text-blue-800 border-blue-200', activeBorder: 'border-blue-500 ring-2 ring-blue-500/20', bar: 'bg-blue-600' },
  { dot: 'bg-teal-600', pill: 'bg-teal-50 text-teal-800 border-teal-200', activeBorder: 'border-teal-500 ring-2 ring-teal-500/20', bar: 'bg-teal-600' },
  { dot: 'bg-indigo-600', pill: 'bg-indigo-50 text-indigo-800 border-indigo-200', activeBorder: 'border-indigo-500 ring-2 ring-indigo-500/20', bar: 'bg-indigo-600' },
  { dot: 'bg-amber-500', pill: 'bg-amber-50 text-amber-800 border-amber-200', activeBorder: 'border-amber-500 ring-2 ring-amber-500/20', bar: 'bg-amber-500' },
  { dot: 'bg-violet-600', pill: 'bg-violet-50 text-violet-800 border-violet-200', activeBorder: 'border-violet-500 ring-2 ring-violet-500/20', bar: 'bg-violet-600' },
  { dot: 'bg-rose-500', pill: 'bg-rose-50 text-rose-800 border-rose-200', activeBorder: 'border-rose-500 ring-2 ring-rose-500/20', bar: 'bg-rose-500' },
];

const VIEW_MODE_STORAGE_KEY = 'hrm_project_sprints_view_mode';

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

function pickDefaultSprintId(sprints = []) {
  if (!sprints.length) return null;
  const rework = sprints.find((s) => s.status === 'REWORK_REQUIRED');
  if (rework) return rework.id;
  const running = sprints.find((s) => s.status === 'IN_PROGRESS');
  if (running) return running.id;
  const planned = sprints.find((s) => s.status === 'PLANNED');
  if (planned) return planned.id;
  return sprints[sprints.length - 1].id;
}

/**
 * Module S3 + AI #2 + S4 (Tech side): Bảng Quản lý Lộ trình Agile Scrum giao diện Trello.
 * - Thanh chọn Sprint dạng Tab/Pill (tập trung 1 Sprint đang chọn).
 * - Dải thẻ Milestone ngang để lọc nhanh & thao tác AI / +Task / DoD / Sửa / Xóa.
 * - Bảng Trello 4 cột (Chờ làm · Đang làm · Chờ duyệt · Hoàn tất) ↔ Chế độ Danh sách gọn.
 * - Trang Chi tiết dự án chỉ theo dõi tiến độ & duyệt Quality Gate tại cột Chờ duyệt
 *   (tách bạch với Tab Quản lý Task của kỹ sư).
 */
export default function ProjectSprintsBoard({
  projectId,
  activeMembers = [],
  onOpenDod,
  onBoardChanged,
  onBoardLoaded,
  refreshKey = 0,
  mode = 'overview',
  initialSprintId = null,
  onOpenSprint,
  onSprintDeleted,
}) {
  const { user } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const toast = useToast();
  const currentUserId = user?.userId ?? user?.id;
  const userRoleLower = String(user?.role || '').toLowerCase();
  const isTopTechGovernance = userRoleLower === 'admin' || userRoleLower === 'giam_doc_phong_ban';
  const canOpenMyTasksTab = userRoleLower === 'nhan_vien';

  const [board, setBoard] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState(null);

  // Điều hướng Sprint / Milestone & Bộ lọc Trello
  const [selectedSprintId, setSelectedSprintId] = useState(null);
  const [selectedMilestoneId, setSelectedMilestoneId] = useState('ALL');
  const [searchText, setSearchText] = useState('');
  const [assigneeFilter, setAssigneeFilter] = useState('ALL');
  const [priorityFilter, setPriorityFilter] = useState('ALL');
  const [quickFilter, setQuickFilter] = useState('ALL'); // 'ALL' | 'IN_REVIEW' | 'OVERDUE'
  const [viewMode, setViewMode] = useState(() => {
    try {
      const saved = window.localStorage.getItem(VIEW_MODE_STORAGE_KEY);
      return saved === 'list' ? 'list' : 'board';
    } catch {
      return 'board';
    }
  });

  // Modals
  const [detailTaskId, setDetailTaskId] = useState(null);
  const [aiMilestone, setAiMilestone] = useState(null);
  const [aiSprint, setAiSprint] = useState(null);
  const [manualTaskMs, setManualTaskMs] = useState(null);
  const [manualTaskForm, setManualTaskForm] = useState({
    milestoneId: '',
    title: '',
    description: '',
    requiredRole: 'BACKEND_DEV',
    priority: 'MEDIUM',
    estimatedHours: 6,
    dueDate: '',
    assigneeId: '',
  });
  const [editingTask, setEditingTask] = useState(null); // { task, milestone, sprint, milestoneTitle }
  const [editTaskForm, setEditTaskForm] = useState({
    title: '',
    description: '',
    requiredRole: 'BACKEND_DEV',
    priority: 'MEDIUM',
    estimatedHours: 6,
    dueDate: '',
    assigneeId: '',
  });

  const [isNewSprintOpen, setIsNewSprintOpen] = useState(false);
  const [newSprintForm, setNewSprintForm] = useState({
    name: '',
    goal: '',
    sprintType: 'CORE',
    durationWeeks: 2,
    startDate: new Date().toISOString().slice(0, 10),
    endDate: '',
    plannedEffortDays: 10,
    milestones: [{ title: '', description: '', dueDate: '', weightPercent: 100 }],
  });

  const [reviewModal, setReviewModal] = useState(null); // { task, approved }
  const [reviewNote, setReviewNote] = useState('');

  const [handoverModal, setHandoverModal] = useState(null);
  const [handoverNote, setHandoverNote] = useState('');
  const [demoUrl, setDemoUrl] = useState('');

  // CRUD & Impact Analysis Modals (Sprint / Milestone / Delete)
  const [editingSprint, setEditingSprint] = useState(null);
  const [milestoneModal, setMilestoneModal] = useState(null); // { mode: 'create' | 'edit', sprint, milestone? }
  const [deleteTarget, setDeleteTarget] = useState(null); // { type: 'SPRINT' | 'MILESTONE' | 'TASK', sprint, milestone?, task? }

  const changeViewMode = (mode) => {
    setViewMode(mode);
    try {
      window.localStorage.setItem(VIEW_MODE_STORAGE_KEY, mode);
    } catch {
      // ignore storage errors
    }
  };

  const onBoardLoadedRef = useRef(onBoardLoaded);
  onBoardLoadedRef.current = onBoardLoaded;

  const loadBoard = useCallback(
    async (silent = false) => {
      if (!projectId) return;
      try {
        if (!silent) setLoading(true);
        const res = await api.get(`/api/tech-sales/projects/${projectId}/sprints`);
        const loaded = res.data?.data || null;
        setBoard(loaded);
        onBoardLoadedRef.current?.(loaded);
      } catch {
        if (!silent) setBoard(null);
      } finally {
        if (!silent) setLoading(false);
      }
    },
    [projectId]
  );

  useEffect(() => {
    loadBoard();
  }, [loadBoard, refreshKey]);

  const sprints = useMemo(() => board?.sprints || [], [board]);

  // Tự đồng bộ Sprint đang chọn (ưu tiên initialSprintId từ URL khi ở chế độ sprint-page)
  useEffect(() => {
    if (!sprints.length) {
      setSelectedSprintId(null);
      return;
    }
    if (mode === 'sprint-page' && initialSprintId != null) {
      const matched = sprints.find((s) => String(s.id) === String(initialSprintId));
      if (matched) {
        setSelectedSprintId(matched.id);
        return;
      }
    }
    setSelectedSprintId((prev) => {
      if (prev != null && sprints.some((s) => s.id === prev)) return prev;
      return pickDefaultSprintId(sprints);
    });
  }, [sprints, mode, initialSprintId]);

  const selectedSprint = useMemo(
    () => sprints.find((s) => s.id === selectedSprintId) || sprints[0] || null,
    [sprints, selectedSprintId]
  );

  const selectedMilestones = useMemo(
    () => selectedSprint?.milestones || [],
    [selectedSprint]
  );

  // Reset Milestone nếu mốc đang chọn không còn thuộc Sprint hiện tại
  useEffect(() => {
    if (selectedMilestoneId === 'ALL') return;
    if (!selectedMilestones.some((m) => String(m.id) === String(selectedMilestoneId))) {
      setSelectedMilestoneId('ALL');
    }
  }, [selectedMilestones, selectedMilestoneId]);

  const milestoneColorMap = useMemo(() => {
    const map = {};
    selectedMilestones.forEach((ms, idx) => {
      map[ms.id] = MILESTONE_PALETTE[idx % MILESTONE_PALETTE.length];
    });
    return map;
  }, [selectedMilestones]);

  // Gom toàn bộ task của Sprint đang chọn kèm ngữ cảnh Milestone / Sprint / màu
  const allSprintTasks = useMemo(() => {
    if (!selectedSprint) return [];
    const list = [];
    for (const ms of selectedMilestones) {
      const msColor = milestoneColorMap[ms.id] || MILESTONE_PALETTE[0];
      for (const t of ms.tasks || []) {
        list.push({
          ...t,
          _milestone: ms,
          _milestoneId: ms.id,
          _milestoneTitle: ms.title,
          _milestoneColor: msColor,
          _sprint: selectedSprint,
          _sprintCode: selectedSprint.sprintCode,
          _sprintName: selectedSprint.name,
          _sprintStatus: selectedSprint.status,
        });
      }
    }
    return list;
  }, [selectedSprint, selectedMilestones, milestoneColorMap]);

  // Tự phản chiếu detailTask mới nhất khi realtime sync hoặc tự đóng nếu task bị xóa
  const detailTask = useMemo(() => {
    if (detailTaskId == null) return null;
    return allSprintTasks.find((t) => String(t.id) === String(detailTaskId)) || null;
  }, [allSprintTasks, detailTaskId]);

  useEffect(() => {
    if (detailTaskId != null && !detailTask) {
      setDetailTaskId(null);
    }
  }, [detailTaskId, detailTask]);

  // Danh sách nhân sự có task trong Sprint để dựng bộ lọc Avatar
  const sprintAssignees = useMemo(() => {
    const seen = new Map();
    let hasUnassigned = false;
    for (const t of allSprintTasks) {
      if (t.assigneeId == null) {
        hasUnassigned = true;
      } else if (!seen.has(String(t.assigneeId))) {
        seen.set(String(t.assigneeId), {
          id: String(t.assigneeId),
          name: t.assigneeName || 'Kỹ sư',
          count: 1,
        });
      } else {
        seen.get(String(t.assigneeId)).count += 1;
      }
    }
    return { list: Array.from(seen.values()), hasUnassigned };
  }, [allSprintTasks]);

  const inReviewCount = useMemo(
    () => allSprintTasks.filter((t) => t.status === 'IN_REVIEW').length,
    [allSprintTasks]
  );

  const overdueCount = useMemo(
    () => allSprintTasks.filter((t) => isOverdueTask(t)).length,
    [allSprintTasks]
  );

  const filteredTasks = useMemo(() => {
    const q = searchText.trim().toLowerCase();
    return allSprintTasks.filter((t) => {
      if (selectedMilestoneId !== 'ALL' && String(t._milestoneId) !== String(selectedMilestoneId)) {
        return false;
      }
      if (assigneeFilter === 'UNASSIGNED' && t.assigneeId != null) return false;
      if (
        assigneeFilter !== 'ALL' &&
        assigneeFilter !== 'UNASSIGNED' &&
        String(t.assigneeId) !== String(assigneeFilter)
      ) {
        return false;
      }
      if (priorityFilter !== 'ALL' && String(t.priority || '').toUpperCase() !== priorityFilter) {
        return false;
      }
      if (quickFilter === 'IN_REVIEW' && t.status !== 'IN_REVIEW') return false;
      if (quickFilter === 'OVERDUE' && !isOverdueTask(t)) return false;
      if (q) {
        const hay = `${t.title || ''} ${t.description || ''} ${t.assigneeName || ''} ${t._milestoneTitle || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [allSprintTasks, selectedMilestoneId, assigneeFilter, priorityFilter, quickFilter, searchText]);

  const hasActiveFilter =
    selectedMilestoneId !== 'ALL' ||
    assigneeFilter !== 'ALL' ||
    priorityFilter !== 'ALL' ||
    quickFilter !== 'ALL' ||
    searchText.trim().length > 0;

  const clearAllFilters = () => {
    setSelectedMilestoneId('ALL');
    setAssigneeFilter('ALL');
    setPriorityFilter('ALL');
    setQuickFilter('ALL');
    setSearchText('');
  };

  const handleOpenSprintPage = (sp) => {
    if (!sp) return;
    if (onOpenSprint) {
      onOpenSprint(sp);
      return;
    }
    const base = location.pathname.replace(/\/+$/, '');
    navigate(`${base}/sprints/${sp.id}`);
  };

  const handleSelectSprint = (sprintId) => {
    if (String(sprintId) === String(selectedSprintId)) return;
    setSelectedSprintId(sprintId);
    clearAllFilters();
    setDetailTaskId(null);
    if (mode === 'sprint-page' && onOpenSprint) {
      const sp = sprints.find((s) => String(s.id) === String(sprintId));
      if (sp) onOpenSprint(sp);
    }
  };

  const hasOpenModal = Boolean(
    detailTaskId ||
      aiMilestone ||
      aiSprint ||
      manualTaskMs ||
      editingTask ||
      editingSprint ||
      milestoneModal ||
      deleteTarget ||
      isNewSprintOpen ||
      reviewModal ||
      handoverModal
  );

  useRealtimeSync(() => loadBoard(true), {
    events: ['hrm:tech-sync', 'hrm:notification'],
    paused: hasOpenModal,
  });

  const notifyRefresh = async () => {
    await loadBoard(true);
    onBoardChanged?.();
  };

  const checkCanReviewTask = useCallback(
    (task) => {
      if (!board?.canManageAgile || !task) return false;
      const isMy = currentUserId != null && String(task.assigneeId) === String(currentUserId);
      return !isMy || isTopTechGovernance;
    },
    [board?.canManageAgile, currentUserId, isTopTechGovernance]
  );

  const openManualTaskModal = (preferredMs = null) => {
    if (!selectedSprint) return;
    const msList = selectedSprint.milestones || [];
    if (msList.length === 0) {
      toast?.show('Chưa có Milestone', 'Vui lòng tạo ít nhất 1 Milestone trong Sprint trước khi thêm Task.', 'warning');
      setMilestoneModal({ mode: 'create', sprint: selectedSprint });
      return;
    }
    const targetMs =
      preferredMs ||
      (selectedMilestoneId !== 'ALL'
        ? msList.find((m) => String(m.id) === String(selectedMilestoneId))
        : null) ||
      msList.find((m) => (m.completionPercent || 0) < 100) ||
      msList[0];

    setManualTaskMs(targetMs);
    setManualTaskForm({
      milestoneId: String(targetMs.id),
      title: '',
      description: '',
      requiredRole: 'BACKEND_DEV',
      priority: 'MEDIUM',
      estimatedHours: 6,
      dueDate: targetMs.dueDate || '',
      assigneeId: '',
    });
  };

  const handleCreateManualTask = async (e) => {
    e.preventDefault();
    const targetMsId = manualTaskForm.milestoneId || manualTaskMs?.id;
    if (!targetMsId || !manualTaskForm.title.trim()) return;
    const chosenMs = selectedMilestones.find((m) => String(m.id) === String(targetMsId)) || manualTaskMs;
    try {
      setBusyId('create-task');
      await api.post(`/api/tech-sales/milestones/${targetMsId}/tasks/bulk-create`, {
        tasks: [
          {
            title: manualTaskForm.title.trim(),
            description: manualTaskForm.description.trim(),
            requiredRole: manualTaskForm.requiredRole,
            priority: manualTaskForm.priority,
            estimatedHours: Number(manualTaskForm.estimatedHours) || 4,
            dueDate: manualTaskForm.dueDate || chosenMs?.dueDate || null,
            assigneeId: manualTaskForm.assigneeId ? Number(manualTaskForm.assigneeId) : null,
            aiGenerated: false,
          },
        ],
      });
      toast?.show('Đã thêm Task', `Đã tạo task "${manualTaskForm.title.trim()}".`, 'success');
      setManualTaskMs(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show('Lỗi tạo Task', err.response?.data?.message || 'Không thể thêm Task', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const openEditTask = (sp, ms, task) => {
    setDetailTaskId(null);
    setEditingTask({ task, milestone: ms, sprint: sp, milestoneTitle: ms?.title || '' });
    setEditTaskForm({
      title: task.title || '',
      description: task.description || '',
      requiredRole: task.requiredRole || 'BACKEND_DEV',
      priority: task.priority || 'MEDIUM',
      estimatedHours: task.estimatedHours ?? 4,
      dueDate: task.dueDate || ms?.dueDate || '',
      assigneeId: task.assigneeId ? String(task.assigneeId) : '',
    });
  };

  const openApproveModal = (task) => {
    setDetailTaskId(null);
    setReviewModal({ task, approved: true });
    setReviewNote('Đạt yêu cầu kỹ thuật.');
  };

  const openRejectModal = (task) => {
    setDetailTaskId(null);
    setReviewModal({ task, approved: false });
    setReviewNote('');
  };

  const openDeleteTaskModal = (task) => {
    setDetailTaskId(null);
    setDeleteTarget({
      type: 'TASK',
      sprint: task._sprint || selectedSprint,
      milestone: task._milestone,
      task,
    });
  };

  const editTaskImpactItems = useMemo(() => {
    if (!editingTask?.task) return [];
    const t = editingTask.task;
    const ms = editingTask.milestone;
    const sp = editingTask.sprint;
    const items = [];

    const oldHours = Number(t.estimatedHours || 0);
    const nextHours = Number(editTaskForm.estimatedHours || 0);
    const loggedHours = Number(t.loggedHours || 0);
    if (nextHours > 0 && nextHours !== oldHours) {
      items.push(
        `Thay đổi giờ ước tính (${oldHours}h → ${nextHours}h) sẽ tự động tính lại % tiến độ của Milestone "${ms?.title || ''}", ${sp?.sprintCode || 'Sprint'} và Dự án.${
          loggedHours > 0 && nextHours < loggedHours
            ? ` Lưu ý: Task đã ghi ${formatHours(loggedHours)} Worklog (vượt giờ dự toán mới).`
            : ''
        }`
      );
    }

    const oldAssignee = t.assigneeId ? String(t.assigneeId) : '';
    if (editTaskForm.assigneeId !== oldAssignee) {
      const nextMember = activeMembers.find((m) => String(m.userId) === String(editTaskForm.assigneeId));
      items.push(
        `Chuyển người phụ trách (${t.assigneeName || 'Chưa phân công'} → ${
          nextMember ? nextMember.userName : 'Chưa phân công'
        }) sẽ cập nhật ngay trên bảng "Quản lý Task" của kỹ sư liên quan và gửi thông báo phân công lại.`
      );
    }

    if (editTaskForm.dueDate && ms?.dueDate && editTaskForm.dueDate > ms.dueDate) {
      items.push(
        `Hạn hoàn thành mới (${formatDateVN(editTaskForm.dueDate)}) đang muộn hơn hạn của Milestone (${formatDateVN(ms.dueDate)}).`
      );
    }

    if (t.status === 'DONE') {
      items.push(
        `Task này đã được duyệt Hoàn tất (DONE): chỉnh sửa nội dung / giờ ước tính sẽ đồng bộ trực tiếp vào số liệu tiến độ của Milestone (${ms?.completionPercent ?? 0}%) và Sprint (${sp?.progressPercent ?? 0}%).`
      );
    } else if (t.status === 'IN_PROGRESS' || t.status === 'IN_REVIEW') {
      items.push(
        `Task đang ở trạng thái "${TASK_STATUS_META[t.status]?.label || t.status}": thay đổi phạm vi hoặc hạn chót sẽ ảnh hưởng trực tiếp kỹ sư đang thực hiện / chờ duyệt Quality Gate.`
      );
    }

    if (loggedHours > 0) {
      items.push(
        `Task hiện đã gắn ${formatHours(loggedHours)} (${t.worklogCount || 1} lần ghi Worklog) — các bản ghi Worklog được giữ nguyên và sẽ đối chiếu theo giờ dự toán mới.`
      );
    }

    if (items.length === 0) {
      items.push(
        `Thay đổi thông tin Task sẽ đồng bộ ngay sang bảng "Quản lý Task" của kỹ sư phụ trách và tự động cập nhật tiến độ Milestone / Sprint nếu thay đổi giờ ước tính.`
      );
    }
    return items;
  }, [editingTask, editTaskForm, activeMembers]);

  const handleUpdateTask = async (e) => {
    e.preventDefault();
    if (!editingTask?.task?.id || !editTaskForm.title.trim()) return;
    try {
      setBusyId(`edit-task-${editingTask.task.id}`);
      await api.put(`/api/tech-sales/tasks/${editingTask.task.id}`, {
        title: editTaskForm.title.trim(),
        description: editTaskForm.description.trim(),
        requiredRole: editTaskForm.requiredRole,
        priority: editTaskForm.priority,
        estimatedHours: Number(editTaskForm.estimatedHours) || 4,
        dueDate: editTaskForm.dueDate || null,
        assigneeId: editTaskForm.assigneeId ? Number(editTaskForm.assigneeId) : null,
      });
      toast?.show('Đã cập nhật Task', `Đã lưu thay đổi cho task "${editTaskForm.title.trim()}".`, 'success');
      setEditingTask(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show('Lỗi cập nhật Task', err.response?.data?.message || 'Không thể cập nhật Task', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleUpdateSprint = async (payload) => {
    if (!editingSprint?.id) return;
    try {
      setBusyId(`edit-sprint-${editingSprint.id}`);
      await api.put(`/api/tech-sales/sprints/${editingSprint.id}`, payload);
      toast?.show(
        'Đã cập nhật Sprint',
        `Đã lưu thay đổi cho ${editingSprint.sprintCode} — ${payload.name}.`,
        'success'
      );
      setEditingSprint(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show('Không thể cập nhật Sprint', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleSaveMilestone = async (payload) => {
    if (!milestoneModal?.sprint?.id) return;
    const isEdit = milestoneModal.mode === 'edit' && milestoneModal.milestone?.id;
    try {
      setBusyId(isEdit ? `edit-ms-${milestoneModal.milestone.id}` : `create-ms-${milestoneModal.sprint.id}`);
      if (isEdit) {
        await api.put(`/api/tech-sales/milestones/${milestoneModal.milestone.id}`, payload);
        toast?.show('Đã cập nhật Milestone', `Đã lưu thay đổi cho mốc "${payload.title}".`, 'success');
      } else {
        await api.post(`/api/tech-sales/sprints/${milestoneModal.sprint.id}/milestones`, payload);
        toast?.show(
          'Đã thêm Milestone',
          `Đã bổ sung mốc "${payload.title}" vào ${milestoneModal.sprint.sprintCode}.`,
          'success'
        );
      }
      setMilestoneModal(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show(
        isEdit ? 'Không thể cập nhật Milestone' : 'Không thể thêm Milestone',
        err.response?.data?.message || 'Đã có lỗi xảy ra',
        'error'
      );
    } finally {
      setBusyId(null);
    }
  };

  const handleConfirmDelete = async (target) => {
    if (!target) return;
    try {
      if (target.type === 'SPRINT') {
        setBusyId(`del-sprint-${target.sprint.id}`);
        await api.delete(`/api/tech-sales/sprints/${target.sprint.id}`);
        toast?.show('Đã xóa Sprint', `Đã xóa ${target.sprint.sprintCode} và đồng bộ lại tiến độ dự án.`, 'success');
        setDeleteTarget(null);
        await notifyRefresh();
        if (mode === 'sprint-page' && String(target.sprint.id) === String(selectedSprintId)) {
          onSprintDeleted?.(target.sprint.id);
        }
        return;
      } else if (target.type === 'MILESTONE') {
        setBusyId(`del-ms-${target.milestone.id}`);
        await api.delete(`/api/tech-sales/milestones/${target.milestone.id}`);
        toast?.show('Đã xóa Milestone', `Đã xóa mốc "${target.milestone.title}".`, 'success');
      } else if (target.type === 'TASK') {
        setBusyId(`del-task-${target.task.id}`);
        await api.delete(`/api/tech-sales/tasks/${target.task.id}`);
        toast?.show('Đã xóa Task', `Đã xóa task "${target.task.title}".`, 'success');
      }
      setDeleteTarget(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show('Không thể xóa', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleConfirmReviewTask = async (e) => {
    e.preventDefault();
    if (!reviewModal) return;
    if (!reviewModal.approved && reviewNote.trim().length < 3) {
      toast?.show('Thiếu lý do', 'Vui lòng nhập lý do trả lại chỉnh sửa (>= 3 ký tự).', 'warning');
      return;
    }
    try {
      setBusyId(`rev-${reviewModal.task.id}`);
      await api.put(`/api/tech-sales/tasks/${reviewModal.task.id}/review`, {
        approved: reviewModal.approved,
        reviewNote: reviewNote.trim() || null,
      });
      toast?.show(
        reviewModal.approved ? 'Đã duyệt hoàn tất Task' : 'Đã trả lại Task chỉnh sửa',
        reviewModal.approved
          ? `Tiến độ Milestone & Sprint đã tự động đồng bộ.`
          : `Đã thông báo tới kỹ sư để chỉnh sửa lại.`,
        'success'
      );
      setReviewModal(null);
      setReviewNote('');
      await notifyRefresh();
    } catch (err) {
      toast?.show('Lỗi duyệt Task', err.response?.data?.message || 'Không thể duyệt Task', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleSubmitSprintHandover = async (e) => {
    e.preventDefault();
    if (!handoverModal) return;
    try {
      setBusyId(`handover-${handoverModal.id}`);
      await api.post(`/api/tech-sales/sprints/${handoverModal.id}/submit-handover`, {
        handoverNote: handoverNote.trim() || null,
        demoUrl: demoUrl.trim() || null,
      });
      toast?.show(
        'Đã bàn giao Sprint sang Kinh doanh',
        `${handoverModal.sprintCode} đã được gửi sang Phòng Kinh doanh để khách hàng nghiệm thu.`,
        'success'
      );
      setHandoverModal(null);
      setHandoverNote('');
      setDemoUrl('');
      await notifyRefresh();
    } catch (err) {
      toast?.show('Không thể bàn giao', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setBusyId(null);
    }
  };

  const handleCreateManualSprint = async (e) => {
    e.preventDefault();
    const sumW = newSprintForm.milestones.reduce((s, m) => s + (Number(m.weightPercent) || 0), 0);
    if (sumW > 100) {
      toast?.show('Vượt trọng số', `Tổng trọng số Milestone trong Sprint là ${sumW}% (> 100%).`, 'error');
      return;
    }
    try {
      setBusyId('create-sprint');
      const res = await api.post(`/api/tech-sales/projects/${projectId}/sprints`, {
        name: newSprintForm.name.trim(),
        goal: newSprintForm.goal.trim(),
        sprintType: newSprintForm.sprintType,
        durationWeeks: Number(newSprintForm.durationWeeks) || 2,
        startDate: newSprintForm.startDate || null,
        endDate: newSprintForm.endDate || null,
        plannedEffortDays: Number(newSprintForm.plannedEffortDays) || 10,
        requiresClientAcceptance: true,
        milestones: newSprintForm.milestones
          .filter((m) => m.title && m.title.trim())
          .map((m) => ({
            title: m.title.trim(),
            description: m.description?.trim() || '',
            dueDate: m.dueDate || newSprintForm.endDate || null,
            weightPercent: Number(m.weightPercent) || 0,
          })),
      });
      const createdId = res?.data?.data?.id;
      toast?.show('Đã thêm Sprint mới', `Đã khởi tạo "${newSprintForm.name.trim()}".`, 'success');
      setIsNewSprintOpen(false);
      await notifyRefresh();
      if (createdId && mode === 'sprint-page') {
        setSelectedSprintId(createdId);
        clearAllFilters();
        if (onOpenSprint) {
          onOpenSprint({ id: createdId });
        }
      }
    } catch (err) {
      toast?.show('Lỗi tạo Sprint', err.response?.data?.message || 'Không thể tạo Sprint mới', 'error');
    } finally {
      setBusyId(null);
    }
  };

  if (loading) {
    return (
      <div className="bg-white rounded-2xl border border-slate-200 shadow-xs p-6 flex items-center gap-2 text-xs text-slate-500">
        <Loader2 size={15} className="animate-spin text-blue-600" />
        <span>Đang tải bảng lộ trình Agile Scrum (Sprints &amp; Tasks)...</span>
      </div>
    );
  }

  if (!board) return null;

  const stMeta = selectedSprint ? SPRINT_STATUS_META[selectedSprint.status] || SPRINT_STATUS_META.PLANNED : null;
  const isSprintEditable = Boolean(
    selectedSprint && ['PLANNED', 'IN_PROGRESS', 'REWORK_REQUIRED'].includes(selectedSprint.status)
  );
  const isSprintLocked = Boolean(
    selectedSprint && ['CLIENT_ACCEPTED', 'HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(selectedSprint.status)
  );
  const canMutateSprint = Boolean(board.canManageAgile && isSprintEditable);
  const canSubmitHandover = Boolean(canMutateSprint && (selectedSprint?.progressPercent || 0) >= 100);

  const isOverviewMode = mode !== 'sprint-page';

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-xs p-5 sm:p-6 space-y-4">
      {/* TẦNG 1: Header tổng (chế độ overview) hoặc Thanh chuyển nhanh Sprint gọn (chế độ sprint-page) */}
      {isOverviewMode ? (
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="space-y-1">
            <div className="flex items-center gap-2 flex-wrap">
              <h3 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
                <Layers size={18} className="text-[#1E3A8A]" />
                <span>Lộ trình Agile Scrum · Danh sách Sprint</span>
              </h3>
              {board.projectTechLead && (
                <span className="text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-blue-100 text-[#0F2557] border border-blue-300">
                  Bạn là Tech Lead dự án (Có quyền AI chia Task &amp; Duyệt Quality Gate)
                </span>
              )}
            </div>
            <p className="text-xs text-slate-500">
              Chọn một Sprint để mở trang <strong>Bảng Trello chi tiết</strong> (Milestones &amp; Tasks). Tiến độ dự án:{' '}
              <strong>{board.overallProgressPercent}%</strong>.
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            <div className="flex items-center gap-1.5 text-[11px] font-bold tabular-nums">
              <span className="px-2.5 py-1 rounded-lg bg-slate-100 text-slate-700 border border-slate-200">
                {board.coreSprintsCount} Sprint gốc
              </span>
              {board.crSprintsCount > 0 && (
                <span className="px-2.5 py-1 rounded-lg bg-amber-50 text-amber-800 border border-amber-200">
                  {board.crSprintsCount} Sprint phát sinh CR
                </span>
              )}
              <span className="px-2.5 py-1 rounded-lg bg-emerald-50 text-emerald-800 border border-emerald-200">
                {board.acceptedSprintsCount}/{sprints.length} đã nghiệm thu KH
              </span>
            </div>

            {board.canManageAgile && (
              <button
                type="button"
                onClick={() => {
                  const nextIdx = sprints.length + 1;
                  const today = new Date().toISOString().slice(0, 10);
                  setNewSprintForm({
                    name: `Sprint ${nextIdx}: `,
                    goal: '',
                    sprintType: 'CORE',
                    durationWeeks: 2,
                    startDate: today,
                    endDate: '',
                    plannedEffortDays: 10,
                    milestones: [{ title: '', description: '', dueDate: '', weightPercent: 100 }],
                  });
                  setIsNewSprintOpen(true);
                }}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-2xs cursor-pointer"
              >
                <Plus size={14} />
                <span>Thêm Sprint</span>
              </button>
            )}
          </div>
        </div>
      ) : (
        <div className="flex flex-wrap items-center justify-between gap-2 pb-1 border-b border-slate-100">
          <div className="flex items-center gap-2 flex-wrap">
            <span className="text-xs font-bold text-slate-500">Chuyển nhanh Sprint:</span>
            {board.projectTechLead && (
              <span className="text-[10.5px] font-bold px-2 py-0.5 rounded-full bg-blue-100 text-[#0F2557] border border-blue-200">
                Tech Lead dự án
              </span>
            )}
          </div>
          {board.canManageAgile && (
            <button
              type="button"
              onClick={() => {
                const nextIdx = sprints.length + 1;
                const today = new Date().toISOString().slice(0, 10);
                setNewSprintForm({
                  name: `Sprint ${nextIdx}: `,
                  goal: '',
                  sprintType: 'CORE',
                  durationWeeks: 2,
                  startDate: today,
                  endDate: '',
                  plannedEffortDays: 10,
                  milestones: [{ title: '', description: '', dueDate: '', weightPercent: 100 }],
                });
                setIsNewSprintOpen(true);
              }}
              className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold cursor-pointer"
            >
              <Plus size={13} />
              <span>Thêm Sprint</span>
            </button>
          )}
        </div>
      )}

      {/* Empty state */}
      {sprints.length === 0 || !selectedSprint ? (
        <div className="rounded-xl border border-dashed border-slate-200 bg-slate-50/70 p-8 text-center space-y-2">
          <p className="text-xs font-semibold text-slate-600">
            Dự án này chưa có Sprint Agile Scrum nào được thiết lập.
          </p>
          <p className="text-[11px] text-slate-500">
            {board.canManageAgile
              ? 'Bấm "Thêm Sprint" ở góc phải để bắt đầu chia Sprint, Milestone và dùng AI gợi ý phân công Task cho đội ngũ.'
              : 'Quản lý dự án hoặc Tech Lead sẽ thiết lập các Sprint triển khai tại đây.'}
          </p>
        </div>
      ) : isOverviewMode ? (
        /* CHẾ ĐỘ OVERVIEW: Lưới thẻ Danh sách các Sprint */
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3.5">
          {sprints.map((sp) => {
            const meta = SPRINT_STATUS_META[sp.status] || SPRINT_STATUS_META.PLANNED;
            const isCr = sp.sprintType === 'CHANGE_REQUEST';
            const editable = ['PLANNED', 'IN_PROGRESS', 'REWORK_REQUIRED'].includes(sp.status);
            const locked = ['CLIENT_ACCEPTED', 'HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(sp.status);
            const canMutateThis = Boolean(board.canManageAgile && editable);
            const canHandoverThis = Boolean(canMutateThis && (sp.progressPercent || 0) >= 100);
            const msList = sp.milestones || [];
            const previewMs = msList.slice(0, 3);
            const extraMs = Math.max(0, msList.length - previewMs.length);

            return (
              <div
                key={sp.id}
                role="button"
                tabIndex={0}
                onClick={() => handleOpenSprintPage(sp)}
                onKeyDown={(e) => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    handleOpenSprintPage(sp);
                  }
                }}
                className="group rounded-2xl border border-slate-200 bg-white hover:border-[#0F2557]/50 hover:shadow-md transition p-4 flex flex-col justify-between gap-3 cursor-pointer"
              >
                <div className="space-y-2.5">
                  {/* Hàng badge */}
                  <div className="flex items-start justify-between gap-2">
                    <div className="flex items-center gap-1.5 flex-wrap min-w-0">
                      <span
                        className={`font-mono text-[11px] font-extrabold px-2.5 py-0.5 rounded-lg text-white ${
                          isCr ? 'bg-amber-600' : 'bg-[#0F2557]'
                        }`}
                      >
                        {sp.sprintCode}
                      </span>
                      <span
                        className={`text-[10.5px] font-bold px-2 py-0.5 rounded-full border ${
                          isCr
                            ? 'bg-amber-50 text-amber-800 border-amber-200'
                            : 'bg-blue-50 text-blue-800 border-blue-200'
                        }`}
                      >
                        {isCr ? 'Phát sinh CR' : 'Hợp đồng gốc'}
                      </span>
                      <span className={`text-[10.5px] font-bold px-2 py-0.5 rounded-full border ${meta.badge}`}>
                        {meta.label}
                      </span>
                      {sp.aiGenerated && (
                        <span className="inline-flex items-center gap-0.5 text-[10px] font-bold px-1.5 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                          <Sparkles size={9} />
                          AI
                        </span>
                      )}
                      {locked && (
                        <span className="inline-flex items-center gap-0.5 text-[10px] font-bold px-1.5 py-0.5 rounded-full bg-emerald-50 text-emerald-800 border border-emerald-200">
                          <Lock size={9} />
                          {sp.status === 'CLIENT_ACCEPTED' ? 'Đã khóa' : 'Bàn giao'}
                        </span>
                      )}
                    </div>
                    <span className="text-base font-black text-[#0F2557] tabular-nums shrink-0">
                      {sp.progressPercent}%
                    </span>
                  </div>

                  {/* Tiêu đề & mục tiêu */}
                  <div className="space-y-1">
                    <h4 className="text-sm font-extrabold text-slate-900 group-hover:text-[#0F2557] transition-colors leading-snug">
                      {sp.name}
                    </h4>
                    {sp.goal && (
                      <p className="text-[11.5px] text-slate-500 line-clamp-2 leading-relaxed">{sp.goal}</p>
                    )}
                  </div>

                  {/* Thanh tiến độ */}
                  <div className="space-y-1.5">
                    <div className="w-full h-2 rounded-full bg-slate-100 overflow-hidden">
                      <div
                        className={`h-full rounded-full transition-all duration-300 ${
                          sp.status === 'CLIENT_ACCEPTED'
                            ? 'bg-emerald-600'
                            : sp.status === 'REWORK_REQUIRED'
                              ? 'bg-rose-500'
                              : isCr
                                ? 'bg-amber-500'
                                : 'bg-[#1E3A8A]'
                        }`}
                        style={{ width: `${sp.progressPercent || 0}%` }}
                      />
                    </div>
                    <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-500 tabular-nums">
                      <span className="inline-flex items-center gap-1">
                        <Calendar size={11} className="text-slate-400" />
                        <span>
                          {formatDateVN(sp.startDate)} → {formatDateVN(sp.endDate)} · {sp.plannedEffortDays} ngày công
                        </span>
                      </span>
                      <div className="flex items-center gap-1.5">
                        <span className="font-semibold text-slate-700">
                          {msList.length} mốc · {sp.doneTasksCount}/{sp.totalTasksCount} Task
                        </span>
                        {sp.inReviewTasksCount > 0 && (
                          <span className="px-1.5 py-0.5 rounded-full bg-amber-100 text-amber-800 border border-amber-300 text-[10px] font-extrabold">
                            {sp.inReviewTasksCount} chờ duyệt
                          </span>
                        )}
                      </div>
                    </div>
                  </div>

                  {/* Xem trước Milestones */}
                  {previewMs.length > 0 && (
                    <div className="flex items-center gap-1.5 flex-wrap">
                      {previewMs.map((ms, idx) => {
                        const c = MILESTONE_PALETTE[idx % MILESTONE_PALETTE.length];
                        return (
                          <span
                            key={ms.id}
                            title={`${ms.title} (${ms.completionPercent}%)`}
                            className={`inline-flex items-center gap-1 text-[10.5px] font-semibold px-2 py-0.5 rounded-md border max-w-[190px] ${c.pill}`}
                          >
                            <span className={`w-1.5 h-1.5 rounded-full shrink-0 ${c.dot}`} />
                            <span className="truncate">{ms.title}</span>
                          </span>
                        );
                      })}
                      {extraMs > 0 && (
                        <span className="text-[10.5px] font-bold px-2 py-0.5 rounded-md bg-slate-100 text-slate-600 border border-slate-200">
                          +{extraMs} mốc
                        </span>
                      )}
                    </div>
                  )}

                  {/* Banner trạng thái ngắn */}
                  {sp.status === 'REWORK_REQUIRED' && sp.salesAcceptanceNote && (
                    <div className="rounded-lg bg-rose-50 border border-rose-200 px-2.5 py-1.5 text-[11px] text-rose-800 flex items-start gap-1.5">
                      <AlertTriangle size={12} className="text-rose-600 shrink-0 mt-0.5" />
                      <span className="line-clamp-1">
                        <strong>Cần sửa lại:</strong> {sp.salesAcceptanceNote}
                      </span>
                    </div>
                  )}
                  {sp.status === 'CLIENT_ACCEPTED' && (
                    <div className="rounded-lg bg-emerald-50 border border-emerald-200 px-2.5 py-1.5 text-[11px] text-emerald-800 flex items-center gap-1.5">
                      <CheckCircle2 size={12} className="text-emerald-600 shrink-0" />
                      <span className="truncate">
                        {sp.clientAcceptanceEvidence || sp.salesAcceptanceNote || 'Khách hàng đã nghiệm thu'}
                      </span>
                    </div>
                  )}
                </div>

                {/* Chân thẻ */}
                <div className="pt-2.5 border-t border-slate-100 flex items-center justify-between gap-2 flex-wrap">
                  <div className="flex items-center gap-1.5">
                    {canMutateThis && (
                      <>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setEditingSprint(sp);
                          }}
                          title={`Chỉnh sửa ${sp.sprintCode}`}
                          aria-label={`Sửa Sprint ${sp.sprintCode}`}
                          className="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-slate-50 hover:bg-blue-50 text-slate-600 hover:text-blue-800 border border-slate-200 text-[11px] font-bold cursor-pointer"
                        >
                          <Pencil size={11} />
                          <span>Sửa</span>
                        </button>
                        <button
                          type="button"
                          onClick={(e) => {
                            e.stopPropagation();
                            setDeleteTarget({ type: 'SPRINT', sprint: sp });
                          }}
                          title={`Xóa ${sp.sprintCode}`}
                          aria-label={`Xóa Sprint ${sp.sprintCode}`}
                          className="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-slate-50 hover:bg-rose-50 text-rose-600 border border-slate-200 hover:border-rose-200 text-[11px] font-bold cursor-pointer"
                        >
                          <Trash2 size={11} />
                          <span>Xóa</span>
                        </button>
                      </>
                    )}
                    {canHandoverThis && (
                      <button
                        type="button"
                        onClick={(e) => {
                          e.stopPropagation();
                          setHandoverModal(sp);
                          setHandoverNote(`Đã hoàn tất 100% các mốc của ${sp.name}, sẵn sàng nghiệm thu.`);
                          setDemoUrl(sp.demoUrl || '');
                        }}
                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer"
                      >
                        <Send size={11} />
                        <span>Bàn giao KD</span>
                      </button>
                    )}
                  </div>

                  <span className="inline-flex items-center gap-1.5 text-xs font-extrabold text-[#0F2557] group-hover:translate-x-0.5 transition-transform ml-auto">
                    <LayoutGrid size={13} />
                    <span>Mở bảng Trello</span>
                    <ArrowRight size={13} />
                  </span>
                </div>
              </div>
            );
          })}
        </div>
      ) : (
        <div className="space-y-4">
          {/* Thanh chọn Sprint dạng Tab / Pill */}
          <div className="flex items-center gap-2 overflow-x-auto pb-1">
            {sprints.map((sp) => {
              const isSelected = sp.id === selectedSprint.id;
              const isCr = sp.sprintType === 'CHANGE_REQUEST';
              const meta = SPRINT_STATUS_META[sp.status] || SPRINT_STATUS_META.PLANNED;
              const locked = ['CLIENT_ACCEPTED', 'HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(sp.status);
              return (
                <button
                  key={sp.id}
                  type="button"
                  onClick={() => handleSelectSprint(sp.id)}
                  title={`${sp.sprintCode}: ${sp.name} — ${meta.label} (${sp.progressPercent}%)`}
                  className={`shrink-0 inline-flex items-center gap-2 px-3 py-2 rounded-xl border text-xs transition cursor-pointer ${
                    isSelected
                      ? isCr
                        ? 'bg-amber-600 text-white border-amber-700 shadow-sm'
                        : 'bg-[#0F2557] text-white border-[#0F2557] shadow-sm'
                      : 'bg-slate-50 hover:bg-slate-100 text-slate-700 border-slate-200'
                  }`}
                >
                  <span
                    className={`w-2 h-2 rounded-full shrink-0 ${
                      isSelected ? 'bg-white' : meta.dot
                    }`}
                  />
                  <span className="font-mono font-extrabold text-[11px]">{sp.sprintCode}</span>
                  <span className="max-w-[160px] truncate font-semibold">{sp.name}</span>
                  <span
                    className={`text-[10.5px] font-extrabold tabular-nums px-1.5 py-0.5 rounded-md ${
                      isSelected ? 'bg-white/20 text-white' : 'bg-white text-slate-700 border border-slate-200/80'
                    }`}
                  >
                    {sp.progressPercent}%
                  </span>
                  {sp.inReviewTasksCount > 0 && (
                    <span
                      title={`${sp.inReviewTasksCount} Task đang chờ duyệt`}
                      className={`text-[10px] font-extrabold px-1.5 py-0.5 rounded-full tabular-nums ${
                        isSelected ? 'bg-amber-400 text-slate-950' : 'bg-amber-100 text-amber-800 border border-amber-300'
                      }`}
                    >
                      {sp.inReviewTasksCount} chờ duyệt
                    </span>
                  )}
                  {locked && (
                    <Lock
                      size={11}
                      className={isSelected ? 'text-emerald-300' : 'text-emerald-600'}
                    />
                  )}
                </button>
              );
            })}
          </div>

          {/* TẦNG 2: Header Sprint đang chọn */}
          <div className="rounded-2xl border border-slate-200 bg-slate-50/40 overflow-hidden">
            <div className="p-4 bg-white border-b border-slate-200 space-y-2.5">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="space-y-1 min-w-0 flex-1">
                  <div className="flex items-center gap-2 flex-wrap">
                    <span
                      className={`font-mono text-[11px] font-extrabold px-2.5 py-0.5 rounded-lg text-white ${
                        selectedSprint.sprintType === 'CHANGE_REQUEST' ? 'bg-amber-600' : 'bg-[#0F2557]'
                      }`}
                    >
                      {selectedSprint.sprintCode}
                    </span>
                    <span
                      className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${
                        selectedSprint.sprintType === 'CHANGE_REQUEST'
                          ? 'bg-amber-50 text-amber-800 border-amber-200'
                          : 'bg-blue-50 text-blue-800 border-blue-200'
                      }`}
                    >
                      {selectedSprint.sprintType === 'CHANGE_REQUEST'
                        ? `Sprint Phát sinh${
                            selectedSprint.sourceChangeRequestCode
                              ? ` (${selectedSprint.sourceChangeRequestCode})`
                              : ''
                          }`
                        : 'Hợp đồng gốc'}
                    </span>
                    <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${stMeta.badge}`}>
                      {stMeta.label}
                    </span>
                    {selectedSprint.aiGenerated && (
                      <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                        <Sparkles size={10} />
                        AI đề xuất
                      </span>
                    )}
                    {isSprintLocked && (
                      <span
                        title={
                          selectedSprint.status === 'CLIENT_ACCEPTED'
                            ? 'Sprint đã được khách hàng nghiệm thu — hệ thống đã ẩn và khóa toàn bộ thao tác Sửa/Xóa trên Sprint, Milestone và Task.'
                            : 'Sprint đang chờ bàn giao / nghiệm thu với khách hàng — tạm khóa thao tác Sửa/Xóa.'
                        }
                        className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-emerald-50 text-emerald-800 border border-emerald-200"
                      >
                        <Lock size={10} />
                        {selectedSprint.status === 'CLIENT_ACCEPTED'
                          ? 'Đã khóa nghiệm thu'
                          : 'Đang bàn giao · Khóa sửa/xóa'}
                      </span>
                    )}
                  </div>
                  <h4 className="text-sm font-extrabold text-slate-900">{selectedSprint.name}</h4>
                  {selectedSprint.goal && <p className="text-xs text-slate-600">{selectedSprint.goal}</p>}
                </div>

                <div className="text-right space-y-0.5 shrink-0 tabular-nums">
                  <p className="text-lg font-black text-[#0F2557] leading-tight">{selectedSprint.progressPercent}%</p>
                  <p className="text-[11px] text-slate-500">
                    {formatDateVN(selectedSprint.startDate)} → {formatDateVN(selectedSprint.endDate)} ·{' '}
                    {selectedSprint.plannedEffortDays} ngày công
                  </p>
                  <p className="text-[11px] text-slate-500">
                    Tasks: <strong className="text-slate-800">{selectedSprint.doneTasksCount}/{selectedSprint.totalTasksCount}</strong>
                    {selectedSprint.inReviewTasksCount > 0 && (
                      <span className="ml-1.5 text-amber-700 font-bold">
                        ({selectedSprint.inReviewTasksCount} chờ duyệt)
                      </span>
                    )}
                  </p>
                </div>
              </div>

              <div className="w-full h-2 rounded-full bg-slate-100 overflow-hidden">
                <div
                  className={`h-full rounded-full transition-all duration-300 ${
                    selectedSprint.status === 'CLIENT_ACCEPTED'
                      ? 'bg-emerald-600'
                      : selectedSprint.status === 'REWORK_REQUIRED'
                        ? 'bg-rose-500'
                        : 'bg-[#1E3A8A]'
                  }`}
                  style={{ width: `${selectedSprint.progressPercent}%` }}
                />
              </div>

              {selectedSprint.status === 'REWORK_REQUIRED' && selectedSprint.salesAcceptanceNote && (
                <div className="rounded-xl bg-rose-50 border border-rose-200 px-3.5 py-2 text-xs text-rose-900 flex items-start gap-2">
                  <AlertTriangle size={15} className="text-rose-600 shrink-0 mt-0.5" />
                  <div>
                    <strong>Phòng Kinh doanh yêu cầu sửa lại (Lần {selectedSprint.reworkCount || 1}):</strong>{' '}
                    {selectedSprint.salesAcceptanceNote}
                  </div>
                </div>
              )}

              {selectedSprint.status === 'CLIENT_ACCEPTED' && (
                <div className="rounded-xl bg-emerald-50 border border-emerald-200 px-3.5 py-2 text-xs text-emerald-900 flex items-center justify-between gap-2 flex-wrap">
                  <span>
                    <strong className="text-emerald-800">Khách hàng đã nghiệm thu:</strong>{' '}
                    {selectedSprint.clientAcceptanceEvidence || selectedSprint.salesAcceptanceNote || 'Đạt yêu cầu'}
                  </span>
                  {selectedSprint.acceptedByName && (
                    <span className="text-[11px] text-emerald-700">Xác nhận bởi {selectedSprint.acceptedByName}</span>
                  )}
                </div>
              )}

              <div className="flex items-center justify-between gap-2 pt-0.5 flex-wrap">
                <span className="text-[11px] text-slate-500">
                  Tổng trọng số Milestone: <strong className="text-slate-700">{selectedSprint.totalWeightPercent}% / 100%</strong>
                  {selectedSprint.demoUrl && (
                    <a
                      href={selectedSprint.demoUrl}
                      target="_blank"
                      rel="noreferrer"
                      className="ml-3 inline-flex items-center gap-1 text-blue-700 font-semibold hover:underline"
                    >
                      <span>Link Demo / Staging</span>
                      <ExternalLink size={11} />
                    </a>
                  )}
                </span>

                <div className="flex items-center gap-1.5 flex-wrap">
                  {canMutateSprint && (selectedSprint.totalWeightPercent || 0) < 100 && (
                    <button
                      type="button"
                      onClick={() => setMilestoneModal({ mode: 'create', sprint: selectedSprint })}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-200 text-xs font-bold transition cursor-pointer"
                    >
                      <Plus size={13} />
                      <span>Thêm Milestone</span>
                    </button>
                  )}
                  {canMutateSprint && (
                    <>
                      <button
                        type="button"
                        onClick={() => setEditingSprint(selectedSprint)}
                        className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-blue-50 text-slate-700 hover:text-blue-800 border border-slate-200 hover:border-blue-200 text-xs font-bold transition cursor-pointer"
                        aria-label={`Sửa Sprint ${selectedSprint.sprintCode}`}
                      >
                        <Pencil size={12} />
                        <span>Sửa Sprint</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setDeleteTarget({ type: 'SPRINT', sprint: selectedSprint })}
                        className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-rose-50 text-rose-700 border border-rose-200 text-xs font-bold transition cursor-pointer"
                        aria-label={`Xóa Sprint ${selectedSprint.sprintCode}`}
                      >
                        <Trash2 size={12} />
                        <span>Xóa Sprint</span>
                      </button>
                    </>
                  )}
                  {canMutateSprint && selectedMilestones.length > 0 && (
                    <button
                      type="button"
                      onClick={() => setAiSprint(selectedSprint)}
                      title="AI chia Task & Phân công tổng hợp cho tất cả Milestone trong Sprint này"
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-gradient-to-r from-[#0F2557] to-[#1D4ED8] hover:from-blue-950 hover:to-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                    >
                      <Sparkles size={13} />
                      <span>AI chia Task (cả Sprint)</span>
                    </button>
                  )}
                  {canSubmitHandover && (
                    <button
                      type="button"
                      onClick={() => {
                        setHandoverModal(selectedSprint);
                        setHandoverNote(
                          `Đã hoàn tất 100% các mốc của ${selectedSprint.name}, sẵn sàng nghiệm thu.`
                        );
                        setDemoUrl(selectedSprint.demoUrl || '');
                      }}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer"
                    >
                      <Send size={13} />
                      <span>Bàn giao sang Kinh doanh</span>
                    </button>
                  )}
                </div>
              </div>
            </div>

            <div className="p-4 space-y-4">
              {/* TẦNG 3: Dải thẻ Milestone ngang (bấm để lọc Trello Board) */}
              {selectedMilestones.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-200 bg-white px-4 py-4 text-center text-xs text-slate-500 space-y-2">
                  <p>Chưa có Milestone nào trong {selectedSprint.sprintCode}.</p>
                  {canMutateSprint && (
                    <button
                      type="button"
                      onClick={() => setMilestoneModal({ mode: 'create', sprint: selectedSprint })}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 font-bold cursor-pointer"
                    >
                      <Plus size={12} />
                      <span>Thêm Milestone đầu tiên</span>
                    </button>
                  )}
                </div>
              ) : (
                <div className="flex items-stretch gap-2.5 overflow-x-auto pb-1">
                  {/* Thẻ Tất cả Milestone */}
                  <button
                    type="button"
                    onClick={() => setSelectedMilestoneId('ALL')}
                    className={`shrink-0 w-[160px] rounded-xl border bg-white p-3 text-left flex flex-col justify-between gap-2 transition cursor-pointer ${
                      selectedMilestoneId === 'ALL'
                        ? 'border-[#0F2557] ring-2 ring-[#0F2557]/15 shadow-xs'
                        : 'border-slate-200 hover:border-slate-300'
                    }`}
                  >
                    <div className="flex items-center justify-between gap-1">
                      <span className="text-[10.5px] font-bold uppercase tracking-wide text-slate-500">
                        Toàn cảnh Sprint
                      </span>
                      <Flag size={13} className={selectedMilestoneId === 'ALL' ? 'text-[#0F2557]' : 'text-slate-400'} />
                    </div>
                    <div>
                      <p className="text-xs font-extrabold text-slate-900">Tất cả Milestone</p>
                      <p className="text-[11px] text-slate-500 tabular-nums mt-0.5">
                        {selectedMilestones.length} mốc · {allSprintTasks.length} Task
                      </p>
                    </div>
                    <div className="h-1.5 w-full rounded-full bg-slate-100 overflow-hidden">
                      <div
                        className="h-full rounded-full bg-[#0F2557]"
                        style={{ width: `${selectedSprint.progressPercent || 0}%` }}
                      />
                    </div>
                  </button>

                  {/* Các thẻ Milestone */}
                  {selectedMilestones.map((ms, idx) => {
                    const color = MILESTONE_PALETTE[idx % MILESTONE_PALETTE.length];
                    const isActiveMs = String(selectedMilestoneId) === String(ms.id);
                    const msTaskCount = (ms.tasks || []).length;
                    const msDoneCount = (ms.tasks || []).filter((t) => t.status === 'DONE').length;

                    return (
                      <div
                        key={ms.id}
                        role="button"
                        tabIndex={0}
                        onClick={() =>
                          setSelectedMilestoneId((prev) => (String(prev) === String(ms.id) ? 'ALL' : ms.id))
                        }
                        onKeyDown={(e) => {
                          if (e.key === 'Enter' || e.key === ' ') {
                            e.preventDefault();
                            setSelectedMilestoneId((prev) => (String(prev) === String(ms.id) ? 'ALL' : ms.id));
                          }
                        }}
                        className={`shrink-0 min-w-[265px] max-w-[310px] rounded-xl border bg-white p-3 flex flex-col justify-between gap-2 transition cursor-pointer ${
                          isActiveMs
                            ? `${color.activeBorder} shadow-xs`
                            : 'border-slate-200 hover:border-slate-300'
                        }`}
                      >
                        <div className="space-y-1">
                          <div className="flex items-start justify-between gap-2">
                            <div className="flex items-center gap-1.5 min-w-0">
                              <span className={`w-2.5 h-2.5 rounded-full shrink-0 ${color.dot}`} />
                              <span className="text-xs font-extrabold text-slate-900 truncate" title={ms.title}>
                                {ms.title}
                              </span>
                            </div>
                            <span className="text-[11px] font-black text-[#0F2557] tabular-nums shrink-0">
                              {ms.completionPercent}%
                            </span>
                          </div>
                          <div className="flex items-center gap-1.5 text-[10.5px] text-slate-500 tabular-nums flex-wrap">
                            <span className={`px-1.5 py-0.5 rounded font-bold border ${color.pill}`}>
                              Trọng số {ms.weightPercent}%
                            </span>
                            <span>
                              {msDoneCount}/{msTaskCount} task
                            </span>
                            <span>· Hạn {formatDateVN(ms.dueDate).slice(0, 5)}</span>
                          </div>
                        </div>

                        <div className="h-1.5 w-full rounded-full bg-slate-100 overflow-hidden">
                          <div
                            className={`h-full rounded-full transition-all duration-300 ${
                              ms.completionPercent >= 100 ? 'bg-emerald-500' : color.bar
                            }`}
                            style={{ width: `${ms.completionPercent || 0}%` }}
                          />
                        </div>

                        <div className="flex items-center justify-between gap-1.5 pt-0.5 flex-wrap">
                          {onOpenDod ? (
                            <button
                              type="button"
                              onClick={(e) => {
                                e.stopPropagation();
                                onOpenDod(ms, selectedSprint);
                              }}
                              className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-md text-[10.5px] font-bold border cursor-pointer ${
                                ms.dodPendingRequiredCount > 0
                                  ? 'bg-amber-50 text-amber-800 border-amber-200'
                                  : 'bg-slate-50 text-slate-600 border-slate-200 hover:bg-slate-100'
                              }`}
                            >
                              <ListChecks size={11} />
                              <span>DoD {ms.dodCompletedCount}/{ms.dodTotalCount}</span>
                            </button>
                          ) : (
                            <span />
                          )}

                          {canMutateSprint && (
                            <div className="flex items-center gap-1">
                              <button
                                type="button"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  setAiMilestone(ms);
                                }}
                                title="AI chia Task & Phân công cho Milestone này"
                                className="inline-flex items-center gap-0.5 px-2 py-0.5 rounded-md bg-[#0F2557] hover:bg-blue-900 text-white text-[10px] font-bold cursor-pointer"
                              >
                                <Sparkles size={10} />
                                <span>AI</span>
                              </button>
                              <button
                                type="button"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  openManualTaskModal(ms);
                                }}
                                title="Thêm Task vào Milestone này"
                                className="inline-flex items-center gap-0.5 px-2 py-0.5 rounded-md bg-slate-100 hover:bg-slate-200 text-slate-700 text-[10px] font-bold cursor-pointer"
                              >
                                <Plus size={10} />
                                <span>Task</span>
                              </button>
                              <button
                                type="button"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  setMilestoneModal({ mode: 'edit', sprint: selectedSprint, milestone: ms });
                                }}
                                title="Sửa Milestone"
                                aria-label={`Sửa Milestone ${ms.title}`}
                                className="p-1 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-md cursor-pointer"
                              >
                                <Pencil size={11.5} />
                              </button>
                              <button
                                type="button"
                                onClick={(e) => {
                                  e.stopPropagation();
                                  setDeleteTarget({ type: 'MILESTONE', sprint: selectedSprint, milestone: ms });
                                }}
                                title="Xóa Milestone"
                                aria-label={`Xóa Milestone ${ms.title}`}
                                className="p-1 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-md cursor-pointer"
                              >
                                <Trash2 size={11.5} />
                              </button>
                            </div>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}

              {/* TẦNG 4: Thanh công cụ lọc nhanh + chuyển đổi Bảng Trello / Danh sách */}
              <div className="bg-white rounded-xl border border-slate-200 p-2.5 flex flex-wrap items-center justify-between gap-2.5">
                <div className="flex flex-wrap items-center gap-2 flex-1 min-w-[220px]">
                  {/* Tìm kiếm */}
                  <div className="relative flex-1 min-w-[180px] max-w-[260px]">
                    <Search size={13} className="absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400" />
                    <input
                      type="text"
                      value={searchText}
                      onChange={(e) => setSearchText(e.target.value)}
                      placeholder="Tìm tên Task, mô tả..."
                      className="w-full pl-8 pr-7 py-1.5 rounded-lg bg-slate-50 border border-slate-200 text-xs focus:bg-white focus:border-blue-400 outline-none"
                    />
                    {searchText && (
                      <button
                        type="button"
                        onClick={() => setSearchText('')}
                        aria-label="Xóa từ khóa tìm kiếm"
                        className="absolute right-2 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600 cursor-pointer"
                      >
                        <X size={13} />
                      </button>
                    )}
                  </div>

                  {/* Lọc theo Avatar người phụ trách */}
                  {(sprintAssignees.list.length > 0 || sprintAssignees.hasUnassigned) && (
                    <div className="flex items-center gap-1" title="Lọc theo người phụ trách">
                      {sprintAssignees.list.map((person) => {
                        const active = assigneeFilter === person.id;
                        return (
                          <button
                            key={person.id}
                            type="button"
                            onClick={() => setAssigneeFilter((prev) => (prev === person.id ? 'ALL' : person.id))}
                            title={`${person.name} (${person.count} Task)`}
                            className={`w-7 h-7 rounded-full text-[10px] font-extrabold flex items-center justify-center border transition cursor-pointer ${
                              active
                                ? 'bg-[#0F2557] text-white border-[#0F2557] ring-2 ring-blue-400/50 scale-105'
                                : 'bg-slate-100 hover:bg-blue-50 text-slate-700 border-slate-200'
                            }`}
                          >
                            {getInitials(person.name)}
                          </button>
                        );
                      })}
                      {sprintAssignees.hasUnassigned && (
                        <button
                          type="button"
                          onClick={() =>
                            setAssigneeFilter((prev) => (prev === 'UNASSIGNED' ? 'ALL' : 'UNASSIGNED'))
                          }
                          title="Lọc Task chưa phân công"
                          className={`px-2 h-7 rounded-full text-[10.5px] font-bold border border-dashed transition cursor-pointer ${
                            assigneeFilter === 'UNASSIGNED'
                              ? 'bg-slate-800 text-white border-slate-800'
                              : 'bg-slate-50 hover:bg-slate-100 text-slate-600 border-slate-300'
                          }`}
                        >
                          Chưa gán
                        </button>
                      )}
                    </div>
                  )}

                  {/* Lọc Độ ưu tiên */}
                  <select
                    value={priorityFilter}
                    onChange={(e) => setPriorityFilter(e.target.value)}
                    aria-label="Lọc theo độ ưu tiên"
                    className="px-2.5 py-1.5 rounded-lg bg-slate-50 border border-slate-200 text-xs font-semibold text-slate-700 focus:bg-white focus:border-blue-400 outline-none cursor-pointer"
                  >
                    <option value="ALL">Mọi ưu tiên</option>
                    <option value="CRITICAL">Khẩn cấp</option>
                    <option value="HIGH">Cao</option>
                    <option value="MEDIUM">Trung bình</option>
                    <option value="LOW">Thấp</option>
                  </select>

                  {/* Chip lọc nhanh: Cần duyệt / Quá hạn */}
                  <button
                    type="button"
                    onClick={() => setQuickFilter((p) => (p === 'IN_REVIEW' ? 'ALL' : 'IN_REVIEW'))}
                    className={`inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                      quickFilter === 'IN_REVIEW'
                        ? 'bg-amber-500 text-white border-amber-600'
                        : 'bg-amber-50/70 hover:bg-amber-100 text-amber-800 border-amber-200'
                    }`}
                  >
                    <span>Cần duyệt</span>
                    <span className="tabular-nums">({inReviewCount})</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => setQuickFilter((p) => (p === 'OVERDUE' ? 'ALL' : 'OVERDUE'))}
                    className={`inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-[11px] font-bold border transition cursor-pointer ${
                      quickFilter === 'OVERDUE'
                        ? 'bg-rose-600 text-white border-rose-700'
                        : 'bg-rose-50/70 hover:bg-rose-100 text-rose-700 border-rose-200'
                    }`}
                  >
                    <span>Quá hạn</span>
                    <span className="tabular-nums">({overdueCount})</span>
                  </button>

                  {hasActiveFilter && (
                    <button
                      type="button"
                      onClick={clearAllFilters}
                      className="inline-flex items-center gap-1 px-2 py-1.5 rounded-lg text-[11px] font-bold text-slate-500 hover:text-slate-800 hover:bg-slate-100 cursor-pointer"
                    >
                      <Filter size={11} />
                      <span>Xóa lọc</span>
                    </button>
                  )}
                </div>

                {/* Chuyển đổi Bảng Trello / Danh sách */}
                <div className="inline-flex items-center rounded-lg bg-slate-100 p-0.5 border border-slate-200/80 shrink-0">
                  <button
                    type="button"
                    onClick={() => changeViewMode('board')}
                    className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-[11px] font-bold transition cursor-pointer ${
                      viewMode === 'board'
                        ? 'bg-white text-[#0F2557] shadow-2xs'
                        : 'text-slate-600 hover:text-slate-900'
                    }`}
                  >
                    <LayoutGrid size={13} />
                    <span>Bảng Trello</span>
                  </button>
                  <button
                    type="button"
                    onClick={() => changeViewMode('list')}
                    className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-md text-[11px] font-bold transition cursor-pointer ${
                      viewMode === 'list'
                        ? 'bg-white text-[#0F2557] shadow-2xs'
                        : 'text-slate-600 hover:text-slate-900'
                    }`}
                  >
                    <List size={13} />
                    <span>Danh sách</span>
                  </button>
                </div>
              </div>

              {/* Nội dung chính: Bảng Trello hoặc Danh sách gọn */}
              {allSprintTasks.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-200 bg-white p-8 text-center space-y-2">
                  <p className="text-xs font-semibold text-slate-600">
                    Sprint này chưa có Task nào.
                  </p>
                  {canMutateSprint && selectedMilestones.length > 0 && (
                    <div className="flex items-center justify-center gap-2 pt-1 flex-wrap">
                      <button
                        type="button"
                        onClick={() => setAiSprint(selectedSprint)}
                        className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold cursor-pointer"
                      >
                        <Sparkles size={13} />
                        <span>Dùng AI chia Task cả Sprint</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => openManualTaskModal()}
                        className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-bold cursor-pointer"
                      >
                        <Plus size={13} />
                        <span>Thêm Task thủ công</span>
                      </button>
                    </div>
                  )}
                </div>
              ) : filteredTasks.length === 0 ? (
                <div className="rounded-xl border border-dashed border-slate-200 bg-white p-6 text-center space-y-2">
                  <p className="text-xs font-semibold text-slate-600">
                    Không có Task nào khớp với bộ lọc hiện tại.
                  </p>
                  <button
                    type="button"
                    onClick={clearAllFilters}
                    className="text-xs font-bold text-blue-700 hover:underline cursor-pointer"
                  >
                    Xóa toàn bộ bộ lọc
                  </button>
                </div>
              ) : viewMode === 'board' ? (
                <ProjectTrelloBoardView
                  tasks={filteredTasks}
                  canMutateSprint={canMutateSprint}
                  isSprintEditable={isSprintEditable}
                  canManageAgile={Boolean(board.canManageAgile)}
                  checkCanReview={checkCanReviewTask}
                  busyId={busyId}
                  onOpenDetail={(task) => setDetailTaskId(task.id)}
                  onApproveReview={openApproveModal}
                  onRejectReview={openRejectModal}
                  onEditTask={(task) => openEditTask(task._sprint || selectedSprint, task._milestone, task)}
                  onDeleteTask={openDeleteTaskModal}
                  onQuickAddTask={() => openManualTaskModal()}
                  onInvalidDrop={(msg) => toast?.show('Thao tác không hợp lệ', msg, 'warning')}
                />
              ) : (
                /* Chế độ Danh sách gọn nhóm theo Milestone */
                <div className="space-y-3">
                  {selectedMilestones
                    .filter((ms) => selectedMilestoneId === 'ALL' || String(ms.id) === String(selectedMilestoneId))
                    .map((ms) => {
                      const msTasks = filteredTasks.filter((t) => String(t._milestoneId) === String(ms.id));
                      if (msTasks.length === 0) return null;
                      const color = milestoneColorMap[ms.id] || MILESTONE_PALETTE[0];
                      return (
                        <div key={ms.id} className="rounded-xl border border-slate-200 bg-white overflow-hidden">
                          <div className="px-4 py-2.5 bg-slate-50 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
                            <div className="flex items-center gap-2 min-w-0">
                              <span className={`w-2.5 h-2.5 rounded-full shrink-0 ${color.dot}`} />
                              <span className="text-xs font-extrabold text-slate-900 truncate">{ms.title}</span>
                              <span className={`text-[10px] font-bold px-2 py-0.5 rounded border ${color.pill}`}>
                                {ms.weightPercent}%
                              </span>
                            </div>
                            <span className="text-[11px] font-semibold text-slate-500 tabular-nums">
                              {msTasks.length} Task · {ms.completionPercent}%
                            </span>
                          </div>
                          <div className="divide-y divide-slate-100">
                            {msTasks.map((t) => {
                              const tMeta = TASK_STATUS_META[t.status] || TASK_STATUS_META.TODO;
                              const canReviewThis = checkCanReviewTask(t);
                              const overdue = isOverdueTask(t);
                              return (
                                <div
                                  key={t.id}
                                  role="button"
                                  tabIndex={0}
                                  onClick={() => setDetailTaskId(t.id)}
                                  onKeyDown={(e) => {
                                    if (e.key === 'Enter' || e.key === ' ') {
                                      e.preventDefault();
                                      setDetailTaskId(t.id);
                                    }
                                  }}
                                  className="px-4 py-2.5 hover:bg-slate-50/80 flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs cursor-pointer"
                                >
                                  <div className="min-w-0 flex-1 space-y-0.5">
                                    <div className="flex items-center gap-1.5 flex-wrap">
                                      <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${tMeta.badge}`}>
                                        {tMeta.label}
                                      </span>
                                      <span
                                        className={`text-[10px] px-1.5 py-0.5 rounded ${
                                          PRIORITY_BADGE[t.priority] || 'bg-slate-100 text-slate-600'
                                        }`}
                                      >
                                        {t.priority}
                                      </span>
                                      <span className="font-bold text-slate-900">{t.title}</span>
                                      {t.aiGenerated && (
                                        <span className="text-[10px] text-indigo-700 bg-indigo-50 px-1.5 py-0.5 rounded font-semibold">
                                          AI
                                        </span>
                                      )}
                                    </div>
                                    <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-slate-500 tabular-nums">
                                      <span className="inline-flex items-center gap-1">
                                        <UserCheck size={11} className="text-blue-600" />
                                        <strong className="text-slate-700">{t.assigneeName || 'Chưa phân công'}</strong>
                                      </span>
                                      <span className="inline-flex items-center gap-1">
                                        <Clock size={11} />
                                        {Number(t.loggedHours || 0) > 0
                                          ? `${formatHours(t.loggedHours)} / ${formatHours(t.estimatedHours)}`
                                          : `${formatHours(t.estimatedHours)} dự toán`}
                                      </span>
                                      <span className={`inline-flex items-center gap-1 ${overdue ? 'text-rose-600 font-bold' : ''}`}>
                                        <Calendar size={11} />
                                        Hạn {formatDateVN(t.dueDate)}
                                      </span>
                                      {t.deliverableUrl && (
                                        <a
                                          href={t.deliverableUrl}
                                          target="_blank"
                                          rel="noreferrer"
                                          onClick={(e) => e.stopPropagation()}
                                          className="inline-flex items-center gap-0.5 text-blue-700 font-semibold hover:underline"
                                        >
                                          <span>Link PR</span>
                                          <ExternalLink size={10} />
                                        </a>
                                      )}
                                    </div>
                                  </div>

                                  <div className="flex items-center gap-1.5 shrink-0 flex-wrap">
                                    {isSprintEditable && canReviewThis && t.status === 'IN_REVIEW' && (
                                      <>
                                        <button
                                          type="button"
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            openApproveModal(t);
                                          }}
                                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer"
                                        >
                                          <CheckCircle2 size={12} />
                                          <span>Duyệt DONE</span>
                                        </button>
                                        <button
                                          type="button"
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            openRejectModal(t);
                                          }}
                                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 text-[11px] font-bold cursor-pointer"
                                        >
                                          <RotateCcw size={11} />
                                          <span>Trả lại sửa</span>
                                        </button>
                                      </>
                                    )}
                                    {isSprintEditable && board.canManageAgile && !canReviewThis && t.status === 'IN_REVIEW' && (
                                      <span className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-amber-50 text-amber-800 border border-amber-200 text-[11px] font-semibold">
                                        <Clock size={11} />
                                        <span>Chờ Trưởng phòng / GĐ duyệt</span>
                                      </span>
                                    )}
                                    {canMutateSprint && (
                                      <>
                                        <button
                                          type="button"
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            openEditTask(selectedSprint, ms, t);
                                          }}
                                          title="Sửa Task"
                                          aria-label={`Sửa Task ${t.title}`}
                                          className="p-1.5 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-lg cursor-pointer"
                                        >
                                          <Pencil size={13} />
                                        </button>
                                        <button
                                          type="button"
                                          disabled={busyId === `del-task-${t.id}`}
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            openDeleteTaskModal(t);
                                          }}
                                          title="Xóa Task"
                                          aria-label={`Xóa Task ${t.title}`}
                                          className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg cursor-pointer"
                                        >
                                          <Trash2 size={13} />
                                        </button>
                                      </>
                                    )}
                                  </div>
                                </div>
                              );
                            })}
                          </div>
                        </div>
                      );
                    })}
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Popup Chi tiết Task kiểu Trello */}
      <ProjectTaskDetailModal
        task={detailTask}
        isSprintEditable={isSprintEditable}
        canManageAgile={Boolean(board.canManageAgile)}
        canReviewThisTask={checkCanReviewTask(detailTask)}
        isMyTask={Boolean(
          detailTask && currentUserId != null && String(detailTask.assigneeId) === String(currentUserId)
        )}
        canOpenMyTasksTab={canOpenMyTasksTab}
        busyId={busyId}
        onClose={() => setDetailTaskId(null)}
        onApproveReview={openApproveModal}
        onRejectReview={openRejectModal}
        onEditTask={(t) => openEditTask(t._sprint || selectedSprint, t._milestone, t)}
        onDeleteTask={openDeleteTaskModal}
        onGoToMyTasks={() => {
          setDetailTaskId(null);
          navigate('/employee/my-projects?tab=tasks');
        }}
      />

      {/* AI #2 Modal: Chia Milestone thành Task & Gợi ý phân công */}
      <AiTaskSuggestionModal
        isOpen={Boolean(aiMilestone)}
        onClose={() => setAiMilestone(null)}
        milestone={aiMilestone}
        activeMembers={activeMembers}
        onCreated={notifyRefresh}
      />

      {/* AI #2B Modal: Chia Task & Phân công tổng hợp cả Sprint theo từng Milestone */}
      <AiSprintTasksSuggestionModal
        isOpen={Boolean(aiSprint)}
        onClose={() => setAiSprint(null)}
        sprint={aiSprint}
        activeMembers={activeMembers}
        onCreated={notifyRefresh}
      />

      {/* Modal Thêm Task thủ công */}
      {manualTaskMs &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-extrabold text-slate-900">Thêm Task mới</h3>
                  <p className="text-[11px] text-slate-500">
                    Sprint: {selectedSprint?.sprintCode} · {selectedSprint?.name}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setManualTaskMs(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleCreateManualTask} className="p-5 space-y-3 text-xs">
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Thuộc Milestone *</label>
                  <select
                    required
                    value={manualTaskForm.milestoneId}
                    onChange={(e) => {
                      const nextId = e.target.value;
                      const foundMs = selectedMilestones.find((m) => String(m.id) === String(nextId));
                      setManualTaskForm((p) => ({
                        ...p,
                        milestoneId: nextId,
                        dueDate: p.dueDate || foundMs?.dueDate || '',
                      }));
                    }}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                  >
                    {selectedMilestones.map((ms) => (
                      <option key={ms.id} value={ms.id}>
                        {ms.title} ({ms.weightPercent}%)
                      </option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Tên Task *</label>
                  <input
                    required
                    value={manualTaskForm.title}
                    onChange={(e) => setManualTaskForm((p) => ({ ...p, title: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    placeholder="VD: Xây dựng API đồng bộ thanh toán"
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Mô tả chi tiết</label>
                  <textarea
                    rows={2}
                    value={manualTaskForm.description}
                    onChange={(e) => setManualTaskForm((p) => ({ ...p, description: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Phân công kỹ sư</label>
                    <select
                      value={manualTaskForm.assigneeId}
                      onChange={(e) => setManualTaskForm((p) => ({ ...p, assigneeId: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      <option value="">— Chưa phân công —</option>
                      {activeMembers.map((m) => (
                        <option key={m.userId} value={m.userId}>
                          {m.userName} ({m.projectRole})
                        </option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Vai trò yêu cầu</label>
                    <select
                      value={manualTaskForm.requiredRole}
                      onChange={(e) => setManualTaskForm((p) => ({ ...p, requiredRole: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      {PROJECT_ROLES.map((r) => (
                        <option key={r.value} value={r.value}>
                          {r.shortLabel}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Độ ưu tiên</label>
                    <select
                      value={manualTaskForm.priority}
                      onChange={(e) => setManualTaskForm((p) => ({ ...p, priority: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      <option value="LOW">Thấp (LOW)</option>
                      <option value="MEDIUM">Trung bình (MEDIUM)</option>
                      <option value="HIGH">Cao (HIGH)</option>
                      <option value="CRITICAL">Khẩn cấp (CRITICAL)</option>
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Giờ ước tính</label>
                    <input
                      type="number"
                      min="0.1"
                      max="80"
                      step="0.01"
                      value={manualTaskForm.estimatedHours}
                      onChange={(e) => setManualTaskForm((p) => ({ ...p, estimatedHours: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div className="col-span-2">
                    <label className="block font-bold text-slate-700 mb-1">Hạn hoàn thành</label>
                    <input
                      type="date"
                      value={manualTaskForm.dueDate}
                      onChange={(e) => setManualTaskForm((p) => ({ ...p, dueDate: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setManualTaskMs(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === 'create-task'}
                    className="px-4 py-2 rounded-xl bg-[#0F2557] text-white font-bold cursor-pointer disabled:opacity-50"
                  >
                    {busyId === 'create-task' ? 'Đang lưu...' : 'Lưu Task'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Chỉnh sửa Task */}
      {editingTask &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <div className="min-w-0">
                  <h3 className="text-sm font-extrabold text-slate-900">Chỉnh sửa Task</h3>
                  {editingTask.milestoneTitle && (
                    <p className="text-[11px] text-slate-500 truncate">Milestone: {editingTask.milestoneTitle}</p>
                  )}
                </div>
                <button
                  type="button"
                  disabled={busyId === `edit-task-${editingTask.task.id}`}
                  onClick={() => setEditingTask(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleUpdateTask} className="p-5 space-y-3 text-xs max-h-[82vh] overflow-y-auto">
                <ImpactWarningBox
                  tone="amber"
                  title="Cảnh báo ảnh hưởng dữ liệu khi sửa Task"
                  items={editTaskImpactItems}
                />
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Tên Task *</label>
                  <input
                    required
                    value={editTaskForm.title}
                    onChange={(e) => setEditTaskForm((p) => ({ ...p, title: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    placeholder="Tên công việc cụ thể..."
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Mô tả chi tiết</label>
                  <textarea
                    rows={3}
                    value={editTaskForm.description}
                    onChange={(e) => setEditTaskForm((p) => ({ ...p, description: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Phân công kỹ sư</label>
                    <select
                      value={editTaskForm.assigneeId}
                      onChange={(e) => setEditTaskForm((p) => ({ ...p, assigneeId: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      <option value="">— Chưa phân công —</option>
                      {activeMembers.map((m) => (
                        <option key={m.userId} value={m.userId}>
                          {m.userName} ({m.projectRole})
                        </option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Vai trò yêu cầu</label>
                    <select
                      value={editTaskForm.requiredRole}
                      onChange={(e) => setEditTaskForm((p) => ({ ...p, requiredRole: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      {PROJECT_ROLES.map((r) => (
                        <option key={r.value} value={r.value}>
                          {r.shortLabel}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Độ ưu tiên</label>
                    <select
                      value={editTaskForm.priority}
                      onChange={(e) => setEditTaskForm((p) => ({ ...p, priority: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      <option value="LOW">Thấp (LOW)</option>
                      <option value="MEDIUM">Trung bình (MEDIUM)</option>
                      <option value="HIGH">Cao (HIGH)</option>
                      <option value="CRITICAL">Khẩn cấp (CRITICAL)</option>
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Giờ ước tính</label>
                    <input
                      type="number"
                      min="0.1"
                      max="80"
                      step="0.01"
                      value={editTaskForm.estimatedHours}
                      onChange={(e) => setEditTaskForm((p) => ({ ...p, estimatedHours: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div className="col-span-2">
                    <label className="block font-bold text-slate-700 mb-1">Hạn hoàn thành</label>
                    <input
                      type="date"
                      value={editTaskForm.dueDate}
                      onChange={(e) => setEditTaskForm((p) => ({ ...p, dueDate: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    disabled={busyId === `edit-task-${editingTask.task.id}`}
                    onClick={() => setEditingTask(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === `edit-task-${editingTask.task.id}`}
                    className="px-4 py-2 rounded-xl bg-[#0F2557] text-white font-bold cursor-pointer disabled:opacity-50"
                  >
                    {busyId === `edit-task-${editingTask.task.id}` ? 'Đang lưu...' : 'Lưu thay đổi'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Tech Lead / Quản lý Duyệt / Trả lại Task (Quality Gate) */}
      {reviewModal &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <h3 className="text-sm font-extrabold text-slate-900">
                  {reviewModal.approved ? 'Xác nhận hoàn tất Task (DONE)' : 'Trả lại Task yêu cầu chỉnh sửa'}
                </h3>
                <button
                  type="button"
                  onClick={() => setReviewModal(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleConfirmReviewTask} className="p-5 space-y-3 text-xs">
                <p className="text-slate-600">
                  Task: <strong className="text-slate-900">{reviewModal.task.title}</strong>
                </p>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">
                    {reviewModal.approved ? 'Nhận xét duyệt (tùy chọn)' : 'Lý do trả lại chỉnh sửa *'}
                  </label>
                  <textarea
                    rows={3}
                    required={!reviewModal.approved}
                    value={reviewNote}
                    onChange={(e) => setReviewNote(e.target.value)}
                    placeholder={
                      reviewModal.approved
                        ? 'Code chuẩn, đạt tiêu chí nghiệm thu.'
                        : 'Nêu rõ điểm lỗi / thiếu sót cần kỹ sư chỉnh sửa...'
                    }
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setReviewModal(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === `rev-${reviewModal.task.id}`}
                    className={`px-4 py-2 rounded-xl text-white font-bold cursor-pointer ${
                      reviewModal.approved ? 'bg-emerald-600 hover:bg-emerald-700' : 'bg-rose-600 hover:bg-rose-700'
                    }`}
                  >
                    {reviewModal.approved ? 'Xác nhận DONE' : 'Trả lại sửa'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Bàn giao Sprint sang Phòng Kinh doanh */}
      {handoverModal &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-extrabold text-slate-900">Bàn giao Sprint sang Kinh doanh</h3>
                  <p className="text-[11px] text-slate-500">
                    {handoverModal.sprintCode} · {handoverModal.name}
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setHandoverModal(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleSubmitSprintHandover} className="p-5 space-y-3 text-xs">
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Link môi trường Demo / Staging (tùy chọn)</label>
                  <input
                    type="url"
                    value={demoUrl}
                    onChange={(e) => setDemoUrl(e.target.value)}
                    placeholder="https://staging.example.com"
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Ghi chú bàn giao cho Phòng Kinh doanh</label>
                  <textarea
                    rows={3}
                    value={handoverNote}
                    onChange={(e) => setHandoverNote(e.target.value)}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setHandoverModal(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === `handover-${handoverModal.id}`}
                    className="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white font-bold cursor-pointer"
                  >
                    Xác nhận bàn giao
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Thêm Sprint thủ công */}
      {isNewSprintOpen &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <h3 className="text-sm font-extrabold text-slate-900">Khởi tạo Sprint mới (Mô hình B)</h3>
                <button
                  type="button"
                  onClick={() => setIsNewSprintOpen(false)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleCreateManualSprint} className="p-5 space-y-3 text-xs">
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                  <div className="sm:col-span-2">
                    <label className="block font-bold text-slate-700 mb-1">Tên Sprint *</label>
                    <input
                      required
                      value={newSprintForm.name}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, name: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div className="sm:col-span-2">
                    <label className="block font-bold text-slate-700 mb-1">Mục tiêu Sprint</label>
                    <input
                      value={newSprintForm.goal}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, goal: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Loại Sprint</label>
                    <select
                      value={newSprintForm.sprintType}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, sprintType: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
                    >
                      <option value="CORE">Sprint Hợp đồng gốc (CORE)</option>
                      <option value="CHANGE_REQUEST">Sprint Phát sinh (CHANGE_REQUEST)</option>
                    </select>
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Công sức dự kiến (ngày công)</label>
                    <input
                      type="number"
                      min="0.1"
                      step="0.01"
                      value={newSprintForm.plannedEffortDays}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, plannedEffortDays: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Từ ngày</label>
                    <input
                      type="date"
                      value={newSprintForm.startDate}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, startDate: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Đến ngày</label>
                    <input
                      type="date"
                      value={newSprintForm.endDate}
                      onChange={(e) => setNewSprintForm((p) => ({ ...p, endDate: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                </div>

                <div className="space-y-2 pt-2 border-t border-slate-100">
                  <div className="flex items-center justify-between">
                    <span className="font-bold text-slate-700">
                      Milestones trong Sprint (Tổng:{' '}
                      {newSprintForm.milestones.reduce((s, m) => s + (Number(m.weightPercent) || 0), 0)}% / 100%)
                    </span>
                    <button
                      type="button"
                      onClick={() =>
                        setNewSprintForm((p) => ({
                          ...p,
                          milestones: [
                            ...p.milestones,
                            { title: '', description: '', dueDate: p.endDate, weightPercent: 0 },
                          ],
                        }))
                      }
                      className="text-blue-700 font-bold hover:underline cursor-pointer"
                    >
                      + Thêm mốc
                    </button>
                  </div>
                  {newSprintForm.milestones.map((m, i) => (
                    <div key={i} className="grid grid-cols-12 gap-2 items-center">
                      <input
                        className="col-span-6 px-2.5 py-1.5 rounded-lg border border-slate-300"
                        placeholder="Tên Milestone..."
                        value={m.title}
                        onChange={(e) =>
                          setNewSprintForm((p) => ({
                            ...p,
                            milestones: p.milestones.map((row, j) =>
                              j === i ? { ...row, title: e.target.value } : row
                            ),
                          }))
                        }
                      />
                      <input
                        type="date"
                        className="col-span-3 px-2 py-1.5 rounded-lg border border-slate-300"
                        value={m.dueDate}
                        onChange={(e) =>
                          setNewSprintForm((p) => ({
                            ...p,
                            milestones: p.milestones.map((row, j) =>
                              j === i ? { ...row, dueDate: e.target.value } : row
                            ),
                          }))
                        }
                      />
                      <input
                        type="number"
                        min="0"
                        max="100"
                        className="col-span-2 px-2 py-1.5 rounded-lg border border-slate-300 text-center font-bold"
                        value={m.weightPercent}
                        onChange={(e) =>
                          setNewSprintForm((p) => ({
                            ...p,
                            milestones: p.milestones.map((row, j) =>
                              j === i ? { ...row, weightPercent: e.target.value } : row
                            ),
                          }))
                        }
                      />
                      <button
                        type="button"
                        onClick={() =>
                          setNewSprintForm((p) => ({
                            ...p,
                            milestones: p.milestones.filter((_, j) => j !== i),
                          }))
                        }
                        className="col-span-1 text-slate-400 hover:text-rose-600 cursor-pointer"
                        aria-label="Xóa dòng mốc"
                      >
                        <Trash2 size={14} />
                      </button>
                    </div>
                  ))}
                </div>

                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setIsNewSprintOpen(false)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === 'create-sprint'}
                    className="px-4 py-2 rounded-xl bg-[#0F2557] text-white font-bold cursor-pointer"
                  >
                    {busyId === 'create-sprint' ? 'Đang tạo...' : 'Tạo Sprint'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Chỉnh sửa Sprint kèm cảnh báo tác động */}
      <EditSprintModal
        sprint={editingSprint}
        busy={Boolean(editingSprint && busyId === `edit-sprint-${editingSprint.id}`)}
        onClose={() => setEditingSprint(null)}
        onSubmit={handleUpdateSprint}
      />

      {/* Modal Thêm / Chỉnh sửa Milestone trong Sprint kèm cảnh báo tác động */}
      <SaveSprintMilestoneModal
        modalState={milestoneModal}
        busy={Boolean(
          milestoneModal &&
            (busyId === `edit-ms-${milestoneModal.milestone?.id}` ||
              busyId === `create-ms-${milestoneModal.sprint?.id}`)
        )}
        onClose={() => setMilestoneModal(null)}
        onSubmit={handleSaveMilestone}
      />

      {/* Modal Xác nhận Xóa thống nhất (Sprint / Milestone / Task) kèm phân tích ảnh hưởng */}
      <ConfirmDeleteAgileItemModal
        target={deleteTarget}
        busy={Boolean(
          deleteTarget &&
            (busyId === `del-sprint-${deleteTarget.sprint?.id}` ||
              busyId === `del-ms-${deleteTarget.milestone?.id}` ||
              busyId === `del-task-${deleteTarget.task?.id}`)
        )}
        onClose={() => setDeleteTarget(null)}
        onConfirm={handleConfirmDelete}
      />
    </div>
  );
}
