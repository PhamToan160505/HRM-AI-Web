import React, { useCallback, useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  FileText,
  ExternalLink,
  Plus,
  Sparkles,
  Calculator,
  Loader2,
  X,
  Lock,
  GitPullRequest,
  Trash2,
  Download,
  Upload,
  CheckCircle2,
  CalendarClock,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import useRealtimeSync from '../../../hooks/useRealtimeSync';
import { formatCurrencyVND, formatDateVN } from '../techHelpers';

const formatFileSizeCompact = (bytes) => {
  const n = Number(bytes || 0);
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(2)} MB`;
};

const parseIsoDate = (iso) => {
  if (!iso || typeof iso !== 'string') return null;
  const parts = iso.split('-').map(Number);
  if (parts.length !== 3 || parts.some((n) => Number.isNaN(n))) return null;
  return new Date(Date.UTC(parts[0], parts[1] - 1, parts[2]));
};

const formatIsoDate = (date) => {
  if (!date || Number.isNaN(date.getTime())) return '';
  const y = date.getUTCFullYear();
  const m = String(date.getUTCMonth() + 1).padStart(2, '0');
  const d = String(date.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
};

const diffIsoDays = (fromIso, toIso) => {
  const a = parseIsoDate(fromIso);
  const b = parseIsoDate(toIso);
  if (!a || !b) return 0;
  return Math.round((b.getTime() - a.getTime()) / 86400000);
};

const shiftIsoDate = (iso, deltaDays) => {
  const d = parseIsoDate(iso);
  if (!d || !deltaDays) return iso || '';
  d.setUTCDate(d.getUTCDate() + deltaDays);
  return formatIsoDate(d);
};

const clampIsoDate = (iso, minIso, maxIso) => {
  if (!iso) return maxIso || minIso || '';
  if (minIso && iso < minIso) return minIso;
  if (maxIso && iso > maxIso) return maxIso;
  return iso;
};

const CR_STATUS_META = {
  PENDING_TECH_ESTIMATE: { label: 'Chờ Công nghệ thẩm định', badge: 'bg-amber-50 text-amber-800 border-amber-300' },
  TECH_ESTIMATED: { label: 'Đã thẩm định · Chờ KD báo giá', badge: 'bg-sky-50 text-sky-800 border-sky-200' },
  PRICING_QUOTED: { label: 'KD đã gửi báo giá phụ lục', badge: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  CLIENT_APPROVED: { label: 'Khách đã duyệt · Chờ tạo Sprint', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  READY_FOR_SPRINT: { label: 'Sẵn sàng mở Sprint CR nối tiếp', badge: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  SCHEDULED_IN_SPRINT: { label: 'Đã đưa vào Sprint CR', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  CLIENT_REJECTED: { label: 'Khách từ chối', badge: 'bg-rose-50 text-rose-800 border-rose-200' },
  CANCELLED: { label: 'Đã hủy', badge: 'bg-slate-100 text-slate-600 border-slate-200' },
};

/**
 * Module S4 + S5 (Tech Project Detail): Thẻ Hồ sơ Thương mại Hợp đồng & Quản lý Change Request (CR).
 * Chỉ hiển thị khi dự án có liên kết Hợp đồng Kinh doanh (salesContractId != null).
 * Tôn trọng phân quyền bảo mật B-10: chỉ CEO / GĐ Công nghệ / Tài chính thấy giá trị hợp đồng.
 */
export default function ProjectSalesCommercialCard({
  projectId,
  canManageAgile = false,
  openCrSprints = [],
  onCrUpdated,
  refreshKey = 0,
}) {
  const toast = useToast();
  const [ctx, setCtx] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  // Modal: Tech tạo CR báo phát sinh phạm vi
  const [isNewCrOpen, setIsNewCrOpen] = useState(false);
  const [techCrDocFile, setTechCrDocFile] = useState(null);
  const [newCrForm, setNewCrForm] = useState({
    title: '',
    description: '',
    reasonCategory: 'NEW_FEATURE',
    extraEffortDays: 5,
    scheduleImpactDays: 7,
    techAssessmentNote: '',
  });

  // Modal: Tech thẩm định ngày công cho CR từ Kinh doanh
  const [estimateTarget, setEstimateTarget] = useState(null);
  const [estForm, setEstForm] = useState({ extraEffortDays: 5, scheduleImpactDays: 7, techAssessmentNote: '' });

  // Modal: Tech tạo Sprint CR nối tiếp (AI #1) hoặc gộp vào Sprint CR đang mở
  const [crSprintTarget, setCrSprintTarget] = useState(null);
  const [planningCrAi, setPlanningCrAi] = useState(false);
  const [mergeIntoSprintId, setMergeIntoSprintId] = useState('');
  const [insertImmediatelyAndShift, setInsertImmediatelyAndShift] = useState(false);
  const [crSchedulePlan, setCrSchedulePlan] = useState(null);
  const [crSprintForm, setCrSprintForm] = useState({
    name: '',
    goal: '',
    durationWeeks: 2,
    startDate: '',
    endDate: '',
    plannedEffortDays: 5,
    aiGenerated: false,
    aiNote: '',
    crDocFileName: '',
    analyzedDocumentsCount: 0,
    analyzedDocumentsChars: 0,
    milestones: [],
  });

  const loadCtx = useCallback(async (silent = false) => {
    if (!projectId) return;
    try {
      if (!silent) setLoading(true);
      const res = await api.get(`/api/tech-sales/projects/${projectId}/commercial-context`);
      setCtx(res.data?.data || null);
    } catch {
      if (!silent) setCtx(null);
    } finally {
      if (!silent) setLoading(false);
    }
  }, [projectId]);

  useEffect(() => {
    loadCtx();
  }, [loadCtx, refreshKey]);

  useRealtimeSync(() => loadCtx(true), {
    events: ['hrm:tech-sync', 'hrm:sales-sync', 'hrm:notification'],
    paused: Boolean(isNewCrOpen || estimateTarget || crSprintTarget) || busy,
  });

  if (loading || !ctx) return null;

  const handleDownloadCrDoc = async (cr) => {
    try {
      const res = await api.get(`/api/tech-sales/change-requests/${cr.id}/document/download`, {
        responseType: 'blob',
      });
      const blobUrl = window.URL.createObjectURL(new Blob([res.data]));
      const a = document.createElement('a');
      a.href = blobUrl;
      a.download = cr.reqDocFileName || `${cr.crCode}-mo-ta-chi-tiet.docx`;
      document.body.appendChild(a);
      a.click();
      a.remove();
      window.URL.revokeObjectURL(blobUrl);
    } catch (err) {
      toast?.show('Không thể tải tài liệu', err.response?.data?.message || 'Đã có lỗi khi tải tệp mô tả CR.', 'error');
    }
  };

  const handleCreateTechCr = async (e) => {
    e.preventDefault();
    if (!techCrDocFile && !newCrForm.description.trim()) {
      toast?.show('Thiếu mô tả', 'Vui lòng tải lên tài liệu mô tả chi tiết CR hoặc nhập mô tả phạm vi phát sinh.', 'error');
      return;
    }
    try {
      setBusy(true);
      if (techCrDocFile) {
        const fd = new FormData();
        fd.append('projectId', String(projectId));
        fd.append('title', newCrForm.title.trim());
        if (newCrForm.description.trim()) fd.append('description', newCrForm.description.trim());
        fd.append('reasonCategory', newCrForm.reasonCategory);
        fd.append('extraEffortDays', String(Number(newCrForm.extraEffortDays)));
        fd.append('scheduleImpactDays', String(Number(newCrForm.scheduleImpactDays) || 0));
        if (newCrForm.techAssessmentNote.trim()) fd.append('techAssessmentNote', newCrForm.techAssessmentNote.trim());
        fd.append('file', techCrDocFile);
        await api.post('/api/tech-sales/change-requests/with-document', fd, {
          headers: { 'Content-Type': 'multipart/form-data' },
        });
      } else {
        await api.post('/api/tech-sales/change-requests', {
          projectId,
          title: newCrForm.title.trim(),
          description: newCrForm.description.trim(),
          reasonCategory: newCrForm.reasonCategory,
          extraEffortDays: Number(newCrForm.extraEffortDays),
          scheduleImpactDays: Number(newCrForm.scheduleImpactDays) || 0,
          techAssessmentNote: newCrForm.techAssessmentNote.trim() || null,
        });
      }
      toast?.show('Đã gửi Change Request', 'Yêu cầu phát sinh phạm vi đã được gửi sang Phòng Kinh doanh báo giá phụ lục.', 'success');
      setIsNewCrOpen(false);
      setTechCrDocFile(null);
      await loadCtx(true);
      onCrUpdated?.();
    } catch (err) {
      toast?.show('Lỗi tạo CR', err.response?.data?.message || 'Không thể gửi Change Request', 'error');
    } finally {
      setBusy(false);
    }
  };

  const handleSubmitTechEstimate = async (e) => {
    e.preventDefault();
    if (!estimateTarget) return;
    try {
      setBusy(true);
      await api.put(`/api/tech-sales/change-requests/${estimateTarget.id}/tech-estimate`, {
        extraEffortDays: Number(estForm.extraEffortDays),
        scheduleImpactDays: Number(estForm.scheduleImpactDays) || 0,
        techAssessmentNote: estForm.techAssessmentNote.trim() || null,
      });
      toast?.show('Đã gửi thẩm định CR', 'Phòng Kinh doanh đã nhận được ước lượng ngày công để báo giá phụ lục cho khách.', 'success');
      setEstimateTarget(null);
      await loadCtx(true);
      onCrUpdated?.();
    } catch (err) {
      toast?.show('Lỗi thẩm định', err.response?.data?.message || 'Không thể lưu thẩm định CR', 'error');
    } finally {
      setBusy(false);
    }
  };

  const openCreateCrSprintModal = async (cr) => {
    setCrSprintTarget(cr);
    setMergeIntoSprintId('');
    setInsertImmediatelyAndShift(false);
    setCrSchedulePlan(null);
    setPlanningCrAi(true);
    try {
      const res = await api.post(`/api/tech-sales/change-requests/${cr.id}/ai-plan-sprint`, null, {
        params: { durationWeeks: 2 },
      });
      const draft = res.data?.data;
      const appendStart = draft?.startDate || new Date().toISOString().slice(0, 10);
      const appendEnd = draft?.endDate || '';
      setCrSchedulePlan({
        appendSprintNumber: draft?.sprintNumber ?? null,
        appendStartDate: appendStart,
        appendEndDate: appendEnd,
        insertSprintNumber: draft?.insertSprintNumber ?? null,
        insertStartDate: draft?.insertStartDate || appendStart,
        insertEndDate: draft?.insertEndDate || appendEnd,
        insertAfterSprintCode: draft?.insertAfterSprintCode || '',
        firstShiftableStartDate: draft?.firstShiftableStartDate || '',
        shiftableSprintsCount: Number(draft?.shiftableSprintsCount || 0),
        shiftableSprintCodes: Array.isArray(draft?.shiftableSprintCodes) ? draft.shiftableSprintCodes : [],
      });
      setCrSprintForm({
        name: draft?.name || `Sprint (${cr.crCode}): ${cr.title}`,
        goal: draft?.goal || `Triển khai & bàn giao ${cr.crCode}`,
        durationWeeks: draft?.durationWeeks || 2,
        startDate: appendStart,
        endDate: appendEnd,
        plannedEffortDays: draft?.plannedEffortDays ?? cr.extraEffortDays ?? 5,
        aiGenerated: Boolean(draft?.generatedByAi ?? true),
        aiNote: draft?.aiNote || '',
        crDocFileName: draft?.crDocFileName || cr.reqDocFileName || '',
        analyzedDocumentsCount: draft?.analyzedDocumentsCount || 0,
        analyzedDocumentsChars: draft?.analyzedDocumentsChars || 0,
        milestones: (draft?.milestones || []).map((m) => ({
          title: m.title || '',
          description: m.description || '',
          dueDate: m.dueDate || appendEnd || '',
          weightPercent: m.weightPercent ?? 50,
        })),
      });
    } catch {
      const today = new Date().toISOString().slice(0, 10);
      setCrSchedulePlan(null);
      setCrSprintForm({
        name: `Sprint (${cr.crCode}): ${cr.title}`,
        goal: `Triển khai & nghiệm thu ${cr.crCode}`,
        durationWeeks: 2,
        startDate: today,
        endDate: '',
        plannedEffortDays: cr.extraEffortDays ?? 5,
        aiGenerated: false,
        milestones: [
          { title: `Triển khai hạng mục ${cr.crCode}`, description: cr.description, dueDate: '', weightPercent: 60 },
          { title: `Kiểm thử & Bàn giao ${cr.crCode}`, description: '', dueDate: '', weightPercent: 40 },
        ],
      });
    } finally {
      setPlanningCrAi(false);
    }
  };

  const handleToggleInsertImmediately = (checked) => {
    setInsertImmediatelyAndShift(checked);
    if (!crSchedulePlan) return;
    const targetStart = checked ? crSchedulePlan.insertStartDate : crSchedulePlan.appendStartDate;
    const targetEnd = checked ? crSchedulePlan.insertEndDate : crSchedulePlan.appendEndDate;
    if (!targetStart || !targetEnd) return;

    setCrSprintForm((prev) => {
      const deltaDays = diffIsoDays(prev.startDate, targetStart);
      let nextName = prev.name || '';
      if (checked && /^Sprint\s+\d+\s*/i.test(nextName)) {
        nextName = nextName.replace(/^Sprint\s+\d+\s*/i, 'Sprint phát sinh ');
      } else if (!checked && /^Sprint\s+phát\s+sinh\s*/i.test(nextName) && crSchedulePlan.appendSprintNumber) {
        nextName = nextName.replace(/^Sprint\s+phát\s+sinh\s*/i, `Sprint ${crSchedulePlan.appendSprintNumber} `);
      }
      return {
        ...prev,
        name: nextName,
        startDate: targetStart,
        endDate: targetEnd,
        milestones: (prev.milestones || []).map((m) => ({
          ...m,
          dueDate: clampIsoDate(shiftIsoDate(m.dueDate || prev.endDate, deltaDays), targetStart, targetEnd),
        })),
      };
    });
  };

  const handleConfirmCreateCrSprint = async (e) => {
    e.preventDefault();
    if (!crSprintTarget) return;
    const sumW = crSprintForm.milestones.reduce((s, m) => s + (Number(m.weightPercent) || 0), 0);
    if (!mergeIntoSprintId && sumW > 100) {
      toast?.show('Vượt 100% trọng số', `Tổng trọng số Milestone trong Sprint CR là ${sumW}% (> 100%).`, 'error');
      return;
    }
    const willInsertAndShift = Boolean(!mergeIntoSprintId && insertImmediatelyAndShift && (crSchedulePlan?.shiftableSprintsCount || 0) > 0);
    try {
      setBusy(true);
      await api.post(`/api/tech-sales/change-requests/${crSprintTarget.id}/create-sprint`, {
        mergeIntoSprintId: mergeIntoSprintId ? Number(mergeIntoSprintId) : null,
        insertImmediatelyAndShift: willInsertAndShift,
        name: crSprintForm.name.trim(),
        goal: crSprintForm.goal.trim(),
        durationWeeks: Number(crSprintForm.durationWeeks) || 2,
        startDate: crSprintForm.startDate || null,
        endDate: crSprintForm.endDate || null,
        plannedEffortDays: Number(crSprintForm.plannedEffortDays) || 5,
        aiGenerated: crSprintForm.aiGenerated,
        milestones: crSprintForm.milestones
          .filter((m) => m.title && m.title.trim())
          .map((m) => ({
            title: m.title.trim(),
            description: m.description?.trim() || '',
            dueDate: m.dueDate || crSprintForm.endDate || null,
            weightPercent: Number(m.weightPercent) || 0,
          })),
      });
      toast?.show(
        willInsertAndShift ? 'Đã chèn Sprint CR & tự lùi lịch lộ trình' : 'Đã khởi tạo Sprint CR nối tiếp',
        willInsertAndShift
          ? `Sprint phát sinh cho ${crSprintTarget.crCode} đã được chèn vào vị trí #${crSchedulePlan.insertSprintNumber} và tự dời lịch cho ${(crSchedulePlan.shiftableSprintCodes || []).join(', ')}.`
          : `Sprint phát sinh cho ${crSprintTarget.crCode} đã sẵn sàng trên bảng Agile để Tech Lead dùng AI chia Task.`,
        'success'
      );
      setCrSprintTarget(null);
      await loadCtx(true);
      onCrUpdated?.();
    } catch (err) {
      toast?.show('Lỗi tạo Sprint CR', err.response?.data?.message || 'Không thể khởi tạo Sprint CR', 'error');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="bg-white rounded-2xl border border-blue-200/90 shadow-xs p-6 space-y-4">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-blue-50 text-[#0F2557] border border-blue-200">
            <FileText size={12} className="text-blue-600" />
            <span>Liên kết Phòng Kinh doanh ↔ Phòng Công nghệ</span>
          </div>
          <h3 className="text-base font-extrabold text-slate-900 mt-1">
            Hồ sơ Hợp đồng {ctx.contractNumber} — {ctx.customerName}
          </h3>
          <p className="text-xs text-slate-500">
            Phụ trách Kinh doanh: <strong className="text-slate-700">{ctx.salesOwnerName || '—'}</strong>
            {ctx.salesOwnerEmail ? ` (${ctx.salesOwnerEmail})` : ''} · Ký ngày {formatDateVN(ctx.signedDate)} · Hạn HĐ:{' '}
            {formatDateVN(ctx.contractEndDate)}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {ctx.contractFileUrl && (
            <a
              href={ctx.contractFileUrl}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-slate-50 hover:bg-slate-100 border border-slate-200 text-xs font-bold text-blue-700"
            >
              <span>Bản ký Hợp đồng</span>
              <ExternalLink size={12} />
            </a>
          )}
          {canManageAgile && (
            <button
              type="button"
              onClick={() => {
                setNewCrForm({
                  title: '',
                  description: '',
                  reasonCategory: 'NEW_FEATURE',
                  extraEffortDays: 5,
                  scheduleImpactDays: 7,
                  techAssessmentNote: '',
                });
                setIsNewCrOpen(true);
              }}
              className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold cursor-pointer"
            >
              <Plus size={14} />
              <span>Báo phát sinh (Change Request)</span>
            </button>
          )}
        </div>
      </div>

      {/* Metrics Strip */}
      <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs tabular-nums">
        <div className="p-3.5 rounded-xl bg-slate-50 border border-slate-200">
          <span className="text-[11px] text-slate-500 block">Giá trị Thương mại (HĐ + CR duyệt)</span>
          {ctx.contractValueVisible ? (
            <>
              <p className="text-base font-extrabold text-[#0F2557] mt-0.5">
                {formatCurrencyVND(ctx.totalContractValue)}
              </p>
              {Number(ctx.approvedCrExtraFeeVnd || 0) > 0 && (
                <span className="text-[10px] text-emerald-700 font-semibold">
                  Gốc {formatCurrencyVND(ctx.originalContractValue)} + CR {formatCurrencyVND(ctx.approvedCrExtraFeeVnd)}
                </span>
              )}
            </>
          ) : (
            <p className="text-xs font-semibold text-slate-500 mt-1 flex items-center gap-1">
              <Lock size={12} />
              <span>Bảo mật theo chính sách B-10</span>
            </p>
          )}
        </div>

        <div className="p-3.5 rounded-xl bg-slate-50 border border-slate-200">
          <span className="text-[11px] text-slate-500 block">Ngày công đã dùng / Dự toán (gồm CR)</span>
          <p className="text-base font-extrabold text-slate-900 mt-0.5">
            {ctx.approvedManDays} / {ctx.estimatedEffortDays ?? '—'} ngày công
          </p>
        </div>

        <div className="p-3.5 rounded-xl bg-slate-50 border border-slate-200">
          <span className="text-[11px] text-slate-500 block">Yêu cầu Thay đổi Phạm vi (CR)</span>
          <p className="text-base font-extrabold text-blue-800 mt-0.5">
            {(ctx.changeRequests || []).length} phiếu CR
          </p>
        </div>
      </div>

      {/* Change Requests List */}
      {(ctx.changeRequests || []).length > 0 && (
        <div className="space-y-2.5 pt-2 border-t border-slate-100">
          <h4 className="text-xs font-extrabold text-slate-800 flex items-center gap-1.5">
            <GitPullRequest size={14} className="text-blue-600" />
            <span>Danh sách Change Request (Phát sinh ngoài hợp đồng gốc)</span>
          </h4>
          <div className="space-y-2">
            {ctx.changeRequests.map((cr) => {
              const st = CR_STATUS_META[cr.status] || CR_STATUS_META.PENDING_TECH_ESTIMATE;
              return (
                <div
                  key={cr.id}
                  className="rounded-xl border border-slate-200 p-3.5 bg-slate-50/50 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs"
                >
                  <div className="space-y-1 min-w-0 flex-1">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="font-mono text-[11px] font-bold px-2 py-0.5 rounded bg-[#0F2557] text-white">
                        {cr.crCode}
                      </span>
                      <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${st.badge}`}>
                        {st.label}
                      </span>
                      <span className="text-[11px] text-slate-500">
                        Nguồn: {cr.originDept === 'TECH' ? 'Phòng Công nghệ' : 'Phòng Kinh doanh'}
                      </span>
                      {cr.targetSprintCode && (
                        <span className="text-[10px] font-bold px-2 py-0.5 rounded bg-blue-100 text-blue-900">
                          Đã gắn: {cr.targetSprintCode}
                        </span>
                      )}
                    </div>
                    <p className="font-bold text-slate-900">{cr.title}</p>
                    {cr.hasReqDoc && (
                      <div className="flex flex-wrap items-center gap-2 pt-0.5">
                        <button
                          type="button"
                          onClick={() => handleDownloadCrDoc(cr)}
                          className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 border border-blue-200 text-[11px] font-bold text-blue-800 cursor-pointer"
                        >
                          <FileText size={12} className="text-blue-600 shrink-0" />
                          <span className="truncate max-w-[240px]">{cr.reqDocFileName}</span>
                          <Download size={11} className="shrink-0" />
                        </button>
                        <span className="text-[10px] text-slate-500 tabular-nums">
                          {formatFileSizeCompact(cr.reqDocFileSize)}
                          {cr.reqDocCharCount > 0
                            ? ` · Đã trích xuất ${Number(cr.reqDocCharCount).toLocaleString('vi-VN')} ký tự cho AI`
                            : ''}
                        </span>
                      </div>
                    )}
                    <p className="text-[11px] text-slate-600 line-clamp-2">{cr.description}</p>
                    <p className="text-[11px] text-slate-500 tabular-nums">
                      {cr.extraEffortDays ? `Thẩm định: +${cr.extraEffortDays} ngày công` : 'Chưa thẩm định ngày công'}
                      {cr.scheduleImpactDays ? ` · Ảnh hưởng lịch: +${cr.scheduleImpactDays} ngày` : ''}
                      {cr.feeVisible && cr.estimatedExtraFeeVnd != null
                        ? ` · Phụ lục: ${formatCurrencyVND(cr.estimatedExtraFeeVnd)}`
                        : ''}
                    </p>
                  </div>

                  {canManageAgile && (
                    <div className="flex items-center gap-2 shrink-0 flex-wrap">
                      {cr.status === 'PENDING_TECH_ESTIMATE' && (
                        <button
                          type="button"
                          onClick={() => {
                            setEstimateTarget(cr);
                            setEstForm({ extraEffortDays: 5, scheduleImpactDays: 7, techAssessmentNote: '' });
                          }}
                          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-amber-600 hover:bg-amber-700 text-white text-xs font-bold cursor-pointer"
                        >
                          <Calculator size={13} />
                          <span>Thẩm định ngày công</span>
                        </button>
                      )}
                      {(cr.status === 'READY_FOR_SPRINT' || cr.status === 'CLIENT_APPROVED') && (
                        <button
                          type="button"
                          onClick={() => openCreateCrSprintModal(cr)}
                          className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer"
                        >
                          <Sparkles size={13} />
                          <span>Tạo Sprint CR nối tiếp (AI)</span>
                        </button>
                      )}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </div>
      )}

      {/* Modal 1: Tech báo phát sinh phạm vi (CR) */}
      {isNewCrOpen &&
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
                <h3 className="text-sm font-extrabold text-slate-900">Báo phát sinh ngoài phạm vi (Change Request)</h3>
                <button type="button" onClick={() => setIsNewCrOpen(false)} className="p-1 text-slate-400 hover:text-slate-700 cursor-pointer">
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleCreateTechCr} className="p-5 space-y-3 text-xs">
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Tiêu đề yêu cầu phát sinh *</label>
                  <input
                    required
                    value={newCrForm.title}
                    onChange={(e) => setNewCrForm((p) => ({ ...p, title: e.target.value }))}
                    placeholder="VD: Bổ sung tính năng xuất báo cáo đa chi nhánh..."
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">
                    Tài liệu mô tả chi tiết phạm vi phát sinh (.docx, .pdf, .txt, .md — khuyến nghị)
                  </label>
                  {techCrDocFile ? (
                    <div className="flex items-center justify-between gap-2 px-3 py-2 rounded-xl border border-blue-200 bg-blue-50/70">
                      <span className="inline-flex items-center gap-1.5 font-bold text-slate-800 truncate">
                        <FileText size={14} className="text-blue-600 shrink-0" />
                        <span className="truncate">{techCrDocFile.name}</span>
                        <span className="text-[10px] font-normal text-slate-500">({formatFileSizeCompact(techCrDocFile.size)})</span>
                      </span>
                      <button
                        type="button"
                        onClick={() => setTechCrDocFile(null)}
                        className="text-[11px] font-bold text-rose-700 hover:underline cursor-pointer shrink-0"
                      >
                        Gỡ tệp
                      </button>
                    </div>
                  ) : (
                    <label className="flex items-center justify-center gap-2 px-3 py-2.5 rounded-xl border border-dashed border-slate-300 bg-slate-50/70 hover:border-blue-400 hover:bg-blue-50/40 text-slate-700 font-semibold cursor-pointer">
                      <Upload size={14} className="text-blue-600" />
                      <span>Tải tệp đặc tả CR (.docx, .pdf, .txt, .md ≤ 5 MB)</span>
                      <input
                        type="file"
                        accept=".docx,.pdf,.txt,.md"
                        className="hidden"
                        onChange={(e) => {
                          const picked = e.target.files?.[0] || null;
                          e.target.value = '';
                          if (picked) setTechCrDocFile(picked);
                        }}
                      />
                    </label>
                  )}
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">
                    Mô tả bổ sung {!techCrDocFile ? '*' : '(tùy chọn khi đã tải tệp)'}
                  </label>
                  <textarea
                    required={!techCrDocFile}
                    rows={2}
                    value={newCrForm.description}
                    onChange={(e) => setNewCrForm((p) => ({ ...p, description: e.target.value }))}
                    placeholder="Ghi tóm tắt ngắn nếu cần (hoặc để trống nếu đã đính kèm tệp đặc tả)..."
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Ước tính ngày công phát sinh *</label>
                    <input
                      required
                      type="number"
                      min="0.1"
                      step="0.01"
                      value={newCrForm.extraEffortDays}
                      onChange={(e) => setNewCrForm((p) => ({ ...p, extraEffortDays: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Ảnh hưởng tiến độ (+ ngày)</label>
                    <input
                      type="number"
                      min="0"
                      value={newCrForm.scheduleImpactDays}
                      onChange={(e) => setNewCrForm((p) => ({ ...p, scheduleImpactDays: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Đánh giá kỹ thuật gửi Kinh doanh</label>
                  <textarea
                    rows={2}
                    value={newCrForm.techAssessmentNote}
                    onChange={(e) => setNewCrForm((p) => ({ ...p, techAssessmentNote: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button type="button" onClick={() => setIsNewCrOpen(false)} className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer">
                    Hủy
                  </button>
                  <button type="submit" disabled={busy} className="px-4 py-2 rounded-xl bg-[#0F2557] text-white font-bold cursor-pointer">
                    {busy ? 'Đang gửi...' : 'Gửi sang Kinh doanh'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal 2: Tech thẩm định ngày công CR từ Kinh doanh */}
      {estimateTarget &&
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
                  <h3 className="text-sm font-extrabold text-slate-900">Thẩm định công sức {estimateTarget.crCode}</h3>
                  <p className="text-[11px] text-slate-500">{estimateTarget.title}</p>
                </div>
                <button type="button" onClick={() => setEstimateTarget(null)} className="p-1 text-slate-400 hover:text-slate-700 cursor-pointer">
                  <X size={17} />
                </button>
              </div>
              <form onSubmit={handleSubmitTechEstimate} className="p-5 space-y-3 text-xs">
                {estimateTarget.hasReqDoc && (
                  <div className="flex items-center justify-between gap-2 p-2.5 rounded-xl bg-blue-50 border border-blue-200">
                    <div className="flex items-center gap-2 min-w-0">
                      <FileText size={15} className="text-blue-700 shrink-0" />
                      <div className="min-w-0">
                        <p className="font-bold text-slate-900 truncate">{estimateTarget.reqDocFileName}</p>
                        <p className="text-[10px] text-slate-600">
                          {formatFileSizeCompact(estimateTarget.reqDocFileSize)} · {Number(estimateTarget.reqDocCharCount || 0).toLocaleString('vi-VN')} ký tự đã trích xuất
                        </p>
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={() => handleDownloadCrDoc(estimateTarget)}
                      className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-white hover:bg-blue-100 border border-blue-200 text-[11px] font-bold text-blue-800 cursor-pointer shrink-0"
                    >
                      <Download size={12} />
                      <span>Tải xem</span>
                    </button>
                  </div>
                )}
                <p className="rounded-xl bg-slate-50 border border-slate-200 p-3 text-slate-700 max-h-28 overflow-y-auto">{estimateTarget.description}</p>
                <div className="grid grid-cols-2 gap-3">
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Ngày công phát sinh *</label>
                    <input
                      required
                      type="number"
                      min="0.1"
                      step="0.01"
                      value={estForm.extraEffortDays}
                      onChange={(e) => setEstForm((p) => ({ ...p, extraEffortDays: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                  <div>
                    <label className="block font-bold text-slate-700 mb-1">Ảnh hưởng lịch (+ ngày)</label>
                    <input
                      type="number"
                      min="0"
                      value={estForm.scheduleImpactDays}
                      onChange={(e) => setEstForm((p) => ({ ...p, scheduleImpactDays: e.target.value }))}
                      className="w-full px-3 py-2 rounded-xl border border-slate-300"
                    />
                  </div>
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Ghi chú kỹ thuật / rủi ro</label>
                  <textarea
                    rows={3}
                    value={estForm.techAssessmentNote}
                    onChange={(e) => setEstForm((p) => ({ ...p, techAssessmentNote: e.target.value }))}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button type="button" onClick={() => setEstimateTarget(null)} className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer">
                    Hủy
                  </button>
                  <button type="submit" disabled={busy} className="px-4 py-2 rounded-xl bg-amber-600 text-white font-bold cursor-pointer">
                    {busy ? 'Đang gửi...' : 'Gửi thẩm định cho Kinh doanh'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal 3: Tạo Sprint CR nối tiếp (AI #1) hoặc gộp vào Sprint CR đang mở */}
      {crSprintTarget &&
        createPortal(
          <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
          >
            <div
              role="dialog"
              aria-modal="true"
              onClick={(e) => e.stopPropagation()}
              className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto"
            >
              <div className="px-5 py-4 bg-gradient-to-r from-[#0F2557] to-emerald-700 text-white flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-extrabold">
                    Khởi tạo Sprint Phát sinh nối tiếp cho {crSprintTarget.crCode}
                  </h3>
                  <p className="text-[11px] text-emerald-100">{crSprintTarget.title}</p>
                </div>
                <button type="button" onClick={() => setCrSprintTarget(null)} className="p-1 text-white/80 hover:text-white cursor-pointer">
                  <X size={18} />
                </button>
              </div>

              {planningCrAi ? (
                <div className="p-12 flex flex-col items-center gap-2 text-xs text-slate-600">
                  <Loader2 size={24} className="animate-spin text-emerald-600" />
                  <span>AI đang thiết kế Sprint nối tiếp &amp; các mốc Milestone cho {crSprintTarget.crCode}...</span>
                </div>
              ) : (
                <form onSubmit={handleConfirmCreateCrSprint} className="p-5 space-y-3.5 text-xs">
                  {(crSprintForm.aiNote || crSprintForm.crDocFileName || crSprintForm.analyzedDocumentsCount > 0) && (
                    <div className="p-3 rounded-xl bg-emerald-50/80 border border-emerald-200 text-emerald-950 space-y-1.5">
                      <div className="flex items-start gap-2">
                        <CheckCircle2 size={14} className="text-emerald-600 shrink-0 mt-0.5" />
                        <p className="font-semibold leading-relaxed">
                          {crSprintForm.aiNote || 'AI đã đề xuất lộ trình Sprint CR dựa trên tài liệu yêu cầu và ngữ cảnh dự án.'}
                        </p>
                      </div>
                      <div className="flex flex-wrap items-center gap-1.5 pl-5">
                        {crSprintForm.crDocFileName && (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-white border border-emerald-200 text-[10px] font-bold text-emerald-800">
                            <FileText size={10} />
                            <span>Tài liệu CR: {crSprintForm.crDocFileName}</span>
                          </span>
                        )}
                        {crSprintForm.analyzedDocumentsCount > 0 && (
                          <span className="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-blue-50 border border-blue-200 text-[10px] font-bold text-blue-800 tabular-nums">
                            Đã đọc {crSprintForm.analyzedDocumentsCount} tài liệu ({Number(crSprintForm.analyzedDocumentsChars || 0).toLocaleString('vi-VN')} ký tự)
                          </span>
                        )}
                      </div>
                    </div>
                  )}

                  {openCrSprints.length > 0 && (
                    <div className="p-3 rounded-xl bg-blue-50 border border-blue-200 space-y-1.5">
                      <label className="block font-bold text-[#0F2557]">
                        Tùy chọn: Tạo Sprint CR mới nối tiếp hoặc Gộp vào Sprint CR đang mở
                      </label>
                      <select
                        value={mergeIntoSprintId}
                        onChange={(e) => {
                          const v = e.target.value;
                          setMergeIntoSprintId(v);
                          if (v && insertImmediatelyAndShift) {
                            handleToggleInsertImmediately(false);
                          }
                        }}
                        className="w-full px-3 py-2 rounded-lg border border-blue-300 bg-white font-semibold"
                      >
                        <option value="">Tạo Sprint CR mới nối tiếp (Khuyến nghị)</option>
                        {openCrSprints.map((s) => (
                          <option key={s.id} value={s.id}>
                            Gộp vào {s.sprintCode} — {s.name} (trọng số hiện tại {s.totalWeightPercent}%)
                          </option>
                        ))}
                      </select>
                    </div>
                  )}

                  {!mergeIntoSprintId && crSchedulePlan && (() => {
                    const shiftableCount = crSchedulePlan.shiftableSprintsCount || 0;
                    const canShift = shiftableCount > 0;
                    const shiftCodes = crSchedulePlan.shiftableSprintCodes || [];
                    const previewShiftDays = canShift && crSprintForm.endDate
                      ? (crSchedulePlan.firstShiftableStartDate
                          ? Math.max(0, diffIsoDays(crSchedulePlan.firstShiftableStartDate, shiftIsoDate(crSprintForm.endDate, 1)))
                          : Math.max(1, diffIsoDays(crSprintForm.startDate, crSprintForm.endDate) + 1))
                      : 0;
                    return (
                      <div
                        className={`p-3 rounded-xl border transition-colors ${
                          insertImmediatelyAndShift && canShift
                            ? 'bg-amber-50/90 border-amber-300'
                            : 'bg-slate-50 border-slate-200'
                        }`}
                      >
                        <label className={`flex items-start gap-2.5 ${canShift ? 'cursor-pointer' : 'cursor-not-allowed opacity-70'}`}>
                          <input
                            type="checkbox"
                            disabled={!canShift}
                            checked={Boolean(insertImmediatelyAndShift && canShift)}
                            onChange={(e) => handleToggleInsertImmediately(e.target.checked)}
                            className="mt-0.5 h-4 w-4 rounded border-slate-300 text-amber-600 focus:ring-amber-500 cursor-pointer disabled:cursor-not-allowed"
                          />
                          <div className="space-y-1 flex-1 min-w-0">
                            <div className="flex items-center gap-1.5 flex-wrap">
                              <CalendarClock size={14} className={insertImmediatelyAndShift && canShift ? 'text-amber-700' : 'text-slate-600'} />
                              <span className="font-extrabold text-slate-900">
                                Chèn làm ngay &amp; tự lùi lịch các Sprint kế hoạch còn lại
                              </span>
                              {canShift && insertImmediatelyAndShift && (
                                <span className="px-2 py-0.5 rounded-full bg-amber-100 border border-amber-300 text-[10px] font-bold text-amber-900 tabular-nums">
                                  Vị trí #{crSchedulePlan.insertSprintNumber}
                                  {previewShiftDays > 0 ? ` · Lùi +${previewShiftDays} ngày` : ''}
                                </span>
                              )}
                            </div>
                            {!canShift ? (
                              <p className="text-[11px] text-slate-500 leading-relaxed">
                                Không còn Sprint kế hoạch chưa khởi công nào phía sau để lùi lịch — Sprint CR sẽ nối vào cuối lộ trình.
                              </p>
                            ) : insertImmediatelyAndShift ? (
                              <div className="text-[11px] text-amber-950 space-y-1 leading-relaxed">
                                <p>
                                  Sprint CR sẽ được chèn vào <strong>vị trí #{crSchedulePlan.insertSprintNumber}</strong>
                                  {crSchedulePlan.insertAfterSprintCode ? (
                                    <> (ngay sau <strong>{crSchedulePlan.insertAfterSprintCode}</strong>)</>
                                  ) : null}
                                  {previewShiftDays > 0 ? (
                                    <> và tự động đẩy lùi <strong>+{previewShiftDays} ngày</strong> lịch trình &amp; hạn Milestone cho{' '}
                                      <strong>{shiftCodes.join(', ')}</strong>.</>
                                  ) : (
                                    <> trước <strong>{shiftCodes.join(', ')}</strong>.</>
                                  )}
                                </p>
                                <p className="text-[10px] text-amber-800">
                                  Các Sprint đã nghiệm thu hoặc đang có kỹ sư làm dở được giữ nguyên; Sprint kế hoạch chưa bắt đầu làm sẽ tự chuyển về Kế hoạch chờ sau Sprint CR.
                                </p>
                              </div>
                            ) : (
                              <p className="text-[11px] text-slate-600 leading-relaxed">
                                Mặc định nối vào cuối lộ trình (sau Sprint cuối) để không xáo trộn lịch gốc. Tích chọn nếu khách cần làm gấp ngay
                                {crSchedulePlan.insertAfterSprintCode ? ` sau ${crSchedulePlan.insertAfterSprintCode}` : ''} (sẽ tự dời lịch {shiftCodes.join(', ')}).
                              </p>
                            )}
                          </div>
                        </label>
                      </div>
                    );
                  })()}

                  {!mergeIntoSprintId && (
                    <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                      <div className="sm:col-span-2">
                        <label className="block font-bold text-slate-700 mb-1">Tên Sprint CR *</label>
                        <input
                          required
                          value={crSprintForm.name}
                          onChange={(e) => setCrSprintForm((p) => ({ ...p, name: e.target.value }))}
                          className="w-full px-3 py-2 rounded-xl border border-slate-300 font-semibold"
                        />
                      </div>
                      <div className="sm:col-span-2">
                        <label className="block font-bold text-slate-700 mb-1">Mục tiêu nghiệm thu</label>
                        <input
                          value={crSprintForm.goal}
                          onChange={(e) => setCrSprintForm((p) => ({ ...p, goal: e.target.value }))}
                          className="w-full px-3 py-2 rounded-xl border border-slate-300"
                        />
                      </div>
                      <div>
                        <label className="block font-bold text-slate-700 mb-1">Từ ngày</label>
                        <input
                          type="date"
                          value={crSprintForm.startDate}
                          onChange={(e) => setCrSprintForm((p) => ({ ...p, startDate: e.target.value }))}
                          className="w-full px-3 py-2 rounded-xl border border-slate-300"
                        />
                      </div>
                      <div>
                        <label className="block font-bold text-slate-700 mb-1">Đến ngày</label>
                        <input
                          type="date"
                          value={crSprintForm.endDate}
                          onChange={(e) => setCrSprintForm((p) => ({ ...p, endDate: e.target.value }))}
                          className="w-full px-3 py-2 rounded-xl border border-slate-300"
                        />
                      </div>
                    </div>
                  )}

                  <div className="space-y-2 pt-2 border-t border-slate-100">
                    <div className="flex items-center justify-between">
                      <span className="font-bold text-slate-700">
                        Milestones cho CR (Tổng trọng số:{' '}
                        {crSprintForm.milestones.reduce((s, m) => s + (Number(m.weightPercent) || 0), 0)}% / 100%)
                      </span>
                      <button
                        type="button"
                        onClick={() =>
                          setCrSprintForm((p) => ({
                            ...p,
                            milestones: [...p.milestones, { title: '', description: '', dueDate: p.endDate, weightPercent: 0 }],
                          }))
                        }
                        className="text-blue-700 font-bold hover:underline cursor-pointer"
                      >
                        + Thêm mốc
                      </button>
                    </div>
                    {crSprintForm.milestones.map((m, idx) => (
                      <div key={idx} className="grid grid-cols-12 gap-2 items-center">
                        <input
                          className="col-span-6 px-2.5 py-1.5 rounded-lg border border-slate-300"
                          value={m.title}
                          onChange={(e) =>
                            setCrSprintForm((p) => ({
                              ...p,
                              milestones: p.milestones.map((r, j) => (j === idx ? { ...r, title: e.target.value } : r)),
                            }))
                          }
                        />
                        <input
                          type="date"
                          className="col-span-3 px-2 py-1.5 rounded-lg border border-slate-300"
                          value={m.dueDate || ''}
                          onChange={(e) =>
                            setCrSprintForm((p) => ({
                              ...p,
                              milestones: p.milestones.map((r, j) => (j === idx ? { ...r, dueDate: e.target.value } : r)),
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
                            setCrSprintForm((p) => ({
                              ...p,
                              milestones: p.milestones.map((r, j) => (j === idx ? { ...r, weightPercent: e.target.value } : r)),
                            }))
                          }
                        />
                        <button
                          type="button"
                          onClick={() =>
                            setCrSprintForm((p) => ({
                              ...p,
                              milestones: p.milestones.filter((_, j) => j !== idx),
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
                    <button type="button" onClick={() => setCrSprintTarget(null)} className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer">
                      Hủy
                    </button>
                    <button
                      type="submit"
                      disabled={busy}
                      className={`px-5 py-2 rounded-xl text-white font-bold cursor-pointer ${
                        !mergeIntoSprintId && insertImmediatelyAndShift && (crSchedulePlan?.shiftableSprintsCount || 0) > 0
                          ? 'bg-amber-600 hover:bg-amber-700'
                          : 'bg-emerald-600 hover:bg-emerald-700'
                      }`}
                    >
                      {busy
                        ? 'Đang khởi tạo...'
                        : mergeIntoSprintId
                          ? 'Xác nhận gộp vào Sprint CR'
                          : insertImmediatelyAndShift && (crSchedulePlan?.shiftableSprintsCount || 0) > 0
                            ? 'Xác nhận chèn Sprint CR & lùi lịch'
                            : 'Xác nhận mở Sprint CR nối tiếp'}
                    </button>
                  </div>
                </form>
              )}
            </div>
          </div>,
          document.body
        )}
    </div>
  );
}
