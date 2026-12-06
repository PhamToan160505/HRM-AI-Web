import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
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
  AlertCircle,
  UserCheck,
  Loader2,
  X,
  Play,
  RotateCcw,
  Pencil,
  Lock,
} from 'lucide-react';
import api from '../../../services/api';
import { useAuth } from '../../../context/AuthContext';
import { useToast } from '../../../components/common/Toast';
import useRealtimeSync from '../../../hooks/useRealtimeSync';
import { formatDateVN, formatHours, PROJECT_ROLES, isValidHttpUrl } from '../techHelpers';
import AiTaskSuggestionModal from './AiTaskSuggestionModal';
import AiSprintTasksSuggestionModal from './AiSprintTasksSuggestionModal';
import {
  EditSprintModal,
  SaveSprintMilestoneModal,
  ConfirmDeleteAgileItemModal,
  ImpactWarningBox,
} from './SprintCrudImpactModals';

const SPRINT_STATUS_META = {
  PLANNED: { label: 'Kế hoạch', badge: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang triển khai', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  HANDED_OVER_TO_SALES: { label: 'Đã bàn giao KD', badge: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  SUBMITTED_TO_CLIENT: { label: 'Đã gửi khách hàng', badge: 'bg-sky-50 text-sky-800 border-sky-200' },
  CLIENT_ACCEPTED: { label: 'Khách đã nghiệm thu', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  REWORK_REQUIRED: { label: 'Cần sửa lại (Rework)', badge: 'bg-rose-50 text-rose-800 border-rose-200' },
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

/**
 * Module S3 + AI #2 + S4 (Tech side): Bảng Quản lý Lộ trình Agile Scrum (Sprint -> Milestone -> Task)
 * Hiển thị trên TechProjectDetailPage (cho Quản lý Công nghệ, Tech Lead dự án, kỹ sư, CEO).
 */
export default function ProjectSprintsBoard({
  projectId,
  activeMembers = [],
  onOpenDod,
  onBoardChanged,
  onBoardLoaded,
  refreshKey = 0,
}) {
  const { user } = useAuth();
  const toast = useToast();
  const currentUserId = user?.userId ?? user?.id;

  const [board, setBoard] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState(null);

  // Modals
  const [aiMilestone, setAiMilestone] = useState(null);
  const [aiSprint, setAiSprint] = useState(null);
  const [manualTaskMs, setManualTaskMs] = useState(null);
  const [manualTaskForm, setManualTaskForm] = useState({
    title: '',
    description: '',
    requiredRole: 'BACKEND_DEV',
    priority: 'MEDIUM',
    estimatedHours: 6,
    dueDate: '',
    assigneeId: '',
  });
  const [editingTask, setEditingTask] = useState(null); // { task, milestoneTitle }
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

  const [submitTaskModal, setSubmitTaskModal] = useState(null); // engineer submit to IN_REVIEW
  const [submitDeliverableUrl, setSubmitDeliverableUrl] = useState('');
  const [submitDeliverableUrlError, setSubmitDeliverableUrlError] = useState('');
  const [submitEmployeeNote, setSubmitEmployeeNote] = useState('');

  const [handoverModal, setHandoverModal] = useState(null); // sprint handover to Sales
  const [handoverNote, setHandoverNote] = useState('');
  const [demoUrl, setDemoUrl] = useState('');

  // CRUD & Impact Analysis Modals (Sprint / Milestone / Delete)
  const [editingSprint, setEditingSprint] = useState(null);
  const [milestoneModal, setMilestoneModal] = useState(null); // { mode: 'create' | 'edit', sprint, milestone? }
  const [deleteTarget, setDeleteTarget] = useState(null); // { type: 'SPRINT' | 'MILESTONE' | 'TASK', sprint, milestone?, task? }

  const loadBoard = useCallback(
    async (silent = false) => {
      if (!projectId) return;
      try {
        if (!silent) setLoading(true);
        const res = await api.get(`/api/tech-sales/projects/${projectId}/sprints`);
        const loaded = res.data?.data || null;
        setBoard(loaded);
        onBoardLoaded?.(loaded);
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

  const hasOpenModal = Boolean(
    aiMilestone ||
      aiSprint ||
      manualTaskMs ||
      editingTask ||
      editingSprint ||
      milestoneModal ||
      deleteTarget ||
      isNewSprintOpen ||
      reviewModal ||
      submitTaskModal ||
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

  const handleCreateManualTask = async (e) => {
    e.preventDefault();
    if (!manualTaskMs || !manualTaskForm.title.trim()) return;
    try {
      setBusyId('create-task');
      await api.post(`/api/tech-sales/milestones/${manualTaskMs.id}/tasks/bulk-create`, {
        tasks: [
          {
            title: manualTaskForm.title.trim(),
            description: manualTaskForm.description.trim(),
            requiredRole: manualTaskForm.requiredRole,
            priority: manualTaskForm.priority,
            estimatedHours: Number(manualTaskForm.estimatedHours) || 4,
            dueDate: manualTaskForm.dueDate || manualTaskMs.dueDate || null,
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

  const handleQuickStatus = async (task, nextStatus, extra = {}) => {
    try {
      setBusyId(`st-task-${task.id}`);
      await api.put(`/api/tech-sales/tasks/${task.id}/status`, {
        status: nextStatus,
        employeeNote: extra.employeeNote ?? task.employeeNote ?? null,
        deliverableUrl: extra.deliverableUrl ?? task.deliverableUrl ?? null,
      });
      toast?.show(
        'Đã cập nhật Task',
        nextStatus === 'IN_REVIEW'
          ? `Đã gửi duyệt "${task.title}" tới Tech Lead (Quality Gate).`
          : `Đã chuyển "${task.title}" sang ${TASK_STATUS_META[nextStatus]?.label || nextStatus}.`,
        'success'
      );
      setSubmitTaskModal(null);
      await notifyRefresh();
    } catch (err) {
      toast?.show('Không thể cập nhật', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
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
      await api.post(`/api/tech-sales/projects/${projectId}/sprints`, {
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
      toast?.show('Đã thêm Sprint mới', `Đã khởi tạo "${newSprintForm.name.trim()}".`, 'success');
      setIsNewSprintOpen(false);
      await notifyRefresh();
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
  const sprints = board.sprints || [];

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-xs p-6 space-y-5">
      {/* Header */}
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="space-y-1">
          <div className="flex items-center gap-2 flex-wrap">
            <h3 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
              <Layers size={18} className="text-[#1E3A8A]" />
              <span>Lộ trình Agile Scrum · Sprints, Milestones &amp; Tasks</span>
            </h3>
            {board.projectTechLead && (
              <span className="text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-blue-100 text-[#0F2557] border border-blue-300">
                Bạn là Tech Lead dự án (Có quyền AI chia Task &amp; Duyệt Quality Gate)
              </span>
            )}
          </div>
          <p className="text-xs text-slate-500">
            Mô hình B: Mỗi Sprint có tổng trọng số Milestone độc lập ≤ 100%. Tiến độ dự án tự động đồng bộ từ dưới lên:{' '}
            <strong>Task (Hoàn tất) → Milestone → Sprint → Dự án ({board.overallProgressPercent}%)</strong>.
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

      {/* Empty state */}
      {sprints.length === 0 ? (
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
      ) : (
        <div className="space-y-4">
          {sprints.map((sp) => {
            const stMeta = SPRINT_STATUS_META[sp.status] || SPRINT_STATUS_META.PLANNED;
            const isSprintEditable = ['PLANNED', 'IN_PROGRESS', 'REWORK_REQUIRED'].includes(sp.status);
            const isSprintLocked = ['CLIENT_ACCEPTED', 'HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(sp.status);
            const canMutateSprint = board.canManageAgile && isSprintEditable;
            const canSubmitHandover = canMutateSprint && sp.progressPercent >= 100;

            return (
              <div
                key={sp.id}
                className="rounded-2xl border border-slate-200 overflow-hidden bg-slate-50/40"
              >
                {/* Sprint Header */}
                <div className="p-4 bg-white border-b border-slate-200 space-y-2.5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="space-y-1 min-w-0 flex-1">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span
                          className={`font-mono text-[11px] font-extrabold px-2.5 py-0.5 rounded-lg text-white ${
                            sp.sprintType === 'CHANGE_REQUEST' ? 'bg-amber-600' : 'bg-[#0F2557]'
                          }`}
                        >
                          {sp.sprintCode}
                        </span>
                        <span
                          className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${
                            sp.sprintType === 'CHANGE_REQUEST'
                              ? 'bg-amber-50 text-amber-800 border-amber-200'
                              : 'bg-blue-50 text-blue-800 border-blue-200'
                          }`}
                        >
                          {sp.sprintType === 'CHANGE_REQUEST'
                            ? `Sprint Phát sinh${sp.sourceChangeRequestCode ? ` (${sp.sourceChangeRequestCode})` : ''}`
                            : 'Hợp đồng gốc'}
                        </span>
                        <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${stMeta.badge}`}>
                          {stMeta.label}
                        </span>
                        {sp.aiGenerated && (
                          <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                            <Sparkles size={10} />
                            AI đề xuất
                          </span>
                        )}
                        {isSprintLocked && (
                          <span
                            title={
                              sp.status === 'CLIENT_ACCEPTED'
                                ? 'Sprint đã được khách hàng nghiệm thu — hệ thống đã ẩn và khóa toàn bộ thao tác Sửa/Xóa trên Sprint, Milestone và Task.'
                                : 'Sprint đang chờ bàn giao / nghiệm thu với khách hàng — tạm khóa thao tác Sửa/Xóa.'
                            }
                            className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-emerald-50 text-emerald-800 border border-emerald-200"
                          >
                            <Lock size={10} />
                            {sp.status === 'CLIENT_ACCEPTED' ? 'Đã khóa nghiệm thu' : 'Đang bàn giao · Khóa sửa/xóa'}
                          </span>
                        )}
                      </div>
                      <h4 className="text-sm font-extrabold text-slate-900">{sp.name}</h4>
                      {sp.goal && <p className="text-xs text-slate-600">{sp.goal}</p>}
                    </div>

                    <div className="text-right space-y-1 shrink-0 tabular-nums">
                      <p className="text-base font-black text-[#0F2557]">{sp.progressPercent}%</p>
                      <p className="text-[11px] text-slate-500">
                        {formatDateVN(sp.startDate)} → {formatDateVN(sp.endDate)} · {sp.plannedEffortDays} ngày công
                      </p>
                      <p className="text-[11px] text-slate-500">
                        Tasks: <strong className="text-slate-800">{sp.doneTasksCount}/{sp.totalTasksCount}</strong>
                        {sp.inReviewTasksCount > 0 && (
                          <span className="ml-1.5 text-amber-700 font-bold">
                            ({sp.inReviewTasksCount} chờ duyệt)
                          </span>
                        )}
                      </p>
                    </div>
                  </div>

                  {/* Sprint progress bar */}
                  <div className="w-full h-2 rounded-full bg-slate-100 overflow-hidden">
                    <div
                      className={`h-full rounded-full transition-all duration-300 ${
                        sp.status === 'CLIENT_ACCEPTED'
                          ? 'bg-emerald-600'
                          : sp.status === 'REWORK_REQUIRED'
                          ? 'bg-rose-500'
                          : 'bg-[#1E3A8A]'
                      }`}
                      style={{ width: `${sp.progressPercent}%` }}
                    />
                  </div>

                  {/* Banners: Rework / Client Accepted / Handover Button */}
                  {sp.status === 'REWORK_REQUIRED' && sp.salesAcceptanceNote && (
                    <div className="rounded-xl bg-rose-50 border border-rose-200 px-3.5 py-2.5 text-xs text-rose-900 flex items-start gap-2">
                      <AlertTriangle size={15} className="text-rose-600 shrink-0 mt-0.5" />
                      <div>
                        <strong>Phòng Kinh doanh yêu cầu sửa lại (Lần {sp.reworkCount || 1}):</strong>{' '}
                        {sp.salesAcceptanceNote}
                      </div>
                    </div>
                  )}

                  {sp.status === 'CLIENT_ACCEPTED' && (
                    <div className="rounded-xl bg-emerald-50 border border-emerald-200 px-3.5 py-2 text-xs text-emerald-900 flex items-center justify-between gap-2 flex-wrap">
                      <span>
                        <strong className="text-emerald-800">Khách hàng đã nghiệm thu:</strong>{' '}
                        {sp.clientAcceptanceEvidence || sp.salesAcceptanceNote || 'Đạt yêu cầu'}
                      </span>
                      {sp.acceptedByName && (
                        <span className="text-[11px] text-emerald-700">Xác nhận bởi {sp.acceptedByName}</span>
                      )}
                    </div>
                  )}

                  {(canMutateSprint ||
                    canSubmitHandover ||
                    sp.status === 'HANDED_OVER_TO_SALES' ||
                    sp.status === 'SUBMITTED_TO_CLIENT' ||
                    sp.demoUrl) && (
                    <div className="flex items-center justify-between gap-2 pt-1 flex-wrap">
                      <span className="text-[11px] text-slate-500">
                        Tổng trọng số Milestone trong Sprint: <strong>{sp.totalWeightPercent}% / 100%</strong>
                        {sp.demoUrl && (
                          <a
                            href={sp.demoUrl}
                            target="_blank"
                            rel="noreferrer"
                            className="ml-3 inline-flex items-center gap-1 text-blue-700 font-semibold hover:underline"
                          >
                            <span>Link Demo / Staging</span>
                            <ExternalLink size={11} />
                          </a>
                        )}
                      </span>
                      <div className="flex items-center gap-2 flex-wrap">
                        {canMutateSprint && (sp.totalWeightPercent || 0) < 100 && (
                          <button
                            type="button"
                            onClick={() => setMilestoneModal({ mode: 'create', sprint: sp })}
                            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-200 text-xs font-bold transition cursor-pointer"
                            title="Thêm Milestone mới vào Sprint này"
                          >
                            <Plus size={13} />
                            <span>Thêm Milestone</span>
                          </button>
                        )}
                        {canMutateSprint && (
                          <>
                            <button
                              type="button"
                              onClick={() => setEditingSprint(sp)}
                              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-blue-50 text-slate-700 hover:text-blue-800 border border-slate-200 hover:border-blue-200 text-xs font-bold transition cursor-pointer"
                              title={`Chỉnh sửa thông tin ${sp.sprintCode}`}
                              aria-label={`Sửa Sprint ${sp.sprintCode}`}
                            >
                              <Pencil size={12} />
                              <span>Sửa Sprint</span>
                            </button>
                            <button
                              type="button"
                              onClick={() => setDeleteTarget({ type: 'SPRINT', sprint: sp })}
                              className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-xl bg-white hover:bg-rose-50 text-rose-700 border border-rose-200 text-xs font-bold transition cursor-pointer"
                              title={`Xóa ${sp.sprintCode}`}
                              aria-label={`Xóa Sprint ${sp.sprintCode}`}
                            >
                              <Trash2 size={12} />
                              <span>Xóa Sprint</span>
                            </button>
                          </>
                        )}
                        {canMutateSprint && (sp.milestones || []).length > 0 && (
                          <button
                            type="button"
                            onClick={() => setAiSprint(sp)}
                            title="AI chia Task & Phân công tổng hợp cho tất cả Milestone trong Sprint này (phân tách chặt theo từng Milestone)"
                            className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-gradient-to-r from-[#0F2557] to-[#1D4ED8] hover:from-blue-950 hover:to-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                          >
                            <Sparkles size={13} />
                            <span>AI chia Task &amp; Phân công (cả Sprint)</span>
                          </button>
                        )}
                        {canSubmitHandover && (
                          <button
                            type="button"
                            onClick={() => {
                              setHandoverModal(sp);
                              setHandoverNote(`Đã hoàn tất 100% các mốc của ${sp.name}, sẵn sàng nghiệm thu.`);
                              setDemoUrl(sp.demoUrl || '');
                            }}
                            className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer"
                          >
                            <Send size={13} />
                            <span>Bàn giao Sprint sang Kinh doanh</span>
                          </button>
                        )}
                      </div>
                    </div>
                  )}
                </div>

                {/* Milestones & Tasks inside Sprint */}
                <div className="p-4 space-y-3">
                  {(sp.milestones || []).length === 0 ? (
                    <div className="text-xs text-slate-400 italic text-center py-3 space-y-2">
                      <p>Chưa có Milestone trong Sprint này.</p>
                      {canMutateSprint && (
                        <button
                          type="button"
                          onClick={() => setMilestoneModal({ mode: 'create', sprint: sp })}
                          className="not-italic inline-flex items-center gap-1 px-3 py-1.5 rounded-lg bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-200 text-[11px] font-bold cursor-pointer"
                        >
                          <Plus size={12} />
                          <span>Thêm Milestone đầu tiên</span>
                        </button>
                      )}
                    </div>
                  ) : (
                    sp.milestones.map((ms) => (
                      <div
                        key={ms.id}
                        className="rounded-xl border border-slate-200 bg-white p-4 space-y-3"
                      >
                        <div className="flex flex-wrap items-start justify-between gap-2">
                          <div className="space-y-1 min-w-0 flex-1">
                            <div className="flex items-center gap-2 flex-wrap">
                              <Flag size={13} className="text-blue-600 shrink-0" />
                              <span className="text-xs font-extrabold text-slate-900">{ms.title}</span>
                              <span className="text-[10px] font-bold px-2 py-0.5 rounded bg-blue-50 text-[#0F2557] border border-blue-200 tabular-nums">
                                Trọng số {ms.weightPercent}%
                              </span>
                              <span className="text-[11px] font-extrabold text-[#0F2557] tabular-nums">
                                · {ms.completionPercent}%
                              </span>
                            </div>
                            {ms.description && (
                              <p className="text-[11px] text-slate-600">{ms.description}</p>
                            )}
                          </div>

                          <div className="flex flex-wrap items-center gap-1.5 shrink-0">
                            <span className="text-[11px] text-slate-500 mr-1 tabular-nums">
                              Hạn: {formatDateVN(ms.dueDate)}
                            </span>
                            {onOpenDod && (
                              <button
                                type="button"
                                onClick={() => onOpenDod(ms, sp)}
                                className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-bold border cursor-pointer ${
                                  ms.dodPendingRequiredCount > 0
                                    ? 'bg-amber-50 text-amber-800 border-amber-200'
                                    : 'bg-slate-50 text-slate-600 border-slate-200 hover:bg-slate-100'
                                }`}
                              >
                                <ListChecks size={12} />
                                <span>DoD {ms.dodCompletedCount}/{ms.dodTotalCount}</span>
                              </button>
                            )}
                            {canMutateSprint && (
                              <>
                                <button
                                  type="button"
                                  onClick={() => setAiMilestone(ms)}
                                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-gradient-to-r from-[#0F2557] to-blue-700 hover:opacity-95 text-white text-[11px] font-bold shadow-2xs cursor-pointer"
                                >
                                  <Sparkles size={12} />
                                  <span>AI chia Task &amp; Phân công</span>
                                </button>
                                <button
                                  type="button"
                                  onClick={() => {
                                    setManualTaskMs(ms);
                                    setManualTaskForm({
                                      title: '',
                                      description: '',
                                      requiredRole: 'BACKEND_DEV',
                                      priority: 'MEDIUM',
                                      estimatedHours: 6,
                                      dueDate: ms.dueDate || '',
                                      assigneeId: '',
                                    });
                                  }}
                                  className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 text-[11px] font-bold cursor-pointer"
                                >
                                  <Plus size={12} />
                                  <span>Thêm Task</span>
                                </button>
                                <button
                                  type="button"
                                  onClick={() => setMilestoneModal({ mode: 'edit', sprint: sp, milestone: ms })}
                                  className="p-1.5 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-lg cursor-pointer"
                                  title="Sửa Milestone"
                                  aria-label={`Sửa Milestone ${ms.title}`}
                                >
                                  <Pencil size={13} />
                                </button>
                                <button
                                  type="button"
                                  onClick={() => setDeleteTarget({ type: 'MILESTONE', sprint: sp, milestone: ms })}
                                  className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg cursor-pointer"
                                  title="Xóa Milestone"
                                  aria-label={`Xóa Milestone ${ms.title}`}
                                >
                                  <Trash2 size={13} />
                                </button>
                              </>
                            )}
                          </div>
                        </div>

                        {/* Tasks list */}
                        {(ms.tasks || []).length === 0 ? (
                          <div className="rounded-lg bg-slate-50 border border-dashed border-slate-200 px-3 py-2.5 text-[11px] text-slate-500 flex items-center justify-between">
                            <span>Chưa có Task con trong Milestone này.</span>
                            {canMutateSprint && (
                              <button
                                type="button"
                                onClick={() => setAiMilestone(ms)}
                                className="font-bold text-blue-700 hover:underline cursor-pointer"
                              >
                                Dùng AI chia Task ngay →
                              </button>
                            )}
                          </div>
                        ) : (
                          <div className="divide-y divide-slate-100 border border-slate-200/80 rounded-xl overflow-hidden">
                            {ms.tasks.map((t) => {
                              const tMeta = TASK_STATUS_META[t.status] || TASK_STATUS_META.TODO;
                              const isMyTask = currentUserId != null && String(t.assigneeId) === String(currentUserId);
                              const userRoleLower = String(user?.role || '').toLowerCase();
                              const isTopTechGovernance =
                                userRoleLower === 'admin' || userRoleLower === 'giam_doc_phong_ban';
                              const canReviewThisTask = board.canManageAgile && (!isMyTask || isTopTechGovernance);
                              return (
                                <div
                                  key={t.id}
                                  className="p-3 bg-white hover:bg-slate-50/70 flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 text-xs"
                                >
                                  <div className="space-y-1 min-w-0 flex-1">
                                    <div className="flex items-center gap-1.5 flex-wrap">
                                      <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${tMeta.badge}`}>
                                        {tMeta.label}
                                      </span>
                                      <span className={`text-[10px] px-1.5 py-0.5 rounded ${PRIORITY_BADGE[t.priority] || 'bg-slate-100 text-slate-600'}`}>
                                        {t.priority}
                                      </span>
                                      <span className="font-bold text-slate-900">{t.title}</span>
                                      {t.aiGenerated && (
                                        <span
                                          className="text-[10px] text-indigo-700 bg-indigo-50 px-1.5 py-0.5 rounded font-semibold cursor-help"
                                          title={
                                            t.aiAssignmentReason
                                              ? `Task do AI Copilot đề xuất — ${t.aiAssignmentReason}`
                                              : 'Task được tạo từ đề xuất của AI Copilot'
                                          }
                                        >
                                          AI
                                        </span>
                                      )}
                                    </div>
                                    <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-slate-500">
                                      <span className="inline-flex items-center gap-1">
                                        <UserCheck size={11} className="text-blue-600" />
                                        <strong className="text-slate-700">
                                          {t.assigneeName || 'Chưa phân công'}
                                        </strong>
                                      </span>
                                      <span className="inline-flex items-center gap-1 tabular-nums">
                                        <Clock size={11} />
                                        {t.estimatedHours}h · Hạn {formatDateVN(t.dueDate)}
                                      </span>
                                      {Number(t.loggedHours || 0) > 0 && (
                                        <span
                                          title={`Đã ghi nhận ${t.worklogCount || 1} lần giờ công cho Task này`}
                                          className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full border text-[10px] font-bold tabular-nums ${
                                            Number(t.estimatedHours || 0) > 0 && Number(t.loggedHours) > Number(t.estimatedHours)
                                              ? 'bg-amber-50 text-amber-800 border-amber-300'
                                              : 'bg-emerald-50 text-emerald-800 border-emerald-200'
                                          }`}
                                        >
                                          Đã log {formatHours(t.loggedHours)} / {formatHours(t.estimatedHours)}
                                        </span>
                                      )}
                                      {t.deliverableUrl && (
                                        <a
                                          href={t.deliverableUrl}
                                          target="_blank"
                                          rel="noreferrer"
                                          className="inline-flex items-center gap-1 text-blue-700 font-semibold hover:underline"
                                        >
                                          <span>Link PR / Kết quả</span>
                                          <ExternalLink size={10} />
                                        </a>
                                      )}
                                    </div>
                                    {t.employeeNote && (
                                      <p className="text-[11px] text-slate-600 italic">
                                        Kỹ sư báo cáo: &ldquo;{t.employeeNote}&rdquo;
                                      </p>
                                    )}
                                    {t.reviewNote && (
                                      <p className="text-[11px] text-blue-900">
                                        Nhận xét duyệt ({t.reviewedByName || 'Tech Lead'}): {t.reviewNote}
                                      </p>
                                    )}
                                  </div>

                                  <div className="flex items-center gap-1.5 shrink-0 flex-wrap">
                                    {/* Nút cho Kỹ sư được giao Task (chỉ mở khi Sprint chưa khóa nghiệm thu) */}
                                    {isSprintEditable && isMyTask && t.status === 'TODO' && (
                                      <button
                                        type="button"
                                        disabled={busyId === `st-task-${t.id}`}
                                        onClick={() => handleQuickStatus(t, 'IN_PROGRESS')}
                                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 text-blue-800 border border-blue-200 text-[11px] font-bold cursor-pointer"
                                      >
                                        <Play size={11} />
                                        <span>Bắt đầu</span>
                                      </button>
                                    )}
                                    {isSprintEditable && isMyTask && t.status === 'IN_PROGRESS' && (
                                      <button
                                        type="button"
                                        onClick={() => {
                                          setSubmitTaskModal(t);
                                          setSubmitDeliverableUrl(t.deliverableUrl || '');
                                          setSubmitDeliverableUrlError('');
                                          setSubmitEmployeeNote(t.employeeNote || '');
                                        }}
                                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-amber-50 hover:bg-amber-100 text-amber-900 border border-amber-300 text-[11px] font-bold cursor-pointer"
                                      >
                                        <Send size={11} />
                                        <span>Gửi duyệt</span>
                                      </button>
                                    )}

                                    {/* Nút Quality Gate cho Tech Lead / Quản lý: chỉ hiện sau khi kỹ sư đã gửi duyệt (IN_REVIEW) và tuân thủ nguyên tắc 4 mắt (không tự duyệt Task của chính mình) */}
                                    {isSprintEditable && canReviewThisTask && t.status === 'IN_REVIEW' && (
                                      <>
                                        <button
                                          type="button"
                                          onClick={() => {
                                            setReviewModal({ task: t, approved: true });
                                            setReviewNote('Đạt yêu cầu kỹ thuật.');
                                          }}
                                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold cursor-pointer"
                                        >
                                          <CheckCircle2 size={12} />
                                          <span>Duyệt DONE</span>
                                        </button>
                                        <button
                                          type="button"
                                          onClick={() => {
                                            setReviewModal({ task: t, approved: false });
                                            setReviewNote('');
                                          }}
                                          className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-rose-50 hover:bg-rose-100 text-rose-700 border border-rose-200 text-[11px] font-bold cursor-pointer"
                                        >
                                          <RotateCcw size={12} />
                                          <span>Trả lại sửa</span>
                                        </button>
                                      </>
                                    )}
                                    {isSprintEditable && board.canManageAgile && !canReviewThisTask && t.status === 'IN_REVIEW' && (
                                      <span
                                        title="Theo nguyên tắc 4 mắt (Quality Gate), người thực hiện không tự duyệt Task của chính mình. Trưởng phòng hoặc Giám đốc Công nghệ sẽ phê duyệt Task này."
                                        className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-amber-50 text-amber-800 border border-amber-200 text-[11px] font-semibold cursor-help"
                                      >
                                        <Clock size={11} />
                                        <span>Chờ Trưởng phòng / GĐ duyệt</span>
                                      </span>
                                    )}

                                    {canMutateSprint && (
                                      <>
                                        <button
                                          type="button"
                                          onClick={() => openEditTask(sp, ms, t)}
                                          className="p-1.5 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-lg cursor-pointer"
                                          title="Sửa Task"
                                          aria-label={`Sửa Task ${t.title}`}
                                        >
                                          <Pencil size={13} />
                                        </button>
                                        <button
                                          type="button"
                                          disabled={busyId === `del-task-${t.id}`}
                                          onClick={() => setDeleteTarget({ type: 'TASK', sprint: sp, milestone: ms, task: t })}
                                          className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg cursor-pointer"
                                          title="Xóa Task"
                                          aria-label={`Xóa Task ${t.title}`}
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
                        )}
                      </div>
                    ))
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}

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
                  <p className="text-[11px] text-slate-500">Milestone: {manualTaskMs.title}</p>
                </div>
                <button
                  type="button"
                  onClick={() => setManualTaskMs(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
                >
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleCreateManualTask} className="p-5 space-y-3 text-xs">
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
                  <div>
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

      {/* Modal Kỹ sư Gửi duyệt Task (Quality Gate -> IN_REVIEW) */}
      {submitTaskModal &&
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
                <h3 className="text-sm font-extrabold text-slate-900">Gửi duyệt hoàn thành Task</h3>
                <button
                  type="button"
                  onClick={() => setSubmitTaskModal(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                >
                  <X size={17} />
                </button>
              </div>
              <form
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  const cleanUrl = submitDeliverableUrl.trim();
                  if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                    const msg =
                      'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.';
                    setSubmitDeliverableUrlError(msg);
                    toast?.show('Đường link chưa hợp lệ', msg, 'error');
                    return;
                  }
                  setSubmitDeliverableUrlError('');
                  handleQuickStatus(submitTaskModal, 'IN_REVIEW', {
                    deliverableUrl: cleanUrl,
                    employeeNote: submitEmployeeNote,
                  });
                }}
                className="p-5 space-y-3 text-xs"
              >
                <p className="text-slate-600">
                  Task: <strong className="text-slate-900">{submitTaskModal.title}</strong>
                </p>
                <div className="space-y-1.5">
                  <label className="block font-bold text-slate-700">Link Pull Request / Kết quả bàn giao</label>
                  <input
                    type="url"
                    maxLength={500}
                    value={submitDeliverableUrl}
                    onChange={(e) => {
                      const next = e.target.value;
                      setSubmitDeliverableUrl(next);
                      if (submitDeliverableUrlError && isValidHttpUrl(next)) {
                        setSubmitDeliverableUrlError('');
                      }
                    }}
                    onBlur={() => {
                      const cleanUrl = submitDeliverableUrl.trim();
                      if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                        setSubmitDeliverableUrlError(
                          'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.'
                        );
                      } else {
                        setSubmitDeliverableUrlError('');
                      }
                    }}
                    placeholder="https://github.com/company/repo/pull/..."
                    aria-invalid={Boolean(submitDeliverableUrlError)}
                    className={`w-full px-3 py-2 rounded-xl border outline-none transition ${
                      submitDeliverableUrlError
                        ? 'bg-rose-50/40 border-rose-400 text-rose-900 focus:bg-white focus:border-rose-500 focus:ring-2 focus:ring-rose-500/15'
                        : 'border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15'
                    }`}
                  />
                  {submitDeliverableUrlError && (
                    <p role="alert" className="text-[11px] font-medium text-rose-600 flex items-start gap-1 leading-snug">
                      <AlertCircle size={12} className="shrink-0 mt-0.5 text-rose-500" />
                      <span>{submitDeliverableUrlError}</span>
                    </p>
                  )}
                  {!submitDeliverableUrl.trim() && (
                    <p className="text-[11px] text-amber-800 bg-amber-50/90 border border-amber-200 rounded-lg px-2.5 py-1.5 flex items-start gap-1.5 leading-relaxed">
                      <AlertTriangle size={12} className="shrink-0 mt-0.5 text-amber-600" />
                      <span>
                        Cảnh báo: Bạn đang để trống đường link bàn giao (GitHub PR / Figma / Test Report / Staging). Bạn vẫn có thể gửi duyệt, nhưng nên đính kèm đường link hợp lệ (http(s)://...) để Tech Lead kiểm tra nhanh hơn.
                      </span>
                    </p>
                  )}
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Báo cáo kết quả thực hiện</label>
                  <textarea
                    rows={3}
                    value={submitEmployeeNote}
                    onChange={(e) => setSubmitEmployeeNote(e.target.value)}
                    placeholder="Mô tả nội dung đã hoàn tất, test case đã chạy..."
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setSubmitTaskModal(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === `st-task-${submitTaskModal.id}`}
                    className="px-4 py-2 rounded-xl bg-amber-600 hover:bg-amber-700 text-white font-bold cursor-pointer"
                  >
                    Gửi Tech Lead duyệt
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Tech Lead Duyệt / Trả lại Task (Quality Gate) */}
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
                          milestones: [...p.milestones, { title: '', description: '', dueDate: p.endDate, weightPercent: 0 }],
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
                            milestones: p.milestones.map((row, j) => (j === i ? { ...row, title: e.target.value } : row)),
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
                            milestones: p.milestones.map((row, j) => (j === i ? { ...row, dueDate: e.target.value } : row)),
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
                            milestones: p.milestones.map((row, j) => (j === i ? { ...row, weightPercent: e.target.value } : row)),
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
