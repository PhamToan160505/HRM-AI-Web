import React, { useCallback, useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import {
  CheckCircle2,
  RotateCcw,
  Plus,
  Send,
  ExternalLink,
  Layers,
  GitPullRequest,
  Activity,
  X,
  Loader2,
  XCircle,
  AlertCircle,
  Upload,
  FileText,
  Download,
} from 'lucide-react';
import api from '../../services/api';
import { useToast } from '../../components/common/Toast';
import useRealtimeSync from '../../hooks/useRealtimeSync';
import { money, dateText } from './salesUtils';
import { isValidHttpUrl, formatVndInput, parseVndInput } from '../tech/techHelpers';
import { buttonClass, primaryClass, inputClass } from './SalesComponents';

/**
 * Kiểm tra ô Căn cứ / Biên bản xác nhận của khách (cho phép nhập đoạn văn bản chi tiết HOẶC đường link hợp lệ).
 */
function validateClientEvidenceText(raw, fieldLabel) {
  const clean = String(raw || '').trim();
  if (!clean) {
    return `Vui lòng nhập ${fieldLabel} (đoạn mô tả biên bản/email xác nhận hoặc đường link tài liệu).`;
  }
  if (clean.length < 5) {
    return `${fieldLabel} cần tối thiểu 5 ký tự có nghĩa.`;
  }
  if (clean.length > 1000) {
    return `${fieldLabel} tối đa 1.000 ký tự.`;
  }
  const alnumMatches = clean.match(/[\p{L}\p{N}]/gu) || [];
  if (alnumMatches.length < 3) {
    return `${fieldLabel} cần có nội dung chữ hoặc số rõ ràng (không chỉ gồm ký tự đặc biệt).`;
  }
  // Nếu người dùng dán trực tiếp 1 chuỗi dạng đường link (bắt đầu bằng http(s):// và không có khoảng trắng) -> kiểm tra chuẩn URL
  if (/^https?:\/\//i.test(clean) && !/\s/.test(clean) && !isValidHttpUrl(clean)) {
    return `Đường link trong mục ${fieldLabel} chưa đúng định dạng hợp lệ (VD: https://drive.google.com/...).`;
  }
  return '';
}

const isPureValidUrl = (raw) => {
  const clean = String(raw || '').trim();
  return /^https?:\/\/\S+$/i.test(clean) && isValidHttpUrl(clean);
};

const ALLOWED_CR_DOC_EXTS = ['docx', 'pdf', 'txt', 'md'];
const MAX_CR_DOC_BYTES = 5 * 1024 * 1024;

function validateCrDocFile(file) {
  if (!file) {
    return 'Vui lòng tải lên tệp tài liệu mô tả chi tiết yêu cầu của khách hàng (.docx, .pdf, .txt, .md).';
  }
  const ext = String(file.name || '').split('.').pop()?.toLowerCase() || '';
  if (!ALLOWED_CR_DOC_EXTS.includes(ext)) {
    return 'Chỉ hỗ trợ tệp tài liệu định dạng .docx, .pdf, .txt hoặc .md.';
  }
  if (file.size <= 0) {
    return 'Tệp tài liệu trống, vui lòng chọn tệp hợp lệ.';
  }
  if (file.size > MAX_CR_DOC_BYTES) {
    return 'Dung lượng tệp tài liệu không được vượt quá 5 MB.';
  }
  return '';
}

function formatFileSizeCompact(bytes) {
  const n = Number(bytes || 0);
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(2)} MB`;
}

const HEALTH_META = {
  ON_TRACK: { label: 'Đúng tiến độ', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  AT_RISK: { label: 'Có rủi ro', badge: 'bg-amber-50 text-amber-800 border-amber-200' },
  DELAYED: { label: 'Chậm mốc', badge: 'bg-rose-50 text-rose-800 border-rose-200' },
  DELIVERED: { label: 'Đã hoàn tất bàn giao', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
};

const SPRINT_ST = {
  PLANNED: { label: 'Kế hoạch', badge: 'bg-slate-100 text-slate-700' },
  IN_PROGRESS: { label: 'Công nghệ đang làm', badge: 'bg-blue-50 text-blue-800' },
  HANDED_OVER_TO_SALES: { label: 'Chờ KD tiếp nhận', badge: 'bg-indigo-100 text-indigo-900 font-bold' },
  SUBMITTED_TO_CLIENT: { label: 'Đã gửi khách nghiệm thu', badge: 'bg-sky-100 text-sky-900 font-bold' },
  CLIENT_ACCEPTED: { label: 'Khách đã nghiệm thu', badge: 'bg-emerald-100 text-emerald-900 font-bold' },
  REWORK_REQUIRED: { label: 'Đã trả về sửa lỗi', badge: 'bg-rose-100 text-rose-800' },
};

const CR_ST = {
  PENDING_TECH_ESTIMATE: { label: 'Chờ Công nghệ thẩm định', badge: 'bg-amber-50 text-amber-800 border-amber-200' },
  TECH_ESTIMATED: { label: 'Công nghệ đã ước lượng', badge: 'bg-sky-50 text-sky-800 border-sky-200' },
  PRICING_QUOTED: { label: 'Đã gửi báo giá phụ lục', badge: 'bg-indigo-50 text-indigo-800 border-indigo-200' },
  CLIENT_APPROVED: { label: 'Khách đã duyệt', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  READY_FOR_SPRINT: { label: 'Đã gửi CN tạo Sprint CR', badge: 'bg-emerald-100 text-emerald-900 border-emerald-300' },
  SCHEDULED_IN_SPRINT: { label: 'CN đang triển khai Sprint CR', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  CLIENT_REJECTED: { label: 'Khách từ chối', badge: 'bg-rose-50 text-rose-800 border-rose-200' },
  CANCELLED: { label: 'Đã hủy', badge: 'bg-slate-100 text-slate-600 border-slate-200' },
};

/**
 * Module S5: Khối hiển thị Tiến độ Triển khai thực tế của Phòng Công nghệ nhúng trong chi tiết Hợp đồng Kinh doanh.
 */
export function ContractDeliveryBlock({ delivery }) {
  if (!delivery) {
    return (
      <div className="rounded-xl border border-dashed border-slate-200 bg-slate-50 p-3.5 text-xs text-slate-500">
        Hợp đồng này chưa được Phòng Công nghệ khởi tạo Dự án triển khai (sau khi bàn giao &amp; tiếp nhận, dự án sẽ hiện tiến độ thực tế tại đây).
      </div>
    );
  }
  const h = HEALTH_META[delivery.deliveryHealth] || HEALTH_META.ON_TRACK;
  return (
    <div className="rounded-xl border border-blue-200 bg-blue-50/40 p-4 space-y-3 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2 font-bold text-[#0F2557]">
          <Activity size={15} className="text-blue-600" />
          <span>
            Tiến độ Triển khai Phòng Công nghệ · {delivery.projectCode} ({delivery.projectName})
          </span>
        </div>
        <span className={`px-2.5 py-0.5 rounded-full border font-bold text-[11px] ${h.badge}`}>{h.label}</span>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 tabular-nums">
        <div className="rounded-lg bg-white border border-slate-200 p-2.5">
          <span className="text-[10px] text-slate-500 block">Tiến độ tổng dự án</span>
          <strong className="text-base text-[#0F2557]">{delivery.actualProgressPercent}%</strong>
        </div>
        <div className="rounded-lg bg-white border border-slate-200 p-2.5">
          <span className="text-[10px] text-slate-500 block">Sprint nghiệm thu</span>
          <strong className="text-base text-emerald-700">
            {delivery.acceptedSprintsCount}/{delivery.totalSprintsCount}
          </strong>
        </div>
        <div className="rounded-lg bg-white border border-slate-200 p-2.5">
          <span className="text-[10px] text-slate-500 block">Tech Lead / Đội ngũ</span>
          <strong className="text-slate-900 truncate block">{delivery.techLeadName}</strong>
          <span className="text-[10px] text-slate-500">{delivery.teamSize} kỹ sư</span>
        </div>
        <div className="rounded-lg bg-white border border-slate-200 p-2.5">
          <span className="text-[10px] text-slate-500 block">Ngày công duyệt / Dự toán</span>
          <strong className="text-slate-900">
            {delivery.approvedManDays} / {delivery.estimatedEffortDays ?? '—'} MD
          </strong>
          {delivery.effortBurnPercent != null && (
            <span className="block text-[10px] text-slate-500">Đã dùng {delivery.effortBurnPercent}%</span>
          )}
        </div>
      </div>

      {(delivery.milestones || []).length > 0 && (
        <div className="space-y-1.5">
          <p className="font-bold text-slate-700 text-[11px]">
            Các mốc bàn giao ({delivery.completedMilestonesCount}/{delivery.totalMilestonesCount} hoàn thành):
          </p>
          <div className="space-y-1 max-h-40 overflow-y-auto pr-1">
            {delivery.milestones.map((m) => (
              <div
                key={m.id}
                className="flex items-center justify-between gap-2 bg-white border border-slate-200/80 rounded-lg px-2.5 py-1.5"
              >
                <div className="min-w-0">
                  {m.sprintCode && (
                    <span className="font-mono text-[10px] font-bold text-blue-800 mr-1.5">{m.sprintCode}</span>
                  )}
                  <span className="font-semibold text-slate-800">{m.title}</span>
                </div>
                <span className="shrink-0 font-bold text-[#0F2557] tabular-nums">
                  {m.completionPercent}% · Hạn {dateText(m.dueDate)}
                </span>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

/**
 * Module S4 (Sales Side): Tab "Nghiệm thu Sprint & CR" trên SalesPage.jsx.
 * Phối hợp khép kín: Nghiệm thu Sprint (Chấp nhận / Trả về Rework / Tạo CR phát sinh) + Quản lý vòng đời Change Request.
 */
export function SalesSprintAndCrTab({ contracts = [], deliveryOverview = {}, onChanged }) {
  const toast = useToast();
  const [sprints, setSprints] = useState([]);
  const [crs, setCrs] = useState([]);
  const [loading, setLoading] = useState(true);
  const [onlyPendingSprints, setOnlyPendingSprints] = useState(false);
  const [busy, setBusy] = useState(false);

  // Modal: quyết định nghiệm thu Sprint
  const [decisionModal, setDecisionModal] = useState(null); // { sprint, decision: CLIENT_ACCEPTED | REWORK_REQUIRED }
  const [decisionNote, setDecisionNote] = useState('');
  const [decisionEvidence, setDecisionEvidence] = useState('');
  const [decisionError, setDecisionError] = useState('');

  // Modal: tạo CR mới từ Kinh doanh (hoặc từ 1 Sprint)
  const [newCrModal, setNewCrModal] = useState(null); // { contractId, projectId, sourceSprintId, label }
  const [crForm, setCrForm] = useState({ title: '', reasonCategory: 'NEW_FEATURE' });
  const [crDocFile, setCrDocFile] = useState(null);
  const [crFormError, setCrFormError] = useState('');

  // Modal: Kinh doanh báo giá / chốt khách đồng ý / từ chối CR
  const [crDecisionModal, setCrDecisionModal] = useState(null); // { cr, decision }
  const [crFee, setCrFee] = useState('');
  const [crSalesNote, setCrSalesNote] = useState('');
  const [crEvidence, setCrEvidence] = useState('');
  const [crDecisionError, setCrDecisionError] = useState('');

  const loadData = useCallback(async (silent = false) => {
    try {
      if (!silent) setLoading(true);
      const [spRes, crRes] = await Promise.all([
        api.get('/api/tech-sales/sales/sprint-acceptances').catch(() => ({ data: { data: [] } })),
        api.get('/api/tech-sales/change-requests').catch(() => ({ data: { data: [] } })),
      ]);
      setSprints(spRes.data?.data || []);
      setCrs(crRes.data?.data || []);
    } finally {
      if (!silent) setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadData();
  }, [loadData]);

  useRealtimeSync(() => loadData(true), {
    events: ['hrm:sales-sync', 'hrm:tech-sync', 'hrm:notification'],
    refreshOnFocus: true,
    paused: Boolean(decisionModal || newCrModal || crDecisionModal) || busy,
    throttleMs: 350,
  });

  const linkedContracts = contracts.filter((c) => deliveryOverview[c.id]);

  const handleSprintDecision = async (sprintId, decision, note = '', clientEvidence = '') => {
    try {
      setBusy(true);
      await api.put(`/api/tech-sales/sprints/${sprintId}/acceptance`, {
        decision,
        note: note.trim() || null,
        clientEvidence: clientEvidence.trim() || null,
      });
      toast?.show(
        'Đã cập nhật nghiệm thu Sprint',
        decision === 'CLIENT_ACCEPTED'
          ? 'Đã ghi nhận khách hàng chấp nhận nghiệm thu Sprint và mở Sprint tiếp theo.'
          : decision === 'REWORK_REQUIRED'
          ? 'Đã chuyển danh sách lỗi trong phạm vi về Phòng Công nghệ chỉnh sửa.'
          : 'Đã ghi nhận đã bàn giao Sprint tới khách hàng.',
        'success'
      );
      setDecisionModal(null);
      setDecisionNote('');
      setDecisionEvidence('');
      await loadData(true);
      onChanged?.();
    } catch (err) {
      toast?.show('Lỗi cập nhật', err.response?.data?.message || 'Không thể xử lý nghiệm thu Sprint', 'error');
    } finally {
      setBusy(false);
    }
  };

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

  const handleCreateCr = async (e) => {
    e.preventDefault();
    if (!newCrModal) return;
    if (!newCrModal.projectId && !newCrModal.contractId) {
      const msg = 'Vui lòng chọn Hợp đồng / Dự án áp dụng cho Change Request.';
      setCrFormError(msg);
      toast?.show('Thiếu thông tin', msg, 'error');
      return;
    }
    if (!crForm.title.trim() || crForm.title.trim().length < 5) {
      const msg = 'Vui lòng nhập tiêu đề tính năng / yêu cầu sửa đổi (tối thiểu 5 ký tự).';
      setCrFormError(msg);
      toast?.show('Thiếu thông tin', msg, 'error');
      return;
    }
    const fileErr = validateCrDocFile(crDocFile);
    if (fileErr) {
      setCrFormError(fileErr);
      toast?.show('Tệp tài liệu chưa hợp lệ', fileErr, 'error');
      return;
    }
    setCrFormError('');
    try {
      setBusy(true);
      const fd = new FormData();
      if (newCrModal.projectId) fd.append('projectId', String(newCrModal.projectId));
      if (newCrModal.contractId) fd.append('contractId', String(newCrModal.contractId));
      if (newCrModal.sourceSprintId) fd.append('sourceSprintId', String(newCrModal.sourceSprintId));
      fd.append('title', crForm.title.trim());
      fd.append('reasonCategory', crForm.reasonCategory || 'NEW_FEATURE');
      fd.append('file', crDocFile);

      const res = await api.post('/api/tech-sales/change-requests/with-document', fd, {
        headers: { 'Content-Type': 'multipart/form-data' },
      });
      const created = res.data?.data;
      toast?.show(
        'Đã gửi Change Request kèm tài liệu sang Công nghệ',
        created?.reqDocScannedPdf
          ? 'Đã lưu tệp PDF nhưng tệp có vẻ là bản scan ảnh (ít chữ) — bạn nên bổ sung file .docx/.pdf dạng text để AI đọc tốt nhất.'
          : `Đã trích xuất ${Number(created?.reqDocCharCount || 0).toLocaleString('vi-VN')} ký tự tài liệu để Phòng Công nghệ thẩm định & AI chia Sprint/Milestone/Task.`,
        created?.reqDocScannedPdf ? 'warning' : 'success'
      );
      setNewCrModal(null);
      setCrForm({ title: '', reasonCategory: 'NEW_FEATURE' });
      setCrDocFile(null);
      setCrFormError('');
      await loadData(true);
      onChanged?.();
    } catch (err) {
      toast?.show('Lỗi tạo CR', err.response?.data?.message || 'Không thể tạo Change Request', 'error');
    } finally {
      setBusy(false);
    }
  };

  const handleSalesCrDecision = async (e) => {
    e.preventDefault();
    if (!crDecisionModal) return;
    const parsedFee = parseVndInput(crFee);
    if (crDecisionModal.decision === 'PRICING_QUOTED') {
      if (parsedFee == null) {
        const msg = 'Vui lòng nhập giá trị phụ lục phát sinh (nhập 0 nếu hỗ trợ miễn phí).';
        setCrDecisionError(msg);
        toast?.show('Thông tin chưa hợp lệ', msg, 'error');
        return;
      }
    } else if (crDecisionModal.decision === 'CLIENT_APPROVED') {
      const evErr = validateClientEvidenceText(crEvidence, 'Căn cứ khách hàng chấp thuận phụ lục');
      if (evErr) {
        setCrDecisionError(evErr);
        toast?.show('Thông tin chưa hợp lệ', evErr, 'error');
        return;
      }
    } else if (crDecisionModal.decision === 'CLIENT_REJECTED') {
      if (crSalesNote.trim().length < 5) {
        const msg = 'Vui lòng nhập rõ lý do khách hàng từ chối CR (tối thiểu 5 ký tự).';
        setCrDecisionError(msg);
        toast?.show('Thông tin chưa hợp lệ', msg, 'error');
        return;
      }
    }
    setCrDecisionError('');
    try {
      setBusy(true);
      await api.put(`/api/tech-sales/change-requests/${crDecisionModal.cr.id}/sales-decision`, {
        decision: crDecisionModal.decision,
        estimatedExtraFeeVnd: parsedFee,
        salesNote: crSalesNote.trim() || null,
        clientApprovalEvidence: crEvidence.trim() || null,
      });
      toast?.show(
        'Đã cập nhật Change Request',
        crDecisionModal.decision === 'CLIENT_APPROVED'
          ? 'Đã gửi lệnh sang Phòng Công nghệ để tạo Sprint CR nối tiếp & cập nhật giá trị dự án.'
          : crDecisionModal.decision === 'PRICING_QUOTED'
          ? 'Đã ghi nhận gửi báo giá phụ lục CR cho khách hàng.'
          : 'Đã ghi nhận kết quả CR.',
        'success'
      );
      setCrDecisionModal(null);
      setCrFee('');
      setCrSalesNote('');
      setCrEvidence('');
      await loadData(true);
      onChanged?.();
    } catch (err) {
      toast?.show('Lỗi xử lý CR', err.response?.data?.message || 'Không thể cập nhật Change Request', 'error');
    } finally {
      setBusy(false);
    }
  };

  const visibleSprints = onlyPendingSprints
    ? sprints.filter((s) => ['HANDED_OVER_TO_SALES', 'SUBMITTED_TO_CLIENT'].includes(s.status))
    : sprints;

  if (loading) {
    return (
      <div className="py-12 flex items-center justify-center gap-2 text-sm text-slate-500">
        <Loader2 size={18} className="animate-spin text-blue-700" />
        <span>Đang tải danh sách Nghiệm thu Sprint &amp; Change Request...</span>
      </div>
    );
  }

  return (
    <div className="space-y-8">
      {/* PHẦN A: BÀN GIAO NGHIỆM THU SPRINT TỪ CÔNG NGHỆ */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="flex items-center gap-2 font-bold text-slate-900">
              <Layers size={18} className="text-blue-700" />
              <span>Nghiệm thu Sprint bàn giao từ Phòng Công nghệ ({visibleSprints.length})</span>
            </h2>
            <p className="text-xs text-slate-600 mt-0.5">
              Sau mỗi Sprint, Phòng Công nghệ bàn giao để Kinh doanh gửi khách hàng nghiệm thu: Chấp nhận, Trả về sửa lỗi trong phạm vi, hoặc Mở Change Request nếu phát sinh ngoài hợp đồng.
            </p>
          </div>
          <label className="inline-flex items-center gap-2 text-xs font-semibold text-slate-700 cursor-pointer">
            <input
              type="checkbox"
              className="accent-blue-700"
              checked={onlyPendingSprints}
              onChange={(e) => setOnlyPendingSprints(e.target.checked)}
            />
            Chỉ hiện Sprint đang chờ nghiệm thu
          </label>
        </div>

        {visibleSprints.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            Chưa có Sprint nào cần nghiệm thu. Khi Phòng Công nghệ hoàn tất 100% Sprint và bấm &ldquo;Bàn giao sang Kinh doanh&rdquo;, Sprint sẽ xuất hiện tại đây.
          </div>
        ) : (
          <div className="space-y-3">
            {visibleSprints.map((sp) => {
              const st = SPRINT_ST[sp.status] || SPRINT_ST.PLANNED;
              const isAwaitingSendToClient = sp.status === 'HANDED_OVER_TO_SALES';
              const isSubmittedToClient = sp.status === 'SUBMITTED_TO_CLIENT';
              return (
                <div key={sp.sprintId} className="rounded-xl border border-slate-200 bg-white p-4 space-y-3">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="space-y-1">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-mono text-xs font-bold px-2 py-0.5 rounded bg-slate-900 text-white">
                          {sp.sprintCode}
                        </span>
                        <span className={`text-xs px-2.5 py-0.5 rounded-md ${st.badge}`}>{st.label}</span>
                        <span className="text-xs font-semibold text-blue-800">
                          HĐ {sp.contractNumber} · {sp.customerName}
                        </span>
                      </div>
                      <p className="font-bold text-slate-900 text-sm">
                        {sp.sprintName} <span className="text-slate-500 font-normal">({sp.projectCode})</span>
                      </p>
                      <p className="text-xs text-slate-600">
                        Tiến độ: <strong>{sp.progressPercent}%</strong> ({sp.completedMilestonesCount}/{sp.totalMilestonesCount} mốc) ·{' '}
                        {dateText(sp.startDate)} → {dateText(sp.endDate)} · Phụ trách KD: {sp.salesOwnerName || '—'}
                      </p>
                      {sp.handoverNote && (
                        <p className="text-xs text-slate-700 bg-slate-50 border border-slate-200 rounded-lg px-3 py-1.5">
                          <strong>Công nghệ bàn giao ({sp.handedOverByName}):</strong> {sp.handoverNote}
                          {sp.demoUrl && (
                            <a
                              href={sp.demoUrl}
                              target="_blank"
                              rel="noreferrer"
                              className="ml-2 inline-flex items-center gap-1 text-blue-700 font-semibold underline"
                            >
                              Mở Demo <ExternalLink size={11} />
                            </a>
                          )}
                        </p>
                      )}
                      {sp.clientAcceptanceEvidence && (
                        <div className="text-xs text-emerald-800 whitespace-pre-line">
                          <strong>Căn cứ nghiệm thu:</strong>{' '}
                          {isPureValidUrl(sp.clientAcceptanceEvidence) ? (
                            <a
                              href={sp.clientAcceptanceEvidence.trim()}
                              target="_blank"
                              rel="noreferrer"
                              className="inline-flex items-center gap-1 text-blue-700 font-semibold underline break-all"
                            >
                              <span>{sp.clientAcceptanceEvidence.trim()}</span>
                              <ExternalLink size={11} className="shrink-0" />
                            </a>
                          ) : (
                            sp.clientAcceptanceEvidence
                          )}
                        </div>
                      )}
                    </div>

                    <div className="flex flex-wrap items-center gap-2 shrink-0">
                      {isAwaitingSendToClient ? (
                        <button
                          type="button"
                          disabled={busy}
                          onClick={() => handleSprintDecision(sp.sprintId, 'SUBMIT_TO_CLIENT', 'Đã chuyển bản demo/nghiệm thu tới khách hàng.')}
                          className="inline-flex items-center gap-1.5 rounded-lg bg-[#1E3A8A] hover:bg-blue-800 px-3.5 py-2 text-xs font-bold text-white cursor-pointer disabled:opacity-60"
                        >
                          <Send size={14} />
                          <span>Gửi khách hàng</span>
                        </button>
                      ) : (
                        <>
                          {isSubmittedToClient && (
                            <>
                              <button
                                type="button"
                                disabled={busy}
                                onClick={() => {
                                  setDecisionModal({ sprint: sp, decision: 'CLIENT_ACCEPTED' });
                                  setDecisionNote('');
                                  setDecisionEvidence('');
                                  setDecisionError('');
                                }}
                                className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 px-3 py-2 text-xs font-bold text-white cursor-pointer"
                              >
                                <CheckCircle2 size={14} />
                                <span>Khách hàng chấp nhận</span>
                              </button>
                              <button
                                type="button"
                                disabled={busy}
                                onClick={() => {
                                  setDecisionModal({ sprint: sp, decision: 'REWORK_REQUIRED' });
                                  setDecisionNote('');
                                  setDecisionEvidence('');
                                  setDecisionError('');
                                }}
                                className="inline-flex items-center gap-1.5 rounded-lg border border-rose-300 bg-rose-50 hover:bg-rose-100 px-3 py-2 text-xs font-bold text-rose-800 cursor-pointer"
                              >
                                <RotateCcw size={14} />
                                <span>Trả về sửa (Rework)</span>
                              </button>
                            </>
                          )}
                          <button
                            type="button"
                            onClick={() => {
                              setNewCrModal({
                                projectId: sp.projectId,
                                contractId: sp.contractId,
                                sourceSprintId: sp.sprintId,
                                label: `${sp.contractNumber} · ${sp.sprintCode}`,
                              });
                              setCrForm({ title: '', reasonCategory: 'NEW_FEATURE' });
                              setCrDocFile(null);
                              setCrFormError('');
                            }}
                            className={buttonClass}
                          >
                            <Plus size={14} />
                            <span>Mở Change Request</span>
                          </button>
                        </>
                      )}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* PHẦN B: CHANGE REQUESTS (YÊU CẦU PHÁT SINH NGOÀI HỢP ĐỒNG) */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="flex items-center gap-2 font-bold text-slate-900">
              <GitPullRequest size={18} className="text-blue-700" />
              <span>Yêu cầu Thay đổi Phạm vi — Change Request ({crs.length})</span>
            </h2>
            <p className="text-xs text-slate-600 mt-0.5">
              Khách yêu cầu thêm tính năng ngoài hợp đồng → Kinh doanh mở CR → Công nghệ thẩm định ngày công → Kinh doanh báo giá phụ lục → Khách đồng ý → Công nghệ mở Sprint CR nối tiếp.
            </p>
          </div>
          <button
            type="button"
            disabled={linkedContracts.length === 0}
            onClick={() => {
              const first = linkedContracts[0];
              setNewCrModal({
                contractId: first?.id || '',
                projectId: null,
                sourceSprintId: null,
                label: null,
              });
              setCrForm({ title: '', reasonCategory: 'NEW_FEATURE' });
              setCrDocFile(null);
              setCrFormError('');
            }}
            className={primaryClass}
            title={linkedContracts.length === 0 ? 'Cần có ít nhất 1 hợp đồng đã khởi tạo dự án Công nghệ' : ''}
          >
            <Plus size={15} />
            <span>Tạo Change Request</span>
          </button>
        </div>

        {crs.length === 0 ? (
          <div className="rounded-xl border border-dashed border-slate-200 bg-white p-8 text-center text-sm text-slate-500">
            Chưa có yêu cầu phát sinh (Change Request) nào.
          </div>
        ) : (
          <div className="space-y-3">
            {crs.map((cr) => {
              const st = CR_ST[cr.status] || CR_ST.PENDING_TECH_ESTIMATE;
              return (
                <div key={cr.id} className="rounded-xl border border-slate-200 bg-white p-4 space-y-2.5">
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="space-y-1 flex-1 min-w-0">
                      <div className="flex items-center gap-2 flex-wrap">
                        <span className="font-mono text-xs font-bold px-2 py-0.5 rounded bg-blue-900 text-white">
                          {cr.crCode}
                        </span>
                        <span className={`text-xs font-semibold px-2.5 py-0.5 rounded-full border ${st.badge}`}>
                          {st.label}
                        </span>
                        <span className="text-xs text-slate-600">
                          HĐ {cr.contractNumber} · {cr.customerName} ({cr.projectCode})
                        </span>
                        {cr.targetSprintCode && (
                          <span className="text-xs font-bold px-2 py-0.5 rounded bg-blue-100 text-blue-900">
                            Triển khai tại {cr.targetSprintCode}
                          </span>
                        )}
                      </div>
                      <p className="font-bold text-slate-900 text-sm">{cr.title}</p>
                      {cr.hasReqDoc ? (
                        <div className="flex flex-wrap items-center gap-2 pt-0.5">
                          <button
                            type="button"
                            onClick={() => handleDownloadCrDoc(cr)}
                            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-blue-50 hover:bg-blue-100 border border-blue-200 text-xs font-semibold text-blue-800 cursor-pointer"
                          >
                            <FileText size={13} className="text-blue-600 shrink-0" />
                            <span className="truncate max-w-[260px]">{cr.reqDocFileName}</span>
                            <Download size={12} className="shrink-0" />
                          </button>
                          <span className="text-[11px] text-slate-500 tabular-nums">
                            {formatFileSizeCompact(cr.reqDocFileSize)}
                            {cr.reqDocCharCount > 0
                              ? ` · Đã trích xuất ${Number(cr.reqDocCharCount).toLocaleString('vi-VN')} ký tự cho AI`
                              : ''}
                          </span>
                        </div>
                      ) : (
                        <p className="text-xs text-slate-600 whitespace-pre-wrap">{cr.description}</p>
                      )}
                      {cr.hasReqDoc && cr.description && (
                        <p className="text-xs text-slate-600 line-clamp-2">{cr.description}</p>
                      )}
                      <div className="flex flex-wrap gap-3 text-xs text-slate-600 pt-1">
                        <span>
                          Thẩm định Công nghệ:{' '}
                          <strong className="text-slate-900">
                            {cr.extraEffortDays ? `+${cr.extraEffortDays} ngày công` : 'Đang chờ thẩm định'}
                          </strong>
                          {cr.scheduleImpactDays ? ` (+${cr.scheduleImpactDays} ngày lịch)` : ''}
                        </span>
                        {cr.estimatedExtraFeeVnd != null && (
                          <span>
                            Phụ lục báo giá: <strong className="text-blue-800">{money(cr.estimatedExtraFeeVnd)}</strong>
                          </span>
                        )}
                      </div>
                      {cr.techAssessmentNote && (
                        <p className="text-xs text-slate-600 italic">Đánh giá Công nghệ: {cr.techAssessmentNote}</p>
                      )}
                      {cr.clientApprovalEvidence && (
                        <p className="text-xs text-emerald-800">
                          <strong>Căn cứ khách đồng ý:</strong> {cr.clientApprovalEvidence}
                        </p>
                      )}
                    </div>

                    <div className="flex flex-wrap items-center gap-2 shrink-0">
                      {cr.status === 'TECH_ESTIMATED' && (
                        <button
                          type="button"
                          onClick={() => {
                            setCrDecisionModal({ cr, decision: 'PRICING_QUOTED' });
                            setCrFee(cr.estimatedExtraFeeVnd != null ? formatVndInput(Number(cr.estimatedExtraFeeVnd)) : '');
                            setCrSalesNote('');
                            setCrEvidence('');
                            setCrDecisionError('');
                          }}
                          className={buttonClass}
                        >
                          Báo giá phụ lục
                        </button>
                      )}
                      {(cr.status === 'TECH_ESTIMATED' || cr.status === 'PRICING_QUOTED') && (
                        <>
                          <button
                            type="button"
                            onClick={() => {
                              setCrDecisionModal({ cr, decision: 'CLIENT_APPROVED' });
                              setCrFee(cr.estimatedExtraFeeVnd != null ? formatVndInput(Number(cr.estimatedExtraFeeVnd)) : '');
                              setCrSalesNote('');
                              setCrEvidence('');
                              setCrDecisionError('');
                            }}
                            className="inline-flex items-center gap-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 px-3 py-2 text-xs font-bold text-white cursor-pointer"
                          >
                            <CheckCircle2 size={14} />
                            <span>Khách đồng ý → Gửi CN tạo Sprint</span>
                          </button>
                          <button
                            type="button"
                            onClick={() => {
                              setCrDecisionModal({ cr, decision: 'CLIENT_REJECTED' });
                              setCrFee('');
                              setCrSalesNote('');
                              setCrEvidence('');
                              setCrDecisionError('');
                            }}
                            className="inline-flex items-center gap-1.5 rounded-lg border border-rose-300 bg-rose-50 hover:bg-rose-100 px-3 py-2 text-xs font-bold text-rose-800 cursor-pointer"
                          >
                            <XCircle size={14} />
                            <span>Khách từ chối</span>
                          </button>
                        </>
                      )}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>

      {/* Modal Quyết định Nghiệm thu Sprint */}
      {decisionModal &&
        createPortal(
          <div data-tech-modal="true" className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60">
            <div role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()} className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden">
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <h3 className="text-sm font-bold text-slate-900">
                  {decisionModal.decision === 'CLIENT_ACCEPTED'
                    ? `Xác nhận khách nghiệm thu ${decisionModal.sprint.sprintCode}`
                    : `Trả về sửa lỗi trong phạm vi — ${decisionModal.sprint.sprintCode}`}
                </h3>
                <button type="button" onClick={() => setDecisionModal(null)} className="p-1 text-slate-400 hover:text-slate-700 cursor-pointer">
                  <X size={17} />
                </button>
              </div>
              <form
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  if (decisionModal.decision === 'CLIENT_ACCEPTED') {
                    const evErr = validateClientEvidenceText(decisionEvidence, 'Căn cứ / Biên bản nghiệm thu của khách');
                    if (evErr) {
                      setDecisionError(evErr);
                      toast?.show('Thông tin chưa hợp lệ', evErr, 'error');
                      return;
                    }
                  } else if (decisionModal.decision === 'REWORK_REQUIRED') {
                    if (decisionNote.trim().length < 5) {
                      const msg = 'Vui lòng mô tả rõ danh sách lỗi / thiếu sót cần Phòng Công nghệ chỉnh sửa (tối thiểu 5 ký tự).';
                      setDecisionError(msg);
                      toast?.show('Thông tin chưa hợp lệ', msg, 'error');
                      return;
                    }
                  }
                  setDecisionError('');
                  handleSprintDecision(decisionModal.sprint.sprintId, decisionModal.decision, decisionNote, decisionEvidence);
                }}
                className="p-5 space-y-3 text-sm"
              >
                {decisionModal.decision === 'CLIENT_ACCEPTED' && (
                  <div className="space-y-1">
                    <div className="flex items-center justify-between gap-2">
                      <label className="block font-semibold text-slate-700">
                        Căn cứ / Biên bản nghiệm thu của khách <span className="text-rose-500">*</span>
                      </label>
                      <span className="text-[11px] text-slate-400 tabular-nums">{decisionEvidence.length}/1000</span>
                    </div>
                    <textarea
                      rows={3}
                      maxLength={1000}
                      value={decisionEvidence}
                      onChange={(e) => {
                        const next = e.target.value;
                        setDecisionEvidence(next);
                        if (decisionError && !validateClientEvidenceText(next, 'Căn cứ / Biên bản nghiệm thu của khách')) {
                          setDecisionError('');
                        }
                      }}
                      onBlur={() => {
                        if (decisionEvidence.trim()) {
                          setDecisionError(validateClientEvidenceText(decisionEvidence, 'Căn cứ / Biên bản nghiệm thu của khách'));
                        }
                      }}
                      placeholder="Nhập đoạn mô tả biên bản nghiệm thu / nội dung email khách hàng xác nhận (ngày ký, người đại diện) hoặc dán đường link biên bản ký..."
                      aria-invalid={Boolean(decisionError)}
                      className={`${inputClass} resize-y ${
                        decisionError ? 'border-rose-400 bg-rose-50/40 focus:border-rose-500' : ''
                      }`}
                    />
                    {decisionError && (
                      <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                        <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                        <span>{decisionError}</span>
                      </p>
                    )}
                  </div>
                )}
                <div className="space-y-1">
                  <label className="block font-semibold text-slate-700">
                    {decisionModal.decision === 'CLIENT_ACCEPTED'
                      ? 'Ghi chú bổ sung (tùy chọn)'
                      : 'Danh sách lỗi / thiếu sót cần Phòng Công nghệ chỉnh sửa *'}
                  </label>
                  <textarea
                    rows={3}
                    maxLength={2000}
                    value={decisionNote}
                    onChange={(e) => {
                      const next = e.target.value;
                      setDecisionNote(next);
                      if (decisionModal.decision === 'REWORK_REQUIRED' && decisionError && next.trim().length >= 5) {
                        setDecisionError('');
                      }
                    }}
                    placeholder={
                      decisionModal.decision === 'REWORK_REQUIRED'
                        ? 'Mô tả rõ các điểm chưa khớp phạm vi hợp đồng để team Công nghệ sửa...'
                        : 'Ghi chú thêm cho đội kỹ thuật...'
                    }
                    className={`${inputClass} ${
                      decisionModal.decision === 'REWORK_REQUIRED' && decisionError
                        ? 'border-rose-400 bg-rose-50/40 focus:border-rose-500'
                        : ''
                    }`}
                  />
                  {decisionModal.decision === 'REWORK_REQUIRED' && decisionError && (
                    <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                      <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                      <span>{decisionError}</span>
                    </p>
                  )}
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button type="button" onClick={() => setDecisionModal(null)} className={buttonClass}>
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busy}
                    className={
                      decisionModal.decision === 'CLIENT_ACCEPTED'
                        ? 'rounded-lg bg-emerald-600 hover:bg-emerald-700 px-4 py-2 text-sm font-bold text-white cursor-pointer'
                        : 'rounded-lg bg-rose-600 hover:bg-rose-700 px-4 py-2 text-sm font-bold text-white cursor-pointer'
                    }
                  >
                    Xác nhận
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Tạo Change Request mới từ Kinh doanh */}
      {newCrModal &&
        createPortal(
          <div data-tech-modal="true" className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60">
            <div role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()} className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden">
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <div>
                  <h3 className="text-sm font-bold text-slate-900">Tạo Yêu cầu Thay đổi Phạm vi (Change Request)</h3>
                  {newCrModal.label && <p className="text-xs text-slate-500">Phát sinh từ: {newCrModal.label}</p>}
                </div>
                <button type="button" onClick={() => setNewCrModal(null)} className="p-1 text-slate-400 hover:text-slate-700 cursor-pointer">
                  <X size={17} />
                </button>
              </div>
              <form noValidate onSubmit={handleCreateCr} className="p-5 space-y-3 text-sm">
                {!newCrModal.projectId && (
                  <div>
                    <label className="block font-semibold text-slate-700 mb-1">Hợp đồng / Dự án áp dụng *</label>
                    <select
                      required
                      value={newCrModal.contractId}
                      onChange={(e) => {
                        setNewCrModal((p) => ({ ...p, contractId: e.target.value }));
                        if (crFormError) setCrFormError('');
                      }}
                      className={inputClass}
                    >
                      <option value="">Chọn hợp đồng đã có dự án...</option>
                      {linkedContracts.map((c) => (
                        <option key={c.id} value={c.id}>
                          {c.contract_number} · {c.customer_name} ({deliveryOverview[c.id]?.projectCode})
                        </option>
                      ))}
                    </select>
                  </div>
                )}
                <div>
                  <label className="block font-semibold text-slate-700 mb-1">Tiêu đề tính năng / yêu cầu sửa đổi *</label>
                  <input
                    required
                    value={crForm.title}
                    onChange={(e) => {
                      setCrForm((p) => ({ ...p, title: e.target.value }));
                      if (crFormError) setCrFormError('');
                    }}
                    placeholder="VD: Bổ sung đăng nhập SSO Azure AD..."
                    className={inputClass}
                  />
                </div>
                <div>
                  <label className="block font-semibold text-slate-700 mb-1">Loại thay đổi</label>
                  <select
                    value={crForm.reasonCategory}
                    onChange={(e) => setCrForm((p) => ({ ...p, reasonCategory: e.target.value }))}
                    className={inputClass}
                  >
                    <option value="NEW_FEATURE">Thêm tính năng mới ngoài hợp đồng</option>
                    <option value="SCOPE_MODIFICATION">Sửa đổi yêu cầu đã chốt</option>
                    <option value="THIRD_PARTY_INTEGRATION">Tích hợp hệ thống bên thứ 3</option>
                    <option value="TIMELINE_CHANGE">Thay đổi tiến độ / ưu tiên</option>
                  </select>
                </div>
                <div className="space-y-1.5">
                  <label className="block font-semibold text-slate-700">
                    Tài liệu mô tả chi tiết yêu cầu của khách hàng <span className="text-rose-500">*</span>
                  </label>
                  {crDocFile ? (
                    <div className="flex items-center justify-between gap-2.5 px-3.5 py-2.5 rounded-xl border border-blue-200 bg-blue-50/70 text-xs">
                      <div className="flex items-center gap-2 min-w-0">
                        <FileText size={16} className="text-blue-700 shrink-0" />
                        <div className="min-w-0">
                          <p className="font-bold text-slate-900 truncate">{crDocFile.name}</p>
                          <p className="text-[11px] text-slate-600">{formatFileSizeCompact(crDocFile.size)} · Sẵn sàng trích xuất cho AI</p>
                        </div>
                      </div>
                      <button
                        type="button"
                        onClick={() => setCrDocFile(null)}
                        className="px-2.5 py-1 rounded-lg text-[11px] font-bold text-rose-700 bg-white border border-rose-200 hover:bg-rose-50 cursor-pointer shrink-0"
                      >
                        Đổi tệp
                      </button>
                    </div>
                  ) : (
                    <label
                      className={`flex flex-col items-center justify-center gap-1.5 rounded-xl border-2 border-dashed px-4 py-5 text-center cursor-pointer transition ${
                        crFormError
                          ? 'border-rose-300 bg-rose-50/40 hover:bg-rose-50/70'
                          : 'border-slate-300 bg-slate-50/60 hover:border-blue-400 hover:bg-blue-50/40'
                      }`}
                    >
                      <Upload size={20} className="text-blue-600" />
                      <span className="text-xs font-bold text-slate-800">
                        Chọn tệp tài liệu mô tả chi tiết (.docx, .pdf, .txt, .md)
                      </span>
                      <span className="text-[11px] text-slate-500">
                        Tối đa 5 MB · Hệ thống tự trích xuất toàn văn cho Phòng Công nghệ thẩm định &amp; AI chia Sprint / Milestone / Task
                      </span>
                      <input
                        type="file"
                        accept=".docx,.pdf,.txt,.md"
                        className="hidden"
                        onChange={(e) => {
                          const picked = e.target.files?.[0] || null;
                          e.target.value = '';
                          if (!picked) return;
                          const err = validateCrDocFile(picked);
                          if (err) {
                            setCrDocFile(null);
                            setCrFormError(err);
                            toast?.show('Tệp không hợp lệ', err, 'error');
                          } else {
                            setCrDocFile(picked);
                            setCrFormError('');
                          }
                        }}
                      />
                    </label>
                  )}
                  {crFormError && (
                    <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                      <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                      <span>{crFormError}</span>
                    </p>
                  )}
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button type="button" onClick={() => setNewCrModal(null)} className={buttonClass}>
                    Hủy
                  </button>
                  <button type="submit" disabled={busy} className={primaryClass}>
                    {busy ? 'Đang tải & gửi...' : 'Gửi Phòng Công nghệ thẩm định'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}

      {/* Modal Kinh doanh Báo giá / Chốt CR với khách */}
      {crDecisionModal &&
        createPortal(
          <div data-tech-modal="true" className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60">
            <div role="dialog" aria-modal="true" onClick={(e) => e.stopPropagation()} className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden">
              <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between">
                <h3 className="text-sm font-bold text-slate-900">
                  {crDecisionModal.decision === 'PRICING_QUOTED'
                    ? `Gửi báo giá phụ lục · ${crDecisionModal.cr.crCode}`
                    : crDecisionModal.decision === 'CLIENT_APPROVED'
                    ? `Khách đồng ý ${crDecisionModal.cr.crCode} → Mở Sprint CR`
                    : `Ghi nhận khách từ chối ${crDecisionModal.cr.crCode}`}
                </h3>
                <button type="button" onClick={() => setCrDecisionModal(null)} className="p-1 text-slate-400 hover:text-slate-700 cursor-pointer">
                  <X size={17} />
                </button>
              </div>
              <form noValidate onSubmit={handleSalesCrDecision} className="p-5 space-y-3 text-sm">
                {crDecisionModal.decision !== 'CLIENT_REJECTED' && (
                  <div className="space-y-1">
                    <label className="block font-semibold text-slate-700">
                      Giá trị phụ lục phát sinh (VNĐ){' '}
                      {crDecisionModal.decision === 'PRICING_QUOTED' && <span className="text-rose-500">*</span>}
                    </label>
                    <div className="relative">
                      <input
                        type="text"
                        inputMode="numeric"
                        value={crFee}
                        onChange={(e) => {
                          const formatted = formatVndInput(e.target.value);
                          setCrFee(formatted);
                          if (crDecisionModal.decision === 'PRICING_QUOTED' && crDecisionError && parseVndInput(formatted) != null) {
                            setCrDecisionError('');
                          }
                        }}
                        placeholder="VD: 80.000.000 (hoặc 0 nếu miễn phí)"
                        aria-invalid={Boolean(crDecisionModal.decision === 'PRICING_QUOTED' && crDecisionError)}
                        className={`${inputClass} pr-14 font-semibold tabular-nums ${
                          crDecisionModal.decision === 'PRICING_QUOTED' && crDecisionError
                            ? 'border-rose-400 bg-rose-50/40 focus:border-rose-500'
                            : ''
                        }`}
                      />
                      <span className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs font-bold text-slate-400">
                        VNĐ
                      </span>
                    </div>
                    {crDecisionModal.decision === 'PRICING_QUOTED' && crDecisionError && (
                      <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                        <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                        <span>{crDecisionError}</span>
                      </p>
                    )}
                    {parseVndInput(crFee) != null && (
                      <p className="text-[11px] text-slate-500 tabular-nums">
                        Giá trị ghi nhận: <strong className="text-blue-800">{money(parseVndInput(crFee))}</strong>
                      </p>
                    )}
                  </div>
                )}
                {crDecisionModal.decision === 'CLIENT_APPROVED' && (
                  <div className="space-y-1">
                    <div className="flex items-center justify-between gap-2">
                      <label className="block font-semibold text-slate-700">
                        Căn cứ khách hàng chấp thuận phụ lục <span className="text-rose-500">*</span>
                      </label>
                      <span className="text-[11px] text-slate-400 tabular-nums">{crEvidence.length}/1000</span>
                    </div>
                    <textarea
                      rows={3}
                      maxLength={1000}
                      value={crEvidence}
                      onChange={(e) => {
                        const next = e.target.value;
                        setCrEvidence(next);
                        if (crDecisionError && !validateClientEvidenceText(next, 'Căn cứ khách hàng chấp thuận phụ lục')) {
                          setCrDecisionError('');
                        }
                      }}
                      onBlur={() => {
                        if (crEvidence.trim()) {
                          setCrDecisionError(validateClientEvidenceText(crEvidence, 'Căn cứ khách hàng chấp thuận phụ lục'));
                        }
                      }}
                      placeholder="Nhập đoạn mô tả phụ lục đã ký / nội dung email xác nhận của khách hàng hoặc dán đường link tài liệu..."
                      aria-invalid={Boolean(crDecisionError)}
                      className={`${inputClass} resize-y ${
                        crDecisionError ? 'border-rose-400 bg-rose-50/40 focus:border-rose-500' : ''
                      }`}
                    />
                    {crDecisionError && (
                      <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                        <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                        <span>{crDecisionError}</span>
                      </p>
                    )}
                  </div>
                )}
                <div className="space-y-1">
                  <label className="block font-semibold text-slate-700">
                    {crDecisionModal.decision === 'CLIENT_REJECTED' ? 'Lý do khách từ chối *' : 'Ghi chú thương mại'}
                  </label>
                  <textarea
                    rows={3}
                    maxLength={2000}
                    value={crSalesNote}
                    onChange={(e) => {
                      const next = e.target.value;
                      setCrSalesNote(next);
                      if (crDecisionModal.decision === 'CLIENT_REJECTED' && crDecisionError && next.trim().length >= 5) {
                        setCrDecisionError('');
                      }
                    }}
                    className={`${inputClass} ${
                      crDecisionModal.decision === 'CLIENT_REJECTED' && crDecisionError
                        ? 'border-rose-400 bg-rose-50/40 focus:border-rose-500'
                        : ''
                    }`}
                  />
                  {crDecisionModal.decision === 'CLIENT_REJECTED' && crDecisionError && (
                    <p role="alert" className="text-xs font-medium text-rose-600 flex items-start gap-1 leading-snug">
                      <AlertCircle size={13} className="shrink-0 mt-0.5 text-rose-500" />
                      <span>{crDecisionError}</span>
                    </p>
                  )}
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button type="button" onClick={() => setCrDecisionModal(null)} className={buttonClass}>
                    Hủy
                  </button>
                  <button type="submit" disabled={busy} className={primaryClass}>
                    {busy ? 'Đang lưu...' : 'Xác nhận'}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body
        )}
    </div>
  );
}
