import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import {
  CheckSquare,
  Play,
  Send,
  Clock,
  Sparkles,
  ExternalLink,
  Search,
  Loader2,
  X,
  CheckCircle2,
  FolderGit2,
  AlertCircle,
  AlertTriangle,
  Plus,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import useRealtimeSync from '../../../hooks/useRealtimeSync';
import { formatDateVN, formatHours, isValidHttpUrl } from '../techHelpers';

const STATUS_META = {
  TODO: { label: 'Chờ làm', badge: 'bg-slate-100 text-slate-700 border-slate-200' },
  IN_PROGRESS: { label: 'Đang làm', badge: 'bg-blue-50 text-blue-800 border-blue-200' },
  IN_REVIEW: { label: 'Chờ Tech Lead duyệt', badge: 'bg-amber-50 text-amber-800 border-amber-300' },
  DONE: { label: 'Đã hoàn tất', badge: 'bg-emerald-50 text-emerald-800 border-emerald-200' },
};

/**
 * Module S3 (Engineer Dashboard): Tab "Nhiệm vụ Sprint" trên MyTechProjectsPage.jsx.
 * Kỹ sư xem toàn bộ Task được AI / Tech Lead phân công, nhận việc, gửi duyệt Quality Gate và log worklog nhanh.
 */
export default function MySprintTasksTab({ onQuickWorklog, onTasksCountChange, refreshSignal = 0 }) {
  const navigate = useNavigate();
  const toast = useToast();
  const [tasks, setTasks] = useState([]);
  const [loading, setLoading] = useState(true);
  const [statusFilter, setStatusFilter] = useState('');
  const [keyword, setKeyword] = useState('');
  const [busyId, setBusyId] = useState(null);

  const [submitModal, setSubmitModal] = useState(null);
  const [deliverableUrl, setDeliverableUrl] = useState('');
  const [deliverableUrlError, setDeliverableUrlError] = useState('');
  const [employeeNote, setEmployeeNote] = useState('');

  const onTasksCountChangeRef = useRef(onTasksCountChange);
  onTasksCountChangeRef.current = onTasksCountChange;

  const loadTasks = useCallback(async (silent = false) => {
    try {
      if (!silent) setLoading(true);
      const res = await api.get('/api/tech-sales/my-tasks');
      const list = res.data?.data || [];
      setTasks(list);
      onTasksCountChangeRef.current?.(list.filter((t) => t.status !== 'DONE').length, list.length);
    } catch {
      if (!silent) setTasks([]);
    } finally {
      if (!silent) setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadTasks();
  }, [loadTasks]);

  useEffect(() => {
    if (refreshSignal > 0) {
      loadTasks(true);
    }
  }, [refreshSignal, loadTasks]);

  useRealtimeSync(() => loadTasks(true), {
    events: ['hrm:tech-sync', 'hrm:notification'],
    paused: Boolean(submitModal),
  });

  const counts = useMemo(() => {
    return {
      TODO: tasks.filter((t) => t.status === 'TODO').length,
      IN_PROGRESS: tasks.filter((t) => t.status === 'IN_PROGRESS').length,
      IN_REVIEW: tasks.filter((t) => t.status === 'IN_REVIEW').length,
      DONE: tasks.filter((t) => t.status === 'DONE').length,
    };
  }, [tasks]);

  const filtered = useMemo(() => {
    const kw = keyword.trim().toLowerCase();
    return tasks.filter((t) => {
      if (statusFilter && t.status !== statusFilter) return false;
      if (!kw) return true;
      return (
        t.title?.toLowerCase().includes(kw) ||
        t.projectCode?.toLowerCase().includes(kw) ||
        t.projectName?.toLowerCase().includes(kw) ||
        t.milestoneTitle?.toLowerCase().includes(kw)
      );
    });
  }, [tasks, statusFilter, keyword]);

  const updateStatus = async (task, nextStatus, extra = {}) => {
    try {
      setBusyId(task.id);
      await api.put(`/api/tech-sales/tasks/${task.id}/status`, {
        status: nextStatus,
        deliverableUrl: extra.deliverableUrl ?? task.deliverableUrl ?? null,
        employeeNote: extra.employeeNote ?? task.employeeNote ?? null,
      });
      toast?.show(
        'Đã cập nhật nhiệm vụ',
        nextStatus === 'IN_REVIEW'
          ? `Đã gửi "${task.title}" cho Tech Lead duyệt. Khi được duyệt, tiến độ Milestone & Sprint sẽ tự tăng!`
          : `Đã chuyển "${task.title}" sang Đang làm.`,
        'success'
      );
      setSubmitModal(null);
      await loadTasks(true);
    } catch (err) {
      toast?.show('Không thể cập nhật', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
    } finally {
      setBusyId(null);
    }
  };

  if (loading) {
    return (
      <div className="bg-white rounded-2xl border border-slate-200 p-10 flex items-center justify-center gap-2 text-xs text-slate-500">
        <Loader2 size={16} className="animate-spin text-blue-600" />
        <span>Đang tải danh sách Nhiệm vụ Sprint được phân công...</span>
      </div>
    );
  }

  return (
    <div className="space-y-4">
      {/* 4 KPI filter strip */}
      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 tabular-nums">
        {[
          { key: 'TODO', label: 'Chờ làm', val: counts.TODO, tone: 'text-slate-800 border-slate-200 bg-white' },
          { key: 'IN_PROGRESS', label: 'Đang làm', val: counts.IN_PROGRESS, tone: 'text-blue-800 border-blue-200 bg-blue-50/40' },
          { key: 'IN_REVIEW', label: 'Chờ duyệt (Quality Gate)', val: counts.IN_REVIEW, tone: 'text-amber-800 border-amber-200 bg-amber-50/50' },
          { key: 'DONE', label: 'Đã hoàn tất', val: counts.DONE, tone: 'text-emerald-800 border-emerald-200 bg-emerald-50/50' },
        ].map((box) => (
          <button
            key={box.key}
            type="button"
            onClick={() => setStatusFilter((prev) => (prev === box.key ? '' : box.key))}
            className={`p-3.5 rounded-xl border text-left transition cursor-pointer ${box.tone} ${
              statusFilter === box.key ? 'ring-2 ring-[#1E3A8A]' : 'hover:border-blue-300'
            }`}
          >
            <span className="text-[11px] font-semibold opacity-80 block">{box.label}</span>
            <p className="text-2xl font-extrabold mt-0.5">{box.val}</p>
          </button>
        ))}
      </div>

      {/* Filter bar */}
      <div className="bg-white rounded-2xl border border-slate-200 p-4 flex flex-wrap items-center justify-between gap-3">
        <div className="relative flex-1 min-w-[220px]">
          <Search size={14} className="absolute left-3 top-2.5 text-slate-400" />
          <input
            value={keyword}
            onChange={(e) => setKeyword(e.target.value)}
            placeholder="Tìm theo tên Task, mã dự án, Milestone..."
            className="w-full pl-8 pr-3 py-2 rounded-xl border border-slate-200 text-xs outline-none focus:border-blue-500"
          />
        </div>
        {statusFilter && (
          <button
            type="button"
            onClick={() => setStatusFilter('')}
            className="text-xs font-bold text-blue-700 hover:underline cursor-pointer"
          >
            Xem tất cả trạng thái
          </button>
        )}
      </div>

      {/* List */}
      {filtered.length === 0 ? (
        <div className="bg-white rounded-2xl border border-dashed border-slate-200 p-10 text-center space-y-2">
          <CheckSquare size={28} className="mx-auto text-slate-300" />
          <p className="text-sm font-bold text-slate-700">
            {tasks.length === 0
              ? 'Bạn chưa có nhiệm vụ Sprint nào được phân công'
              : 'Không có nhiệm vụ nào khớp bộ lọc hiện tại'}
          </p>
          <p className="text-xs text-slate-500">
            Khi Tech Lead hoặc Quản lý chia Milestone thành Task, công việc của bạn sẽ tự động xuất hiện tại đây.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {filtered.map((t) => {
            const st = STATUS_META[t.status] || STATUS_META.TODO;
            const loggedHrs = Number(t.loggedHours || 0);
            const estHrs = Number(t.estimatedHours || 0);
            const hasLogged = (t.worklogCount || 0) > 0 || loggedHrs > 0;
            const isOverEstimate = estHrs > 0 && loggedHrs > estHrs;
            return (
              <div
                key={t.id}
                className="bg-white rounded-2xl border border-slate-200 p-4 shadow-2xs hover:border-blue-300 transition space-y-2.5"
              >
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="space-y-1 min-w-0 flex-1">
                    <div className="flex items-center gap-2 flex-wrap">
                      <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border ${st.badge}`}>
                        {st.label}
                      </span>
                      <button
                        type="button"
                        onClick={() => navigate(`/employee/my-projects/${t.projectId}`)}
                        className="inline-flex items-center gap-1 font-mono text-[11px] font-bold px-2 py-0.5 rounded bg-blue-50 text-[#0F2557] border border-blue-200 hover:bg-blue-100 cursor-pointer"
                      >
                        <FolderGit2 size={11} />
                        <span>{t.projectCode}</span>
                      </button>
                      {t.sprintCode && (
                        <span className="text-[11px] font-semibold text-slate-600">
                          {t.sprintCode} · {t.milestoneTitle}
                        </span>
                      )}
                      {t.aiGenerated && (
                        <span className="inline-flex items-center gap-1 text-[10px] font-bold px-2 py-0.5 rounded-full bg-indigo-50 text-indigo-700 border border-indigo-200">
                          <Sparkles size={10} />
                          AI gợi ý phân công
                        </span>
                      )}
                    </div>
                    <h4 className="text-sm font-extrabold text-slate-900">{t.title}</h4>
                    {t.description && <p className="text-xs text-slate-600">{t.description}</p>}
                  </div>

                  <div className="text-right text-xs text-slate-500 shrink-0 tabular-nums space-y-1">
                    {hasLogged ? (
                      <div className="flex flex-col items-end gap-0.5">
                        <span
                          title={`Đã ghi nhận ${t.worklogCount || 1} lần giờ công (chờ duyệt / đã duyệt) cho Task này`}
                          className={`inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full border text-[11px] font-bold ${
                            isOverEstimate
                              ? 'bg-amber-50 text-amber-800 border-amber-300'
                              : 'bg-emerald-50 text-emerald-800 border-emerald-200'
                          }`}
                        >
                          <Clock size={11} />
                          <span>
                            Đã log {formatHours(loggedHrs)} / {formatHours(estHrs)}
                          </span>
                        </span>
                        <span className="text-[10px] text-slate-400">
                          {t.worklogCount || 1} lần ghi · Hạn: {formatDateVN(t.dueDate)}
                        </span>
                      </div>
                    ) : (
                      <div className="flex flex-col items-end gap-0.5">
                        {t.status === 'IN_PROGRESS' ? (
                          <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full border text-[11px] font-bold bg-slate-100 text-slate-700 border-slate-200">
                            <Clock size={11} />
                            <span>Đã log 0h / {formatHours(estHrs)}</span>
                          </span>
                        ) : (
                          <p className="font-bold text-[#0F2557]">{t.estimatedHours} giờ</p>
                        )}
                        <p className="text-[11px]">Hạn: {formatDateVN(t.dueDate)}</p>
                      </div>
                    )}
                  </div>
                </div>

                {t.aiAssignmentReason && (
                  <p className="text-[11px] text-blue-900 bg-blue-50/70 border border-blue-100 rounded-lg px-3 py-1.5">
                    <strong>Lý do phân công:</strong> {t.aiAssignmentReason}
                  </p>
                )}

                {t.reviewNote && (
                  <div
                    className={`rounded-lg px-3 py-2 text-xs border ${
                      t.status === 'DONE'
                        ? 'bg-emerald-50 border-emerald-200 text-emerald-900'
                        : 'bg-rose-50 border-rose-200 text-rose-900'
                    }`}
                  >
                    <strong>Phản hồi duyệt ({t.reviewedByName || 'Tech Lead'}):</strong> {t.reviewNote}
                  </div>
                )}

                <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-slate-100">
                  <div className="flex items-center gap-3 text-[11px] text-slate-500">
                    {t.deliverableUrl && (
                      <a
                        href={t.deliverableUrl}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1 text-blue-700 font-semibold hover:underline"
                      >
                        <span>Link PR / Kết quả đã nộp</span>
                        <ExternalLink size={11} />
                      </a>
                    )}
                    {t.employeeNote && <span className="italic">Ghi chú: {t.employeeNote}</span>}
                  </div>

                  <div className="flex items-center gap-2 flex-wrap">
                    {t.status === 'TODO' && (
                      <button
                        type="button"
                        disabled={busyId === t.id}
                        onClick={() => updateStatus(t, 'IN_PROGRESS')}
                        className="inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-bold cursor-pointer"
                      >
                        <Play size={13} />
                        <span>Bắt đầu làm</span>
                      </button>
                    )}

                    {t.status === 'IN_PROGRESS' && (
                      <>
                        {onQuickWorklog && (
                          <button
                            type="button"
                            onClick={() => onQuickWorklog(t)}
                            className={`inline-flex items-center gap-1 px-3 py-1.5 rounded-xl text-xs font-bold cursor-pointer transition ${
                              hasLogged
                                ? 'bg-blue-50 hover:bg-blue-100 text-blue-800 border border-blue-200'
                                : 'bg-slate-100 hover:bg-slate-200 text-slate-700'
                            }`}
                          >
                            {hasLogged ? <Plus size={13} /> : <Clock size={13} />}
                            <span>{hasLogged ? 'Log thêm giờ' : 'Log Worklog'}</span>
                          </button>
                        )}
                        <button
                          type="button"
                          disabled={busyId === t.id}
                          onClick={() => {
                            setSubmitModal(t);
                            setDeliverableUrl(t.deliverableUrl || '');
                            setDeliverableUrlError('');
                            setEmployeeNote(t.employeeNote || '');
                          }}
                          className="inline-flex items-center gap-1 px-3.5 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold cursor-pointer"
                        >
                          <Send size={13} />
                          <span>Hoàn thành · Gửi duyệt</span>
                        </button>
                      </>
                    )}

                    {t.status === 'IN_REVIEW' && (
                      <span className="inline-flex items-center gap-1 text-xs font-bold text-amber-700">
                        <Clock size={13} />
                        <span>Đang chờ Quản lý / Tech Lead duyệt</span>
                      </span>
                    )}

                    {t.status === 'DONE' && (
                      <span className="inline-flex items-center gap-1 text-xs font-bold text-emerald-700">
                        <CheckCircle2 size={14} />
                        <span>Đã đồng bộ tiến độ Sprint</span>
                      </span>
                    )}
                  </div>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {/* Modal Gửi duyệt Task (Quality Gate -> IN_REVIEW) */}
      {submitModal &&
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
                  <h3 className="text-sm font-extrabold text-slate-900">Báo cáo hoàn thành &amp; Gửi duyệt</h3>
                  <p className="text-[11px] text-slate-500">{submitModal.projectCode} · {submitModal.sprintCode}</p>
                </div>
                <button
                  type="button"
                  onClick={() => setSubmitModal(null)}
                  className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                >
                  <X size={17} />
                </button>
              </div>
              <form
                noValidate
                onSubmit={(e) => {
                  e.preventDefault();
                  const cleanUrl = deliverableUrl.trim();
                  if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                    const msg =
                      'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.';
                    setDeliverableUrlError(msg);
                    toast?.show('Đường link chưa hợp lệ', msg, 'error');
                    return;
                  }
                  setDeliverableUrlError('');
                  updateStatus(submitModal, 'IN_REVIEW', { deliverableUrl: cleanUrl, employeeNote });
                }}
                className="p-5 space-y-3 text-xs"
              >
                <p className="font-bold text-slate-900">{submitModal.title}</p>
                <div className="space-y-1.5">
                  <label className="block font-bold text-slate-700">Link Pull Request / Kết quả bàn giao</label>
                  <input
                    type="url"
                    maxLength={500}
                    value={deliverableUrl}
                    onChange={(e) => {
                      const next = e.target.value;
                      setDeliverableUrl(next);
                      if (deliverableUrlError && isValidHttpUrl(next)) {
                        setDeliverableUrlError('');
                      }
                    }}
                    onBlur={() => {
                      const cleanUrl = deliverableUrl.trim();
                      if (cleanUrl && !isValidHttpUrl(cleanUrl)) {
                        setDeliverableUrlError(
                          'Link Pull Request / Kết quả bàn giao phải là đường link hợp lệ bắt đầu bằng http:// hoặc https:// (VD: https://github.com/..., https://figma.com/...), hoặc để trống.'
                        );
                      } else {
                        setDeliverableUrlError('');
                      }
                    }}
                    placeholder="https://github.com/company/repo/pull/..."
                    aria-invalid={Boolean(deliverableUrlError)}
                    className={`w-full px-3 py-2 rounded-xl border outline-none transition ${
                      deliverableUrlError
                        ? 'bg-rose-50/40 border-rose-400 text-rose-900 focus:bg-white focus:border-rose-500 focus:ring-2 focus:ring-rose-500/15'
                        : 'border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15'
                    }`}
                  />
                  {deliverableUrlError && (
                    <p role="alert" className="text-[11px] font-medium text-rose-600 flex items-start gap-1 leading-snug">
                      <AlertCircle size={12} className="shrink-0 mt-0.5 text-rose-500" />
                      <span>{deliverableUrlError}</span>
                    </p>
                  )}
                  {!deliverableUrl.trim() && (
                    <p className="text-[11px] text-amber-800 bg-amber-50/90 border border-amber-200 rounded-lg px-2.5 py-1.5 flex items-start gap-1.5 leading-relaxed">
                      <AlertTriangle size={12} className="shrink-0 mt-0.5 text-amber-600" />
                      <span>
                        Cảnh báo: Bạn đang để trống đường link bàn giao (GitHub PR / Figma / Test Report / Staging). Bạn vẫn có thể gửi duyệt, nhưng nên đính kèm đường link hợp lệ (http(s)://...) để Tech Lead kiểm tra nhanh hơn.
                      </span>
                    </p>
                  )}
                </div>
                <div>
                  <label className="block font-bold text-slate-700 mb-1">Ghi chú kết quả cho Tech Lead</label>
                  <textarea
                    rows={3}
                    value={employeeNote}
                    onChange={(e) => setEmployeeNote(e.target.value)}
                    placeholder="Đã triển khai xong, chạy unit test đạt 100%..."
                    className="w-full px-3 py-2 rounded-xl border border-slate-300"
                  />
                </div>
                <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
                  <button
                    type="button"
                    onClick={() => setSubmitModal(null)}
                    className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="submit"
                    disabled={busyId === submitModal.id}
                    className="px-4 py-2 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white font-bold cursor-pointer"
                  >
                    Gửi duyệt hoàn tất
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
