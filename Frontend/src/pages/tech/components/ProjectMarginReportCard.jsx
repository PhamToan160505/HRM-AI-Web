import React, { useEffect, useState, useCallback } from 'react';
import { TrendingUp, RefreshCw, ShieldCheck, Loader2, ExternalLink } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import api from '../../../services/api';
import { useAuth } from '../../../context/AuthContext';
import { formatCurrencyVND } from '../techHelpers';

/**
 * Module S5: Báo cáo Biên Lợi nhuận Dự án Khách hàng 3 bên (Kinh doanh <-> Công nghệ <-> Tài chính).
 * Bảo mật B-10: Chỉ gọi & hiển thị cho CEO, Admin, Phòng Tài chính - Kế toán.
 */
export default function ProjectMarginReportCard() {
  const { role } = useAuth();
  const navigate = useNavigate();
  const [rows, setRows] = useState([]);
  const [loading, setLoading] = useState(true);
  const [forbidden, setForbidden] = useState(false);

  const loadMargins = useCallback(async () => {
    try {
      setLoading(true);
      setForbidden(false);
      const res = await api.get('/api/tech-sales/project-margins');
      setRows(res.data?.data || []);
    } catch (err) {
      if (err.response?.status === 403) {
        setForbidden(true);
      }
      setRows([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadMargins();
  }, [loadMargins]);

  if (forbidden) return null;

  const totalRev = rows.reduce((s, r) => s + Number(r.totalRevenueVnd || 0), 0);
  const totalCost = rows.reduce((s, r) => s + Number(r.cumulativeLaborCostVnd || 0), 0);
  const totalProfit = totalRev - totalCost;
  const avgMargin = totalRev > 0 ? Math.round(((totalProfit * 100) / totalRev) * 10) / 10 : null;

  const projectLinkPrefix =
    role === 'ceo' ? '/ceo/tech-projects' : role === 'giam_doc_phong_ban' ? '/director/tech-projects' : '/manager/tech-projects';

  return (
    <div className="bg-white rounded-2xl border border-slate-200 shadow-2xs p-5 space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <div className="inline-flex items-center gap-1.5 text-[11px] font-bold text-[#0F2557] bg-blue-50 border border-blue-200 px-2.5 py-0.5 rounded-full">
            <ShieldCheck size={12} className="text-blue-600" />
            <span>Kinh doanh ↔ Công nghệ ↔ Tài chính (Bảo mật B-10)</span>
          </div>
          <h3 className="text-base font-extrabold text-slate-900 mt-1 flex items-center gap-2">
            <TrendingUp size={17} className="text-emerald-600" />
            <span>Báo cáo Biên Lợi nhuận Gộp Dự án Khách hàng</span>
          </h3>
          <p className="text-xs text-slate-500">
            Đối chiếu Giá trị Hợp đồng + Phụ lục Change Request (Kinh doanh) với Giá vốn nhân công lũy kế từ Worklog đã duyệt (Công nghệ &amp; Tài chính).
          </p>
        </div>
        <button
          type="button"
          onClick={loadMargins}
          disabled={loading}
          className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-50 hover:bg-slate-100 border border-slate-200 text-xs font-bold text-slate-700 cursor-pointer"
        >
          <RefreshCw size={13} className={loading ? 'animate-spin text-blue-600' : ''} />
          <span>Làm mới</span>
        </button>
      </div>

      {loading ? (
        <div className="py-10 flex items-center justify-center gap-2 text-xs text-slate-400">
          <Loader2 size={16} className="animate-spin text-blue-600" />
          <span>Đang tính toán biên lợi nhuận gộp dự án...</span>
        </div>
      ) : rows.length === 0 ? (
        <div className="py-8 text-center rounded-xl border border-dashed border-slate-200 bg-slate-50/60 text-xs text-slate-500">
          Chưa có dự án khách hàng nào được khởi tạo từ Hợp đồng Phòng Kinh doanh.
        </div>
      ) : (
        <>
          <div className="grid grid-cols-2 lg:grid-cols-4 gap-3 tabular-nums">
            <div className="p-3.5 rounded-xl bg-blue-50/60 border border-blue-200">
              <span className="text-[11px] font-semibold text-slate-600 block">Tổng Doanh thu (HĐ + CR)</span>
              <p className="text-base font-extrabold text-[#0F2557] mt-0.5">{formatCurrencyVND(totalRev)}</p>
            </div>
            <div className="p-3.5 rounded-xl bg-slate-50 border border-slate-200">
              <span className="text-[11px] font-semibold text-slate-600 block">Giá vốn Nhân công Lũy kế</span>
              <p className="text-base font-extrabold text-slate-900 mt-0.5">{formatCurrencyVND(totalCost)}</p>
            </div>
            <div className="p-3.5 rounded-xl bg-emerald-50/70 border border-emerald-200">
              <span className="text-[11px] font-semibold text-slate-600 block">Lãi gộp Lũy kế</span>
              <p className={`text-base font-extrabold mt-0.5 ${totalProfit >= 0 ? 'text-emerald-700' : 'text-rose-700'}`}>
                {formatCurrencyVND(totalProfit)}
              </p>
            </div>
            <div className="p-3.5 rounded-xl bg-white border border-slate-200">
              <span className="text-[11px] font-semibold text-slate-600 block">Biên Lợi nhuận Trung bình</span>
              <p
                className={`text-lg font-black mt-0.5 ${
                  avgMargin == null
                    ? 'text-slate-400'
                    : avgMargin >= 40
                    ? 'text-emerald-700'
                    : avgMargin >= 20
                    ? 'text-amber-700'
                    : 'text-rose-700'
                }`}
              >
                {avgMargin != null ? `${avgMargin}%` : '—'}
              </p>
            </div>
          </div>

          <div className="overflow-x-auto border border-slate-200 rounded-xl">
            <table className="w-full text-left border-collapse text-xs">
              <thead>
                <tr className="bg-slate-50 border-b border-slate-200 text-[11px] font-bold text-slate-500 uppercase">
                  <th className="py-3 px-4">Dự án / Hợp đồng</th>
                  <th className="py-3 px-3 text-right">Doanh thu (HĐ + CR)</th>
                  <th className="py-3 px-3 text-right">Giá vốn nhân công</th>
                  <th className="py-3 px-3 text-right">Lãi gộp</th>
                  <th className="py-3 px-3 text-right">Biên LN %</th>
                  <th className="py-3 px-3 text-right">Công sức / Tiến độ</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100 tabular-nums">
                {rows.map((r) => {
                  const badge =
                    r.marginHealth === 'HEALTHY'
                      ? 'bg-emerald-50 text-emerald-800 border-emerald-200'
                      : r.marginHealth === 'WARNING'
                      ? 'bg-amber-50 text-amber-800 border-amber-200'
                      : 'bg-rose-50 text-rose-800 border-rose-200';
                  return (
                    <tr key={r.projectId} className="hover:bg-slate-50/70">
                      <td className="py-3 px-4">
                        <div className="flex items-center gap-1.5 flex-wrap">
                          <span className="font-mono text-[11px] font-bold px-1.5 py-0.5 rounded bg-blue-50 text-[#0F2557] border border-blue-200">
                            {r.projectCode}
                          </span>
                          <span className="font-bold text-slate-900">{r.projectName}</span>
                          {role === 'ceo' && (
                            <button
                              type="button"
                              onClick={() => navigate(`${projectLinkPrefix}/${r.projectId}`)}
                              className="text-blue-600 hover:text-blue-800 cursor-pointer"
                              title="Mở chi tiết dự án"
                            >
                              <ExternalLink size={12} />
                            </button>
                          )}
                        </div>
                        <p className="text-[11px] text-slate-500 mt-0.5">
                          HĐ {r.contractNumber || '—'} · KH: {r.clientName || '—'} · KD: {r.salesOwnerName || '—'}
                        </p>
                      </td>
                      <td className="py-3 px-3 text-right">
                        <strong className="text-slate-900 block">{formatCurrencyVND(r.totalRevenueVnd)}</strong>
                        {Number(r.approvedCrRevenueVnd || 0) > 0 && (
                          <span className="text-[10px] text-blue-700 font-semibold">
                            (+{formatCurrencyVND(r.approvedCrRevenueVnd)} phụ lục CR)
                          </span>
                        )}
                      </td>
                      <td className="py-3 px-3 text-right font-bold text-slate-800">
                        {formatCurrencyVND(r.cumulativeLaborCostVnd)}
                      </td>
                      <td className="py-3 px-3 text-right font-extrabold text-emerald-700">
                        {formatCurrencyVND(r.grossProfitVnd)}
                      </td>
                      <td className="py-3 px-3 text-right">
                        <span className={`inline-block font-extrabold px-2.5 py-0.5 rounded-full border ${badge}`}>
                          {r.grossMarginPercent != null ? `${r.grossMarginPercent}%` : '—'}
                        </span>
                      </td>
                      <td className="py-3 px-3 text-right">
                        <span className="font-bold text-slate-800 block">
                          {r.approvedManDays} / {r.estimatedEffortDays ?? '—'} MD
                        </span>
                        <span className="text-[10px] text-slate-500">
                          Tiến độ: {r.actualProgressPercent}%
                          {r.effortBurnPercent != null ? ` · Burn ${r.effortBurnPercent}%` : ''}
                        </span>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </>
      )}
    </div>
  );
}
