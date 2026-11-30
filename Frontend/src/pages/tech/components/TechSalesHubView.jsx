import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion, MotionConfig } from 'framer-motion';
import {
  BriefcaseBusiness,
  RefreshCw,
  FolderGit2,
  FileSearch,
  ClipboardCheck,
  History,
  Sparkles,
  CheckCircle2,
  Clock,
  AlertCircle,
  Search,
  Eye,
  ExternalLink,
  ArrowRight,
  X,
  FileText,
  Mail,
  Phone,
  RotateCcw,
  Calendar,
  Building2,
  ShieldCheck,
  Lock,
  Download,
  Paperclip,
} from 'lucide-react';
import api from '../../../services/api';
import { Status } from '../../sales/SalesComponents';
import { money, dateText } from '../../sales/salesUtils';

const HANDOVER_FILTERS = [
  { id: 'ALL', label: 'Tất cả' },
  { id: 'PENDING', label: 'Chờ tiếp nhận' },
  { id: 'READY_AI', label: 'Sẵn sàng mở Dự án (AI)' },
  { id: 'LINKED', label: 'Đã mở Dự án' },
  { id: 'RETURNED', label: 'Yêu cầu bổ sung' },
];

const HISTORY_FILTERS = [
  { id: 'ALL', label: 'Tất cả' },
  { id: 'APPROVED', label: 'Khả thi' },
  { id: 'RETURNED', label: 'Trả về' },
];

