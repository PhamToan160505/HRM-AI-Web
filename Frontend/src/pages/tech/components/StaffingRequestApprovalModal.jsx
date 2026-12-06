import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import {
  UserPlus,
  X,
  Sparkles,
  CheckCircle2,
  XCircle,
  AlertTriangle,
  Search,
  Check,
  Loader2,
  ShieldCheck,
  Briefcase,
  UserCheck,
  Clock,
  ExternalLink,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import {
  PROJECT_ROLES,
  PROJECT_ROLE_LABELS,
  PROFICIENCY_CONFIG,
  formatDateVN,
  formatDateTimeVN,
} from '../techHelpers';

const STATUS_BADGE = {
  PENDING: { label: 'Chờ duyệt', cls: 'bg-amber-50 text-amber-800 border-amber-200' },
  APPROVED: { label: 'Đã duyệt cấp', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  REJECTED: { label: 'Đã từ chối', cls: 'bg-rose-50 text-rose-700 border-rose-200' },
  CANCELLED: { label: 'Tech Lead đã hủy', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

const URGENCY_BADGE = {
  NORMAL: { label: 'Bình thường', cls: 'bg-slate-100 text-slate-700 border-slate-200' },
  HIGH: { label: 'Ưu tiên cao', cls: 'bg-amber-50 text-amber-800 border-amber-300' },
  CRITICAL: { label: 'Khẩn cấp', cls: 'bg-rose-100 text-rose-800 border-rose-300 font-extrabold' },
};

const TIER_BADGE = {
  EXCELLENT: { label: 'Rất phù hợp', cls: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
  GOOD: { label: 'Phù hợp tốt', cls: 'bg-blue-50 text-blue-800 border-blue-200' },
  PARTIAL: { label: 'Phù hợp một phần', cls: 'bg-amber-50 text-amber-800 border-amber-200' },
  BACKUP: { label: 'Phương án dự phòng', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

/**
 * Popup Xem & Duyệt Yêu cầu xin cấp nhân sự (dành cho Trưởng phòng & Giám đốc Công nghệ).
 * Tự động gọi API gợi ý kỹ sư phù hợp nhất, cho phép chọn kỹ sư & duyệt bổ sung tức thì vào dự án.
 */
export default function StaffingRequestApprovalModal({
  isOpen,
  onClose,
  requests = [],
  initialRequestId = null,
  onActionSuccess,
  onInspectEngineer,
  onOpenGapHiring,
}) {
  const toast = useToast();

  const [filterTab, setFilterTab] = useState('PENDING'); // 'PENDING' | 'HISTORY'
  const [selectedId, setSelectedId] = useState(null);
  const [suggestions, setSuggestions] = useState([]);
  const [loadingSuggestions, setLoadingSuggestions] = useState(false);

  // Filters on suggested candidates
  const [candidateSearch, setCandidateSearch] = useState('');
  const [onlyAvailable, setOnlyAvailable] = useState(false);

  // Selected engineers map: { [userId]: { userId, projectRole, allocationPercent } }
  const [selectedMap, setSelectedMap] = useState({});
  const [reviewNote, setReviewNote] = useState('');
  const [isRejectMode, setIsRejectMode] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const pendingList = useMemo(
    () => (requests || []).filter((r) => r.status === 'PENDING'),
    [requests]
  );
  const historyList = useMemo(
    () => (requests || []).filter((r) => r.status !== 'PENDING'),
    [requests]
  );

  // Đồng bộ phiếu được chọn khi mở popup
  useEffect(() => {
    if (!isOpen) return;
    setIsRejectMode(false);
    setReviewNote('');
    setCandidateSearch('');
    setOnlyAvailable(false);

    if (initialRequestId) {
      const target = (requests || []).find((r) => String(r.id) === String(initialRequestId));
      if (target) {
        setFilterTab(target.status === 'PENDING' ? 'PENDING' : 'HISTORY');
        setSelectedId(target.id);
        return;
      }
    }
    if (pendingList.length > 0) {
      setFilterTab('PENDING');
      setSelectedId(pendingList[0].id);
    } else if (historyList.length > 0) {
      setFilterTab('HISTORY');
      setSelectedId(historyList[0].id);
    } else {
      setSelectedId(null);
    }
  }, [isOpen, initialRequestId, requests, pendingList, historyList]);

  const activeRequest = useMemo(
    () => (requests || []).find((r) => String(r.id) === String(selectedId)) || null,
    [requests, selectedId]
  );

  const loadSuggestions = useCallback(async (reqId, reqStatus) => {
    if (!reqId || reqStatus !== 'PENDING') {
      setSuggestions([]);
      setSelectedMap({});
      return;
    }
    try {
      setLoadingSuggestions(true);
      const res = await api.get(`/api/tech/staffing-requests/${reqId}/suggestions`);
      const list = res.data?.data || [];
      setSuggestions(list);
      setSelectedMap({});
    } catch (err) {
      setSuggestions([]);
      toast?.show('Lỗi tải gợi ý kỹ sư', err.response?.data?.message || 'Không thể tải danh sách kỹ sư phù hợp', 'error');
    } finally {
      setLoadingSuggestions(false);
    }
  }, [toast]);

  const activeReqId = activeRequest?.id ?? null;
  const activeReqStatus = activeRequest?.status ?? null;

  useEffect(() => {
    if (!isOpen) return;
    setIsRejectMode(false);
    setReviewNote('');
    loadSuggestions(activeReqId, activeReqStatus);
  }, [isOpen, activeReqId, activeReqStatus, loadSuggestions]);

  const filteredSuggestions = useMemo(() => {
    const q = candidateSearch.trim().toLowerCase();
    return suggestions.filter((c) => {
      if (onlyAvailable && c.wouldOverload) return false;
      if (!q) return true;
      const inName = String(c.hoTen || '').toLowerCase().includes(q);
      const inCode = String(c.maNhanVien || '').toLowerCase().includes(q);
      const inSkill = (c.allSkills || []).some((s) => String(s.skillName || '').toLowerCase().includes(q));
      return inName || inCode || inSkill;
    });
  }, [suggestions, candidateSearch, onlyAvailable]);

  const toggleSelectCandidate = (candidate) => {
    if (!activeRequest) return;
    setSelectedMap((prev) => {
      const next = { ...prev };
      if (next[candidate.userId]) {
        delete next[candidate.userId];
      } else {
        next[candidate.userId] = {
          userId: candidate.userId,
          projectRole: activeRequest.requestedRole,
          allocationPercent: activeRequest.allocationPercent || 50,
        };
      }
      return next;
    });
  };

  const updateSelectedConfig = (userId, field, value) => {
    setSelectedMap((prev) => {
      if (!prev[userId]) return prev;
      return {
        ...prev,
        [userId]: { ...prev[userId], [field]: value },
      };
    });
  };

  const selectedAssignments = Object.values(selectedMap);

  const handleApprove = async () => {
    if (!activeRequest || selectedAssignments.length === 0) {
      toast?.show('Chưa chọn kỹ sư', 'Vui lòng chọn ít nhất 1 kỹ sư phù hợp từ danh sách gợi ý trước khi duyệt.', 'warning');
      return;
    }
    try {
      setSubmitting(true);
      await api.post(`/api/tech/staffing-requests/${activeRequest.id}/approve`, {
        assignments: selectedAssignments.map((a) => ({
          userId: a.userId,
          projectRole: a.projectRole,
          allocationPercent: Number(a.allocationPercent) || 50,
        })),
        reviewNote: reviewNote.trim() || null,
      });
      toast?.show(
        'Đã duyệt & cấp nhân sự thành công',
        `Đã bổ sung ${selectedAssignments.length} kỹ sư vào dự án [${activeRequest.projectCode}] và gửi thông báo tới Tech Lead.`,
        'success'
      );
      setSelectedMap({});
      setReviewNote('');
      await onActionSuccess?.();
    } catch (err) {
      toast?.show('Không thể duyệt yêu cầu', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const handleReject = async (e) => {
    e.preventDefault();
    if (!activeRequest) return;
    if (reviewNote.trim().length < 3) {
      toast?.show('Thiếu lý do từ chối', 'Vui lòng nhập lý do từ chối (tối thiểu 3 ký tự) để Tech Lead nắm rõ.', 'warning');
      return;
    }
    try {
      setSubmitting(true);
      await api.post(`/api/tech/staffing-requests/${activeRequest.id}/reject`, {
        reviewNote: reviewNote.trim(),
      });
      toast?.show('Đã từ chối yêu cầu', `Đã phản hồi phiếu ${activeRequest.requestCode} tới Tech Lead.`, 'info');
      setIsRejectMode(false);
      setReviewNote('');
      await onActionSuccess?.();
    } catch (err) {
      toast?.show('Không thể từ chối', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  if (!isOpen || typeof document === 'undefined') return null;

  const visibleList = filterTab === 'PENDING' ? pendingList : historyList;
  const roleInfo = activeRequest
    ? PROJECT_ROLE_LABELS[activeRequest.requestedRole] || { shortLabel: activeRequest.requestedRole, label: activeRequest.requestedRole, badgeClass: 'bg-slate-100 text-slate-700 border-slate-200' }
    : null;

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[9980] flex items-center justify-center p-3 sm:p-5 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
    >
      <motion.div
        role="dialog"
        aria-modal="true"
        initial={{ opacity: 0, scale: 0.97, y: 10 }}
        animate={{ opacity: 1, scale: 1, y: 0 }}
        transition={{ duration: 0.18, ease: [0.22, 1, 0.36, 1] }}
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-6xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[92vh]"
      >
        {/* Top Header */}
        <div className="bg-[#0F2557] px-6 py-4 text-white flex items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-blue-500/20 border border-blue-400/30 flex items-center justify-center text-blue-200 shrink-0">
              <UserPlus size={19} />
            </div>
            <div className="min-w-0">
              <div className="flex items-center gap-2 flex-wrap">
                <h3 className="text-base font-extrabold text-white">
                  Xét duyệt Yêu cầu Xin cấp Nhân sự Dự án
                </h3>
                {pendingList.length > 0 && (
                  <span className="px-2 py-0.5 rounded-full bg-amber-400 text-[#0F2557] text-[11px] font-extrabold tabular-nums">
                    {pendingList.length} chờ duyệt
                  </span>
                )}
              </div>
              <p className="text-xs text-blue-200/85">
                Hệ thống tự động đối chiếu vai trò, kỹ năng, Tech Stack dự án &amp; ghế chờ để gợi ý kỹ sư phù hợp nhất
              </p>
            </div>
          </div>

          <button
            type="button"
            disabled={submitting}
            onClick={onClose}
            className="p-2 rounded-xl text-blue-100/80 hover:text-white hover:bg-white/10 transition cursor-pointer"
            aria-label="Đóng"
          >
            <X size={18} />
          </button>
        </div>

        {/* Main Split Body */}
        <div className="flex-1 min-h-0 grid grid-cols-1 lg:grid-cols-12 overflow-hidden">
          {/* Left Sidebar: Request Queue */}
          <div className="lg:col-span-4 border-b lg:border-b-0 lg:border-r border-slate-200 bg-slate-50/70 flex flex-col min-h-0 max-h-60 lg:max-h-none">
            <div className="p-3 border-b border-slate-200 flex items-center gap-1.5 bg-white shrink-0">
              <button
                type="button"
                onClick={() => {
                  setFilterTab('PENDING');
                  if (pendingList.length > 0) setSelectedId(pendingList[0].id);
                  else setSelectedId(null);
                }}
                className={`flex-1 py-1.5 px-2.5 rounded-xl text-xs font-bold transition cursor-pointer ${
                  filterTab === 'PENDING'
                    ? 'bg-[#0F2557] text-white'
                    : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
                }`}
              >
                Chờ duyệt ({pendingList.length})
              </button>
              <button
                type="button"
                onClick={() => {
                  setFilterTab('HISTORY');
                  if (historyList.length > 0) setSelectedId(historyList[0].id);
                  else setSelectedId(null);
                }}
                className={`flex-1 py-1.5 px-2.5 rounded-xl text-xs font-bold transition cursor-pointer ${
                  filterTab === 'HISTORY'
                    ? 'bg-[#0F2557] text-white'
                    : 'bg-slate-100 text-slate-600 hover:bg-slate-200'
                }`}
              >
                Lịch sử ({historyList.length})
              </button>
            </div>

            <div className="flex-1 overflow-y-auto p-3 space-y-2">
              {visibleList.length === 0 ? (
                <div className="py-10 px-4 text-center text-xs text-slate-400">
                  {filterTab === 'PENDING'
                    ? 'Hiện không có yêu cầu xin cấp nhân sự nào đang chờ duyệt.'
                    : 'Chưa có lịch sử yêu cầu xin cấp nhân sự.'}
                </div>
              ) : (
                visibleList.map((item) => {
                  const isActive = String(item.id) === String(selectedId);
                  const rInfo = PROJECT_ROLE_LABELS[item.requestedRole] || { shortLabel: item.requestedRole, badgeClass: 'bg-slate-100 text-slate-700 border-slate-200' };
                  const uInfo = URGENCY_BADGE[item.urgency] || URGENCY_BADGE.NORMAL;
                  const sInfo = STATUS_BADGE[item.status] || STATUS_BADGE.PENDING;
                  return (
                    <button
                      key={item.id}
                      type="button"
                      onClick={() => setSelectedId(item.id)}
                      className={`w-full text-left p-3 rounded-xl border transition cursor-pointer space-y-1.5 ${
                        isActive
                          ? 'bg-white border-blue-500 ring-2 ring-blue-500/15 shadow-xs'
                          : 'bg-white/80 border-slate-200 hover:border-blue-300 hover:bg-white'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-1.5 flex-wrap">
                        <span className="font-mono text-[10.5px] font-extrabold text-[#0F2557]">
                          {item.requestCode}
                        </span>
                        <div className="flex items-center gap-1">
                          {item.status === 'PENDING' && item.urgency !== 'NORMAL' && (
                            <span className={`text-[10px] px-1.5 py-0.5 rounded-full border ${uInfo.cls}`}>
                              {uInfo.label}
                            </span>
                          )}
                          <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${sInfo.cls}`}>
                            {sInfo.label}
                          </span>
                        </div>
                      </div>
                      <p className="text-xs font-extrabold text-slate-900 truncate">
                        [{item.projectCode}] {item.projectName}
                      </p>
                      <div className="flex items-center gap-1.5 flex-wrap text-[11px]">
                        <span className={`px-2 py-0.5 rounded-md border font-bold text-[10px] ${rInfo.badgeClass}`}>
                          +{item.quantity} {rInfo.shortLabel}
                        </span>
                        <span className="text-slate-500 font-semibold tabular-nums">{item.allocationPercent}% tải</span>
                      </div>
                      <p className="text-[11px] text-slate-500 truncate">
                        Tech Lead: <strong className="text-slate-700">{item.requesterName}</strong>
                      </p>
                    </button>
                  );
                })
              )}
            </div>
          </div>

          {/* Right Pane: Request Details + Smart Candidate Suggestions */}
          <div className="lg:col-span-8 flex flex-col min-h-0 overflow-hidden bg-white">
            {!activeRequest ? (
              <div className="flex-1 flex flex-col items-center justify-center p-10 text-center text-xs text-slate-400 space-y-2">
                <UserCheck size={32} className="text-slate-300" />
                <p>Chọn một yêu cầu xin cấp nhân sự ở cột bên trái để xem chi tiết &amp; danh sách kỹ sư gợi ý.</p>
              </div>
            ) : (
              <>
                <div className="flex-1 overflow-y-auto p-5 space-y-5 text-xs">
                  {/* Request Brief Card */}
                  <div className="rounded-2xl border border-slate-200 bg-slate-50/70 p-4 space-y-3">
                    <div className="flex flex-wrap items-start justify-between gap-2">
                      <div className="space-y-1">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="font-mono text-[11px] font-extrabold px-2 py-0.5 rounded-md bg-[#0F2557] text-white">
                            {activeRequest.requestCode}
                          </span>
                          <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${(STATUS_BADGE[activeRequest.status] || STATUS_BADGE.PENDING).cls}`}>
                            {(STATUS_BADGE[activeRequest.status] || STATUS_BADGE.PENDING).label}
                          </span>
                          <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${(URGENCY_BADGE[activeRequest.urgency] || URGENCY_BADGE.NORMAL).cls}`}>
                            {(URGENCY_BADGE[activeRequest.urgency] || URGENCY_BADGE.NORMAL).label}
                          </span>
                        </div>
                        <h4 className="text-sm font-extrabold text-slate-900">
                          [{activeRequest.projectCode}] {activeRequest.projectName}
                        </h4>
                        <p className="text-[11px] text-slate-500">
                          Gửi bởi Tech Lead <strong className="text-slate-800">{activeRequest.requesterName}</strong>
                          {activeRequest.createdAt && ` · ${formatDateTimeVN(activeRequest.createdAt)}`}
                        </p>
                      </div>

                      <div className="text-right space-y-1 shrink-0">
                        <span className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-lg border font-bold text-xs ${roleInfo?.badgeClass}`}>
                          <Briefcase size={12} />
                          <span>
                            Cần {activeRequest.quantity} {roleInfo?.shortLabel} · {activeRequest.allocationPercent}% tải
                          </span>
                        </span>
                        <div className="text-[11px] text-slate-500">
                          {activeRequest.minProficiencyLevel && (
                            <span className="mr-2">
                              Cấp bậc: <strong>≥ {PROFICIENCY_CONFIG[activeRequest.minProficiencyLevel]?.label || activeRequest.minProficiencyLevel}</strong>
                            </span>
                          )}
                          {activeRequest.neededByDate && (
                            <span>Cần trước: <strong>{formatDateVN(activeRequest.neededByDate)}</strong></span>
                          )}
                        </div>
                      </div>
                    </div>

                    <div className="rounded-xl bg-white border border-slate-200 px-3.5 py-2.5 text-slate-700 leading-relaxed">
                      <span className="font-bold text-slate-900">Lý do Tech Lead đề xuất: </span>
                      {activeRequest.reason}
                    </div>

                    {(activeRequest.requiredSkills || []).length > 0 && (
                      <div className="flex items-center gap-1.5 flex-wrap">
                        <span className="text-[11px] font-bold text-slate-600">Kỹ năng yêu cầu:</span>
                        {activeRequest.requiredSkills.map((sk) => (
                          <span
                            key={sk.id}
                            className="px-2 py-0.5 rounded-full bg-blue-50 text-[#0F2557] border border-blue-200 text-[10.5px] font-bold"
                          >
                            {sk.skillName}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Nếu đã xử lý (APPROVED / REJECTED / CANCELLED) -> hiện kết quả duyệt */}
                  {activeRequest.status !== 'PENDING' ? (
                    <div className="rounded-2xl border border-slate-200 bg-white p-4 space-y-3">
                      <h5 className="text-xs font-extrabold text-slate-900 flex items-center gap-1.5">
                        {activeRequest.status === 'APPROVED' ? (
                          <CheckCircle2 size={15} className="text-emerald-600" />
                        ) : (
                          <XCircle size={15} className="text-rose-600" />
                        )}
                        <span>Kết quả xử lý</span>
                      </h5>
                      {activeRequest.reviewerName && (
                        <p className="text-[11.5px] text-slate-600">
                          Người duyệt: <strong className="text-slate-900">{activeRequest.reviewerName}</strong>
                          {activeRequest.reviewedAt && ` · ${formatDateTimeVN(activeRequest.reviewedAt)}`}
                        </p>
                      )}
                      {activeRequest.reviewNote && (
                        <p className="text-xs text-slate-700 bg-slate-50 border border-slate-200 rounded-xl px-3 py-2">
                          <strong>Ghi chú:</strong> {activeRequest.reviewNote}
                        </p>
                      )}
                      {(activeRequest.assignedMembers || []).length > 0 && (
                        <div className="space-y-1.5">
                          <p className="text-[11px] font-bold text-emerald-800">Kỹ sư đã được cấp vào dự án:</p>
                          <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
                            {activeRequest.assignedMembers.map((m) => (
                              <div
                                key={m.userId}
                                className="rounded-xl border border-emerald-200 bg-emerald-50/60 px-3 py-2 flex items-center justify-between gap-2"
                              >
                                <div className="min-w-0">
                                  <p className="font-bold text-slate-900 truncate">{m.hoTen}</p>
                                  <p className="text-[10.5px] text-slate-600">
                                    {PROJECT_ROLE_LABELS[m.projectRole]?.shortLabel || m.projectRole} · {m.allocationPercent}% tải
                                  </p>
                                </div>
                                <CheckCircle2 size={15} className="text-emerald-600 shrink-0" />
                              </div>
                            ))}
                          </div>
                        </div>
                      )}
                    </div>
                  ) : (
                    /* PENDING -> Tự động gợi ý kỹ sư phù hợp */
                    <div className="space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div>
                          <h5 className="text-xs font-extrabold text-slate-900 flex items-center gap-1.5">
                            <Sparkles size={14} className="text-blue-600" />
                            <span>Hệ thống tự động gợi ý kỹ sư phù hợp ({filteredSuggestions.length})</span>
                          </h5>
                          <p className="text-[11px] text-slate-500">
                            Đã tự động loại bỏ thành viên hiện có của dự án và xếp hạng theo Kỹ năng + Vai trò + Công suất trống.
                          </p>
                        </div>

                        <div className="flex items-center gap-2 flex-wrap">
                          <label className="inline-flex items-center gap-1.5 text-[11px] font-semibold text-slate-700 cursor-pointer select-none">
                            <input
                              type="checkbox"
                              checked={onlyAvailable}
                              onChange={(e) => setOnlyAvailable(e.target.checked)}
                              className="rounded border-slate-300 text-blue-600"
                            />
                            <span>Chỉ hiện người không quá tải</span>
                          </label>
                          <div className="relative w-44">
                            <Search size={12} className="absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400" />
                            <input
                              type="text"
                              value={candidateSearch}
                              onChange={(e) => setCandidateSearch(e.target.value)}
                              placeholder="Tìm tên, kỹ năng..."
                              className="w-full pl-7 pr-2.5 py-1.5 rounded-lg border border-slate-200 text-[11px] bg-slate-50 focus:bg-white focus:border-blue-400 outline-none"
                            />
                          </div>
                        </div>
                      </div>

                      {loadingSuggestions ? (
                        <div className="py-10 text-center text-slate-500 flex items-center justify-center gap-2">
                          <Loader2 size={16} className="animate-spin text-blue-600" />
                          <span>Đang phân tích Ma trận kỹ năng &amp; Công suất đội ngũ...</span>
                        </div>
                      ) : filteredSuggestions.length === 0 ? (
                        <div className="rounded-xl border border-dashed border-slate-200 bg-slate-50 p-6 text-center space-y-2.5">
                          <p className="text-xs font-semibold text-slate-600">
                            Không tìm thấy kỹ sư nội bộ phù hợp với điều kiện lọc hiện tại.
                          </p>
                          {onOpenGapHiring && (
                            <button
                              type="button"
                              onClick={() => onOpenGapHiring(activeRequest)}
                              className="inline-flex items-center gap-1.5 px-3.5 py-1.5 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold cursor-pointer"
                            >
                              <ExternalLink size={12} />
                              <span>Đề xuất tuyển dụng qua Phòng Nhân sự (HR)</span>
                            </button>
                          )}
                        </div>
                      ) : (
                        <div className="space-y-2.5">
                          {filteredSuggestions.map((cand, idx) => {
                            const selectedCfg = selectedMap[cand.userId];
                            const isSelected = Boolean(selectedCfg);
                            const tier = TIER_BADGE[cand.matchTier] || TIER_BADGE.BACKUP;
                            const projectedTotal =
                              (cand.totalCurrentAllocation || 0) +
                              (Number(selectedCfg?.allocationPercent ?? activeRequest.allocationPercent) || 0);

                            return (
                              <div
                                key={cand.userId}
                                className={`rounded-xl border p-3.5 transition space-y-2.5 ${
                                  isSelected
                                    ? 'border-blue-500 bg-blue-50/35 ring-2 ring-blue-500/15'
                                    : 'border-slate-200 bg-white hover:border-blue-300'
                                }`}
                              >
                                <div className="flex flex-wrap items-start justify-between gap-3">
                                  <div className="flex items-start gap-3 min-w-0 flex-1">
                                    <button
                                      type="button"
                                      onClick={() => toggleSelectCandidate(cand)}
                                      className={`mt-0.5 w-5 h-5 rounded-md border flex items-center justify-center shrink-0 transition cursor-pointer ${
                                        isSelected
                                          ? 'bg-[#0F2557] border-[#0F2557] text-white'
                                          : 'bg-white border-slate-300 hover:border-blue-500'
                                      }`}
                                      aria-label={`Chọn kỹ sư ${cand.hoTen}`}
                                    >
                                      {isSelected && <Check size={13} />}
                                    </button>

                                    <div className="min-w-0 flex-1 space-y-1">
                                      <div className="flex items-center gap-2 flex-wrap">
                                        {idx === 0 && !cand.wouldOverload && (
                                          <span className="text-[10px] font-extrabold px-2 py-0.5 rounded-full bg-[#0F2557] text-white">
                                            #1 Đề xuất tốt nhất
                                          </span>
                                        )}
                                        <button
                                          type="button"
                                          onClick={() => toggleSelectCandidate(cand)}
                                          className="font-extrabold text-xs sm:text-[13px] text-slate-900 hover:text-blue-700 cursor-pointer text-left"
                                        >
                                          {cand.hoTen}
                                        </button>
                                        {cand.maNhanVien && (
                                          <span className="text-[11px] text-slate-400 font-mono">({cand.maNhanVien})</span>
                                        )}
                                        <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full border ${tier.cls}`}>
                                          {cand.matchScore}% · {tier.label}
                                        </span>
                                      </div>

                                      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-slate-500">
                                        {cand.chucVu && <span>{cand.chucVu}</span>}
                                        <span className="inline-flex items-center gap-1 tabular-nums">
                                          <Clock size={11} />
                                          Đang chạy: <strong className="text-slate-700">{cand.totalCurrentAllocation}%</strong> ·
                                          Còn trống:{' '}
                                          <strong className={cand.availableCapacity >= (activeRequest.allocationPercent || 50) ? 'text-emerald-700' : 'text-amber-700'}>
                                            {cand.availableCapacity}%
                                          </strong>
                                        </span>
                                        {cand.activeProjectsCount > 0 && (
                                          <span>({cand.activeProjectsCount} dự án: {(cand.activeProjectSummaries || []).join(', ')})</span>
                                        )}
                                      </div>

                                      {/* Matched skills chips */}
                                      {(cand.matchedSkills || []).length > 0 && (
                                        <div className="flex flex-wrap gap-1 pt-0.5">
                                          {cand.matchedSkills.slice(0, 6).map((sk) => (
                                            <span
                                              key={sk.id}
                                              className="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-blue-50 text-blue-900 border border-blue-200 text-[10px] font-bold"
                                            >
                                              {sk.isVerified && <ShieldCheck size={10} className="text-emerald-600" />}
                                              <span>
                                                {sk.skillName} · {sk.proficiencyLevel}
                                              </span>
                                            </span>
                                          ))}
                                        </div>
                                      )}

                                      {/* Lý do hệ thống gợi ý */}
                                      {(cand.recommendationReasons || []).length > 0 && (
                                        <ul className="list-disc pl-4 space-y-0.5 text-[11px] text-slate-600 pt-0.5">
                                          {cand.recommendationReasons.map((rs, i) => (
                                            <li key={i}>{rs}</li>
                                          ))}
                                        </ul>
                                      )}
                                    </div>
                                  </div>

                                  <div className="flex items-center gap-1.5 shrink-0">
                                    {onInspectEngineer && (
                                      <button
                                        type="button"
                                        onClick={() => onInspectEngineer(cand.userId)}
                                        className="px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-slate-200 text-slate-700 text-[11px] font-bold cursor-pointer"
                                      >
                                        Hồ sơ
                                      </button>
                                    )}
                                    <button
                                      type="button"
                                      onClick={() => toggleSelectCandidate(cand)}
                                      className={`px-3 py-1 rounded-lg text-[11px] font-bold transition cursor-pointer ${
                                        isSelected
                                          ? 'bg-emerald-600 hover:bg-emerald-700 text-white'
                                          : 'bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200'
                                      }`}
                                    >
                                      {isSelected ? 'Đã chọn' : 'Chọn cấp'}
                                    </button>
                                  </div>
                                </div>

                                {/* Cấu hình nhanh vai trò & % tải cho kỹ sư đã chọn */}
                                {isSelected && (
                                  <div className="pt-2.5 border-t border-blue-200/80 flex flex-wrap items-center gap-3 bg-white/80 rounded-lg px-3 py-2">
                                    <div className="flex items-center gap-1.5">
                                      <span className="text-[11px] font-bold text-slate-700">Vai trò gán:</span>
                                      <select
                                        value={selectedCfg.projectRole}
                                        onChange={(e) => updateSelectedConfig(cand.userId, 'projectRole', e.target.value)}
                                        className="px-2 py-1 rounded-lg border border-slate-300 bg-white text-[11px] font-semibold"
                                      >
                                        {PROJECT_ROLES.map((r) => (
                                          <option key={r.value} value={r.value}>
                                            {r.shortLabel}
                                          </option>
                                        ))}
                                      </select>
                                    </div>
                                    <div className="flex items-center gap-1.5">
                                      <span className="text-[11px] font-bold text-slate-700">% Tải:</span>
                                      <input
                                        type="number"
                                        min={10}
                                        max={100}
                                        step={5}
                                        value={selectedCfg.allocationPercent}
                                        onChange={(e) => updateSelectedConfig(cand.userId, 'allocationPercent', Number(e.target.value))}
                                        className="w-16 px-2 py-1 rounded-lg border border-slate-300 text-center font-bold tabular-nums text-[11px]"
                                      />
                                      <span className="text-[11px] text-slate-500">%</span>
                                    </div>
                                    {projectedTotal > 100 && (
                                      <span className="inline-flex items-center gap-1 text-[11px] font-bold text-amber-800 bg-amber-50 border border-amber-200 px-2 py-0.5 rounded-full">
                                        <AlertTriangle size={11} />
                                        Tổng tải sẽ đạt {projectedTotal}% (Quá tải)
                                      </span>
                                    )}
                                  </div>
                                )}
                              </div>
                            );
                          })}
                        </div>
                      )}

                      {/* Ghi chú duyệt hoặc form Từ chối */}
                      {isRejectMode ? (
                        <form onSubmit={handleReject} className="rounded-xl border border-rose-200 bg-rose-50/70 p-3.5 space-y-2.5">
                          <label className="block font-bold text-rose-900">
                            Lý do từ chối yêu cầu xin cấp nhân sự *
                          </label>
                          <textarea
                            required
                            rows={2}
                            value={reviewNote}
                            onChange={(e) => setReviewNote(e.target.value)}
                            placeholder="VD: Hiện toàn bộ kỹ sư Backend đang chạy 100% tải, vui lòng điều phối lại lịch Sprint hoặc mở đề xuất tuyển mới..."
                            className="w-full px-3 py-2 rounded-xl border border-rose-300 bg-white text-xs outline-none"
                          />
                          <div className="flex justify-end gap-2">
                            <button
                              type="button"
                              disabled={submitting}
                              onClick={() => setIsRejectMode(false)}
                              className="px-3 py-1.5 rounded-lg border border-slate-300 bg-white text-slate-700 font-bold cursor-pointer"
                            >
                              Quay lại chọn kỹ sư
                            </button>
                            <button
                              type="submit"
                              disabled={submitting}
                              className="px-4 py-1.5 rounded-lg bg-rose-600 hover:bg-rose-700 text-white font-bold cursor-pointer disabled:opacity-50"
                            >
                              {submitting ? 'Đang gửi...' : 'Xác nhận từ chối'}
                            </button>
                          </div>
                        </form>
                      ) : (
                        <div className="space-y-1.5 pt-1">
                          <label className="block font-bold text-slate-700">
                            Ghi chú phê duyệt gửi Tech Lead (tùy chọn)
                          </label>
                          <input
                            type="text"
                            value={reviewNote}
                            onChange={(e) => setReviewNote(e.target.value)}
                            placeholder="VD: Đã điều phối bổ sung kỹ sư hỗ trợ ngay cho Sprint hiện tại..."
                            className="w-full px-3 py-2 rounded-xl border border-slate-300 text-xs"
                          />
                        </div>
                      )}
                    </div>
                  )}
                </div>

                {/* Bottom Action Bar */}
                {activeRequest.status === 'PENDING' && !isRejectMode && (
                  <div className="px-5 py-3.5 bg-slate-50 border-t border-slate-200 flex flex-wrap items-center justify-between gap-2 shrink-0">
                    <div className="flex items-center gap-2 flex-wrap">
                      <button
                        type="button"
                        disabled={submitting}
                        onClick={() => {
                          setReviewNote('');
                          setIsRejectMode(true);
                        }}
                        className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl border border-rose-200 bg-white hover:bg-rose-50 text-rose-700 text-xs font-bold cursor-pointer"
                      >
                        <XCircle size={14} />
                        <span>Từ chối</span>
                      </button>
                      {onOpenGapHiring && (
                        <button
                          type="button"
                          disabled={submitting}
                          onClick={() => onOpenGapHiring(activeRequest)}
                          className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-blue-200 bg-blue-50 hover:bg-blue-100 text-[#0F2557] text-xs font-bold cursor-pointer"
                        >
                          <ExternalLink size={13} />
                          <span>Tuyển mới qua HR</span>
                        </button>
                      )}
                    </div>

                    <div className="flex items-center gap-2.5">
                      <span className="text-[11px] text-slate-600 font-semibold tabular-nums">
                        Đã chọn: <strong className="text-[#0F2557]">{selectedAssignments.length}/{activeRequest.quantity}</strong> kỹ sư
                      </span>
                      <button
                        type="button"
                        disabled={submitting || selectedAssignments.length === 0}
                        onClick={handleApprove}
                        className="inline-flex items-center gap-1.5 px-5 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
                      >
                        <CheckCircle2 size={14} />
                        <span>
                          {submitting
                            ? 'Đang duyệt...'
                            : `Duyệt yêu cầu & Cấp nhân sự${selectedAssignments.length > 0 ? ` (${selectedAssignments.length})` : ''}`}
                        </span>
                      </button>
                    </div>
                  </div>
                )}
              </>
            )}
          </div>
        </div>
      </motion.div>
    </div>,
    document.body
  );
}
