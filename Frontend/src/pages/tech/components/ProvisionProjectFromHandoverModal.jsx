import React, { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  X,
  Sparkles,
  Plus,
  Trash2,
  Calendar,
  Flag,
  Layers,
  CheckCircle2,
  AlertTriangle,
  Loader2,
  Rocket,
  Upload,
  FileText,
  Download,
  Paperclip,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import { formatCurrencyVND, formatDateVN, formatVndInput, parseVndInput } from '../techHelpers';

/**
 * Module S2 + AI #1: Modal Khởi tạo Dự án Công nghệ từ Hợp đồng đã bàn giao.
 * Bước 1: Chọn độ dài Sprint (1-4 tuần) -> Bấm "AI đề xuất Sprints & Milestones".
 * Bước 2: Xem trước, tùy chỉnh mã/tên dự án, công nghệ, từng Sprint & các Milestone (Mô hình B: mỗi Sprint <= 100%).
 * Bước 3: Bấm "Khởi tạo Dự án Công nghệ".
 * Quy tắc modal Công nghệ: chỉ đóng qua nút X / Hủy (không đóng khi bấm nền hay phím Escape).
 */
export default function ProvisionProjectFromHandoverModal({
  isOpen,
  onClose,
  handover,
  onProvisioned,
}) {
  const toast = useToast();
  const [sprintDurationWeeks, setSprintDurationWeeks] = useState(2);
  const [startDate, setStartDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [projectDescription, setProjectDescription] = useState('');
  const [extraGuidance, setExtraGuidance] = useState('');
  const [handoverDocs, setHandoverDocs] = useState([]);
  const [uploadingDoc, setUploadingDoc] = useState(false);
  const [analyzedDocsInfo, setAnalyzedDocsInfo] = useState({ count: 0, chars: 0 });
  const [planning, setPlanning] = useState(false);
  const [saving, setSaving] = useState(false);

  const [planReady, setPlanReady] = useState(false);
  const [generatedByAi, setGeneratedByAi] = useState(false);
  const [aiNote, setAiNote] = useState('');
  const [projectCode, setProjectCode] = useState('');
  const [projectName, setProjectName] = useState('');
  const [endDate, setEndDate] = useState('');
  const [description, setDescription] = useState('');
  const [techStackText, setTechStackText] = useState('');
  const [estimatedEffortDays, setEstimatedEffortDays] = useState('');
  const [budgetStr, setBudgetStr] = useState('');
  const [sprints, setSprints] = useState([]);
  const [errorMsg, setErrorMsg] = useState('');

  useEffect(() => {
    if (!isOpen || !handover) return;
    document.body.style.overflow = 'hidden';
    const today = new Date().toISOString().slice(0, 10);
    const initialDescParts = [
      handover.opportunityRequirements?.trim(),
      handover.scope?.trim() && handover.scope?.trim() !== handover.opportunityRequirements?.trim()
        ? `Phạm vi hợp đồng:\n${handover.scope.trim()}`
        : '',
    ].filter(Boolean);
    const initialDesc = initialDescParts.join('\n\n');

    setStartDate(today);
    setSprintDurationWeeks(2);
    setProjectDescription(initialDesc);
    setExtraGuidance('');
    setHandoverDocs(handover.documents || []);
    setAnalyzedDocsInfo({ count: 0, chars: 0 });
    setPlanReady(false);
    setGeneratedByAi(false);
    setAiNote('');
    setProjectCode('');
    setProjectName(handover.opportunityTitle || '');
    setEndDate(handover.endDate || '');
    setDescription(initialDesc || handover.scope || '');
    setTechStackText('');
    setEstimatedEffortDays(handover.estimatedEffortDays ?? '');
    setBudgetStr('');
    setSprints([]);
    setErrorMsg('');

    let active = true;
    api
      .get(`/api/tech-sales/handovers/${handover.handoverId}/documents`)
      .then((res) => {
        if (active && Array.isArray(res.data?.data)) setHandoverDocs(res.data.data);
      })
      .catch(() => {});

    return () => {
      active = false;
      setTimeout(() => {
        const remaining = document.querySelectorAll('[data-tech-modal="true"]');
        if (remaining.length === 0) document.body.style.overflow = 'unset';
      }, 50);
    };
  }, [isOpen, handover]);

  if (!isOpen || !handover) return null;

  const salesDocs = handoverDocs.filter((d) => d.originDept === 'SALES');
  const techDocs = handoverDocs.filter((d) => d.originDept === 'TECHNICAL');

  const handleUploadTechDoc = async (event) => {
    const files = Array.from(event.target.files || []);
    event.target.value = '';
    if (files.length === 0) return;
    setErrorMsg('');
    setUploadingDoc(true);
    try {
      for (const file of files) {
        const ext = (file.name.split('.').pop() || '').toLowerCase();
        if (!['pdf', 'docx', 'txt', 'md'].includes(ext)) {
          throw new Error(`Tệp "${file.name}" không đúng định dạng (.pdf, .docx, .txt, .md).`);
        }
        if (file.size > 5 * 1024 * 1024) {
          throw new Error(`Tệp "${file.name}" vượt quá giới hạn 5 MB.`);
        }
        const fd = new FormData();
        fd.append('file', file);
        fd.append('docCategory', 'TECH_SRS');
        const res = await api.post(
          `/api/tech-sales/handovers/${handover.handoverId}/documents`,
          fd,
          { headers: { 'Content-Type': 'multipart/form-data' } }
        );
        const created = res.data?.data;
        if (created) {
          setHandoverDocs((prev) => [...prev, created]);
          toast?.show(
            created.scannedPdf ? 'PDF dạng ảnh scan' : 'Đã đọc tài liệu cho AI',
            created.scannedPdf
              ? `"${created.fileName}" là PDF ảnh scan chưa có lớp chữ — hãy bổ sung tóm tắt vào ô Mô tả dự án bên dưới.`
              : `Đã trích xuất ${Number(created.extractedCharCount || 0).toLocaleString('vi-VN')} ký tự từ "${created.fileName}" cho AI chia Sprint.`,
            created.scannedPdf ? 'warning' : 'success'
          );
        }
      }
    } catch (err) {
      const msg = err.response?.data?.message || err.message || 'Không thể tải lên tài liệu kỹ thuật.';
      setErrorMsg(msg);
      toast?.show('Lỗi tải tài liệu', msg, 'error');
    } finally {
      setUploadingDoc(false);
    }
  };

  const handleDeleteDoc = async (doc) => {
    try {
      await api.delete(`/api/tech-sales/handovers/${handover.handoverId}/documents/${doc.id}`);
      setHandoverDocs((prev) => prev.filter((d) => d.id !== doc.id));
    } catch (err) {
      toast?.show('Không thể xóa tài liệu', err.response?.data?.message || 'Vui lòng thử lại.', 'error');
    }
  };

  const handleDownloadDoc = async (doc) => {
    try {
      const res = await api.get(
        `/api/tech-sales/handovers/${handover.handoverId}/documents/${doc.id}/download`,
        { responseType: 'blob' }
      );
      const url = URL.createObjectURL(res.data);
      const a = document.createElement('a');
      a.href = url;
      a.download = doc.fileName || 'tai-lieu';
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      toast?.show('Lỗi tải xuống', 'Không thể tải tệp tài liệu.', 'error');
    }
  };

  const handleGenerateAiPlan = async () => {
    try {
      setPlanning(true);
      setErrorMsg('');
      const res = await api.post(`/api/tech-sales/handovers/${handover.handoverId}/ai-plan-sprints`, {
        sprintDurationWeeks: Number(sprintDurationWeeks) || 2,
        startDate: startDate || null,
        projectDescription: projectDescription.trim() || null,
        extraGuidance: extraGuidance.trim() || null,
      });
      const plan = res.data?.data;
      if (!plan) throw new Error('Không nhận được kết quả từ AI');

      setProjectCode(plan.suggestedProjectCode || '');
      setProjectName(plan.suggestedProjectName || handover.opportunityTitle || '');
      setStartDate(plan.startDate || startDate);
      setEndDate(plan.endDate || handover.endDate || '');
      setDescription(projectDescription.trim() || plan.suggestedDescription || handover.scope || '');
      setTechStackText((plan.suggestedTechStack || []).join(', '));
      setEstimatedEffortDays(plan.estimatedEffortDays ?? '');
      setGeneratedByAi(Boolean(plan.generatedByAi));
      setAiNote(plan.aiNote || '');
      setAnalyzedDocsInfo({
        count: Number(plan.analyzedDocumentsCount || 0),
        chars: Number(plan.analyzedDocumentsChars || 0),
      });
      setSprints(
        (plan.sprints || []).map((sp, idx) => ({
          sprintNumber: idx + 1,
          name: sp.name || `Sprint ${idx + 1}`,
          goal: sp.goal || '',
          durationWeeks: sp.durationWeeks || sprintDurationWeeks,
          startDate: sp.startDate || startDate,
          endDate: sp.endDate || endDate,
          plannedEffortDays: sp.plannedEffortDays ?? 10,
          requiresClientAcceptance: sp.requiresClientAcceptance !== false,
          milestones: (sp.milestones || []).map((ms) => ({
            title: ms.title || '',
            description: ms.description || '',
            dueDate: ms.dueDate || sp.endDate || endDate,
            weightPercent: ms.weightPercent ?? 0,
          })),
        }))
      );
      setPlanReady(true);
      toast?.show(
        plan.generatedByAi ? 'AI đã lập xong lộ trình Sprint' : 'Đã tạo lộ trình Sprint mẫu',
        plan.aiNote || 'Bạn có thể kiểm tra và chỉnh sửa từng Sprint / Milestone trước khi khởi tạo.',
        'success'
      );
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể chạy AI đề xuất lộ trình Sprint.';
      setErrorMsg(msg);
      toast?.show('Lỗi đề xuất AI', msg, 'error');
    } finally {
      setPlanning(false);
    }
  };

  const updateSprintField = (sIdx, field, value) => {
    setSprints((prev) => prev.map((sp, idx) => (idx === sIdx ? { ...sp, [field]: value } : sp)));
  };

  const addDaysIso = (isoStr, deltaDays) => {
    const base = isoStr ? new Date(`${isoStr}T00:00:00`) : new Date();
    if (Number.isNaN(base.getTime())) return new Date().toISOString().slice(0, 10);
    base.setDate(base.getDate() + deltaDays);
    return `${base.getFullYear()}-${String(base.getMonth() + 1).padStart(2, '0')}-${String(base.getDate()).padStart(2, '0')}`;
  };

  const handleStartManualPlan = () => {
    setErrorMsg('');
    const rawCode = String(handover.contractNumber || `HD-${handover.contractId || ''}`)
      .toUpperCase()
      .replace(/[^A-Z0-9-]/g, '')
      .replace(/^DEMO-KD-/, '');
    const defaultCode = `PRJ-${rawCode || 'NEW'}`.slice(0, 45);
    const defaultName = String(handover.opportunityTitle || `Dự án ${handover.customerName || ''}`)
      .replace(/^\[DEMO-KD\]\s*/i, '')
      .trim();
    const durWeeks = Number(sprintDurationWeeks) || 2;
    const spStart = startDate || new Date().toISOString().slice(0, 10);
    const contractEnd = handover.endDate || addDaysIso(spStart, durWeeks * 7 * 2);
    const rawSpEnd = addDaysIso(spStart, durWeeks * 7 - 1);
    const spEnd = contractEnd && rawSpEnd > contractEnd ? contractEnd : rawSpEnd;
    const d1 = addDaysIso(spStart, Math.max(1, Math.round((durWeeks * 7) * 0.35)));
    const d2 = addDaysIso(spStart, Math.max(2, Math.round((durWeeks * 7) * 0.7)));

    setProjectCode(projectCode || defaultCode);
    setProjectName(projectName || defaultName);
    setEndDate(endDate || contractEnd);
    setDescription(projectDescription.trim() || handover.scope || '');
    setEstimatedEffortDays(estimatedEffortDays || handover.estimatedEffortDays || '');
    setGeneratedByAi(false);
    setAiNote('');
    setSprints([
      {
        sprintNumber: 1,
        name: 'Sprint 1: Khởi tạo & Triển khai giai đoạn 1',
        goal: '',
        durationWeeks: durWeeks,
        startDate: spStart,
        endDate: spEnd,
        plannedEffortDays: handover.estimatedEffortDays
          ? Math.max(2, Math.round((Number(handover.estimatedEffortDays) / 4) * 10) / 10)
          : 10,
        requiresClientAcceptance: true,
        milestones: [
          { title: '', description: '', dueDate: d1 > spEnd ? spEnd : d1, weightPercent: 35 },
          { title: '', description: '', dueDate: d2 > spEnd ? spEnd : d2, weightPercent: 35 },
          { title: '', description: '', dueDate: spEnd, weightPercent: 30 },
        ],
      },
    ]);
    setPlanReady(true);
  };

  const addSprint = () => {
    setSprints((prev) => {
      const nextNum = prev.length + 1;
      const durWeeks = Number(sprintDurationWeeks) || 2;
      const prevEnd = prev[prev.length - 1]?.endDate;
      const spStart = prevEnd ? addDaysIso(prevEnd, 1) : (startDate || new Date().toISOString().slice(0, 10));
      const rawSpEnd = addDaysIso(spStart, durWeeks * 7 - 1);
      const spEnd = endDate && rawSpEnd > endDate && endDate >= spStart ? endDate : rawSpEnd;
      const d1 = addDaysIso(spStart, Math.max(1, Math.round((durWeeks * 7) * 0.35)));
      const d2 = addDaysIso(spStart, Math.max(2, Math.round((durWeeks * 7) * 0.7)));
      return [
        ...prev,
        {
          sprintNumber: nextNum,
          name: `Sprint ${nextNum}: Triển khai & Kiểm thử`,
          goal: 'Hoàn tất các hạng mục kế tiếp theo hợp đồng',
          durationWeeks: durWeeks,
          startDate: spStart,
          endDate: spEnd,
          plannedEffortDays: 10,
          requiresClientAcceptance: true,
          milestones: [
            { title: `Thiết kế & Triển khai hạng mục chính Sprint ${nextNum}`, description: '', dueDate: d1 > spEnd ? spEnd : d1, weightPercent: 35 },
            { title: `Tích hợp API & Hoàn thiện nghiệp vụ Sprint ${nextNum}`, description: '', dueDate: d2 > spEnd ? spEnd : d2, weightPercent: 35 },
            { title: `Kiểm thử QA & Bàn giao nghiệm thu Sprint ${nextNum}`, description: '', dueDate: spEnd, weightPercent: 30 },
          ],
        },
      ];
    });
  };

  const removeSprint = (sIdx) => {
    setSprints((prev) =>
      prev.filter((_, i) => i !== sIdx).map((sp, i) => ({ ...sp, sprintNumber: i + 1 }))
    );
  };

  const updateMilestoneField = (sIdx, mIdx, field, value) => {
    setSprints((prev) =>
      prev.map((sp, i) =>
        i === sIdx
          ? {
              ...sp,
              milestones: sp.milestones.map((ms, j) => (j === mIdx ? { ...ms, [field]: value } : ms)),
            }
          : sp
      )
    );
  };

  const addMilestone = (sIdx) => {
    setSprints((prev) =>
      prev.map((sp, i) =>
        i === sIdx
          ? {
              ...sp,
              milestones: [
                ...sp.milestones,
                { title: '', description: '', dueDate: sp.endDate || endDate, weightPercent: 0 },
              ],
            }
          : sp
      )
    );
  };

  const removeMilestone = (sIdx, mIdx) => {
    setSprints((prev) =>
      prev.map((sp, i) =>
        i === sIdx ? { ...sp, milestones: sp.milestones.filter((_, j) => j !== mIdx) } : sp
      )
    );
  };

  const validateBeforeSave = () => {
    if (!projectCode.trim()) return 'Vui lòng nhập Mã dự án.';
    if (!projectName.trim()) return 'Vui lòng nhập Tên dự án.';
    if (!startDate || !endDate || endDate <= startDate) {
      return 'Ngày kết thúc dự kiến phải sau ngày bắt đầu ít nhất 1 ngày.';
    }
    if (sprints.length === 0) return 'Vui lòng tạo ít nhất 1 Sprint cho dự án.';
    for (let i = 0; i < sprints.length; i++) {
      const sp = sprints[i];
      if (!sp.name.trim()) return `Sprint ${i + 1} chưa có tên.`;
      const sumW = (sp.milestones || []).reduce((acc, m) => acc + (Number(m.weightPercent) || 0), 0);
      if (sumW > 100) {
        return `Sprint ${i + 1} (${sp.name}) đang có tổng trọng số Milestone là ${sumW}% (vượt quá 100%).`;
      }
      if (!sp.milestones || sp.milestones.length === 0 || sp.milestones.every((m) => !m.title.trim())) {
        return `Sprint ${i + 1} cần ít nhất 1 Milestone có tiêu đề.`;
      }
    }
    return '';
  };

  const handleSubmitProvision = async (e) => {
    e.preventDefault();
    const validationErr = validateBeforeSave();
    if (validationErr) {
      setErrorMsg(validationErr);
      return;
    }
    try {
      setSaving(true);
      setErrorMsg('');
      const techStack = techStackText
        .split(',')
        .map((s) => s.trim())
        .filter(Boolean);
      const parsedBudget = budgetStr.trim() ? parseVndInput(budgetStr) : null;

      const payload = {
        projectCode: projectCode.trim().toUpperCase(),
        projectName: projectName.trim(),
        techStack,
        startDate,
        endDate,
        description: description.trim(),
        budgetAmount: parsedBudget,
        estimatedEffortDays: estimatedEffortDays ? Number(estimatedEffortDays) : null,
        aiGenerated: generatedByAi,
        sprints: sprints.map((sp, i) => ({
          sprintNumber: i + 1,
          name: sp.name.trim(),
          goal: sp.goal?.trim() || '',
          durationWeeks: Number(sp.durationWeeks) || sprintDurationWeeks,
          startDate: sp.startDate || startDate,
          endDate: sp.endDate || endDate,
          plannedEffortDays: Number(sp.plannedEffortDays) || 10,
          requiresClientAcceptance: sp.requiresClientAcceptance !== false,
          milestones: (sp.milestones || [])
            .filter((m) => m.title && m.title.trim())
            .map((m) => ({
              title: m.title.trim(),
              description: m.description?.trim() || '',
              dueDate: m.dueDate || sp.endDate || endDate,
              weightPercent: Number(m.weightPercent) || 0,
            })),
        })),
      };

      const res = await api.post(
        `/api/tech-sales/handovers/${handover.handoverId}/provision-project`,
        payload
      );
      const created = res.data?.data;
      toast?.show(
        'Khởi tạo Dự án thành công',
        `Đã mở Dự án ${created?.projectCode || payload.projectCode} kèm ${payload.sprints.length} Sprint Agile Scrum.`,
        'success'
      );
      onProvisioned?.(created);
      onClose?.();
    } catch (err) {
      const msg = err.response?.data?.message || 'Không thể khởi tạo Dự án Công nghệ từ hợp đồng này.';
      setErrorMsg(msg);
      toast?.show('Lỗi khởi tạo dự án', msg, 'error');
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
        className="bg-white rounded-2xl shadow-2xl w-full max-w-5xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[92vh]"
      >
        {/* Header */}
        <div className="px-6 py-4 bg-gradient-to-r from-[#0F2557] to-[#1E3A8A] text-white flex items-start justify-between gap-4 shrink-0">
          <div className="space-y-1">
            <div className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-white/15 border border-white/25 text-blue-100">
              <Sparkles size={12} />
              <span>AI Agile Planner · Khởi tạo Dự án từ Hợp đồng Kinh doanh</span>
            </div>
            <h2 className="text-lg font-extrabold tracking-tight">
              Hợp đồng {handover.contractNumber} — {handover.customerName}
            </h2>
            <p className="text-xs text-blue-100/90">
              Ký ngày {formatDateVN(handover.signedDate)} · Hạn bàn giao {formatDateVN(handover.endDate)}
              {handover.estimatedEffortDays ? ` · Thẩm định: ${handover.estimatedEffortDays} ngày công` : ''}
              {handover.contractValueVisible && handover.contractValue != null
                ? ` · Giá trị HĐ: ${formatCurrencyVND(handover.contractValue)}`
                : ''}
            </p>
          </div>
          <button
            type="button"
            disabled={saving || planning}
            onClick={onClose}
            className="p-1.5 rounded-lg text-blue-100 hover:text-white hover:bg-white/15 transition cursor-pointer"
            aria-label="Đóng"
          >
            <X size={20} />
          </button>
        </div>

        {/* Body */}
        <form onSubmit={handleSubmitProvision} className="overflow-y-auto flex-1 p-6 space-y-5">
          {/* Tóm tắt Hợp đồng */}
          <div className="rounded-xl border border-slate-200 bg-slate-50/80 p-4 space-y-2 text-xs">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-bold text-slate-800">Phạm vi &amp; Mốc cam kết trong Hợp đồng</span>
              <span className="text-slate-500">Phụ trách KD: <strong>{handover.salesOwnerName || '—'}</strong></span>
            </div>
            <p className="text-slate-700 whitespace-pre-wrap leading-relaxed line-clamp-4">{handover.scope}</p>
            {handover.milestonesText && (
              <p className="text-slate-600 whitespace-pre-wrap border-t border-slate-200 pt-2">
                <strong>Mốc nghiệm thu hợp đồng:</strong> {handover.milestonesText}
              </p>
            )}
          </div>

          {/* Bước 1: Tài liệu Phạm vi/BRD + Đặc tả SRS + Mô tả Dự án & Cấu hình AI #1 */}
          <div className="rounded-xl border border-blue-200 bg-blue-50/50 p-4 space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h3 className="text-xs font-extrabold text-[#0F2557] flex items-center gap-1.5 uppercase tracking-wide">
                <Sparkles size={14} className="text-blue-600" />
                <span>Bước 1 · Tài liệu Phạm vi / SRS &amp; Mô tả dự án cho AI chia Sprint</span>
              </h3>
              <span className="text-[11px] text-blue-800 font-medium">
                Mô hình B: Mỗi Sprint có tổng trọng số Milestone độc lập ≤ 100%
              </span>
            </div>

            {/* Khối tài liệu 2 nguồn: Kế thừa từ Kinh doanh + Bổ sung SRS từ Công nghệ */}
            <div className="grid grid-cols-1 lg:grid-cols-2 gap-3 text-xs">
              {/* Cột 1: Kế thừa từ Phòng Kinh doanh */}
              <div className="rounded-xl bg-white border border-slate-200 p-3.5 space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-bold text-slate-800 flex items-center gap-1.5">
                    <Paperclip size={13} className="text-blue-700" />
                    <span>Phụ lục Phạm vi / BRD (từ Kinh doanh)</span>
                  </span>
                  <span className="text-[11px] font-bold text-blue-800 bg-blue-50 px-2 py-0.5 rounded-full tabular-nums">
                    {salesDocs.length} tệp
                  </span>
                </div>
                {salesDocs.length === 0 ? (
                  <p className="text-[11px] text-slate-500 leading-relaxed">
                    Phòng Kinh doanh chưa đính kèm tệp BRD/SOW riêng — AI sẽ kế thừa trực tiếp từ Phạm vi &amp; Mốc cam kết hợp đồng phía trên.
                  </p>
                ) : (
                  <ul className="space-y-1.5">
                    {salesDocs.map((doc) => (
                      <li key={doc.id} className="flex items-center justify-between gap-2 rounded-lg bg-slate-50 border border-slate-200/80 px-2.5 py-1.5">
                        <div className="flex items-center gap-1.5 min-w-0">
                          <FileText size={13} className="text-blue-700 shrink-0" />
                          <span className="font-semibold text-slate-800 truncate" title={doc.fileName}>{doc.fileName}</span>
                          {doc.scannedPdf ? (
                            <span className="text-[10px] font-bold text-amber-700 shrink-0">(PDF scan)</span>
                          ) : (
                            <span className="text-[10px] text-emerald-700 font-semibold shrink-0 tabular-nums">
                              {Number(doc.extractedCharCount || 0).toLocaleString('vi-VN')} ký tự
                            </span>
                          )}
                        </div>
                        <button
                          type="button"
                          onClick={() => handleDownloadDoc(doc)}
                          className="p-1 rounded text-slate-500 hover:text-blue-700 hover:bg-blue-50 cursor-pointer shrink-0"
                          title="Tải xuống"
                        >
                          <Download size={13} />
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
              </div>

              {/* Cột 2: Tải bổ sung Tài liệu kỹ thuật SRS / Kiến trúc từ Phòng Công nghệ */}
              <div className="rounded-xl bg-white border border-slate-200 p-3.5 space-y-2">
                <div className="flex items-center justify-between gap-2">
                  <span className="font-bold text-slate-800 flex items-center gap-1.5">
                    <Upload size={13} className="text-emerald-700" />
                    <span>Tài liệu kỹ thuật / SRS bổ sung (tùy chọn)</span>
                  </span>
                  <label className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold transition cursor-pointer shrink-0">
                    {uploadingDoc ? <Loader2 size={12} className="animate-spin" /> : <Upload size={12} />}
                    <span>{uploadingDoc ? 'Đang đọc…' : 'Tải SRS / Kiến trúc'}</span>
                    <input
                      type="file"
                      multiple
                      disabled={uploadingDoc}
                      accept=".pdf,.docx,.txt,.md"
                      onChange={handleUploadTechDoc}
                      className="sr-only"
                    />
                  </label>
                </div>
                {techDocs.length === 0 ? (
                  <p className="text-[11px] text-slate-500 leading-relaxed">
                    Hỗ trợ <strong>.pdf, .docx, .txt, .md</strong> (≤ 5 MB). Tải thêm đặc tả SRS, thiết kế API/DB để AI chia Milestone sát kỹ thuật nhất.
                  </p>
                ) : (
                  <ul className="space-y-1.5">
                    {techDocs.map((doc) => (
                      <li key={doc.id} className="flex items-center justify-between gap-2 rounded-lg bg-emerald-50/50 border border-emerald-200/80 px-2.5 py-1.5">
                        <div className="flex items-center gap-1.5 min-w-0">
                          <FileText size={13} className="text-emerald-700 shrink-0" />
                          <span className="font-semibold text-slate-800 truncate" title={doc.fileName}>{doc.fileName}</span>
                          {doc.scannedPdf ? (
                            <span className="text-[10px] font-bold text-amber-700 shrink-0">(PDF scan)</span>
                          ) : (
                            <span className="text-[10px] text-emerald-700 font-semibold shrink-0 tabular-nums">
                              {Number(doc.extractedCharCount || 0).toLocaleString('vi-VN')} ký tự
                            </span>
                          )}
                        </div>
                        <div className="flex items-center gap-1 shrink-0">
                          <button
                            type="button"
                            onClick={() => handleDownloadDoc(doc)}
                            className="p-1 rounded text-slate-500 hover:text-blue-700 hover:bg-blue-50 cursor-pointer"
                            title="Tải xuống"
                          >
                            <Download size={13} />
                          </button>
                          <button
                            type="button"
                            onClick={() => handleDeleteDoc(doc)}
                            className="p-1 rounded text-slate-400 hover:text-rose-600 hover:bg-rose-50 cursor-pointer"
                            title="Xóa tệp"
                          >
                            <Trash2 size={13} />
                          </button>
                        </div>
                      </li>
                    ))}
                  </ul>
                )}
              </div>
            </div>

            {/* Ô Mô tả dự án chi tiết (pre-fill từ Cơ hội/Phạm vi, gửi cho AI #1 & lưu xuống tech_projects.description) */}
            <div>
              <label className="block text-[11px] font-bold text-slate-700 mb-1">
                Mô tả dự án &amp; yêu cầu kỹ thuật chi tiết (AI dùng để chia Sprint và tự lưu vào hồ sơ Dự án cho AI chia Task)
              </label>
              <textarea
                rows={3}
                value={projectDescription}
                onChange={(e) => setProjectDescription(e.target.value)}
                placeholder="Mô tả các module chức năng, tích hợp bên thứ 3 (SSO, thanh toán, ERP), yêu cầu hiệu năng/bảo mật..."
                className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white text-xs text-slate-800 leading-relaxed focus:border-blue-600 focus:ring-2 focus:ring-blue-100 outline-none resize-y"
              />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-12 gap-3 items-end">
              <div className="sm:col-span-3">
                <label className="block text-[11px] font-bold text-slate-700 mb-1">Độ dài mỗi Sprint</label>
                <select
                  value={sprintDurationWeeks}
                  onChange={(e) => setSprintDurationWeeks(Number(e.target.value))}
                  className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white text-xs font-semibold text-slate-800"
                >
                  <option value={1}>1 tuần / Sprint</option>
                  <option value={2}>2 tuần / Sprint (Khuyến nghị)</option>
                  <option value={3}>3 tuần / Sprint</option>
                  <option value={4}>4 tuần / Sprint</option>
                </select>
              </div>
              <div className="sm:col-span-3">
                <label className="block text-[11px] font-bold text-slate-700 mb-1">Ngày khởi chạy dự án</label>
                <input
                  type="date"
                  value={startDate}
                  onChange={(e) => setStartDate(e.target.value)}
                  className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white text-xs text-slate-800"
                />
              </div>
              <div className="sm:col-span-4">
                <label className="block text-[11px] font-bold text-slate-700 mb-1">
                  Gợi ý ưu tiên thêm cho AI (tùy chọn)
                </label>
                <input
                  type="text"
                  value={extraGuidance}
                  onChange={(e) => setExtraGuidance(e.target.value)}
                  placeholder="VD: Ưu tiên xong API thanh toán ở Sprint 1..."
                  className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white text-xs text-slate-800"
                />
              </div>
              <div className="sm:col-span-2">
                <button
                  type="button"
                  disabled={planning || uploadingDoc}
                  onClick={handleGenerateAiPlan}
                  className="w-full inline-flex items-center justify-center gap-1.5 px-3 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer disabled:opacity-60"
                >
                  {planning ? <Loader2 size={14} className="animate-spin" /> : <Sparkles size={14} />}
                  <span>{planReady ? 'AI đề xuất lại' : 'AI chia Sprint'}</span>
                </button>
              </div>
            </div>

            {aiNote && (
              <div className="rounded-lg bg-white border border-blue-200 px-3 py-2 text-xs text-blue-950 flex items-start gap-2">
                <CheckCircle2 size={14} className="text-emerald-600 shrink-0 mt-0.5" />
                <span>
                  <strong>{generatedByAi ? 'Đề xuất từ AI Gemini:' : 'Gợi ý chuẩn hóa:'}</strong> {aiNote}
                  {analyzedDocsInfo.count > 0 && (
                    <span className="ml-1.5 inline-flex items-center px-2 py-0.5 rounded-full bg-indigo-50 border border-indigo-200 text-[11px] font-bold text-indigo-800 tabular-nums">
                      Đã đọc {analyzedDocsInfo.count} tài liệu ({analyzedDocsInfo.chars.toLocaleString('vi-VN')} ký tự)
                    </span>
                  )}
                </span>
              </div>
            )}
          </div>

          {errorMsg && (
            <div className="rounded-xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs text-rose-800 flex items-center gap-2">
              <AlertTriangle size={15} className="text-rose-600 shrink-0" />
              <span>{errorMsg}</span>
            </div>
          )}

          {/* Bước 2: Thông tin Dự án & Chỉnh sửa Sprints/Milestones */}
          {planReady ? (
            <div className="space-y-5">
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
                <div>
                  <label className="block text-xs font-bold text-slate-700 mb-1">Mã Dự án *</label>
                  <input
                    required
                    value={projectCode}
                    onChange={(e) => setProjectCode(e.target.value.toUpperCase())}
                    placeholder="PRJ-HD2026-01"
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs font-mono font-bold text-slate-900"
                  />
                </div>
                <div className="sm:col-span-2">
                  <label className="block text-xs font-bold text-slate-700 mb-1">Tên Dự án Công nghệ *</label>
                  <input
                    required
                    value={projectName}
                    onChange={(e) => setProjectName(e.target.value)}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs font-semibold text-slate-900"
                  />
                </div>
                <div>
                  <label className="block text-xs font-bold text-slate-700 mb-1">Ngày kết thúc dự kiến *</label>
                  <input
                    required
                    type="date"
                    value={endDate}
                    onChange={(e) => setEndDate(e.target.value)}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs text-slate-900"
                  />
                </div>
                <div>
                  <label className="block text-xs font-bold text-slate-700 mb-1">Tổng công sức ước tính (ngày công)</label>
                  <input
                    type="number"
                    min="0.1"
                    step="0.01"
                    value={estimatedEffortDays}
                    onChange={(e) => setEstimatedEffortDays(e.target.value)}
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs text-slate-900"
                  />
                </div>
                <div>
                  <label className="block text-xs font-bold text-slate-700 mb-1">
                    Ngân sách nhân công (VNĐ — tùy chọn)
                  </label>
                  <input
                    type="text"
                    value={budgetStr}
                    onChange={(e) => setBudgetStr(formatVndInput(e.target.value))}
                    placeholder="Để trống để Tài chính đặt sau"
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs text-slate-900"
                  />
                </div>
                <div className="sm:col-span-3">
                  <label className="block text-xs font-bold text-slate-700 mb-1">
                    Công nghệ sử dụng (Tech Stack — cách nhau bằng dấu phẩy)
                  </label>
                  <input
                    value={techStackText}
                    onChange={(e) => setTechStackText(e.target.value)}
                    placeholder="Java Spring Boot, React, MySQL, Docker..."
                    className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs text-slate-900"
                  />
                </div>
              </div>

              {/* Danh sách Sprint có thể chỉnh sửa */}
              <div className="space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <h3 className="text-sm font-extrabold text-slate-900 flex items-center gap-2">
                    <Layers size={16} className="text-blue-600" />
                    <span>Lộ trình Agile Scrum ({sprints.length} Sprint CORE) — Chỉnh sửa trước khi lưu</span>
                  </h3>
                  <button
                    type="button"
                    onClick={addSprint}
                    className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold cursor-pointer"
                  >
                    <Plus size={14} />
                    <span>Thêm Sprint</span>
                  </button>
                </div>

                {sprints.map((sp, sIdx) => {
                  const sumWeight = (sp.milestones || []).reduce(
                    (acc, m) => acc + (Number(m.weightPercent) || 0),
                    0
                  );
                  const weightInvalid = sumWeight > 100;
                  return (
                    <div
                      key={sIdx}
                      className={`rounded-2xl border p-4 space-y-3 ${
                        weightInvalid ? 'border-rose-300 bg-rose-50/30' : 'border-slate-200 bg-white'
                      }`}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex items-center gap-2">
                          <span className="px-2.5 py-0.5 rounded-lg bg-[#0F2557] text-white font-mono text-[11px] font-bold">
                            SP-{sIdx + 1}
                          </span>
                          <span
                            className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border tabular-nums ${
                              weightInvalid
                                ? 'bg-rose-100 text-rose-800 border-rose-300'
                                : sumWeight === 100
                                ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                                : 'bg-amber-50 text-amber-800 border-amber-200'
                            }`}
                          >
                            Trọng số Sprint: {sumWeight}% / 100%
                          </span>
                        </div>
                        {sprints.length > 1 && (
                          <button
                            type="button"
                            onClick={() => removeSprint(sIdx)}
                            className="p-1 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 cursor-pointer"
                            title="Xóa Sprint này"
                          >
                            <Trash2 size={14} />
                          </button>
                        )}
                      </div>

                      <div className="grid grid-cols-1 sm:grid-cols-12 gap-2.5">
                        <div className="sm:col-span-5">
                          <label className="block text-[11px] font-semibold text-slate-600 mb-0.5">Tên Sprint *</label>
                          <input
                            value={sp.name}
                            onChange={(e) => updateSprintField(sIdx, 'name', e.target.value)}
                            className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs font-semibold text-slate-900"
                          />
                        </div>
                        <div className="sm:col-span-3">
                          <label className="block text-[11px] font-semibold text-slate-600 mb-0.5">Từ ngày</label>
                          <input
                            type="date"
                            value={sp.startDate || ''}
                            onChange={(e) => updateSprintField(sIdx, 'startDate', e.target.value)}
                            className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs text-slate-900"
                          />
                        </div>
                        <div className="sm:col-span-2">
                          <label className="block text-[11px] font-semibold text-slate-600 mb-0.5">Đến ngày</label>
                          <input
                            type="date"
                            value={sp.endDate || ''}
                            onChange={(e) => updateSprintField(sIdx, 'endDate', e.target.value)}
                            className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs text-slate-900"
                          />
                        </div>
                        <div className="sm:col-span-2">
                          <label className="block text-[11px] font-semibold text-slate-600 mb-0.5">Ngày công</label>
                          <input
                            type="number"
                            min="0.1"
                            step="0.01"
                            value={sp.plannedEffortDays}
                            onChange={(e) => updateSprintField(sIdx, 'plannedEffortDays', e.target.value)}
                            className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs text-slate-900"
                          />
                        </div>
                        <div className="sm:col-span-12">
                          <label className="block text-[11px] font-semibold text-slate-600 mb-0.5">Mục tiêu Sprint (Sprint Goal)</label>
                          <input
                            value={sp.goal || ''}
                            onChange={(e) => updateSprintField(sIdx, 'goal', e.target.value)}
                            className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 text-xs text-slate-800"
                          />
                        </div>
                      </div>

                      {/* Milestones trong Sprint */}
                      <div className="space-y-2 pt-2 border-t border-slate-100">
                        <div className="flex items-center justify-between">
                          <span className="text-[11px] font-bold text-slate-600 flex items-center gap-1">
                            <Flag size={12} className="text-blue-600" />
                            <span>Các mốc Milestone trong Sprint ({sp.milestones.length})</span>
                          </span>
                          <button
                            type="button"
                            onClick={() => addMilestone(sIdx)}
                            className="text-[11px] font-bold text-blue-700 hover:underline inline-flex items-center gap-1 cursor-pointer"
                          >
                            <Plus size={12} />
                            <span>Thêm Milestone</span>
                          </button>
                        </div>

                        {sp.milestones.map((ms, mIdx) => (
                          <div
                            key={mIdx}
                            className="grid grid-cols-1 sm:grid-cols-12 gap-2 items-center bg-slate-50/90 border border-slate-200/80 rounded-xl p-2.5"
                          >
                            <div className="sm:col-span-4">
                              <input
                                value={ms.title}
                                onChange={(e) => updateMilestoneField(sIdx, mIdx, 'title', e.target.value)}
                                placeholder="Tên Milestone..."
                                className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-semibold text-slate-900"
                              />
                            </div>
                            <div className="sm:col-span-4">
                              <input
                                value={ms.description || ''}
                                onChange={(e) => updateMilestoneField(sIdx, mIdx, 'description', e.target.value)}
                                placeholder="Mô tả phạm vi bàn giao..."
                                className="w-full px-2.5 py-1.5 rounded-lg border border-slate-300 bg-white text-xs text-slate-700"
                              />
                            </div>
                            <div className="sm:col-span-2">
                              <input
                                type="date"
                                value={ms.dueDate || ''}
                                onChange={(e) => updateMilestoneField(sIdx, mIdx, 'dueDate', e.target.value)}
                                className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs text-slate-800"
                              />
                            </div>
                            <div className="sm:col-span-1">
                              <input
                                type="number"
                                min="0"
                                max="100"
                                value={ms.weightPercent}
                                onChange={(e) => updateMilestoneField(sIdx, mIdx, 'weightPercent', e.target.value)}
                                title="Trọng số (%)"
                                className="w-full px-2 py-1.5 rounded-lg border border-slate-300 bg-white text-xs font-bold text-center text-[#0F2557]"
                              />
                            </div>
                            <div className="sm:col-span-1 flex justify-end">
                              {sp.milestones.length > 1 && (
                                <button
                                  type="button"
                                  onClick={() => removeMilestone(sIdx, mIdx)}
                                  className="p-1.5 text-slate-400 hover:text-rose-600 rounded-lg hover:bg-rose-50 cursor-pointer"
                                  title="Xóa Milestone"
                                >
                                  <Trash2 size={13} />
                                </button>
                              )}
                            </div>
                          </div>
                        ))}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          ) : (
            <div className="rounded-2xl border border-dashed border-blue-200 bg-slate-50/70 py-10 px-6 text-center space-y-3.5">
              <Sparkles size={28} className="mx-auto text-blue-600" />
              <p className="text-sm font-bold text-slate-800">
                Chọn cách lập lộ trình Agile Scrum cho dự án từ Hợp đồng
              </p>
              <p className="text-xs text-slate-500 max-w-xl mx-auto">
                Dùng <strong>AI chia Sprint</strong> để tự động phân tích Tài liệu BRD/SRS, Mô tả dự án &amp; Thời hạn hợp đồng (mỗi Sprint ≥ 3 Milestone, tổng 100%) — hoặc tự lập kế hoạch từ đầu theo ý bạn.
              </p>
              <div className="flex flex-wrap items-center justify-center gap-2.5 pt-1">
                <button
                  type="button"
                  disabled={planning || uploadingDoc}
                  onClick={handleGenerateAiPlan}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer disabled:opacity-60"
                >
                  {planning ? <Loader2 size={14} className="animate-spin" /> : <Sparkles size={14} />}
                  <span>AI chia Sprint tự động</span>
                </button>
                <button
                  type="button"
                  disabled={planning || uploadingDoc}
                  onClick={handleStartManualPlan}
                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-white hover:bg-blue-50 text-[#0F2557] border border-blue-300 text-xs font-bold shadow-2xs transition cursor-pointer disabled:opacity-60"
                >
                  <Plus size={14} />
                  <span>Thêm Sprint thủ công</span>
                </button>
              </div>
            </div>
          )}

          {/* Footer Buttons */}
          <div className="flex items-center justify-end gap-2.5 pt-4 border-t border-slate-200">
            <button
              type="button"
              disabled={saving || planning}
              onClick={onClose}
              className="px-4 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-50 text-xs font-bold text-slate-700 cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={!planReady || saving || planning}
              className="inline-flex items-center gap-2 px-5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-sm transition cursor-pointer disabled:opacity-50"
            >
              {saving ? <Loader2 size={14} className="animate-spin" /> : <Rocket size={14} />}
              <span>{saving ? 'Đang khởi tạo...' : 'Xác nhận Khởi tạo Dự án Công nghệ'}</span>
            </button>
          </div>
        </form>
      </div>
    </div>,
    document.body
  );
}