export default function TechSalesHubView({
  role,
  currentTab,
  setTab,
  data,
  readyHandoversMap,
  busy,
  notice,
  setNotice,
  error,
  onReload,
  onNavigateTechProjects,
  onNavigateProject,
  onOpenTechnicalReview,
  onOpenTechReviewDetail,
  onTransitionHandover,
  onProvisionHandover,
}) {
  const [techSearch, setTechSearch] = useState('');
  const [handoverSearch, setHandoverSearch] = useState('');
  const [handoverFilter, setHandoverFilter] = useState('ALL');
  const [historySearch, setHistorySearch] = useState('');
  const [historyFilter, setHistoryFilter] = useState('ALL');
  const [handoverDetail, setHandoverDetail] = useState(null);
  const [handoverDetailDocs, setHandoverDetailDocs] = useState([]);
  const [loadingDetailDocs, setLoadingDetailDocs] = useState(false);

  // Bảo mật thương mại B-10: chỉ Giám đốc Công nghệ / CEO / Admin mới được xem giá trị tiền & link hợp đồng ký gốc
  const canViewCommercial = role === 'giam_doc_phong_ban' || role === 'ceo' || role === 'admin';

  useEffect(() => {
    if (!handoverDetail?.id) {
      setHandoverDetailDocs([]);
      return;
    }
    let active = true;
    setLoadingDetailDocs(true);
    api
      .get(`/api/tech-sales/handovers/${handoverDetail.id}/documents`)
      .then((res) => {
        if (active) setHandoverDetailDocs(res.data?.data || []);
      })
      .catch(() => {
        if (active) setHandoverDetailDocs(readyHandoversMap[handoverDetail.id]?.documents || []);
      })
      .finally(() => {
        if (active) setLoadingDetailDocs(false);
      });
    return () => {
      active = false;
    };
  }, [handoverDetail?.id, readyHandoversMap]);

  const handleDownloadHandoverDoc = async (handoverId, doc) => {
    try {
      const res = await api.get(`/api/tech-sales/handovers/${handoverId}/documents/${doc.id}/download`, {
        responseType: 'blob',
      });
      const url = URL.createObjectURL(res.data);
      const a = document.createElement('a');
      a.href = url;
      a.download = doc.fileName || 'tai-lieu';
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch {
      // ignore transient download errors
    }
  };

  const pendingReviews = data.technicalReviews || [];
  const reviewHistory = data.technicalReviewHistory || [];
  const handovers = data.handovers || [];

  const metrics = useMemo(() => {
    const pendingHandovers = handovers.filter((h) => h.status === 'PENDING').length;
    const readyForAi = handovers.filter(
      (h) => h.status === 'ACCEPTED' && readyHandoversMap[h.id] && !readyHandoversMap[h.id].linkedProjectId
    ).length;
    const linkedProjects = handovers.filter((h) => Boolean(readyHandoversMap[h.id]?.linkedProjectId)).length;
    const approvedHistory = reviewHistory.filter((r) => r.approved).length;
    const returnedHistory = reviewHistory.length - approvedHistory;
    const totalEffort = Math.round(
      reviewHistory.reduce((sum, r) => sum + Number(r.effortDays || 0), 0) * 10
    ) / 10;
    return {
      pendingReviewsCount: pendingReviews.length,
      pendingHandovers,
      readyForAi,
      linkedProjects,
      historyTotal: reviewHistory.length,
      approvedHistory,
      returnedHistory,
      totalEffort,
    };
  }, [pendingReviews, reviewHistory, handovers, readyHandoversMap]);

  const filteredPendingReviews = useMemo(() => {
    const q = techSearch.trim().toLocaleLowerCase('vi');
    if (!q) return pendingReviews;
    return pendingReviews.filter((row) =>
      [
        `#${row.id}`,
        row.opportunity_title,
        row.exception_note,
        row.terms,
        ...(row.lines || []).map((l) => l.description),
      ].some((v) => String(v ?? '').toLocaleLowerCase('vi').includes(q))
    );
  }, [pendingReviews, techSearch]);

  const filteredHandovers = useMemo(() => {
    const q = handoverSearch.trim().toLocaleLowerCase('vi');
    return handovers.filter((row) => {
      const ready = readyHandoversMap[row.id];
      if (handoverFilter === 'PENDING' && row.status !== 'PENDING') return false;
      if (handoverFilter === 'READY_AI' && !(row.status === 'ACCEPTED' && ready && !ready.linkedProjectId)) return false;
      if (handoverFilter === 'LINKED' && !ready?.linkedProjectId) return false;
      if (handoverFilter === 'RETURNED' && row.status !== 'RETURNED') return false;
      if (!q) return true;
      return [
        row.contract_number,
        row.customer_name,
        row.recipient_name,
        row.scope,
        ready?.linkedProjectCode,
      ].some((v) => String(v ?? '').toLocaleLowerCase('vi').includes(q));
    });
  }, [handovers, handoverSearch, handoverFilter, readyHandoversMap]);

  const filteredHistory = useMemo(() => {
    const q = historySearch.trim().toLocaleLowerCase('vi');
    return reviewHistory.filter((row) => {
      if (historyFilter === 'APPROVED' && !row.approved) return false;
      if (historyFilter === 'RETURNED' && row.approved) return false;
      if (!q) return true;
      return [
        `#${row.quotationId}`,
        row.opportunityTitle,
        row.reviewerName,
        row.feasibility,
        row.deliveryPlan,
      ].some((v) => String(v ?? '').toLocaleLowerCase('vi').includes(q));
    });
  }, [reviewHistory, historySearch, historyFilter]);

  const roleBadgeLabel =
    role === 'giam_doc_phong_ban'
      ? 'Giám đốc Công nghệ'
      : role === 'ceo'
      ? 'Ban Điều hành'
      : 'Trưởng phòng Công nghệ';

  const tabs = [
    {
      id: 'technical',
      label: 'Thẩm định Công nghệ',
      icon: FileSearch,
      count: metrics.pendingReviewsCount,
      highlight: metrics.pendingReviewsCount > 0 ? 'amber' : 'neutral',
    },
    {
      id: 'handovers',
      label: 'Tiếp nhận Bàn giao & Mở Dự án',
      icon: ClipboardCheck,
      count: handovers.length,
      actionCount: metrics.pendingHandovers + metrics.readyForAi,
      highlight: metrics.readyForAi > 0 ? 'emerald' : metrics.pendingHandovers > 0 ? 'blue' : 'neutral',
    },
    {
      id: 'technicalHistory',
      label: 'Lịch sử thẩm định',
      icon: History,
      count: metrics.historyTotal,
      highlight: 'neutral',
    },
  ];

  return (
    <MotionConfig reducedMotion="user">
      <div className="mx-auto max-w-7xl space-y-6 p-4 sm:p-6 pb-12">
        {/* Contextual Screen-Reader Live Status */}
        <span className="sr-only" role="status" aria-atomic="true">
          {metrics.pendingReviewsCount} báo giá chờ thẩm định, {metrics.pendingHandovers} bàn giao chờ tiếp nhận, {metrics.readyForAi} hợp đồng sẵn sàng khởi tạo dự án AI
        </span>

        {/* 1. Command Header (aligned with TechProjectListPage) */}
        <motion.header
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.25, ease: [0.22, 1, 0.36, 1] }}
          className="flex flex-col md:flex-row md:items-center justify-between gap-4"
        >
          <div className="flex items-start sm:items-center gap-3.5 min-w-0">
            <div className="w-11 h-11 rounded-2xl bg-[#1E3A8A] text-white flex items-center justify-center shadow-sm shrink-0">
              <BriefcaseBusiness size={22} aria-hidden="true" />
            </div>
            <div className="min-w-0">
              <div className="flex items-center gap-2 flex-wrap">
                <h1 className="text-xl sm:text-2xl font-extrabold text-slate-900 tracking-tight text-balance">
                  Thẩm định &amp; Bàn giao Kinh doanh
                </h1>
                <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-blue-50 text-[#1E3A8A] border border-blue-200 text-[11px] font-bold whitespace-nowrap">
                  <ShieldCheck size={12} aria-hidden="true" />
                  <span>{roleBadgeLabel}</span>
                </span>
                <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-emerald-50 text-emerald-700 border border-emerald-200 text-[11px] font-semibold whitespace-nowrap">
                  <span className="w-1.5 h-1.5 rounded-full bg-emerald-500 animate-pulse" aria-hidden="true" />
                  <span>Đồng bộ trực tiếp</span>
                </span>
              </div>
              <p className="text-xs sm:text-sm text-slate-500 mt-0.5 text-pretty">
                Thẩm định kỹ thuật báo giá, tiếp nhận hồ sơ hợp đồng từ Phòng Kinh doanh và khởi tạo lộ trình Sprint bằng AI
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 shrink-0">
            <button
              type="button"
              onClick={onNavigateTechProjects}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold transition-colors duration-200 cursor-pointer focus-visible:outline-2 focus-visible:outline-blue-600"
            >
              <FolderGit2 size={15} className="text-blue-700" aria-hidden="true" />
              <span>Dự án Công nghệ</span>
            </button>

            <button
              type="button"
              onClick={onReload}
              disabled={busy}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 shadow-2xs text-xs font-semibold transition-colors duration-200 cursor-pointer disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-blue-600"
            >
              <RefreshCw size={14} className={busy ? 'animate-spin text-blue-600' : 'text-slate-500'} aria-hidden="true" />
              <span>Làm mới</span>
            </button>
          </div>
        </motion.header>

        {/* Alerts */}
        {notice && (
          <div
            role="status"
            className="flex items-center justify-between gap-4 rounded-2xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm font-medium text-emerald-900 shadow-2xs"
          >
            <div className="flex items-center gap-2.5">
              <CheckCircle2 size={17} className="text-emerald-600 shrink-0" aria-hidden="true" />
              <span>{notice}</span>
            </div>
            <button
              type="button"
              onClick={() => setNotice('')}
              className="text-xs font-bold text-emerald-800 hover:text-emerald-950 px-2 py-1 rounded-lg hover:bg-emerald-100 transition cursor-pointer"
            >
              Đóng
            </button>
          </div>
        )}

        {error && (
          <div
            role="alert"
            className="flex items-center gap-2.5 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-sm font-medium text-rose-800"
          >
            <AlertCircle size={17} className="text-rose-600 shrink-0" aria-hidden="true" />
            <span>{error}</span>
          </div>
        )}

        {/* 2. Bento KPI Telemetry Strip */}
        <motion.section
          aria-label="Tổng quan đầu việc Kinh doanh - Công nghệ"
          initial={{ opacity: 0, y: 10 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.28, delay: 0.04, ease: [0.22, 1, 0.36, 1] }}
          className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-4"
        >
          {/* KPI 1: Pending Technical Reviews */}
          <button
            type="button"
            onClick={() => setTab('technical')}
            className={`group rounded-2xl border p-4 text-left transition-all duration-200 cursor-pointer shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] focus-visible:outline-2 focus-visible:outline-blue-600 ${
              currentTab === 'technical'
                ? 'bg-white border-blue-400 ring-2 ring-blue-100'
                : 'bg-white border-slate-200/90 hover:border-blue-300 hover:bg-blue-50/20'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-slate-600">Báo giá chờ thẩm định</span>
              <div
                className={`w-9 h-9 rounded-xl flex items-center justify-center transition-colors ${
                  metrics.pendingReviewsCount > 0
                    ? 'bg-amber-100 text-amber-700'
                    : 'bg-emerald-50 text-emerald-700'
                }`}
              >
                <FileSearch size={17} aria-hidden="true" />
              </div>
            </div>
            <div className="mt-3 flex items-baseline justify-between gap-2 tabular-nums">
              <p className="text-3xl font-extrabold text-slate-900">{metrics.pendingReviewsCount}</p>
              <span
                className={`text-[11px] font-bold px-2 py-0.5 rounded-full whitespace-nowrap ${
                  metrics.pendingReviewsCount > 0
                    ? 'bg-amber-50 text-amber-800 border border-amber-200'
                    : 'bg-emerald-50 text-emerald-700 border border-emerald-200'
                }`}
              >
                {metrics.pendingReviewsCount > 0 ? 'Cần thẩm định' : 'Đã xử lý hết'}
              </span>
            </div>
            <p className="mt-1.5 text-[11px] text-slate-500">
              Đánh giá phạm vi, công sức và nguồn lực bench
            </p>
          </button>

          {/* KPI 2: Pending Handovers */}
          <button
            type="button"
            onClick={() => {
              setHandoverFilter(metrics.pendingHandovers > 0 ? 'PENDING' : 'ALL');
              setTab('handovers');
            }}
            className={`group rounded-2xl border p-4 text-left transition-all duration-200 cursor-pointer shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] focus-visible:outline-2 focus-visible:outline-blue-600 ${
              currentTab === 'handovers' && handoverFilter === 'PENDING'
                ? 'bg-white border-blue-400 ring-2 ring-blue-100'
                : 'bg-white border-slate-200/90 hover:border-blue-300 hover:bg-blue-50/20'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-slate-600">Hợp đồng chờ tiếp nhận</span>
              <div
                className={`w-9 h-9 rounded-xl flex items-center justify-center ${
                  metrics.pendingHandovers > 0
                    ? 'bg-blue-100 text-blue-700'
                    : 'bg-slate-100 text-slate-600'
                }`}
              >
                <Clock size={17} aria-hidden="true" />
              </div>
            </div>
            <div className="mt-3 flex items-baseline justify-between gap-2 tabular-nums">
              <p className="text-3xl font-extrabold text-slate-900">{metrics.pendingHandovers}</p>
              <span className="text-[11px] font-semibold text-slate-500 whitespace-nowrap">
                Tổng {handovers.length} phiếu
              </span>
            </div>
            <p className="mt-1.5 text-[11px] text-slate-500">
              Đối chiếu bản ký &amp; xác nhận tiếp nhận triển khai
            </p>
          </button>

          {/* KPI 3: Ready for AI Project Provisioning */}
          <button
            type="button"
            onClick={() => {
              setHandoverFilter(metrics.readyForAi > 0 ? 'READY_AI' : 'ALL');
              setTab('handovers');
            }}
            className={`group rounded-2xl border p-4 text-left transition-all duration-200 cursor-pointer shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] focus-visible:outline-2 focus-visible:outline-blue-600 ${
              metrics.readyForAi > 0
                ? 'bg-gradient-to-br from-[#0F2557] to-[#1E3A8A] border-[#1E3A8A] text-white hover:brightness-105'
                : 'bg-white border-slate-200/90 hover:border-blue-300 hover:bg-blue-50/20'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className={`text-xs font-semibold ${metrics.readyForAi > 0 ? 'text-blue-100' : 'text-slate-600'}`}>
                Sẵn sàng mở Dự án (AI)
              </span>
              <div
                className={`w-9 h-9 rounded-xl flex items-center justify-center ${
                  metrics.readyForAi > 0
                    ? 'bg-white/15 text-emerald-300'
                    : 'bg-indigo-50 text-indigo-700'
                }`}
              >
                <Sparkles size={17} aria-hidden="true" />
              </div>
            </div>
            <div className="mt-3 flex items-baseline justify-between gap-2 tabular-nums">
              <p className={`text-3xl font-extrabold ${metrics.readyForAi > 0 ? 'text-white' : 'text-[#1E3A8A]'}`}>
                {metrics.readyForAi}
              </p>
              <span
                className={`text-[11px] font-bold px-2 py-0.5 rounded-full whitespace-nowrap ${
                  metrics.readyForAi > 0
                    ? 'bg-emerald-400/20 text-emerald-100 border border-emerald-300/30'
                    : 'bg-slate-100 text-slate-600'
                }`}
              >
                {metrics.linkedProjects} đã mở dự án
              </span>
            </div>
            <p className={`mt-1.5 text-[11px] ${metrics.readyForAi > 0 ? 'text-blue-100/90' : 'text-slate-500'}`}>
              {metrics.readyForAi > 0
                ? 'Bấm để chạy AI chia Sprint & khởi tạo dự án'
                : 'Hợp đồng sau khi tiếp nhận sẽ sẵn sàng tại đây'}
            </p>
          </button>

          {/* KPI 4: Review History */}
          <button
            type="button"
            onClick={() => setTab('technicalHistory')}
            className={`group rounded-2xl border p-4 text-left transition-all duration-200 cursor-pointer shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] focus-visible:outline-2 focus-visible:outline-blue-600 ${
              currentTab === 'technicalHistory'
                ? 'bg-white border-blue-400 ring-2 ring-blue-100'
                : 'bg-white border-slate-200/90 hover:border-blue-300 hover:bg-blue-50/20'
            }`}
          >
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-slate-600">Lịch sử đã thẩm định</span>
              <div className="w-9 h-9 rounded-xl bg-blue-50 text-[#1E3A8A] flex items-center justify-center">
                <History size={17} aria-hidden="true" />
              </div>
            </div>
            <div className="mt-3 flex items-baseline justify-between gap-2 tabular-nums">
              <p className="text-3xl font-extrabold text-slate-900">{metrics.historyTotal}</p>
              <span className="text-[11px] font-bold text-[#1E3A8A] whitespace-nowrap">
                {metrics.totalEffort} ngày công
              </span>
            </div>
            <p className="mt-1.5 text-[11px] text-slate-500 tabular-nums">
              <strong className="text-emerald-700">{metrics.approvedHistory} khả thi</strong> ·{' '}
              <span className="text-rose-700 font-semibold">{metrics.returnedHistory} trả về</span>
            </p>
          </button>
        </motion.section>

        {/* 3. Segmented Navigation Tabs */}
        <div
          role="tablist"
          aria-label="Phân hệ Thẩm định và Bàn giao Phòng Công nghệ"
          className="bg-white rounded-2xl border border-slate-200/90 p-1.5 shadow-[0_2px_12px_-2px_rgba(15,37,87,0.05)] flex flex-wrap items-center gap-1.5"
        >
          {tabs.map((item) => {
            const Icon = item.icon;
            const active = currentTab === item.id;
            return (
              <button
                key={item.id}
                type="button"
                role="tab"
                aria-selected={active}
                onClick={() => setTab(item.id)}
                className={`inline-flex items-center gap-2 px-4 py-2.5 rounded-xl text-xs sm:text-sm font-bold transition-all duration-200 cursor-pointer whitespace-nowrap focus-visible:outline-2 focus-visible:outline-blue-600 ${
                  active
                    ? 'bg-[#1E3A8A] text-white shadow-xs'
                    : 'text-slate-600 hover:text-slate-900 hover:bg-slate-100/80'
                }`}
              >
                <Icon size={16} aria-hidden="true" className="shrink-0" />
                <span>{item.label}</span>
                <span
                  className={`px-2 py-0.5 rounded-full text-[11px] font-extrabold tabular-nums ${
                    active
                      ? 'bg-white/20 text-white'
                      : item.highlight === 'amber'
                      ? 'bg-amber-100 text-amber-800'
                      : item.highlight === 'emerald'
                      ? 'bg-emerald-100 text-emerald-800'
                      : item.highlight === 'blue'
                      ? 'bg-blue-100 text-blue-800'
                      : 'bg-slate-100 text-slate-600'
                  }`}
                >
                  {item.count}
                </span>
              </button>
            );
          })}
        </div>

        {/* 4. Tab Panels */}
        {currentTab === 'technical' && (
          <section className="rounded-2xl border border-slate-200/90 bg-white shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-200/80 bg-slate-50/60 flex flex-wrap items-center justify-between gap-3">
              <div>
                <h2 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
                  <FileSearch size={18} className="text-[#1E3A8A]" aria-hidden="true" />
                  <span>Hàng chờ Báo giá cần Phòng Công nghệ thẩm định</span>
                </h2>
                <p className="text-xs text-slate-500 mt-0.5">
                  Kiểm tra phạm vi kỹ thuật, đối chiếu quỹ ngày công khả dụng (Bench) và chốt ước lượng công sức gửi về Kinh doanh
                </p>
              </div>
              <div className="flex items-center gap-2.5 w-full sm:w-auto">
                <label className="relative flex-1 sm:w-64">
                  <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" aria-hidden="true" />
                  <input
                    type="text"
                    aria-label="Tìm báo giá chờ thẩm định"
                    value={techSearch}
                    onChange={(e) => setTechSearch(e.target.value)}
                    placeholder="Tìm mã báo giá, dự án..."
                    className="w-full rounded-xl border border-slate-200 bg-white pl-9 pr-3 py-2 text-xs sm:text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100"
                  />
                </label>
              </div>
            </div>

            {filteredPendingReviews.length === 0 ? (
              <div className="px-6 py-14 text-center max-w-lg mx-auto">
                <div className="w-14 h-14 mx-auto rounded-2xl bg-emerald-50 border border-emerald-200/80 text-emerald-600 flex items-center justify-center mb-4">
                  <CheckCircle2 size={28} aria-hidden="true" />
                </div>
                <h3 className="text-base font-extrabold text-slate-900">
                  {techSearch ? 'Không tìm thấy báo giá phù hợp' : 'Tất cả báo giá đã được thẩm định'}
                </h3>
                <p className="text-xs sm:text-sm text-slate-500 mt-1.5 leading-relaxed">
                  {techSearch
                    ? 'Thử xóa từ khóa tìm kiếm để xem toàn bộ hàng chờ thẩm định.'
                    : 'Hiện không có báo giá nào chờ Phòng Công nghệ đánh giá. Khi Phòng Kinh doanh trình báo giá mới cần thẩm định, danh sách sẽ tự cập nhật trực tiếp tại đây.'}
                </p>
                <div className="mt-5 flex flex-wrap items-center justify-center gap-2.5">
                  <button
                    type="button"
                    onClick={() => setTab('handovers')}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                  >
                    <ClipboardCheck size={15} aria-hidden="true" />
                    <span>Xem Bàn giao hợp đồng ({handovers.length})</span>
                    <ArrowRight size={14} aria-hidden="true" />
                  </button>
                  <button
                    type="button"
                    onClick={() => setTab('technicalHistory')}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 text-xs font-bold transition cursor-pointer"
                  >
                    <History size={15} aria-hidden="true" />
                    <span>Xem lịch sử thẩm định ({metrics.historyTotal})</span>
                  </button>
                </div>
              </div>
            ) : (
              <div className="divide-y divide-slate-100">
                {filteredPendingReviews.map((row) => (
                  <div
                    key={row.id}
                    className="p-5 hover:bg-blue-50/25 transition-colors duration-150 flex flex-col lg:flex-row lg:items-start justify-between gap-4"
                  >
                    <div className="space-y-2.5 min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-mono text-xs font-extrabold px-2.5 py-1 rounded-lg bg-[#0F2557] text-white whitespace-nowrap">
                          #{row.id} · v{row.revision}
                        </span>
                        <h3 className="text-sm sm:text-base font-extrabold text-slate-900 truncate">
                          {row.opportunity_title}
                        </h3>
                        {row.valid_until && (
                          <span className="inline-flex items-center gap-1 text-[11px] font-semibold px-2.5 py-0.5 rounded-full bg-amber-50 text-amber-800 border border-amber-200 whitespace-nowrap tabular-nums">
                            <Calendar size={12} aria-hidden="true" />
                            <span>Hạn báo giá: {dateText(row.valid_until)}</span>
                          </span>
                        )}
                      </div>

                      {(row.lines || []).length > 0 && (
                        <div className="rounded-xl bg-slate-50 border border-slate-200/80 p-3 space-y-1">
                          <p className="text-[11px] font-bold uppercase tracking-wide text-slate-500">
                            Phạm vi hạng mục yêu cầu
                          </p>
                          <ul className="space-y-1 text-xs sm:text-sm text-slate-800">
                            {row.lines.map((line) => (
                              <li key={line.id} className="flex items-start gap-2">
                                <span className="mt-1.5 w-1.5 h-1.5 rounded-full bg-blue-600 shrink-0" aria-hidden="true" />
                                <span>
                                  <strong className="font-semibold">{line.description}</strong> ·{' '}
                                  <span className="tabular-nums text-slate-600">
                                    {line.quantity} {line.unit}
                                  </span>
                                </span>
                              </li>
                            ))}
                          </ul>
                        </div>
                      )}

                      <div className="flex flex-wrap gap-3 text-xs text-slate-600">
                        {row.exception_note && (
                          <div className="rounded-lg bg-amber-50/70 border border-amber-200/80 px-3 py-2 text-amber-950 flex-1 min-w-[220px]">
                            <span className="font-bold block text-[11px] text-amber-800 mb-0.5">Giải trình yêu cầu khác chuẩn</span>
                            <p className="whitespace-pre-wrap">{row.exception_note}</p>
                          </div>
                        )}
                        {row.terms && (
                          <div className="rounded-lg bg-slate-50 border border-slate-200/80 px-3 py-2 text-slate-700 flex-1 min-w-[220px]">
                            <span className="font-bold block text-[11px] text-slate-500 mb-0.5">Điều khoản thương mại</span>
                            <p className="whitespace-pre-wrap line-clamp-3">{row.terms}</p>
                          </div>
                        )}
                      </div>
                    </div>

                    <div className="shrink-0 flex lg:flex-col items-center lg:items-end justify-end gap-2 pt-1">
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => onOpenTechnicalReview(row)}
                        className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs sm:text-sm font-bold shadow-xs transition cursor-pointer disabled:opacity-50 whitespace-nowrap"
                      >
                        <FileSearch size={15} aria-hidden="true" />
                        <span>Thẩm định ngay</span>
                        <ArrowRight size={14} aria-hidden="true" />
                      </button>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </section>
        )}

        {currentTab === 'handovers' && (
          <section className="rounded-2xl border border-slate-200/90 bg-white shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-200/80 bg-slate-50/60 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
                    <ClipboardCheck size={18} className="text-[#1E3A8A]" aria-hidden="true" />
                    <span>Hồ sơ Hợp đồng bàn giao từ Phòng Kinh doanh</span>
                  </h2>
                  <p className="text-xs text-slate-500 mt-0.5">
                    Tiếp nhận bàn giao sau khi hợp đồng đã xác nhận bản ký, sau đó khởi tạo Dự án &amp; chia Sprint tự động bằng AI
                  </p>
                </div>

                <label className="relative w-full sm:w-72">
                  <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" aria-hidden="true" />
                  <input
                    type="text"
                    aria-label="Tìm hợp đồng bàn giao"
                    value={handoverSearch}
                    onChange={(e) => setHandoverSearch(e.target.value)}
                    placeholder="Tìm số hợp đồng, khách hàng..."
                    className="w-full rounded-xl border border-slate-200 bg-white pl-9 pr-3 py-2 text-xs sm:text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100"
                  />
                </label>
              </div>

              {/* Filter Chips */}
              <div className="flex flex-wrap items-center gap-2">
                {HANDOVER_FILTERS.map((f) => {
                  const active = handoverFilter === f.id;
                  return (
                    <button
                      key={f.id}
                      type="button"
                      onClick={() => setHandoverFilter(f.id)}
                      className={`px-3 py-1.5 rounded-xl text-xs font-bold transition-colors duration-150 cursor-pointer whitespace-nowrap ${
                        active
                          ? 'bg-[#0F2557] text-white shadow-2xs'
                          : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                      }`}
                    >
                      {f.label}
                    </button>
                  );
                })}
                <span className="ml-auto text-xs font-semibold text-slate-500 tabular-nums">
                  {filteredHandovers.length} hồ sơ
                </span>
              </div>
            </div>

            {filteredHandovers.length === 0 ? (
              <div className="px-6 py-14 text-center max-w-lg mx-auto">
                <div className="w-14 h-14 mx-auto rounded-2xl bg-slate-100 border border-slate-200 text-slate-500 flex items-center justify-center mb-4">
                  <ClipboardCheck size={26} aria-hidden="true" />
                </div>
                <h3 className="text-base font-extrabold text-slate-900">
                  {handoverSearch || handoverFilter !== 'ALL'
                    ? 'Không có hồ sơ bàn giao khớp bộ lọc'
                    : 'Chưa có phiếu bàn giao nào từ Phòng Kinh doanh'}
                </h3>
                <p className="text-xs sm:text-sm text-slate-500 mt-1.5 leading-relaxed">
                  {handoverSearch || handoverFilter !== 'ALL'
                    ? 'Bạn có thể đặt lại bộ lọc để xem toàn bộ danh sách bàn giao.'
                    : 'Khi Phòng Kinh doanh xác nhận bản ký hợp đồng và bấm Bàn giao sang Phòng Công nghệ, hồ sơ sẽ xuất hiện ngay tại đây.'}
                </p>
                {(handoverSearch || handoverFilter !== 'ALL') && (
                  <button
                    type="button"
                    onClick={() => {
                      setHandoverSearch('');
                      setHandoverFilter('ALL');
                    }}
                    className="mt-4 inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-white hover:bg-slate-50 border border-slate-200 text-xs font-bold text-slate-700 cursor-pointer"
                  >
                    <RotateCcw size={14} aria-hidden="true" />
                    <span>Đặt lại bộ lọc</span>
                  </button>
                )}
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                    <tr>
                      <th className="px-5 py-3.5 whitespace-nowrap">Hợp đồng</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Khách hàng</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">
                        {canViewCommercial ? 'Giá trị (VNĐ)' : 'Tài liệu SOW / SRS'}
                      </th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Trạng thái</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Hồ sơ bàn giao</th>
                      <th className="px-5 py-3.5 whitespace-nowrap text-right">Thao tác</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {filteredHandovers.map((row) => {
                      const ready = readyHandoversMap[row.id];
                      const canAiProvision = row.status === 'ACCEPTED' && ready && !ready.linkedProjectId;
                      const showMoney = canViewCommercial && row.commercial_info_visible !== false && row.total_amount != null;
                      const docList = ready?.documents || [];
                      return (
                        <tr key={row.id} className="hover:bg-blue-50/30 transition-colors duration-150">
                          <td className="px-5 py-4 align-middle">
                            <span className="font-mono text-xs font-extrabold text-[#0F2557] bg-blue-50 border border-blue-200/80 px-2.5 py-1 rounded-lg whitespace-nowrap inline-block">
                              {row.contract_number}
                            </span>
                            {ready?.opportunityTitle && (
                              <p className="text-xs text-slate-600 mt-1 max-w-xs truncate" title={ready.opportunityTitle}>
                                {ready.opportunityTitle}
                              </p>
                            )}
                          </td>
                          <td className="px-5 py-4 align-middle">
                            <p className="font-bold text-slate-900">{row.customer_name}</p>
                            <p className="text-xs text-slate-500 flex items-center gap-1 mt-0.5">
                              <Building2 size={12} aria-hidden="true" />
                              <span>{row.recipient_name}</span>
                            </p>
                          </td>
                          <td className="px-5 py-4 align-middle whitespace-nowrap">
                            {canViewCommercial ? (
                              showMoney ? (
                                <span className="font-extrabold text-[#0F2557] tabular-nums">
                                  {money(row.total_amount)}
                                </span>
                              ) : (
                                <span className="inline-flex items-center gap-1 text-xs font-semibold text-slate-500">
                                  <Lock size={12} aria-hidden="true" />
                                  <span>Bảo mật B-10</span>
                                </span>
                              )
                            ) : docList.length > 0 ? (
                              <span className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-indigo-50 border border-indigo-200 text-xs font-bold text-indigo-800 tabular-nums">
                                <Paperclip size={12} aria-hidden="true" />
                                <span>{docList.length} tệp SOW/SRS</span>
                              </span>
                            ) : (
                              <span className="text-xs text-slate-500">Theo phạm vi HĐ</span>
                            )}
                          </td>
                          <td className="px-5 py-4 align-middle whitespace-nowrap">
                            <div className="space-y-1">
                              <Status value={row.status} />
                              {canAiProvision && (
                                <span className="block text-[11px] font-bold text-emerald-700">
                                  Sẵn sàng mở Dự án (AI)
                                </span>
                              )}
                              {ready?.linkedProjectCode && (
                                <span className="block text-[11px] font-mono font-bold text-blue-800">
                                  Đã gắn {ready.linkedProjectCode}
                                </span>
                              )}
                            </div>
                          </td>
                          <td className="px-5 py-4 align-middle whitespace-nowrap">
                            <button
                              type="button"
                              onClick={() => setHandoverDetail(row)}
                              className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white hover:bg-slate-50 border border-slate-200 text-xs font-bold text-slate-700 transition cursor-pointer"
                            >
                              <Eye size={14} className="text-blue-700" aria-hidden="true" />
                              <span>Xem hồ sơ</span>
                            </button>
                          </td>
                          <td className="px-5 py-4 align-middle whitespace-nowrap text-right">
                            <div className="inline-flex flex-wrap items-center justify-end gap-2">
                              {row.status === 'PENDING' && (
                                <>
                                  <button
                                    type="button"
                                    disabled={busy}
                                    onClick={() => onTransitionHandover(row, 'ACCEPT', 'Tiếp nhận bàn giao', false)}
                                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-2xs transition cursor-pointer disabled:opacity-50"
                                  >
                                    <CheckCircle2 size={14} aria-hidden="true" />
                                    <span>Tiếp nhận</span>
                                  </button>
                                  <button
                                    type="button"
                                    disabled={busy}
                                    onClick={() => onTransitionHandover(row, 'RETURN', 'Yêu cầu bổ sung hồ sơ bàn giao', true)}
                                    className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-white hover:bg-rose-50 text-rose-700 border border-rose-200 text-xs font-bold transition cursor-pointer disabled:opacity-50"
                                  >
                                    <RotateCcw size={13} aria-hidden="true" />
                                    <span>Yêu cầu bổ sung</span>
                                  </button>
                                </>
                              )}
                              {canAiProvision && (
                                <button
                                  type="button"
                                  onClick={() => onProvisionHandover(ready)}
                                  className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-gradient-to-r from-[#0F2557] to-[#1E3A8A] hover:brightness-110 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                                >
                                  <Sparkles size={14} className="text-emerald-300" aria-hidden="true" />
                                  <span>Khởi tạo Dự án (AI)</span>
                                </button>
                              )}
                              {ready?.linkedProjectId && (
                                <button
                                  type="button"
                                  onClick={() => onNavigateProject(ready.linkedProjectId)}
                                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-emerald-50 hover:bg-emerald-100 text-emerald-800 border border-emerald-200 text-xs font-bold transition cursor-pointer"
                                >
                                  <ExternalLink size={14} aria-hidden="true" />
                                  <span>Dự án {ready.linkedProjectCode}</span>
                                </button>
                              )}
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        )}

        {currentTab === 'technicalHistory' && (
          <section className="rounded-2xl border border-slate-200/90 bg-white shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] overflow-hidden">
            <div className="px-5 py-4 border-b border-slate-200/80 bg-slate-50/60 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-base font-extrabold text-slate-900 flex items-center gap-2">
                    <History size={18} className="text-[#1E3A8A]" aria-hidden="true" />
                    <span>Lịch sử báo giá Phòng Công nghệ đã thẩm định</span>
                  </h2>
                  <p className="text-xs text-slate-500 mt-0.5">
                    Tra cứu toàn bộ đánh giá tính khả thi, công sức ước tính và trạng thái thương mại hiện tại của từng báo giá
                  </p>
                </div>

                <label className="relative w-full sm:w-72">
                  <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" aria-hidden="true" />
                  <input
                    type="text"
                    aria-label="Tìm trong lịch sử thẩm định"
                    value={historySearch}
                    onChange={(e) => setHistorySearch(e.target.value)}
                    placeholder="Tìm báo giá, dự án, người thẩm định..."
                    className="w-full rounded-xl border border-slate-200 bg-white pl-9 pr-3 py-2 text-xs sm:text-sm text-slate-900 outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100"
                  />
                </label>
              </div>

              <div className="flex flex-wrap items-center gap-2">
                {HISTORY_FILTERS.map((f) => {
                  const active = historyFilter === f.id;
                  return (
                    <button
                      key={f.id}
                      type="button"
                      onClick={() => setHistoryFilter(f.id)}
                      className={`px-3 py-1.5 rounded-xl text-xs font-bold transition-colors duration-150 cursor-pointer whitespace-nowrap ${
                        active
                          ? 'bg-[#0F2557] text-white shadow-2xs'
                          : 'bg-white border border-slate-200 text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                      }`}
                    >
                      {f.label}
                    </button>
                  );
                })}
                <span className="ml-auto text-xs font-semibold text-slate-500 tabular-nums">
                  {filteredHistory.length} bản ghi
                </span>
              </div>
            </div>

            {filteredHistory.length === 0 ? (
              <div className="px-6 py-14 text-center max-w-lg mx-auto">
                <div className="w-14 h-14 mx-auto rounded-2xl bg-slate-100 border border-slate-200 text-slate-500 flex items-center justify-center mb-4">
                  <History size={26} aria-hidden="true" />
                </div>
                <h3 className="text-base font-extrabold text-slate-900">
                  {historySearch || historyFilter !== 'ALL'
                    ? 'Không tìm thấy bản ghi thẩm định phù hợp'
                    : 'Chưa có lịch sử báo giá đã thẩm định'}
                </h3>
                <p className="text-xs sm:text-sm text-slate-500 mt-1.5">
                  Các báo giá sau khi Phòng Công nghệ thẩm định và phản hồi về Phòng Kinh doanh sẽ được lưu bất biến tại đây để đối chiếu.
                </p>
              </div>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full text-left text-sm">
                  <thead className="bg-slate-50/90 border-b border-slate-200 text-[11px] font-bold uppercase tracking-wider text-slate-500">
                    <tr>
                      <th className="px-5 py-3.5 whitespace-nowrap">Báo giá</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Dự án / Cơ hội</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Công sức</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Kết luận CN</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Trạng thái báo giá</th>
                      <th className="px-5 py-3.5 whitespace-nowrap">Người thẩm định</th>
                      <th className="px-5 py-3.5 whitespace-nowrap text-right">Chi tiết</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-slate-100">
                    {filteredHistory.map((row) => (
                      <tr key={row.id || row.quotationId} className="hover:bg-blue-50/30 transition-colors duration-150">
                        <td className="px-5 py-4 align-middle whitespace-nowrap">
                          <span className="font-mono text-xs font-extrabold text-[#0F2557] bg-blue-50 border border-blue-200/80 px-2.5 py-1 rounded-lg">
                            #{row.quotationId} · v{row.revision}
                          </span>
                        </td>
                        <td className="px-5 py-4 align-middle">
                          <p className="font-bold text-slate-900 max-w-xs truncate" title={row.opportunityTitle}>
                            {row.opportunityTitle}
                          </p>
                          {row.validUntil && (
                            <p className="text-[11px] text-slate-500 mt-0.5 tabular-nums">
                              Hạn báo giá: {dateText(row.validUntil)}
                            </p>
                          )}
                        </td>
                        <td className="px-5 py-4 align-middle whitespace-nowrap">
                          <span className="inline-flex items-center px-2.5 py-1 rounded-lg bg-slate-100 text-slate-900 font-extrabold text-xs tabular-nums">
                            {row.effortDays} ngày công
                          </span>
                        </td>
                        <td className="px-5 py-4 align-middle whitespace-nowrap">
                          <div className="space-y-1">
                            <span
                              className={`inline-block rounded-full px-2.5 py-0.5 text-xs font-bold border ${
                                row.approved
                                  ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                                  : 'bg-rose-50 text-rose-800 border-rose-200'
                              }`}
                            >
                              {row.approved ? 'Khả thi' : 'Trả về'}
                            </span>
                            {row.requiresExecutive && (
                              <span className="block text-[11px] font-semibold text-amber-700">
                                Đề xuất CEO duyệt
                              </span>
                            )}
                          </div>
                        </td>
                        <td className="px-5 py-4 align-middle whitespace-nowrap">
                          <Status value={row.quotationStatus} />
                        </td>
                        <td className="px-5 py-4 align-middle whitespace-nowrap">
                          <p className="text-xs font-bold text-slate-800">{row.reviewerName}</p>
                          <p className="text-[11px] text-slate-500 tabular-nums">{dateText(row.reviewedAt)}</p>
                        </td>
                        <td className="px-5 py-4 align-middle whitespace-nowrap text-right">
                          <button
                            type="button"
                            onClick={() => onOpenTechReviewDetail(row)}
                            className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white hover:bg-blue-50 border border-slate-200 hover:border-blue-300 text-xs font-bold text-[#0F2557] transition cursor-pointer"
                          >
                            <Eye size={14} className="text-blue-700" aria-hidden="true" />
                            <span>Xem chi tiết</span>
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        )}

        {/* Handover Detail Portal Modal (replaces ugly inline <details>) */}
        {handoverDetail &&
          createPortal(
            <div
              data-tech-modal="true"
              className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
            >
              <div
                role="dialog"
                aria-modal="true"
                aria-labelledby="handover-detail-title"
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[90vh]"
              >
                <div className="px-6 py-4 border-b border-slate-200 bg-slate-50/80 flex items-start justify-between gap-4 shrink-0">
                  <div className="space-y-1">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className="font-mono text-xs font-extrabold px-2.5 py-0.5 rounded-lg bg-[#0F2557] text-white">
                        {handoverDetail.contract_number}
                      </span>
                      <Status value={handoverDetail.status} />
                    </div>
                    <h2 id="handover-detail-title" className="text-base font-extrabold text-slate-900">
                      Hồ sơ bàn giao · {handoverDetail.customer_name}
                    </h2>
                  </div>
                  <button
                    type="button"
                    onClick={() => setHandoverDetail(null)}
                    className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 hover:bg-slate-200/70 transition cursor-pointer"
                    aria-label="Đóng"
                  >
                    <X size={18} />
                  </button>
                </div>

                <div className="p-6 overflow-y-auto space-y-4 text-sm">
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 text-xs">
                    {canViewCommercial && handoverDetail.commercial_info_visible !== false && handoverDetail.total_amount != null ? (
                      <div className="rounded-xl bg-blue-50/70 border border-blue-200 p-3">
                        <span className="text-slate-500 block">Giá trị hợp đồng</span>
                        <strong className="text-base font-extrabold text-[#0F2557] tabular-nums mt-0.5 block">
                          {money(handoverDetail.total_amount)}
                        </strong>
                      </div>
                    ) : (
                      <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                        <span className="text-slate-500 flex items-center gap-1 font-semibold">
                          <Lock size={12} className="text-slate-500" aria-hidden="true" />
                          <span>Bảo mật thương mại (B-10)</span>
                        </span>
                        <p className="text-[11px] text-slate-600 mt-1 leading-relaxed">
                          Giá trị hợp đồng &amp; bản ký gốc chỉ hiển thị cho Giám đốc Công nghệ và CEO.
                        </p>
                      </div>
                    )}
                    <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                      <span className="text-slate-500 block">Liên hệ khách hàng</span>
                      <span className="flex items-center gap-1 font-semibold text-slate-800 mt-1 truncate">
                        <Mail size={12} className="text-slate-400 shrink-0" aria-hidden="true" />
                        <span className="truncate">{handoverDetail.customer_email || '—'}</span>
                      </span>
                      <span className="flex items-center gap-1 text-slate-600 mt-0.5">
                        <Phone size={12} className="text-slate-400 shrink-0" aria-hidden="true" />
                        <span>{handoverDetail.customer_phone || '—'}</span>
                      </span>
                    </div>
                    <div className="rounded-xl bg-slate-50 border border-slate-200 p-3">
                      <span className="text-slate-500 block">Đơn vị tiếp nhận</span>
                      <strong className="text-slate-900 block mt-1">{handoverDetail.recipient_name}</strong>
                      {canViewCommercial && handoverDetail.commercial_info_visible !== false && handoverDetail.file_url ? (
                        <a
                          href={handoverDetail.file_url}
                          target="_blank"
                          rel="noreferrer"
                          className="inline-flex items-center gap-1 text-blue-700 hover:underline font-bold mt-1"
                        >
                          <FileText size={12} aria-hidden="true" />
                          <span>Mở hợp đồng đã ký</span>
                        </a>
                      ) : (
                        <span className="inline-flex items-center gap-1 text-[11px] text-slate-500 mt-1">
                          <Lock size={11} aria-hidden="true" />
                          <span>Bản ký gốc ẩn theo B-10</span>
                        </span>
                      )}
                    </div>
                  </div>

                  {/* Tài liệu Phụ lục Phạm vi / BRD (từ KD) & SRS (từ CN) */}
                  <div className="rounded-xl border border-indigo-200 bg-indigo-50/40 p-4 space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                      <h3 className="text-xs font-extrabold uppercase tracking-wide text-[#0F2557] flex items-center gap-1.5">
                        <Paperclip size={13} className="text-indigo-600" aria-hidden="true" />
                        <span>Tài liệu Phạm vi / BRD &amp; Đặc tả SRS đính kèm</span>
                      </h3>
                      <span className="text-[11px] font-bold text-indigo-800 tabular-nums">
                        {handoverDetailDocs.length} tệp
                      </span>
                    </div>
                    {loadingDetailDocs ? (
                      <p className="text-xs text-slate-500">Đang tải danh sách tài liệu…</p>
                    ) : handoverDetailDocs.length === 0 ? (
                      <p className="text-xs text-slate-500">
                        Chưa có tệp Phụ lục Phạm vi/BRD đính kèm. Khi bấm <strong>Khởi tạo Dự án (AI)</strong>, bạn có thể tải bổ sung tài liệu SRS / Kiến trúc để AI chia Sprint chi tiết hơn.
                      </p>
                    ) : (
                      <ul className="space-y-1.5">
                        {handoverDetailDocs.map((doc) => (
                          <li
                            key={doc.id}
                            className="flex flex-wrap items-center justify-between gap-2 rounded-lg bg-white border border-indigo-100 px-3 py-2 text-xs"
                          >
                            <div className="flex items-center gap-2 min-w-0">
                              <FileText size={14} className="text-indigo-600 shrink-0" aria-hidden="true" />
                              <span
                                className={`px-2 py-0.5 rounded-md text-[10px] font-bold whitespace-nowrap ${
                                  doc.originDept === 'SALES'
                                    ? 'bg-blue-50 text-blue-800 border border-blue-200'
                                    : 'bg-emerald-50 text-emerald-800 border border-emerald-200'
                                }`}
                              >
                                {doc.originDept === 'SALES' ? 'Kinh doanh · BRD/SOW' : 'Công nghệ · SRS'}
                              </span>
                              <span className="font-semibold text-slate-900 truncate">{doc.fileName}</span>
                              {doc.scannedPdf ? (
                                <span className="text-[10px] font-bold text-amber-700 whitespace-nowrap">(PDF scan)</span>
                              ) : (
                                <span className="text-[11px] text-slate-500 whitespace-nowrap tabular-nums">
                                  ({doc.extractedCharCount?.toLocaleString('vi-VN')} ký tự AI)
                                </span>
                              )}
                            </div>
                            <button
                              type="button"
                              onClick={() => handleDownloadHandoverDoc(handoverDetail.id, doc)}
                              className="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg bg-slate-100 hover:bg-blue-50 text-[#0F2557] font-bold transition cursor-pointer shrink-0"
                            >
                              <Download size={12} aria-hidden="true" />
                              <span>Tải về</span>
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>

                  <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
                    <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Phạm vi đã ký kết</h3>
                    <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.scope || '—'}</p>
                  </div>

                  <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
                    <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Mốc triển khai &amp; Nghiệm thu</h3>
                    <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.milestones || '—'}</p>
                  </div>

                  <div className="rounded-xl border border-slate-200 bg-white p-4 space-y-1.5">
                    <h3 className="text-xs font-extrabold uppercase tracking-wide text-slate-500">Điều khoản thanh toán</h3>
                    <p className="whitespace-pre-wrap text-slate-800 leading-relaxed">{handoverDetail.payment_terms || '—'}</p>
                  </div>

                  {handoverDetail.response_note && (
                    <div className="rounded-xl border border-blue-200 bg-blue-50/50 p-4 space-y-1">
                      <h3 className="text-xs font-extrabold uppercase tracking-wide text-blue-800">Phản hồi bàn giao</h3>
                      <p className="whitespace-pre-wrap text-slate-800">{handoverDetail.response_note}</p>
                    </div>
                  )}
                </div>

                <div className="px-6 py-3.5 border-t border-slate-200 bg-slate-50/80 flex items-center justify-end gap-2.5 shrink-0">
                  {handoverDetail.status === 'PENDING' && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => {
                        const row = handoverDetail;
                        setHandoverDetail(null);
                        onTransitionHandover(row, 'ACCEPT', 'Tiếp nhận bàn giao', false);
                      }}
                      className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                    >
                      <CheckCircle2 size={14} aria-hidden="true" />
                      <span>Tiếp nhận bàn giao</span>
                    </button>
                  )}
                  <button
                    type="button"
                    onClick={() => setHandoverDetail(null)}
                    className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-xs transition cursor-pointer"
                  >
                    Đóng
                  </button>
                </div>
              </div>
            </div>,
            document.body
          )}
      </div>
    </MotionConfig>
  );
}
