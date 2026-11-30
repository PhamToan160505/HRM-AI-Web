import React, { useEffect, useState } from 'react';
import { Activity, AlertTriangle, CheckCircle2, Users, Loader2, ExternalLink, Check } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import api from '../../../services/api';
import { useAuth } from '../../../context/AuthContext';

export function pickDefaultPreSalesEngineerIds(engineers = []) {
  if (!Array.isArray(engineers) || engineers.length === 0) return [];
  const isManagerTitle = (eng) => {
    const t = String(eng.chucVu || '').toLowerCase();
    return t.includes('trưởng phòng') || t.includes('giám đốc');
  };
  const skilledDevs = engineers.filter((e) => !isManagerTitle(e) && Array.isArray(e.topSkills) && e.topSkills.length > 0);
  if (skilledDevs.length > 0) return skilledDevs.map((e) => e.userId);
  const nonManagers = engineers.filter((e) => !isManagerTitle(e));
  if (nonManagers.length > 0) return nonManagers.map((e) => e.userId);
  return engineers.map((e) => e.userId);
}

/**
 * Module S1: Thẻ Cố vấn Công suất Pre-Sales (Nhúng trong modal Thẩm định Báo giá của Phòng Công nghệ).
 * Giúp Trưởng phòng / Giám đốc Công nghệ thấy ngay FTE trống, chọn đội hình dự kiến & đối chiếu ngày công khả dụng.
 */
