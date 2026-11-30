import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { X, Sparkles, Plus, Trash2, Loader2, CheckCircle2, UserCheck, AlertTriangle } from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import { PROJECT_ROLES } from '../techHelpers';

const PRIORITY_OPTIONS = [
  { value: 'LOW', label: 'Thấp' },
  { value: 'MEDIUM', label: 'Trung bình' },
  { value: 'HIGH', label: 'Cao' },
  { value: 'CRITICAL', label: 'Khẩn cấp' },
];

/**
 * Module S3 + AI #2: Modal AI chia Milestone thành các Task con & gợi ý phân công cho thành viên dự án.
 * Chỉ đóng qua nút X / Hủy (không đóng bằng backdrop / Escape).
 */
export default function AiTaskSuggestionModal({
  isOpen,
  onClose,
  milestone,
  activeMembers = [],
  onCreated,
}) {
  const toast = useToast();
  const [loadingAi, setLoadingAi] = useState(false);
  const [saving, setSaving] = useState(false);
  const [generatedByAi, setGeneratedByAi] = useState(false);
  const [aiNote, setAiNote] = useState('');
  const [contextMeta, setContextMeta] = useState({ docsCount: 0, docsChars: 0, dodCount: 0 });
  const [tasks, setTasks] = useState([]);
  const [errorMsg, setErrorMsg] = useState('');

  const runAiSuggest = async (msId) => {
    try {
      setLoadingAi(true);
      setErrorMsg('');
      const res = await api.post(`/api/tech-sales/milestones/${msId}/ai-suggest-tasks`);
      const data = res.data?.data;
      setGeneratedByAi(Boolean(data?.generatedByAi));
      setAiNote(data?.aiNote || '');
      setContextMeta({
        docsCount: Number(data?.analyzedDocumentsCount || 0),
        docsChars: Number(data?.analyzedDocumentsChars || 0),
        dodCount: Number(data?.referencedDodCount || 0),
      });
      setTasks(
        (data?.tasks || []).map((t) => ({
          title: t.title || '',
          description: t.description || '',
          requiredRole: t.requiredRole || 'BACKEND_DEV',
          priority: t.priority || 'MEDIUM',
          estimatedHours: t.estimatedHours ?? 6,
          dueDate: t.dueDate || milestone?.dueDate || '',
          assigneeId: t.suggestedAssigneeId ? String(t.suggestedAssigneeId) : '',
          aiAssignmentReason: t.assignmentReason || '',
          aiGenerated: Boolean(data?.generatedByAi),
        }))
      );
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể gọi AI gợi ý chia Task.';
      setErrorMsg(msg);
    } finally {
      setLoadingAi(false);
    }
  };

  useEffect(() => {
    if (!isOpen || !milestone?.id) return;
    document.body.style.overflow = 'hidden';
    runAiSuggest(milestone.id);
    return () => {
      setTimeout(() => {
        const remaining = document.querySelectorAll('[data-tech-modal="true"]');
        if (remaining.length === 0) document.body.style.overflow = 'unset';
      }, 50);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, milestone?.id]);

  if (!isOpen || !milestone) return null;

  const updateRow = (idx, field, val) => {
    setTasks((prev) => prev.map((row, i) => (i === idx ? { ...row, [field]: val } : row)));
  };

  const addEmptyRow = () => {
    setTasks((prev) => [
      ...prev,
      {
        title: '',
        description: '',
        requiredRole: 'BACKEND_DEV',
        priority: 'MEDIUM',
        estimatedHours: 4,
        dueDate: milestone.dueDate || '',
        assigneeId: '',
        aiAssignmentReason: '',
        aiGenerated: false,
      },
    ]);
  };

  const removeRow = (idx) => {
    setTasks((prev) => prev.filter((_, i) => i !== idx));
  };

  const handleSaveTasks = async (e) => {
    e.preventDefault();
    const validTasks = tasks.filter((t) => t.title && t.title.trim());
    if (validTasks.length === 0) {
      setErrorMsg('Cần ít nhất 1 Task có tiêu đề để lưu.');
      return;
    }
    try {
      setSaving(true);
      setErrorMsg('');
      await api.post(`/api/tech-sales/milestones/${milestone.id}/tasks/bulk-create`, {
        tasks: validTasks.map((t) => ({
          title: t.title.trim(),
          description: t.description?.trim() || '',
          requiredRole: t.requiredRole || 'BACKEND_DEV',
          priority: t.priority || 'MEDIUM',
          estimatedHours: Number(t.estimatedHours) || 4,
          dueDate: t.dueDate || milestone.dueDate || null,
          assigneeId: t.assigneeId ? Number(t.assigneeId) : null,
          aiGenerated: Boolean(t.aiGenerated),
          aiAssignmentReason: t.aiAssignmentReason || null,
        })),
      });
      toast?.show(
        'Đã phân công Task thành công',
        `Đã tạo ${validTasks.length} Task cho mốc "${milestone.title}" và gửi thông báo tới các kỹ sư.`,
        'success'
      );
      onCreated?.();
      onClose?.();
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể lưu danh sách Task.';
      setErrorMsg(msg);
      toast?.show('Lỗi lưu Task', msg, 'error');
    } finally {
      setSaving(false);
    }
  };

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-3 sm:p-5 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
    >
      <div
        role="dialog"
        aria-modal="true"
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-5xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[90vh]"
      >
        {/* Header */}
        <div className="px-6 py-4 bg-gradient-to-r from-[#0F2557] to-[#1D4ED8] text-white flex items-start justify-between gap-4 shrink-0">
          <div>
            <div className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-white/15 border border-white/25 text-blue-100">
              <Sparkles size={12} />
              <span>AI Tech Lead Copilot · Chia Task &amp; Gợi ý Phân công Nhân sự</span>
            </div>
            <h2 className="text-base sm:text-lg font-extrabold mt-1">{milestone.title}</h2>
            <p className="text-xs text-blue-100/85">
              Dựa trên phạm vi hợp đồng, mục tiêu Sprint, Ma trận kỹ năng và số giờ task tồn của {activeMembers.length} thành viên dự án.
            </p>
          </div>
          <button
            type="button"
            disabled={saving}
            onClick={onClose}
            className="p-1.5 rounded-lg text-blue-100 hover:text-white hover:bg-white/15 cursor-pointer"
            aria-label="Đóng"
          >
            <X size={20} />
          </button>
        </div>

        {/* Body */}
        <form onSubmit={handleSaveTasks} className="overflow-y-auto flex-1 p-5 space-y-4">
          {loadingAi ? (
            <div className="py-14 flex flex-col items-center justify-center gap-3 text-slate-600">
              <Loader2 size={28} className="animate-spin text-blue-600" />
              <p className="text-sm font-bold text-slate-800">
                AI đang đọc phạm vi Milestone &amp; đối chiếu năng lực đội ngũ...
              </p>
              <p className="text-xs text-slate-500">Vui lòng đợi trong giây lát.</p>
            </div>
          ) : (
            <>
              {aiNote && (
                <div className="rounded-xl bg-blue-50 border border-blue-200 px-4 py-3 text-xs text-blue-950 flex items-start justify-between gap-3">
                  <div className="space-y-1.5 min-w-0">
                    <div className="flex items-start gap-2">
                      <CheckCircle2 size={15} className="text-emerald-600 shrink-0 mt-0.5" />
                      <span>
                        <strong>{generatedByAi ? 'Chiến lược từ AI Gemini:' : 'Gợi ý phân rã chuẩn hóa:'}</strong>{' '}
                        {aiNote}
                      </span>
                    </div>
                    {(contextMeta.docsCount > 0 || contextMeta.dodCount > 0) && (
                      <div className="flex flex-wrap items-center gap-1.5 pl-5">
                        {contextMeta.docsCount > 0 && (
                          <span className="px-2 py-0.5 rounded-full bg-white border border-blue-200 text-[11px] font-bold text-[#0F2557] tabular-nums">
                            Đã đọc {contextMeta.docsCount} tài liệu ({contextMeta.docsChars.toLocaleString('vi-VN')} ký tự)
                          </span>
                        )}
                        {contextMeta.dodCount > 0 && (
                          <span className="px-2 py-0.5 rounded-full bg-emerald-50 border border-emerald-200 text-[11px] font-bold text-emerald-800 tabular-nums">
                            Bám sát {contextMeta.dodCount} tiêu chí DoD
                          </span>
                        )}
                      </div>
                    )}
                  </div>
                  <button
                    type="button"
                    onClick={() => runAiSuggest(milestone.id)}
                    className="shrink-0 inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-white border border-blue-200 text-blue-800 font-bold hover:bg-blue-100 cursor-pointer"
                  >
                    <Sparkles size={12} />
                    <span>Gợi ý lại</span>
                  </button>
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
                <div className="rounded-xl bg-rose-50 border border-rose-200 px-4 py-2.5 text-xs text-rose-800">
                  {errorMsg}
                </div>
              )}

              <div className="space-y-3">
                {tasks.map((t, idx) => (
                  <div
                    key={idx}
                    className="rounded-xl border border-slate-200 bg-slate-50/60 p-3.5 space-y-2.5"
                  >
                    <div className="grid grid-cols-1 sm:grid-cols-12 gap-2.5 items-start">
                      <div className="sm:col-span-5">
                        <label className="block text-[11px] font-bold text-slate-600 mb-0.5">
                          Task #{idx + 1} *
                        </label>
                        <input
                          required
                          value={t.title}
                          onChange={(e) => updateRow(idx, 'title', e.target.value)}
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
                          onChange={(e) => updateRow(idx, 'assigneeId', e.target.value)}
                          className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-semibold text-slate-800"
                        >
                          <option value="">— Chưa gán người —</option>
                          {activeMembers.map((m) => (
                            <option key={m.userId} value={m.userId}>
                              {m.userName} ({m.projectRole})
                            </option>
                          ))}
                        </select>
                      </div>
                      <div className="sm:col-span-2">
                        <label className="block text-[11px] font-bold text-slate-600 mb-0.5">Vai trò yêu cầu</label>
                        <select
                          value={t.requiredRole}
                          onChange={(e) => updateRow(idx, 'requiredRole', e.target.value)}
                          className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs text-slate-800"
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
                          onChange={(e) => updateRow(idx, 'estimatedHours', e.target.value)}
                          className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-bold text-center text-[#0F2557]"
                        />
                      </div>
                      <div className="sm:col-span-1 flex justify-end pt-5">
                        <button
                          type="button"
                          onClick={() => removeRow(idx)}
                          className="p-1.5 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 cursor-pointer"
                          title="Xóa Task này"
                        >
                          <Trash2 size={14} />
                        </button>
                      </div>
                    </div>

                    <div className="grid grid-cols-1 sm:grid-cols-12 gap-2.5 items-center">
                      <div className="sm:col-span-7">
                        <input
                          value={t.description}
                          onChange={(e) => updateRow(idx, 'description', e.target.value)}
                          placeholder="Tiêu chí hoàn thành / ghi chú kỹ thuật..."
                          className="w-full px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-700"
                        />
                      </div>
                      <div className="sm:col-span-2">
                        <select
                          value={t.priority}
                          onChange={(e) => updateRow(idx, 'priority', e.target.value)}
                          className="w-full px-2 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-700"
                        >
                          {PRIORITY_OPTIONS.map((p) => (
                            <option key={p.value} value={p.value}>
                              Ưu tiên: {p.label}
                            </option>
                          ))}
                        </select>
                      </div>
                      <div className="sm:col-span-3">
                        <input
                          type="date"
                          value={t.dueDate || ''}
                          onChange={(e) => updateRow(idx, 'dueDate', e.target.value)}
                          className="w-full px-2 py-1.5 rounded-lg border border-slate-200 bg-white text-xs text-slate-700"
                        />
                      </div>
                    </div>

                    {t.aiAssignmentReason && (
                      <p className="text-[11px] text-blue-800 bg-blue-50/70 border border-blue-100 rounded-lg px-2.5 py-1 flex items-center gap-1.5">
                        <UserCheck size={12} className="text-blue-600 shrink-0" />
                        <span>
                          <strong>Lý do AI gợi ý:</strong> {t.aiAssignmentReason}
                        </span>
                      </p>
                    )}
                  </div>
                ))}
              </div>

              <button
                type="button"
                onClick={addEmptyRow}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-bold cursor-pointer"
              >
                <Plus size={14} />
                <span>Thêm dòng Task thủ công</span>
              </button>
            </>
          )}

          {/* Footer */}
          <div className="flex items-center justify-end gap-2.5 pt-4 border-t border-slate-200">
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
              disabled={loadingAi || saving || tasks.length === 0}
              className="inline-flex items-center gap-2 px-5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-sm transition cursor-pointer disabled:opacity-50"
            >
              {saving ? <Loader2 size={14} className="animate-spin" /> : <CheckCircle2 size={14} />}
              <span>{saving ? 'Đang lưu & gửi thông báo...' : `Xác nhận tạo ${tasks.length} Task & Phân công`}</span>
            </button>
          </div>
        </form>
      </div>
    </div>,
    document.body
  );
}
