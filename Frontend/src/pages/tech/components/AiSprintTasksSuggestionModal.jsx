import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  X,
  Sparkles,
  Plus,
  Trash2,
  Loader2,
  CheckCircle2,
  UserCheck,
  AlertTriangle,
  Flag,
  Layers,
  Clock,
  ArrowRightLeft,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import { formatDateVN, PROJECT_ROLES } from '../techHelpers';

const PRIORITY_OPTIONS = [
  { value: 'LOW', label: 'Thấp' },
  { value: 'MEDIUM', label: 'Trung bình' },
  { value: 'HIGH', label: 'Cao' },
  { value: 'CRITICAL', label: 'Khẩn cấp' },
];

/**
 * Module S3 + AI #2B: Modal AI chia Task & Phân công tổng hợp cho TẤT CẢ các Milestone trong 1 Sprint.
 * Phân tách nghiêm ngặt theo từng Milestone (milestoneId) và cân bằng tổng giờ công xuyên suốt cả Sprint.
 * Chỉ đóng qua nút X / Hủy (không đóng bằng backdrop / Escape).
 */
export default function AiSprintTasksSuggestionModal({
  isOpen,
  onClose,
  sprint,
  activeMembers = [],
  onCreated,
}) {
  const toast = useToast();
  const [loadingAi, setLoadingAi] = useState(false);
  const [saving, setSaving] = useState(false);
  const [includeNonEmpty, setIncludeNonEmpty] = useState(false);
  const [generatedByAi, setGeneratedByAi] = useState(false);
  const [aiNote, setAiNote] = useState('');
  const [meta, setMeta] = useState({ docsCount: 0, docsChars: 0, dodCount: 0, skippedCount: 0 });
  const [milestonePlans, setMilestonePlans] = useState([]);
  const [errorMsg, setErrorMsg] = useState('');

  const runAiSuggest = async (sprintId, includeAll = false) => {
    try {
      setLoadingAi(true);
      setErrorMsg('');
      const res = await api.post(`/api/tech-sales/sprints/${sprintId}/ai-suggest-tasks`, null, {
        params: { includeNonEmpty: includeAll },
      });
      const data = res.data?.data;
      setGeneratedByAi(Boolean(data?.generatedByAi));
      setAiNote(data?.aiNote || '');
      setMeta({
        docsCount: Number(data?.analyzedDocumentsCount || 0),
        docsChars: Number(data?.analyzedDocumentsChars || 0),
        dodCount: Number(data?.referencedDodCount || 0),
        skippedCount: Number(data?.skippedMilestonesCount || 0),
      });
      setMilestonePlans(
        (data?.milestones || []).map((mp) => ({
          milestoneId: mp.milestoneId,
          milestoneTitle: mp.milestoneTitle || '',
          milestoneDueDate: mp.milestoneDueDate || '',
          weightPercent: mp.weightPercent ?? 0,
          existingTasksCount: mp.existingTasksCount ?? 0,
          dodCount: mp.dodCount ?? 0,
          milestoneNote: mp.milestoneNote || '',
          tasks: (mp.tasks || []).map((t) => ({
            title: t.title || '',
            description: t.description || '',
            requiredRole: t.requiredRole || 'BACKEND_DEV',
            priority: t.priority || 'MEDIUM',
            estimatedHours: t.estimatedHours ?? 6,
            dueDate: t.dueDate || mp.milestoneDueDate || '',
            assigneeId: t.suggestedAssigneeId ? String(t.suggestedAssigneeId) : '',
            aiAssignmentReason: t.assignmentReason || '',
            aiGenerated: Boolean(data?.generatedByAi),
          })),
        }))
      );
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể gọi AI chia Task tổng hợp cho Sprint.';
      setErrorMsg(msg);
    } finally {
      setLoadingAi(false);
    }
  };

  useEffect(() => {
    if (!isOpen || !sprint?.id) return;
    document.body.style.overflow = 'hidden';
    setIncludeNonEmpty(false);
    runAiSuggest(sprint.id, false);
    return () => {
      setTimeout(() => {
        const remaining = document.querySelectorAll('[data-tech-modal="true"]');
        if (remaining.length === 0) document.body.style.overflow = 'unset';
      }, 50);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, sprint?.id]);

  // Tổng hợp tải dự kiến theo kỹ sư trên toàn bộ bản nháp Sprint
  const workloadByEngineer = useMemo(() => {
    const memberNames = {};
    activeMembers.forEach((m) => {
      memberNames[String(m.userId)] = m.userName;
    });
    const map = {};
    let unassignedCount = 0;
    let totalTasks = 0;
    let totalHours = 0;
    milestonePlans.forEach((mp) => {
      (mp.tasks || []).forEach((t) => {
        if (!t.title || !t.title.trim()) return;
        const hrs = Number(t.estimatedHours) || 0;
        totalTasks += 1;
        totalHours += hrs;
        if (t.assigneeId) {
          const key = String(t.assigneeId);
          if (!map[key]) {
            map[key] = {
              userId: key,
              name: memberNames[key] || `Kỹ sư #${key}`,
              tasks: 0,
              hours: 0,
            };
          }
          map[key].tasks += 1;
          map[key].hours += hrs;
        } else {
          unassignedCount += 1;
        }
      });
    });
    return {
      list: Object.values(map).sort((a, b) => b.hours - a.hours),
      unassignedCount,
      totalTasks,
      totalHours: Math.round(totalHours * 10) / 10,
    };
  }, [milestonePlans, activeMembers]);

  if (!isOpen || !sprint) return null;

  const updateTaskRow = (msIdx, taskIdx, field, val) => {
    setMilestonePlans((prev) =>
      prev.map((mp, i) =>
        i !== msIdx
          ? mp
          : {
              ...mp,
              tasks: mp.tasks.map((row, j) => (j === taskIdx ? { ...row, [field]: val } : row)),
            }
      )
    );
  };

  const addTaskToMilestone = (msIdx) => {
    setMilestonePlans((prev) =>
      prev.map((mp, i) =>
        i !== msIdx
          ? mp
          : {
              ...mp,
              tasks: [
                ...mp.tasks,
                {
                  title: '',
                  description: '',
                  requiredRole: 'BACKEND_DEV',
                  priority: 'MEDIUM',
                  estimatedHours: 4,
                  dueDate: mp.milestoneDueDate || '',
                  assigneeId: '',
                  aiAssignmentReason: '',
                  aiGenerated: false,
                },
              ],
            }
      )
    );
  };

  const removeTaskRow = (msIdx, taskIdx) => {
    setMilestonePlans((prev) =>
      prev.map((mp, i) =>
        i !== msIdx ? mp : { ...mp, tasks: mp.tasks.filter((_, j) => j !== taskIdx) }
      )
    );
  };

  const moveTaskToMilestone = (fromMsIdx, taskIdx, targetMilestoneId) => {
    const targetIdx = milestonePlans.findIndex((m) => String(m.milestoneId) === String(targetMilestoneId));
    if (targetIdx < 0 || targetIdx === fromMsIdx) return;
    setMilestonePlans((prev) => {
      const taskToMove = prev[fromMsIdx]?.tasks?.[taskIdx];
      if (!taskToMove) return prev;
      return prev.map((mp, i) => {
        if (i === fromMsIdx) {
          return { ...mp, tasks: mp.tasks.filter((_, j) => j !== taskIdx) };
        }
        if (i === targetIdx) {
          const adjustedDue =
            mp.milestoneDueDate && taskToMove.dueDate && taskToMove.dueDate > mp.milestoneDueDate
              ? mp.milestoneDueDate
              : taskToMove.dueDate || mp.milestoneDueDate || '';
          return { ...mp, tasks: [...mp.tasks, { ...taskToMove, dueDate: adjustedDue }] };
        }
        return mp;
      });
    });
  };

  const handleToggleIncludeNonEmpty = (checked) => {
    setIncludeNonEmpty(checked);
    runAiSuggest(sprint.id, checked);
  };

  const handleSaveAll = async (e) => {
    e.preventDefault();
    const batches = milestonePlans
      .map((mp) => ({
        milestoneId: mp.milestoneId,
        tasks: (mp.tasks || [])
          .filter((t) => t.title && t.title.trim())
          .map((t) => ({
            title: t.title.trim(),
            description: t.description?.trim() || '',
            requiredRole: t.requiredRole || 'BACKEND_DEV',
            priority: t.priority || 'MEDIUM',
            estimatedHours: Number(t.estimatedHours) || 4,
            dueDate: t.dueDate || mp.milestoneDueDate || null,
            assigneeId: t.assigneeId ? Number(t.assigneeId) : null,
            aiGenerated: Boolean(t.aiGenerated),
            aiAssignmentReason: t.aiAssignmentReason || null,
          })),
      }))
      .filter((b) => b.tasks.length > 0);

    const totalCount = batches.reduce((acc, b) => acc + b.tasks.length, 0);
    if (totalCount === 0) {
      setErrorMsg('Cần ít nhất 1 Task có tiêu đề hợp lệ để lưu cho Sprint.');
      return;
    }

    try {
      setSaving(true);
      setErrorMsg('');
      await api.post(`/api/tech-sales/sprints/${sprint.id}/tasks/bulk-create`, {
        milestones: batches,
      });
      toast?.show(
        'Đã phân công Task cho cả Sprint',
        `Đã tạo ${totalCount} Task phân tách cho ${batches.length} Milestone trong ${sprint.sprintCode} và gửi thông báo tới đội ngũ.`,
        'success'
      );
      onCreated?.();
      onClose?.();
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể lưu danh sách Task cho Sprint.';
      setErrorMsg(msg);
      toast?.show('Lỗi lưu Task Sprint', msg, 'error');
    } finally {
      setSaving(false);
    }
  };

  const activeMilestoneCount = milestonePlans.filter((mp) =>
    (mp.tasks || []).some((t) => t.title && t.title.trim())
  ).length;
  const sprintHasSomeExistingTasks = (sprint.milestones || []).some((m) => (m.tasks?.length || 0) > 0);

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-3 sm:p-5 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
    >
      <div
        role="dialog"
        aria-modal="true"
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-6xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[92vh]"
      >
        {/* Header */}
        <div className="px-6 py-4 bg-gradient-to-r from-[#0F2557] to-[#1D4ED8] text-white flex items-start justify-between gap-4 shrink-0">
          <div className="min-w-0">
            <div className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-white/15 border border-white/25 text-blue-100">
              <Sparkles size={12} />
              <span>AI Tech Lead Copilot · Chia Task &amp; Phân công Tổng hợp cả Sprint</span>
            </div>
            <h2 className="text-base sm:text-lg font-extrabold mt-1 truncate">
              {sprint.sprintCode} — {sprint.name}
            </h2>
            <p className="text-xs text-blue-100/85">
              Phân tách ranh giới chặt chẽ theo từng Milestone (không lộn task giữa các mốc) và cân bằng tổng tải cho {activeMembers.length} thành viên dự án.
            </p>
          </div>
          <button
            type="button"
            disabled={saving}
            onClick={onClose}
            className="p-1.5 rounded-lg text-blue-100 hover:text-white hover:bg-white/15 cursor-pointer shrink-0"
            aria-label="Đóng"
          >
            <X size={20} />
          </button>
        </div>

        {/* Body */}
        <form onSubmit={handleSaveAll} className="overflow-y-auto flex-1 p-5 space-y-4">
          {loadingAi ? (
            <div className="py-16 flex flex-col items-center justify-center gap-3 text-slate-600 text-center">
              <Loader2 size={30} className="animate-spin text-blue-600" />
              <p className="text-sm font-bold text-slate-800">
                AI đang phân tích từng Milestone, tài liệu BRD/SRS, DoD &amp; cân bằng tải toàn {sprint.sprintCode}...
              </p>
              <p className="text-xs text-slate-500 max-w-md">
                Đang đối chiếu ranh giới phạm vi giữa các Milestone để đảm bảo mỗi Task gắn đúng mốc và không trùng lặp.
              </p>
            </div>
          ) : (
            <>
              {/* Strategy & Controls Banner */}
              <div className="rounded-xl bg-blue-50 border border-blue-200 px-4 py-3 text-xs text-blue-950 space-y-2.5">
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1.5 min-w-0 flex-1">
                    <div className="flex items-start gap-2">
                      <CheckCircle2 size={15} className="text-emerald-600 shrink-0 mt-0.5" />
                      <span>
                        <strong>{generatedByAi ? 'Chiến lược từ AI Gemini:' : 'Gợi ý phân rã chuẩn hóa:'}</strong>{' '}
                        {aiNote}
                      </span>
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5 pl-5">
                      <span className="px-2 py-0.5 rounded-full bg-white border border-blue-200 text-[11px] font-bold text-[#0F2557] tabular-nums">
                        {milestonePlans.length} Milestone mục tiêu
                      </span>
                      {meta.docsCount > 0 && (
                        <span className="px-2 py-0.5 rounded-full bg-white border border-blue-200 text-[11px] font-bold text-[#0F2557] tabular-nums">
                          Đã đọc {meta.docsCount} tài liệu ({meta.docsChars.toLocaleString('vi-VN')} ký tự)
                        </span>
                      )}
                      {meta.dodCount > 0 && (
                        <span className="px-2 py-0.5 rounded-full bg-emerald-50 border border-emerald-200 text-[11px] font-bold text-emerald-800 tabular-nums">
                          Bám sát {meta.dodCount} tiêu chí DoD
                        </span>
                      )}
                      {meta.skippedCount > 0 && (
                        <span className="px-2 py-0.5 rounded-full bg-amber-50 border border-amber-200 text-[11px] font-bold text-amber-800 tabular-nums">
                          Đã giữ nguyên {meta.skippedCount} mốc đã có Task
                        </span>
                      )}
                    </div>
                  </div>
                  <button
                    type="button"
                    onClick={() => runAiSuggest(sprint.id, includeNonEmpty)}
                    className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-white border border-blue-200 text-blue-800 font-bold hover:bg-blue-100 cursor-pointer"
                  >
                    <Sparkles size={12} />
                    <span>Gợi ý lại</span>
                  </button>
                </div>

                {sprintHasSomeExistingTasks && (
                  <label className="inline-flex items-center gap-2 pt-1.5 border-t border-blue-200/70 text-[11px] font-semibold text-blue-900 cursor-pointer">
                    <input
                      type="checkbox"
                      checked={includeNonEmpty}
                      onChange={(e) => handleToggleIncludeNonEmpty(e.target.checked)}
                      className="rounded border-blue-300 text-blue-700 h-3.5 w-3.5"
                    />
                    <span>
                      Bao gồm cả các Milestone đã có Task trước đó (AI sẽ chỉ đề xuất Task bổ sung không trùng lặp)
                    </span>
                  </label>
                )}
              </div>

              {/* Live Sprint Workload Balance Strip */}
              {workloadByEngineer.totalTasks > 0 && (
                <div className="rounded-xl border border-slate-200 bg-slate-50/80 px-4 py-2.5 flex flex-wrap items-center gap-2 text-xs">
                  <span className="inline-flex items-center gap-1.5 font-extrabold text-slate-700 mr-1">
                    <Clock size={13} className="text-blue-600" />
                    <span>Phân bổ dự kiến toàn Sprint ({workloadByEngineer.totalHours}h):</span>
                  </span>
                  {workloadByEngineer.list.map((eng) => (
                    <span
                      key={eng.userId}
                      className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-white border border-slate-200 text-[11px] font-bold text-slate-800 tabular-nums"
                    >
                      <span>{eng.name}</span>
                      <span className="text-blue-700">
                        {Math.round(eng.hours * 10) / 10}h · {eng.tasks} task
                      </span>
                    </span>
                  ))}
                  {workloadByEngineer.unassignedCount > 0 && (
                    <span className="px-2.5 py-1 rounded-lg bg-amber-50 border border-amber-200 text-[11px] font-bold text-amber-800">
                      Chưa gán: {workloadByEngineer.unassignedCount} task
                    </span>
                  )}
                </div>
              )}

              {activeMembers.length === 0 && (
                <div className="rounded-xl bg-amber-50 border border-amber-200 px-4 py-2.5 text-xs text-amber-900 flex items-center gap-2">
                  <AlertTriangle size={15} className="text-amber-600 shrink-0" />
                  <span>
                    Dự án hiện chưa có thành viên được phân bổ nên AI chưa chọn được người phụ trách. Bạn vẫn có thể lưu Task và gán người sau.
                  </span>
                </div>
              )}

              {errorMsg && (
                <div className="rounded-xl bg-rose-50 border border-rose-200 px-4 py-2.5 text-xs text-rose-800 font-semibold">
                  {errorMsg}
                </div>
              )}

              {/* Grouped Milestone Cards */}
              <div className="space-y-4">
                {milestonePlans.map((mp, msIdx) => (
                  <div
                    key={mp.milestoneId}
                    className="rounded-2xl border-2 border-slate-200 bg-white overflow-hidden shadow-2xs"
                  >
                    {/* Milestone Section Header */}
                    <div className="px-4 py-3 bg-slate-50 border-b border-slate-200 flex flex-wrap items-center justify-between gap-2">
                      <div className="space-y-0.5 min-w-0 flex-1">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-lg bg-[#0F2557] text-white font-mono text-[11px] font-extrabold">
                            <Flag size={11} />
                            Mốc #{msIdx + 1}
                          </span>
                          <h3 className="text-xs sm:text-sm font-extrabold text-slate-900">
                            {mp.milestoneTitle}
                          </h3>
                          <span className="text-[10px] font-bold px-2 py-0.5 rounded bg-blue-50 text-blue-800 border border-blue-200 tabular-nums">
                            Trọng số {mp.weightPercent}%
                          </span>
                          {mp.milestoneDueDate && (
                            <span className="text-[11px] font-semibold text-slate-500 tabular-nums">
                              Hạn: {formatDateVN(mp.milestoneDueDate)}
                            </span>
                          )}
                          {mp.dodCount > 0 && (
                            <span className="text-[10px] font-bold px-2 py-0.5 rounded bg-emerald-50 text-emerald-800 border border-emerald-200 tabular-nums">
                              {mp.dodCount} DoD
                            </span>
                          )}
                          {mp.existingTasksCount > 0 && (
                            <span className="text-[10px] font-semibold px-2 py-0.5 rounded bg-amber-50 text-amber-800 border border-amber-200 tabular-nums">
                              Đã có {mp.existingTasksCount} task
                            </span>
                          )}
                        </div>
                        {mp.milestoneNote && (
                          <p className="text-[11px] text-slate-600">{mp.milestoneNote}</p>
                        )}
                      </div>
                      <button
                        type="button"
                        onClick={() => addTaskToMilestone(msIdx)}
                        className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-200 text-[11px] font-bold cursor-pointer"
                      >
                        <Plus size={13} />
                        <span>Thêm Task vào mốc này</span>
                      </button>
                    </div>

                    {/* Tasks inside this Milestone */}
                    <div className="p-3.5 space-y-2.5 bg-slate-50/40">
                      {mp.tasks.length === 0 ? (
                        <p className="text-xs text-slate-400 italic text-center py-3">
                          Không có Task mới trong mốc này. Bấm &ldquo;Thêm Task vào mốc này&rdquo; nếu cần bổ sung.
                        </p>
                      ) : (
                        mp.tasks.map((t, tIdx) => (
                          <div
                            key={tIdx}
                            className="rounded-xl border border-slate-200 bg-white p-3 space-y-2"
                          >
                            <div className="grid grid-cols-1 sm:grid-cols-12 gap-2 items-start">
                              <div className="sm:col-span-5">
                                <label className="block text-[11px] font-bold text-slate-600 mb-0.5">
                                  Task #{tIdx + 1} *
                                </label>
                                <input
                                  required
                                  value={t.title}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'title', e.target.value)}
                                  placeholder="Tên công việc cụ thể..."
                                  className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-bold text-slate-900"
                                />
                              </div>
                              <div className="sm:col-span-3">
                                <label className="block text-[11px] font-bold text-slate-600 mb-0.5">
                                  Phân công kỹ sư
                                </label>
                                <select
                                  value={t.assigneeId}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'assigneeId', e.target.value)}
                                  className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 bg-white text-xs text-slate-900"
                                >
                                  <option value="">— Chưa phân công —</option>
                                  {activeMembers.map((m) => (
                                    <option key={m.userId} value={m.userId}>
                                      {m.userName} ({m.projectRole})
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="sm:col-span-2">
                                <label className="block text-[11px] font-bold text-slate-600 mb-0.5">
                                  Vai trò yêu cầu
                                </label>
                                <select
                                  value={t.requiredRole}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'requiredRole', e.target.value)}
                                  className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs text-slate-900"
                                >
                                  {PROJECT_ROLES.map((r) => (
                                    <option key={r.value} value={r.value}>
                                      {r.shortLabel}
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="sm:col-span-1">
                                <label className="block text-[11px] font-bold text-slate-600 mb-0.5">Giờ</label>
                                <input
                                  type="number"
                                  min="0.1"
                                  max="80"
                                  step="0.01"
                                  value={t.estimatedHours}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'estimatedHours', e.target.value)}
                                  className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-bold text-center text-[#0F2557]"
                                />
                              </div>
                              <div className="sm:col-span-1 flex justify-end pt-5">
                                <button
                                  type="button"
                                  onClick={() => removeTaskRow(msIdx, tIdx)}
                                  className="p-1.5 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 cursor-pointer"
                                  title="Xóa Task này"
                                >
                                  <Trash2 size={14} />
                                </button>
                              </div>
                            </div>

                            <div className="grid grid-cols-1 sm:grid-cols-12 gap-2 items-center">
                              <div className={milestonePlans.length > 1 ? 'sm:col-span-5' : 'sm:col-span-7'}>
                                <input
                                  value={t.description}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'description', e.target.value)}
                                  placeholder="Mô tả chi tiết / tiêu chí hoàn thành..."
                                  className="w-full px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-700"
                                />
                              </div>
                              <div className="sm:col-span-2">
                                <select
                                  value={t.priority}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'priority', e.target.value)}
                                  className="w-full px-2 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-800"
                                >
                                  {PRIORITY_OPTIONS.map((p) => (
                                    <option key={p.value} value={p.value}>
                                      Ưu tiên: {p.label}
                                    </option>
                                  ))}
                                </select>
                              </div>
                              <div className="sm:col-span-2">
                                <input
                                  type="date"
                                  value={t.dueDate}
                                  onChange={(e) => updateTaskRow(msIdx, tIdx, 'dueDate', e.target.value)}
                                  className="w-full px-2 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-800"
                                />
                              </div>
                              {milestonePlans.length > 1 && (
                                <div className="sm:col-span-3 flex items-center gap-1">
                                  <ArrowRightLeft size={12} className="text-slate-400 shrink-0" />
                                  <select
                                    value={mp.milestoneId}
                                    onChange={(e) => moveTaskToMilestone(msIdx, tIdx, e.target.value)}
                                    title="Chuyển Task sang Milestone khác trong Sprint"
                                    className="w-full px-2 py-1.5 rounded-lg border border-slate-200 bg-slate-50 text-[11px] font-semibold text-slate-700"
                                  >
                                    {milestonePlans.map((opt, oIdx) => (
                                      <option key={opt.milestoneId} value={opt.milestoneId}>
                                        Mốc #{oIdx + 1}: {opt.milestoneTitle.slice(0, 28)}
                                      </option>
                                    ))}
                                  </select>
                                </div>
                              )}
                            </div>

                            {t.aiAssignmentReason && (
                              <div className="flex items-start gap-1.5 text-[11px] text-blue-900 bg-blue-50/70 border border-blue-100 rounded-lg px-2.5 py-1.5">
                                <UserCheck size={13} className="text-blue-600 shrink-0 mt-0.5" />
                                <span>
                                  <strong>Lý do AI gợi ý:</strong> {t.aiAssignmentReason}
                                </span>
                              </div>
                            )}
                          </div>
                        ))
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </>
          )}

          {/* Footer */}
          <div className="flex flex-wrap items-center justify-between gap-2.5 pt-4 border-t border-slate-200">
            <div className="text-xs font-semibold text-slate-600 flex items-center gap-1.5 tabular-nums">
              <Layers size={14} className="text-blue-600" />
              <span>
                Tổng: <strong className="text-[#0F2557]">{workloadByEngineer.totalTasks} Task</strong> (
                {workloadByEngineer.totalHours}h) · cho{' '}
                <strong className="text-[#0F2557]">{activeMilestoneCount} Milestone</strong>
              </span>
            </div>
            <div className="flex items-center gap-2.5">
              <button
                type="button"
                disabled={saving}
                onClick={onClose}
                className="px-4 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={loadingAi || saving || workloadByEngineer.totalTasks === 0}
                className="inline-flex items-center gap-2 px-5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-sm transition cursor-pointer disabled:opacity-50"
              >
                {saving ? <Loader2 size={14} className="animate-spin" /> : <CheckCircle2 size={14} />}
                <span>
                  {saving
                    ? 'Đang phân công...'
                    : `Xác nhận tạo ${workloadByEngineer.totalTasks} Task cho cả Sprint`}
                </span>
              </button>
            </div>
          </div>
        </form>
      </div>
    </div>,
    document.body
  );
}