export default function PreSalesCapacityCard({
  quotationId,
  effortDays,
  onCapacityLoaded,
  selectedEngineerIds = [],
  onToggleEngineer,
  onSelectEngineerIds,
}) {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [capacity, setCapacity] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');
    api
      .get('/api/tech-sales/presales-capacity', {
        params: quotationId ? { quotationId } : {},
      })
      .then((res) => {
        if (active) {
          const data = res.data?.data || null;
          setCapacity(data);
          onCapacityLoaded?.(data);
        }
      })
      .catch((err) => {
        if (active) {
          setError(err.response?.data?.message || 'Không tải được công suất hiện tại của Phòng Công nghệ.');
          onCapacityLoaded?.(null);
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [quotationId, onCapacityLoaded]);

  const parsedEffort = Number(effortDays) || 0;
  const availMd = Number(capacity?.availableManDaysPerMonth || 0);
  const isOverCapacity = parsedEffort > 0 && availMd < parsedEffort;
  const benchRoute =
    role === 'giam_doc_phong_ban'
      ? '/director/tech-projects?tab=bench'
      : role === 'ceo'
      ? '/ceo/tech-projects?tab=bench'
      : '/manager/tech-projects?tab=bench';

  if (loading) {
    return (
      <div className="rounded-xl border border-blue-200 bg-blue-50/50 p-3.5 text-xs text-slate-600 flex items-center gap-2">
        <Loader2 size={14} className="animate-spin text-blue-600" />
        <span>Đang tổng hợp công suất thực tế &amp; ghế chờ (Bench) của Phòng Công nghệ...</span>
      </div>
    );
  }

  if (error || !capacity) {
    return (
      <div className="rounded-xl border border-slate-200 bg-slate-50 p-3 text-xs text-slate-500">
        {error || 'Chưa có dữ liệu công suất Pre-Sales.'}
      </div>
    );
  }

  return (
    <div className="rounded-xl border border-blue-200 bg-gradient-to-br from-slate-50 to-blue-50/40 p-4 space-y-3 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-2 font-bold text-[#0F2557]">
          <Activity size={15} className="text-blue-600" />
          <span>Cố vấn Công suất Phòng Công nghệ (Pre-Sales Advisor)</span>
        </div>
        <button
          type="button"
          onClick={() => navigate(benchRoute)}
          className="inline-flex items-center gap-1 text-[11px] font-semibold text-blue-700 hover:underline cursor-pointer"
        >
          <span>Mở Bench &amp; Tuyển dụng</span>
          <ExternalLink size={12} />
        </button>
      </div>

      <div className="grid grid-cols-2 sm:grid-cols-4 gap-2.5 tabular-nums">
        <div className="rounded-lg bg-white border border-slate-200 px-3 py-2">
          <span className="text-[11px] text-slate-500 block">Đội ngũ hiện hữu</span>
          <strong className="text-sm text-slate-900">{capacity.totalActiveEngineers} kỹ sư</strong>
        </div>
        <div className="rounded-lg bg-white border border-slate-200 px-3 py-2">
          <span className="text-[11px] text-slate-500 block">Đang chạy dự án</span>
          <strong className="text-sm text-blue-800">{capacity.allocatedFte} / {capacity.totalFte} FTE</strong>
        </div>
        <div className="rounded-lg bg-white border border-emerald-200 px-3 py-2">
          <span className="text-[11px] text-slate-500 block">FTE trống (Bench)</span>
          <strong className="text-sm text-emerald-700">{capacity.availableFte} FTE</strong>
        </div>
        <div className="rounded-lg bg-white border border-emerald-200 px-3 py-2">
          <span className="text-[11px] text-slate-500 block">Quỹ ngày công / tháng</span>
          <strong className="text-sm text-emerald-800">{capacity.availableManDaysPerMonth} ngày công</strong>
        </div>
      </div>

      {parsedEffort > 0 && (
        <div
          className={`rounded-lg px-3 py-2.5 border flex items-start gap-2 ${
            isOverCapacity
              ? 'bg-amber-50 border-amber-300 text-amber-900'
              : 'bg-emerald-50 border-emerald-200 text-emerald-900'
          }`}
        >
          {isOverCapacity ? (
            <AlertTriangle size={15} className="text-amber-600 shrink-0 mt-0.5" />
          ) : (
            <CheckCircle2 size={15} className="text-emerald-600 shrink-0 mt-0.5" />
          )}
          <div>
            {isOverCapacity ? (
              <>
                <strong>Cảnh báo tải cao:</strong> Dự án ước tính{' '}
                <strong>{parsedEffort} ngày công</strong>, lớn hơn quỹ trống 1 tháng hiện tại (
                <strong>{availMd} ngày công</strong>). Cân nhắc giãn lộ trình Sprint nhiều tháng hoặc tích chọn{' '}
                <em>&ldquo;Cần CEO quyết định ưu tiên nguồn lực / tuyển bổ sung&rdquo;</em>.
              </>
            ) : (
              <>
                <strong>Đủ công suất đáp ứng:</strong> Quỹ trống tháng hiện tại ({availMd} ngày công) đủ để triển khai gói{' '}
                <strong>{parsedEffort} ngày công</strong> mà không gây quá tải đội ngũ.
              </>
            )}
          </div>
        </div>
      )}

      {capacity.availableEngineers && capacity.availableEngineers.length > 0 && (() => {
        const interactive = Boolean(onToggleEngineer);
        const selectedSet = new Set(selectedEngineerIds);
        const selectedFte = Math.round(
          capacity.availableEngineers
            .filter((e) => selectedSet.has(e.userId))
            .reduce((sum, e) => sum + (Number(e.remainingPercent || 0) / 100), 0) * 100
        ) / 100;
        return (
          <div className="space-y-1.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="text-[11px] font-semibold text-slate-600 flex items-center gap-1.5">
                <Users size={13} className="text-blue-600" />
                <span>
                  Kỹ sư còn quỹ công suất ({capacity.availableEngineers.length})
                  {interactive && ' — bấm chọn đội hình dự kiến để tính gợi ý ngày công:'}
                </span>
              </p>
              {interactive && (
                <div className="flex items-center gap-2 text-[11px]">
                  <span className="font-bold text-[#0F2557] bg-blue-100/80 border border-blue-200 px-2 py-0.5 rounded-full tabular-nums">
                    Đã chọn: {selectedSet.size} người ({selectedFte} FTE)
                  </span>
                  {onSelectEngineerIds && (
                    <button
                      type="button"
                      onClick={() => onSelectEngineerIds(pickDefaultPreSalesEngineerIds(capacity.availableEngineers))}
                      className="text-blue-700 font-semibold hover:underline cursor-pointer"
                    >
                      Đội hình gợi ý
                    </button>
                  )}
                </div>
              )}
            </div>
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-1.5 max-h-36 overflow-y-auto pr-1">
              {capacity.availableEngineers.map((eng) => {
                const isSelected = selectedSet.has(eng.userId);
                const CardTag = interactive ? 'button' : 'div';
                return (
                  <CardTag
                    key={eng.userId}
                    {...(interactive ? { type: 'button', onClick: () => onToggleEngineer(eng.userId) } : {})}
                    className={`w-full text-left flex items-center justify-between gap-2 rounded-lg px-2.5 py-1.5 border transition ${
                      interactive ? 'cursor-pointer' : ''
                    } ${
                      interactive && isSelected
                        ? 'bg-blue-50/90 border-blue-500 ring-1 ring-blue-300'
                        : 'bg-white border-slate-200/90 hover:border-blue-300'
                    }`}
                  >
                    <div className="flex items-center gap-2 min-w-0">
                      {interactive && (
                        <span
                          className={`w-4 h-4 rounded flex items-center justify-center shrink-0 border ${
                            isSelected
                              ? 'bg-[#1E3A8A] border-[#1E3A8A] text-white'
                              : 'bg-white border-slate-300 text-transparent'
                          }`}
                        >
                          <Check size={11} />
                        </span>
                      )}
                      <div className="min-w-0">
                        <p className="font-semibold text-slate-800 truncate">{eng.hoTen}</p>
                        <p className="text-[10px] text-slate-500 truncate">
                          {eng.topSkills?.length ? eng.topSkills.join(', ') : eng.chucVu || 'Kỹ sư phần mềm'}
                        </p>
                      </div>
                    </div>
                    <span className="shrink-0 font-bold text-emerald-700 bg-emerald-50 border border-emerald-200 px-2 py-0.5 rounded-full text-[10px] tabular-nums">
                      Trống {eng.remainingPercent}% ({eng.availableManDaysPerMonth} MD)
                    </span>
                  </CardTag>
                );
              })}
            </div>
          </div>
        );
      })()}
    </div>
  );
}
