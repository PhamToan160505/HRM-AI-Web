import React, { useState, useEffect, useCallback, useMemo } from 'react';
import { createPortal } from 'react-dom';
import { motion, AnimatePresence } from 'framer-motion';
import {
  X,
  CheckCircle2,
  AlertCircle,
  Plus,
  Trash2,
  Pencil,
  ListChecks,
  CheckSquare,
  Square,
  ShieldCheck,
  ShieldAlert,
  Sparkles,
  Loader2,
  RefreshCw,
  Lock,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import { formatDateTimeVN } from '../techHelpers';
import { ImpactWarningBox } from './SprintCrudImpactModals';

export default function MilestoneDodModal({
  isOpen,
  onClose,
  projectId,
  milestone,
  canManage = false,
  readOnly = false,
  onDodUpdated,
}) {
  const effectiveCanManage = canManage && !readOnly;
  const toast = useToast();
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(false);
  const [togglingId, setTogglingId] = useState(null);

  // Manual single-item form
  const [isAdding, setIsAdding] = useState(false);
  const [newTitle, setNewTitle] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [newIsRequired, setNewIsRequired] = useState(true);
  const [submitting, setSubmitting] = useState(false);

  // AI DoD draft state
  const [loadingAiDod, setLoadingAiDod] = useState(false);
  const [savingAiDod, setSavingAiDod] = useState(false);
  const [aiDraftMeta, setAiDraftMeta] = useState(null); // { generatedByAi, aiNote, analyzedDocumentsCount, analyzedDocumentsChars }
  const [aiDraftItems, setAiDraftItems] = useState([]);
  const [aiError, setAiError] = useState('');

  // Edit item modal state
  const [editingItem, setEditingItem] = useState(null);
  const [editForm, setEditForm] = useState({ title: '', description: '', isRequired: true });
  const [savingEdit, setSavingEdit] = useState(false);

  // Delete item confirmation modal state
  const [deleteItemTarget, setDeleteItemTarget] = useState(null);
  const [deleteAckChecked, setDeleteAckChecked] = useState(false);
  const [deletingItem, setDeletingItem] = useState(false);

  const fetchItems = useCallback(async () => {
    if (!projectId || !milestone?.id) return;
    try {
      setLoading(true);
      const res = await api.get(`/api/tech/projects/${projectId}/milestones/${milestone.id}/dod`);
      if (res.data && res.data.data) {
        setItems(res.data.data);
      }
    } catch (err) {
      toast?.show('Lỗi', err.response?.data?.message || 'Không thể tải danh sách tiêu chí DoD', 'error');
    } finally {
      setLoading(false);
    }
  }, [projectId, milestone?.id, toast]);

  useEffect(() => {
    if (isOpen) {
      fetchItems();
      setIsAdding(false);
      setNewTitle('');
      setNewDesc('');
      setNewIsRequired(true);
      setAiDraftMeta(null);
      setAiDraftItems([]);
      setAiError('');
      setEditingItem(null);
      setDeleteItemTarget(null);
      setDeleteAckChecked(false);
    }
  }, [isOpen, fetchItems]);

  const handleToggle = async (item) => {
    if (readOnly) return;
    try {
      setTogglingId(item.id);
      const nextStatus = !item.isCompleted;
      const res = await api.patch(
        `/api/tech/projects/${projectId}/milestones/${milestone.id}/dod/${item.id}/toggle`,
        null,
        { params: { completed: nextStatus } }
      );
      if (res.data?.data) {
        setItems((prev) => prev.map((it) => (it.id === item.id ? res.data.data : it)));
        toast?.show('Cập nhật', `Đã đánh dấu tiêu chí: ${nextStatus ? 'Đạt' : 'Chưa đạt'}`, 'success');
        if (onDodUpdated) onDodUpdated();
      }
    } catch (err) {
      toast?.show('Lỗi', err.response?.data?.message || 'Không thể cập nhật trạng thái tiêu chí', 'error');
    } finally {
      setTogglingId(null);
    }
  };

  const handleAddItem = async (e) => {
    e.preventDefault();
    if (!newTitle.trim()) {
      toast?.show('Thiếu thông tin', 'Vui lòng nhập tên tiêu chí nghiệm thu', 'warning');
      return;
    }
    try {
      setSubmitting(true);
      const payload = {
        title: newTitle.trim(),
        description: newDesc.trim() || null,
        isRequired: newIsRequired,
      };
      const res = await api.post(
        `/api/tech/projects/${projectId}/milestones/${milestone.id}/dod`,
        payload
      );
      if (res.data?.data) {
        setItems((prev) => [...prev, res.data.data]);
        toast?.show('Thành công', 'Đã thêm tiêu chí DoD mới', 'success');
        setNewTitle('');
        setNewDesc('');
        setNewIsRequired(true);
        setIsAdding(false);
        if (onDodUpdated) onDodUpdated();
      }
    } catch (err) {
      toast?.show('Lỗi', err.response?.data?.message || 'Không thể tạo tiêu chí DoD', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const handleSuggestAiDod = async () => {
    if (!milestone?.id) return;
    try {
      setLoadingAiDod(true);
      setAiError('');
      setIsAdding(false);
      const res = await api.post(`/api/tech-sales/milestones/${milestone.id}/ai-suggest-dod`);
      const data = res.data?.data;
      setAiDraftMeta({
        generatedByAi: Boolean(data?.generatedByAi),
        aiNote: data?.aiNote || '',
        analyzedDocumentsCount: Number(data?.analyzedDocumentsCount || 0),
        analyzedDocumentsChars: Number(data?.analyzedDocumentsChars || 0),
      });
      setAiDraftItems(
        (data?.items || []).map((it) => ({
          title: it.title || '',
          description: it.description || '',
          isRequired: it.isRequired !== false,
          rationale: it.rationale || '',
        }))
      );
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể gọi AI đề xuất Checklist DoD.';
      setAiError(msg);
      toast?.show('Lỗi AI DoD', msg, 'error');
    } finally {
      setLoadingAiDod(false);
    }
  };

  const updateDraftItem = (idx, field, val) => {
    setAiDraftItems((prev) => prev.map((row, i) => (i === idx ? { ...row, [field]: val } : row)));
  };

  const addDraftRow = () => {
    setAiDraftItems((prev) => [
      ...prev,
      { title: '', description: '', isRequired: false, rationale: '' },
    ]);
  };

  const removeDraftRow = (idx) => {
    setAiDraftItems((prev) => prev.filter((_, i) => i !== idx));
  };

  const handleSaveAiDrafts = async (e) => {
    e.preventDefault();
    const validDrafts = aiDraftItems.filter((d) => d.title && d.title.trim());
    const totalAfter = items.length + validDrafts.length;
    const requiredAfter =
      items.filter((i) => i.isRequired).length + validDrafts.filter((d) => d.isRequired).length;

    if (validDrafts.length === 0) {
      setAiError('Vui lòng giữ lại ít nhất 1 tiêu chí có tên hợp lệ.');
      return;
    }
    if (totalAfter < 3) {
      setAiError(`Mỗi Milestone cần tối thiểu 3 tiêu chí DoD (hiện tổng sau khi lưu mới là ${totalAfter}).`);
      return;
    }
    if (requiredAfter < 1) {
      setAiError('Mỗi Milestone phải có tối thiểu 1 tiêu chí DoD Bắt buộc (Hard Gate).');
      return;
    }

    try {
      setSavingAiDod(true);
      setAiError('');
      const res = await api.post(`/api/tech-sales/milestones/${milestone.id}/dod/bulk-create`, {
        items: validDrafts.map((d) => ({
          title: d.title.trim(),
          description: d.description?.trim() || null,
          isRequired: Boolean(d.isRequired),
        })),
      });
      if (Array.isArray(res.data?.data)) {
        setItems(res.data.data);
      } else {
        await fetchItems();
      }
      setAiDraftMeta(null);
      setAiDraftItems([]);
      toast?.show(
        'Đã lưu Checklist DoD',
        `Đã bổ sung ${validDrafts.length} tiêu chí nghiệm thu DoD cho mốc "${milestone.title}".`,
        'success'
      );
      if (onDodUpdated) onDodUpdated();
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể lưu danh sách DoD.';
      setAiError(msg);
      toast?.show('Lỗi lưu DoD', msg, 'error');
    } finally {
      setSavingAiDod(false);
    }
  };

  const openEditItem = (item) => {
    if (!effectiveCanManage) return;
    setEditingItem(item);
    setEditForm({
      title: item.title || '',
      description: item.description || '',
      isRequired: Boolean(item.isRequired),
    });
  };

  const handleSaveEditItem = async (e) => {
    e.preventDefault();
    if (!editingItem || !editForm.title.trim()) {
      toast?.show('Thiếu thông tin', 'Vui lòng nhập tên tiêu chí nghiệm thu DoD.', 'warning');
      return;
    }
    try {
      setSavingEdit(true);
      const res = await api.put(
        `/api/tech/projects/${projectId}/milestones/${milestone.id}/dod/${editingItem.id}`,
        {
          title: editForm.title.trim(),
          description: editForm.description.trim(),
          isRequired: Boolean(editForm.isRequired),
        }
      );
      if (res.data?.data) {
        setItems((prev) => prev.map((it) => (it.id === editingItem.id ? res.data.data : it)));
      } else {
        await fetchItems();
      }
      toast?.show('Đã cập nhật tiêu chí DoD', `Đã lưu thay đổi cho "${editForm.title.trim()}".`, 'success');
      setEditingItem(null);
      if (onDodUpdated) onDodUpdated();
    } catch (err) {
      toast?.show('Không thể cập nhật DoD', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setSavingEdit(false);
    }
  };

  const handleConfirmDeleteItem = async () => {
    if (!deleteItemTarget) return;
    try {
      setDeletingItem(true);
      await api.delete(`/api/tech/projects/${projectId}/milestones/${milestone.id}/dod/${deleteItemTarget.id}`);
      setItems((prev) => prev.filter((it) => it.id !== deleteItemTarget.id));
      toast?.show('Đã xóa tiêu chí DoD', `Đã xóa "${deleteItemTarget.title}" và đồng bộ lại tiến độ Milestone.`, 'success');
      setDeleteItemTarget(null);
      setDeleteAckChecked(false);
      if (onDodUpdated) onDodUpdated();
    } catch (err) {
      toast?.show('Lỗi', err.response?.data?.message || 'Không thể xóa tiêu chí DoD', 'error');
    } finally {
      setDeletingItem(false);
    }
  };

  const totalCount = items.length;
  const completedCount = items.filter((i) => i.isCompleted).length;
  const requiredCount = items.filter((i) => i.isRequired).length;
  const uncompletedRequiredCount = items.filter((i) => i.isRequired && !i.isCompleted).length;
  const percent = totalCount > 0 ? Math.round((completedCount / totalCount) * 100) : 0;

  const editImpactItems = useMemo(() => {
    if (!editingItem) return [];
    const list = [];
    const wasReq = Boolean(editingItem.isRequired);
    const nextReq = Boolean(editForm.isRequired);
    const isDone = Boolean(editingItem.isCompleted);

    if (!wasReq && nextReq) {
      list.push(
        isDone
          ? `Chuyển sang "Bắt buộc (Hard Gate)": tiêu chí này hiện đã đạt, nhưng nếu về sau bị bỏ tích thì mốc "${milestone?.title || ''}" sẽ bị giữ ở tối đa 95% cho tới khi nghiệm thu lại.`
          : `Chuyển từ "Khuyến nghị" sang "Bắt buộc (Hard Gate)" trên tiêu chí CHƯA ĐẠT: hệ thống sẽ kích hoạt chốt chặn Quality Gate, giữ mốc "${milestone?.title || ''}" tối đa 95% (nếu mốc đang 100% sẽ tự lùi về 95%) và tự động tính lại % tiến độ Sprint & Dự án.`
      );
    } else if (wasReq && !nextReq) {
      if (requiredCount <= 1) {
        list.push(
          `Đây là tiêu chí Bắt buộc (Hard Gate) duy nhất của mốc — đổi sang "Khuyến nghị" sẽ làm Milestone không còn chốt chặn Quality Gate nào (chuẩn khuyến nghị tối thiểu 1 tiêu chí bắt buộc).`
        );
      }
      if (!isDone && uncompletedRequiredCount === 1) {
        list.push(
          `Đây là tiêu chí Bắt buộc chưa đạt cuối cùng: đổi sang "Khuyến nghị" có thể lập tức mở khóa mốc "${milestone?.title || ''}" từ 95% lên 100% (Hoàn thành) và làm thay đổi % tiến độ Sprint & Dự án.`
        );
      } else {
        list.push(
          `Hạ mức từ "Bắt buộc" sang "Khuyến nghị" sẽ giảm điều kiện Quality Gate của mốc (còn ${Math.max(0, requiredCount - 1)} tiêu chí bắt buộc) và tự động đồng bộ lại tiến độ Milestone / Sprint.`
        );
      }
    }

    if (isDone) {
      list.push(
        `Tiêu chí này đã được xác nhận đạt (nghiệm thu bởi ${editingItem.completedByName || 'Kỹ sư'}). Nếu bạn chỉnh sửa phạm vi kiểm tra đáng kể, hãy cân nhắc bỏ tích để kiểm định lại nhằm bảo đảm hồ sơ nghiệm thu chính xác.`
      );
    }

    if (list.length === 0) {
      list.push(
        `Chỉnh sửa tiêu chí DoD sẽ đồng bộ ngay trên Checklist nghiệm thu của mốc "${milestone?.title || ''}" tới toàn đội dự án và tự động kiểm tra lại điều kiện Quality Gate (95% ↔ 100%) của Milestone & Sprint.`
      );
    }
    return list;
  }, [editingItem, editForm.isRequired, milestone?.title, requiredCount, uncompletedRequiredCount]);

  const deleteImpactAnalysis = useMemo(() => {
    if (!deleteItemTarget) return null;
    const list = [];
    const nextTotal = Math.max(0, totalCount - 1);
    const isReq = Boolean(deleteItemTarget.isRequired);
    const isDone = Boolean(deleteItemTarget.isCompleted);

    if (nextTotal < 3) {
      list.push(
        `Số lượng tiêu chí DoD của mốc "${milestone?.title || ''}" sẽ giảm từ ${totalCount} xuống ${nextTotal} (thấp hơn mức chuẩn khuyến nghị tối thiểu 3 tiêu chí DoD/Milestone).`
      );
    } else {
      list.push(
        `Xóa vĩnh viễn tiêu chí này khỏi mốc "${milestone?.title || ''}" (còn ${nextTotal} tiêu chí DoD) và tự động đồng bộ lại tỷ lệ hoàn thành DoD (${completedCount}/${totalCount} → ${isDone ? Math.max(0, completedCount - 1) : completedCount}/${nextTotal}).`
      );
    }

    if (isReq) {
      if (requiredCount <= 1) {
        list.push(
          `Cảnh báo Quality Gate: Đây là tiêu chí Bắt buộc (Hard Gate) DUY NHẤT — sau khi xóa, Milestone sẽ không còn ràng buộc bắt buộc nào trước khi nghiệm thu 100%.`
        );
      }
      if (!isDone && uncompletedRequiredCount === 1) {
        list.push(
          `Tác động tiến độ trực tiếp: Đây là tiêu chí Bắt buộc chưa đạt cuối cùng — việc xóa có thể lập tức đẩy mốc từ 95% lên 100% (Hoàn thành) và làm thay đổi % tiến độ Sprint & Dự án!`
        );
      } else {
        list.push(
          `Đây là tiêu chí Bắt buộc (Hard Gate): việc xóa sẽ làm thay đổi điều kiện nghiệm thu Quality Gate của mốc và đồng bộ lại tiến độ Sprint.`
        );
      }
    }

    if (isDone) {
      list.push(
        `Tiêu chí đã được nghiệm thu đạt bởi ${deleteItemTarget.completedByName || 'Kỹ sư'} — xóa sẽ làm mất vĩnh viễn lịch sử xác nhận tiêu chí này trên hồ sơ bàn giao của Milestone.`
      );
    }

    return {
      items: list,
      requireAck: isReq || isDone || nextTotal < 3,
    };
  }, [deleteItemTarget, totalCount, completedCount, requiredCount, uncompletedRequiredCount, milestone?.title]);

  if (!isOpen || !milestone) return null;

  const hasDraftMode = Boolean(aiDraftMeta) || loadingAiDod;
  const validDraftCount = aiDraftItems.filter((d) => d.title && d.title.trim()).length;
  const projectedTotal = totalCount + validDraftCount;
  const projectedRequired =
    requiredCount + aiDraftItems.filter((d) => d.title && d.title.trim() && d.isRequired).length;
  const draftMeetsRules = validDraftCount > 0 && projectedTotal >= 3 && projectedRequired >= 1;

  return (
    <>
      {createPortal(
        <div
          data-tech-modal="true"
          className="fixed inset-0 z-[10000] bg-slate-900/60 backdrop-blur-xs p-4 sm:p-6 flex items-center justify-center overflow-y-auto"
        >
          <motion.div
            role="dialog"
            aria-modal="true"
            initial={{ opacity: 0, scale: 0.96, y: 8 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            transition={{ duration: 0.18 }}
            onClick={(e) => e.stopPropagation()}
            className={`bg-white w-full rounded-2xl shadow-2xl border border-slate-200 overflow-hidden flex flex-col max-h-[90vh] transition-all ${
              hasDraftMode ? 'max-w-3xl' : 'max-w-2xl'
            }`}
          >
            {/* Header */}
            <div className="bg-[#0F2557] px-6 py-4.5 text-white flex items-center justify-between gap-3 shrink-0 border-b border-blue-900/60">
              <div className="flex items-center gap-3 min-w-0">
                <div className="w-9 h-9 rounded-xl bg-blue-500/20 border border-blue-400/30 flex items-center justify-center text-blue-200 shrink-0">
                  <ListChecks size={18} />
                </div>
                <div className="min-w-0">
                  <div className="flex items-center gap-2 flex-wrap">
                    <h3 className="text-base font-bold text-white">Checklist Nghiệm thu Mốc (DoD)</h3>
                    <span className="text-[11px] font-mono px-2 py-0.5 rounded bg-white/10 text-blue-100">
                      {milestone.weightPercent}% trọng số
                    </span>
                  </div>
                  <p className="text-xs text-blue-200/80 truncate max-w-lg" title={milestone.title}>
                    Mốc: <strong>{milestone.title}</strong>
                  </p>
                </div>
              </div>

              <button
                type="button"
                disabled={savingAiDod || submitting}
                onClick={onClose}
                className="p-2 rounded-xl text-blue-100/75 hover:text-white hover:bg-white/10 transition cursor-pointer shrink-0"
                aria-label="Đóng"
              >
                <X size={18} />
              </button>
            </div>

            {/* Progress & Quality Gate Status */}
            <div className="p-4 bg-slate-50 border-b border-slate-200/80 space-y-2 shrink-0">
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs font-semibold">
                <span className="text-slate-700 flex items-center gap-1.5">
                  <span>Tiến độ nghiệm thu tiêu chuẩn:</span>
                  <strong className="text-[#0F2557] tabular-nums">
                    {completedCount}/{totalCount} tiêu chí ({percent}%)
                  </strong>
                </span>
                {totalCount === 0 ? (
                  <span className="inline-flex items-center gap-1 text-amber-800 bg-amber-100/80 border border-amber-200 px-2.5 py-0.5 rounded-full font-bold text-[11px]">
                    <AlertCircle size={12} />
                    Chưa có DoD (khuyến nghị ≥ 3 tiêu chí, ≥ 1 bắt buộc)
                  </span>
                ) : uncompletedRequiredCount === 0 ? (
                  <span className="inline-flex items-center gap-1 text-emerald-700 bg-emerald-100/80 px-2.5 py-0.5 rounded-full font-bold text-[11px]">
                    <ShieldCheck size={12} />
                    Đủ điều kiện nghiệm thu 100%
                  </span>
                ) : (
                  <span className="inline-flex items-center gap-1 text-amber-800 bg-amber-100/80 px-2.5 py-0.5 rounded-full font-bold text-[11px]">
                    <ShieldAlert size={12} />
                    Còn {uncompletedRequiredCount} tiêu chí bắt buộc
                  </span>
                )}
              </div>

              <div className="w-full h-2 rounded-full bg-slate-200 overflow-hidden">
                <div
                  className={`h-full rounded-full transition-all duration-300 ${
                    uncompletedRequiredCount === 0 && totalCount > 0 ? 'bg-emerald-600' : 'bg-blue-600'
                  }`}
                  style={{ width: `${percent}%` }}
                />
              </div>

              {readOnly && (
                <div className="rounded-xl bg-emerald-50 border border-emerald-200 px-3 py-2 text-[11px] font-semibold text-emerald-900 flex items-center gap-1.5">
                  <Lock size={12} className="text-emerald-700 shrink-0" />
                  <span>
                    Sprint chứa Milestone này đã khóa nghiệm thu — Checklist DoD đang ở chế độ chỉ xem, không thể thêm, xóa hay đổi trạng thái.
                  </span>
                </div>
              )}

              {uncompletedRequiredCount > 0 && (
                <p className="text-[11px] text-amber-700 flex items-center gap-1">
                  <AlertCircle size={12} className="shrink-0" />
                  <span>
                    Hệ thống áp dụng Quality Gate: Mốc tiến độ sẽ dừng ở 95% và tự động chốt Hoàn thành 100% ngay khi tất cả tiêu chí bắt buộc được nghiệm thu.
                  </span>
                </p>
              )}
            </div>

            {/* Body: Existing DoDs + AI Draft Panel + Manual Form */}
            <div className="flex-1 overflow-y-auto p-5 space-y-4">
              {/* Existing DoD Items */}
              {loading ? (
                <div className="py-10 text-center text-xs text-slate-400">Đang tải danh sách tiêu chí DoD...</div>
              ) : items.length === 0 && !hasDraftMode ? (
                <div className="py-9 text-center space-y-3 rounded-2xl border border-dashed border-slate-200 bg-slate-50/60 px-4">
                  <ListChecks size={36} className="mx-auto text-slate-300" />
                  <div className="space-y-1">
                    <p className="text-xs text-slate-700 font-bold">
                      Chưa có tiêu chí Definition of Done (DoD) nào cho mốc tiến độ này.
                    </p>
                    <p className="text-[11px] text-slate-500 max-w-md mx-auto">
                      Dùng <strong>AI đề xuất DoD</strong> để tự động tạo 3–5 tiêu chí bám sát tài liệu BRD/SRS, Tech Stack &amp; nội dung mốc (tối thiểu 3 DoD, có tiêu chí Bắt buộc), hoặc tự nhập thủ công.
                    </p>
                  </div>
                  {effectiveCanManage && (
                    <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
                      <button
                        type="button"
                        onClick={handleSuggestAiDod}
                        className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                      >
                        <Sparkles size={14} />
                        <span>AI đề xuất DoD theo ngữ cảnh</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => setIsAdding(true)}
                        className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-white text-blue-800 border border-blue-200 hover:bg-blue-50 text-xs font-bold transition cursor-pointer"
                      >
                        <Plus size={14} />
                        <span>Thêm thủ công</span>
                      </button>
                    </div>
                  )}
                </div>
              ) : items.length > 0 ? (
                <div className="space-y-2">
                  {items.map((item) => (
                    <div
                      key={item.id}
                      className={`p-3.5 rounded-xl border transition flex items-start justify-between gap-3 ${
                        item.isCompleted
                          ? 'bg-emerald-50/40 border-emerald-200/90 text-slate-800'
                          : 'bg-white border-slate-200 text-slate-800 hover:border-blue-200'
                      }`}
                    >
                      <div className="flex items-start gap-3 flex-1 min-w-0">
                        <button
                          type="button"
                          disabled={readOnly || togglingId === item.id}
                          onClick={() => handleToggle(item)}
                          className={`mt-0.5 text-slate-400 transition shrink-0 disabled:opacity-60 ${
                            readOnly ? 'cursor-not-allowed' : 'hover:text-blue-600 cursor-pointer'
                          }`}
                          title={
                            readOnly
                              ? 'Sprint đã khóa nghiệm thu — không thể thay đổi DoD'
                              : item.isCompleted
                                ? 'Bỏ đánh dấu hoàn thành'
                                : 'Đánh dấu đã hoàn thành'
                          }
                        >
                          {item.isCompleted ? (
                            <CheckSquare size={18} className="text-emerald-600" />
                          ) : (
                            <Square size={18} />
                          )}
                        </button>

                        <div className="space-y-1 min-w-0 flex-1">
                          <div className="flex items-center gap-2 flex-wrap">
                            <span
                              className={`text-xs font-bold ${
                                item.isCompleted ? 'line-through text-slate-500' : 'text-slate-900'
                              }`}
                            >
                              {item.title}
                            </span>

                            {item.isRequired ? (
                              <span className="text-[10px] font-extrabold px-1.5 py-0.5 rounded bg-rose-50 text-rose-700 border border-rose-200">
                                Bắt buộc
                              </span>
                            ) : (
                              <span className="text-[10px] font-semibold px-1.5 py-0.5 rounded bg-slate-100 text-slate-600 border border-slate-200">
                                Khuyến nghị
                              </span>
                            )}
                          </div>

                          {item.description && (
                            <p className="text-[11px] text-slate-500 leading-relaxed">{item.description}</p>
                          )}

                          {item.isCompleted && (
                            <div className="flex items-center gap-2 text-[10px] text-emerald-700 font-semibold tabular-nums pt-0.5">
                              <CheckCircle2 size={11} />
                              <span>
                                Nghiệm thu bởi {item.completedByName || 'Kỹ sư'} lúc {formatDateTimeVN(item.completedAt)}
                              </span>
                            </div>
                          )}
                        </div>
                      </div>

                      {effectiveCanManage && (
                        <div className="flex items-center gap-1 shrink-0">
                          <button
                            type="button"
                            onClick={() => openEditItem(item)}
                            className="p-1.5 text-slate-400 hover:text-blue-700 hover:bg-blue-50 rounded-lg transition cursor-pointer"
                            title="Sửa tiêu chí DoD"
                            aria-label={`Sửa tiêu chí ${item.title}`}
                          >
                            <Pencil size={13} />
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              setDeleteAckChecked(false);
                              setDeleteItemTarget(item);
                            }}
                            className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg transition cursor-pointer"
                            title="Xóa tiêu chí DoD"
                            aria-label={`Xóa tiêu chí ${item.title}`}
                          >
                            <Trash2 size={13} />
                          </button>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              ) : null}

              {/* AI Loading State */}
              {loadingAiDod && (
                <div className="rounded-2xl border border-indigo-200 bg-indigo-50/50 py-10 px-5 flex flex-col items-center justify-center gap-2.5 text-center">
                  <Loader2 size={26} className="animate-spin text-indigo-600" />
                  <p className="text-xs font-extrabold text-[#0F2557]">
                    AI đang phân tích Tech Stack, tài liệu BRD/SRS &amp; phạm vi Milestone để lập Checklist DoD...
                  </p>
                  <p className="text-[11px] text-slate-500">
                    Đảm bảo tối thiểu 3 tiêu chí DoD và tối thiểu 1 tiêu chí Bắt buộc (Hard Gate).
                  </p>
                </div>
              )}

              {/* AI Draft Review & Edit Panel */}
              {!loadingAiDod && aiDraftMeta && (
                <form
                  onSubmit={handleSaveAiDrafts}
                  className="rounded-2xl border border-indigo-200 bg-indigo-50/35 p-4 space-y-3.5"
                >
                  <div className="flex flex-wrap items-start justify-between gap-2">
                    <div className="space-y-1 flex-1 min-w-0">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span
                          className={`inline-flex items-center gap-1 text-[11px] font-extrabold px-2.5 py-0.5 rounded-full border ${
                            aiDraftMeta.generatedByAi
                              ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                              : 'bg-amber-50 text-amber-800 border-amber-200'
                          }`}
                        >
                          <Sparkles size={11} />
                          {aiDraftMeta.generatedByAi ? 'Đề xuất từ AI Gemini' : 'Đề xuất theo quy tắc kỹ thuật'}
                        </span>
                        {aiDraftMeta.analyzedDocumentsCount > 0 && (
                          <span className="text-[11px] font-bold px-2 py-0.5 rounded-full bg-white text-indigo-800 border border-indigo-200 tabular-nums">
                            Đã đọc {aiDraftMeta.analyzedDocumentsCount} tài liệu (
                            {aiDraftMeta.analyzedDocumentsChars.toLocaleString('vi-VN')} ký tự)
                          </span>
                        )}
                      </div>
                      {aiDraftMeta.aiNote && (
                        <p className="text-xs text-slate-700 leading-relaxed">{aiDraftMeta.aiNote}</p>
                      )}
                    </div>
                    <button
                      type="button"
                      disabled={savingAiDod}
                      onClick={handleSuggestAiDod}
                      className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg bg-white hover:bg-indigo-50 text-indigo-800 border border-indigo-200 text-[11px] font-bold transition cursor-pointer shrink-0"
                    >
                      <RefreshCw size={12} />
                      <span>Đề xuất lại</span>
                    </button>
                  </div>

                  {/* Live Rule Check Pills */}
                  <div className="flex flex-wrap items-center gap-2 text-[11px] font-bold">
                    <span
                      className={`px-2.5 py-0.5 rounded-full border tabular-nums ${
                        projectedTotal >= 3
                          ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          : 'bg-rose-50 text-rose-700 border-rose-200'
                      }`}
                    >
                      Tổng DoD sau lưu: {projectedTotal} / ≥ 3 tiêu chí
                    </span>
                    <span
                      className={`px-2.5 py-0.5 rounded-full border tabular-nums ${
                        projectedRequired >= 1
                          ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          : 'bg-rose-50 text-rose-700 border-rose-200'
                      }`}
                    >
                      Tiêu chí Bắt buộc: {projectedRequired} / ≥ 1 tiêu chí
                    </span>
                  </div>

                  {aiError && (
                    <div className="rounded-xl bg-rose-50 border border-rose-200 px-3 py-2 text-xs font-semibold text-rose-800">
                      {aiError}
                    </div>
                  )}

                  <div className="space-y-2.5">
                    {aiDraftItems.map((draft, idx) => (
                      <div
                        key={idx}
                        className="rounded-xl border border-slate-200 bg-white p-3 space-y-2 shadow-2xs"
                      >
                        <div className="flex items-start gap-2">
                          <span className="mt-1.5 text-[11px] font-mono font-bold text-slate-400 shrink-0">
                            #{idx + 1}
                          </span>
                          <div className="flex-1 space-y-1.5 min-w-0">
                            <input
                              type="text"
                              required
                              value={draft.title}
                              onChange={(e) => updateDraftItem(idx, 'title', e.target.value)}
                              placeholder="Tên tiêu chí DoD đo lường được..."
                              className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs font-bold text-slate-900 focus:border-blue-500 outline-none"
                            />
                            <textarea
                              rows={2}
                              value={draft.description}
                              onChange={(e) => updateDraftItem(idx, 'description', e.target.value)}
                              placeholder="Bằng chứng kiểm chứng / cách nghiệm thu cụ thể..."
                              className="w-full px-2.5 py-1.5 rounded-lg border border-slate-200 text-[11px] text-slate-700 focus:border-blue-500 outline-none resize-none"
                            />
                            <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5">
                              <button
                                type="button"
                                onClick={() => updateDraftItem(idx, 'isRequired', !draft.isRequired)}
                                className={`inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border text-[11px] font-bold transition cursor-pointer ${
                                  draft.isRequired
                                    ? 'bg-rose-50 text-rose-700 border-rose-200 hover:bg-rose-100'
                                    : 'bg-slate-100 text-slate-600 border-slate-200 hover:bg-slate-200'
                                }`}
                                title="Bấm để chuyển giữa Bắt buộc (Hard Gate) và Khuyến nghị"
                              >
                                {draft.isRequired ? <ShieldAlert size={12} /> : <ShieldCheck size={12} />}
                                <span>{draft.isRequired ? 'Bắt buộc (Hard Gate)' : 'Khuyến nghị (Tùy chọn)'}</span>
                              </button>
                              {draft.rationale && (
                                <span className="text-[11px] text-slate-500 italic truncate max-w-md" title={draft.rationale}>
                                  {draft.rationale}
                                </span>
                              )}
                            </div>
                          </div>
                          <button
                            type="button"
                            onClick={() => removeDraftRow(idx)}
                            className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg transition cursor-pointer shrink-0"
                            title="Bỏ tiêu chí này"
                          >
                            <Trash2 size={14} />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-indigo-200/70">
                    <button
                      type="button"
                      onClick={addDraftRow}
                      className="inline-flex items-center gap-1 px-3 py-1.5 rounded-lg bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-200 text-xs font-bold transition cursor-pointer"
                    >
                      <Plus size={13} />
                      <span>Thêm dòng DoD</span>
                    </button>

                    <div className="flex items-center gap-2">
                      <button
                        type="button"
                        disabled={savingAiDod}
                        onClick={() => {
                          setAiDraftMeta(null);
                          setAiDraftItems([]);
                          setAiError('');
                        }}
                        className="px-3 py-1.5 rounded-lg border border-slate-300 bg-white hover:bg-slate-100 text-xs font-semibold text-slate-700 transition cursor-pointer"
                      >
                        Hủy bản nháp
                      </button>
                      <button
                        type="submit"
                        disabled={savingAiDod || !draftMeetsRules}
                        className="inline-flex items-center gap-1.5 px-4 py-1.5 rounded-lg bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-xs transition cursor-pointer disabled:opacity-50"
                      >
                        {savingAiDod ? <Loader2 size={13} className="animate-spin" /> : <CheckCircle2 size={13} />}
                        <span>{savingAiDod ? 'Đang lưu...' : `Lưu ${validDraftCount} tiêu chí DoD`}</span>
                      </button>
                    </div>
                  </div>
                </form>
              )}

              {/* Manual Add Item Form */}
              <AnimatePresence>
                {isAdding && (
                  <motion.form
                    initial={{ opacity: 0, height: 0 }}
                    animate={{ opacity: 1, height: 'auto' }}
                    exit={{ opacity: 0, height: 0 }}
                    onSubmit={handleAddItem}
                    className="p-4 bg-blue-50/50 border border-blue-200 rounded-xl space-y-3"
                  >
                    <div className="flex items-center justify-between">
                      <h4 className="text-xs font-bold text-blue-950 flex items-center gap-1.5">
                        <Plus size={13} className="text-blue-600" />
                        <span>Thêm Tiêu chí DoD Nghiệm thu mới</span>
                      </h4>
                      <button
                        type="button"
                        onClick={() => setIsAdding(false)}
                        className="text-slate-400 hover:text-slate-600 text-xs cursor-pointer"
                      >
                        Hủy
                      </button>
                    </div>

                    <div className="space-y-2">
                      <input
                        type="text"
                        required
                        value={newTitle}
                        onChange={(e) => setNewTitle(e.target.value)}
                        placeholder="VD: SonarQube Clean Code 0 blocker, Test Coverage >= 80%..."
                        className="w-full px-3 py-2 text-xs bg-white border border-slate-200 rounded-lg outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15"
                      />
                      <textarea
                        rows={2}
                        value={newDesc}
                        onChange={(e) => setNewDesc(e.target.value)}
                        placeholder="Mô tả chi tiết bằng chứng hoặc cách kiểm tra nghiệm thu (tùy chọn)..."
                        className="w-full px-3 py-2 text-xs bg-white border border-slate-200 rounded-lg outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15 resize-none"
                      />
                      <label className="flex items-center gap-2 cursor-pointer pt-0.5">
                        <input
                          type="checkbox"
                          checked={newIsRequired}
                          onChange={(e) => setNewIsRequired(e.target.checked)}
                          className="rounded border-slate-300 text-blue-600 focus:ring-blue-500 h-3.5 w-3.5"
                        />
                        <span className="text-xs font-semibold text-slate-700">
                          Bắt buộc phải đạt mới được nghiệm thu hoàn thành 100% mốc
                        </span>
                      </label>
                    </div>

                    <div className="flex justify-end gap-2 pt-1">
                      <button
                        type="button"
                        onClick={() => setIsAdding(false)}
                        className="px-3 py-1.5 rounded-lg border border-slate-200 text-xs font-semibold text-slate-600 hover:bg-slate-100 transition cursor-pointer"
                      >
                        Đóng
                      </button>
                      <button
                        type="submit"
                        disabled={submitting}
                        className="px-3.5 py-1.5 rounded-lg bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold transition cursor-pointer disabled:opacity-50"
                      >
                        {submitting ? 'Đang lưu...' : 'Thêm tiêu chí'}
                      </button>
                    </div>
                  </motion.form>
                )}
              </AnimatePresence>
            </div>

            {/* Footer */}
            <div className="px-6 py-3.5 bg-slate-50 border-t border-slate-200 flex flex-wrap items-center justify-between gap-2 shrink-0">
              {effectiveCanManage ? (
                <div className="flex flex-wrap items-center gap-2">
                  {!hasDraftMode && (
                    <button
                      type="button"
                      disabled={loadingAiDod}
                      onClick={handleSuggestAiDod}
                      className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-2xs transition cursor-pointer disabled:opacity-50"
                    >
                      <Sparkles size={14} />
                      <span>AI đề xuất DoD</span>
                    </button>
                  )}
                  {!isAdding && (
                    <button
                      type="button"
                      onClick={() => setIsAdding(true)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-blue-50 text-blue-800 border border-blue-200 hover:bg-blue-100 text-xs font-bold transition cursor-pointer"
                    >
                      <Plus size={14} />
                      <span>Thêm tiêu chí DoD</span>
                    </button>
                  )}
                </div>
              ) : (
                <div />
              )}

              <button
                type="button"
                disabled={savingAiDod || submitting}
                onClick={onClose}
                className="px-4 py-2 rounded-xl bg-slate-200 hover:bg-slate-300 text-slate-800 text-xs font-bold transition cursor-pointer"
              >
                Đóng cửa sổ
              </button>
            </div>
          </motion.div>
        </div>,
        document.body
      )}

      {/* Edit DoD Item Modal (kèm cảnh báo ảnh hưởng Quality Gate & Tiến độ) */}
      {editingItem &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10010] flex items-center justify-center p-4 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
          >
            <motion.div
              role="dialog"
              aria-modal="true"
              initial={{ opacity: 0, scale: 0.96, y: 8 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden my-auto"
            >
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between gap-2">
                <div className="min-w-0">
                  <h3 className="text-sm font-extrabold text-slate-900 flex items-center gap-1.5">
                    <Pencil size={15} className="text-[#0F2557]" />
                    <span>Chỉnh sửa tiêu chí DoD</span>
                  </h3>
                  <p className="text-[11px] text-slate-500 truncate">Mốc: {milestone.title}</p>
                </div>
                <button
                  type="button"
                  disabled={savingEdit}
                  onClick={() => setEditingItem(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>

              <form onSubmit={handleSaveEditItem} className="p-5 space-y-3.5 text-xs">
                <ImpactWarningBox
                  tone="amber"
                  title="Cảnh báo ảnh hưởng dữ liệu khi sửa tiêu chí DoD"
                  items={editImpactItems}
                />

                <div>
                  <label className="block font-bold text-slate-700 mb-1">Tên tiêu chí nghiệm thu *</label>
                  <input
                    required
                    maxLength={255}
                    value={editForm.title}
                    onChange={(e) => setEditForm((p) => ({ ...p, title: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 font-semibold focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15 outline-none"
                    placeholder="VD: Đạt độ phủ Unit Test ≥ 80%..."
                  />
                </div>

                <div>
                  <label className="block font-bold text-slate-700 mb-1">Mô tả hướng dẫn kiểm tra</label>
                  <textarea
                    rows={3}
                    value={editForm.description}
                    onChange={(e) => setEditForm((p) => ({ ...p, description: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15 outline-none"
                    placeholder="Mô tả chi tiết cách kiểm tra, công cụ đo lường hoặc bằng chứng đạt..."
                  />
                </div>

                <label className="flex items-start gap-2.5 p-3 rounded-xl bg-slate-50 border border-slate-200 cursor-pointer select-none">
                  <input
                    type="checkbox"
                    checked={editForm.isRequired}
                    onChange={(e) => setEditForm((p) => ({ ...p, isRequired: e.target.checked }))}
                    className="mt-0.5 h-4 w-4 rounded border-slate-300 text-blue-600 focus:ring-blue-500 cursor-pointer"
                  />
                  <span className="text-[11.5px] font-semibold text-slate-800 leading-snug">
                    Bắt buộc phải đạt (Hard Gate) mới được nghiệm thu hoàn thành 100% mốc tiến độ
                  </span>
                </label>

                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    disabled={savingEdit}
                    onClick={() => setEditingItem(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 hover:bg-slate-50 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={savingEdit}
                    className="px-4 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white font-bold cursor-pointer disabled:opacity-50"
                  >
                    {savingEdit ? 'Đang lưu...' : 'Lưu thay đổi DoD'}
                  </button>
                </div>
              </form>
            </motion.div>
          </div>,
          document.body
        )}

      {/* Delete DoD Item Confirmation Modal (kèm cảnh báo ảnh hưởng Quality Gate & Tiến độ) */}
      {deleteItemTarget && deleteImpactAnalysis &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10010] flex items-center justify-center p-4 bg-slate-900/65 backdrop-blur-xs overflow-y-auto animate-in fade-in"
          >
            <motion.div
              role="dialog"
              aria-modal="true"
              initial={{ opacity: 0, scale: 0.96, y: 8 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-rose-200 overflow-hidden my-auto"
            >
              <div className="px-5 py-4 bg-rose-50 border-b border-rose-200 flex items-center justify-between gap-2">
                <div className="min-w-0">
                  <h3 className="text-sm font-extrabold text-rose-900 flex items-center gap-1.5">
                    <Trash2 size={15} className="text-rose-600 shrink-0" />
                    <span>Xác nhận xóa tiêu chí DoD</span>
                  </h3>
                  <p className="text-[11px] text-rose-700 font-semibold truncate mt-0.5">
                    {deleteItemTarget.title}
                  </p>
                </div>
                <button
                  type="button"
                  disabled={deletingItem}
                  onClick={() => {
                    setDeleteItemTarget(null);
                    setDeleteAckChecked(false);
                  }}
                  className="p-1.5 text-rose-400 hover:text-rose-700 rounded-lg hover:bg-rose-100 cursor-pointer"
                  aria-label="Đóng"
                >
                  <X size={17} />
                </button>
              </div>

              <div className="p-5 space-y-4 text-xs">
                <ImpactWarningBox
                  tone="rose"
                  title="Cảnh báo ảnh hưởng dữ liệu liên quan (không thể hoàn tác)"
                  items={deleteImpactAnalysis.items}
                />

                {deleteImpactAnalysis.requireAck && (
                  <label className="flex items-start gap-2.5 p-3 rounded-xl bg-slate-50 border border-slate-200 cursor-pointer select-none">
                    <input
                      type="checkbox"
                      checked={deleteAckChecked}
                      onChange={(e) => setDeleteAckChecked(e.target.checked)}
                      className="mt-0.5 h-4 w-4 rounded border-slate-300 text-rose-600 focus:ring-rose-500 cursor-pointer"
                    />
                    <span className="text-[11.5px] font-semibold text-slate-800 leading-snug">
                      Tôi đã đọc kỹ các ảnh hưởng dữ liệu nêu trên và xác nhận vẫn muốn xóa tiêu chí DoD này.
                    </span>
                  </label>
                )}

                <div className="flex items-center justify-end gap-2.5 pt-2 border-t border-slate-100">
                  <button
                    type="button"
                    disabled={deletingItem}
                    onClick={() => {
                      setDeleteItemTarget(null);
                      setDeleteAckChecked(false);
                    }}
                    className="px-4 py-2 text-xs font-bold text-slate-700 border border-slate-300 hover:bg-slate-50 rounded-xl transition cursor-pointer"
                  >
                    Hủy bỏ
                  </button>
                  <button
                    type="button"
                    disabled={deletingItem || (deleteImpactAnalysis.requireAck && !deleteAckChecked)}
                    onClick={handleConfirmDeleteItem}
                    className="inline-flex items-center gap-1.5 px-4 py-2 text-xs font-bold text-white bg-rose-600 hover:bg-rose-700 rounded-xl shadow-xs transition cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
                  >
                    <Trash2 size={13} />
                    <span>{deletingItem ? 'Đang xóa...' : 'Xác nhận xóa DoD'}</span>
                  </button>
                </div>
              </div>
            </motion.div>
          </div>,
          document.body
        )}
    </>
  );
}
