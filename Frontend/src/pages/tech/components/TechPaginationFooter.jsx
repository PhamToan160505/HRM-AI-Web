import React from 'react';
import { ChevronLeft, ChevronRight } from 'lucide-react';

function buildPageItems(currentPage, totalPages) {
  if (totalPages <= 7) {
    return Array.from({ length: totalPages }, (_, idx) => idx);
  }
  const items = [0];
  const left = Math.max(1, currentPage - 1);
  const right = Math.min(totalPages - 2, currentPage + 1);
  if (left > 1) items.push('ellipsis-left');
  for (let p = left; p <= right; p += 1) {
    items.push(p);
  }
  if (right < totalPages - 2) items.push('ellipsis-right');
  items.push(totalPages - 1);
  return items;
}

/**
 * Thanh phân trang Backend thống nhất cho các danh sách trong Tab Dự án Công nghệ.
 */
export default function TechPaginationFooter({
  pageData,
  loading = false,
  itemLabel = 'bản ghi',
  pageSizeOptions = [5, 10, 20],
  selectId = 'tech-page-size',
  onPageChange,
  onPageSizeChange,
  className = '',
}) {
  const totalElements = pageData?.totalElements ?? 0;
  if (totalElements <= 0) return null;

  const currentPage = pageData?.number ?? 0;
  const pageSize = pageData?.size ?? pageSizeOptions[0] ?? 5;
  const totalPages = pageData?.totalPages ?? 0;
  const from = currentPage * pageSize + 1;
  const to = Math.min((currentPage + 1) * pageSize, totalElements);

  return (
    <div
      className={`px-4 sm:px-5 py-3.5 border-t border-slate-200 bg-slate-50/70 flex flex-col sm:flex-row sm:items-center justify-between gap-3 ${className}`}
    >
      <div className="flex flex-wrap items-center gap-3 text-xs text-slate-600 tabular">
        <span>
          Hiển thị <strong className="text-slate-900">{from}</strong> –{' '}
          <strong className="text-slate-900">{to}</strong> trong tổng số{' '}
          <strong className="text-slate-900">{totalElements}</strong> {itemLabel}
        </span>

        {typeof onPageSizeChange === 'function' && (
          <div className="inline-flex items-center gap-1.5">
            <label htmlFor={selectId} className="text-[11px] font-medium text-slate-500">
              Số dòng:
            </label>
            <select
              id={selectId}
              value={String(pageSize)}
              disabled={loading}
              onChange={(e) => onPageSizeChange(Number(e.target.value) || pageSizeOptions[0] || 5)}
              className="px-2 py-1 text-xs font-semibold text-slate-700 bg-white border border-slate-200 rounded-lg outline-none focus:border-blue-500 cursor-pointer disabled:opacity-50"
            >
              {pageSizeOptions.map((opt) => (
                <option key={opt} value={String(opt)}>
                  {opt} / trang
                </option>
              ))}
            </select>
          </div>
        )}
      </div>

      {totalPages > 1 && (
        <nav className="inline-flex items-center gap-1 self-end sm:self-auto" aria-label={`Phân trang ${itemLabel}`}>
          <button
            type="button"
            disabled={currentPage <= 0 || loading}
            onClick={() => onPageChange?.(currentPage - 1)}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white hover:bg-slate-100 text-xs font-semibold text-slate-700 transition cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
          >
            <ChevronLeft size={14} />
            <span className="hidden sm:inline">Trước</span>
          </button>

          {buildPageItems(currentPage, totalPages).map((item, idx) =>
            typeof item === 'string' ? (
              <span key={`${item}-${idx}`} className="px-1.5 text-xs text-slate-400 select-none">
                ...
              </span>
            ) : (
              <button
                key={`page-${item}`}
                type="button"
                disabled={loading}
                onClick={() => onPageChange?.(item)}
                aria-current={item === currentPage ? 'page' : undefined}
                className={`min-w-[30px] h-[30px] px-2 rounded-lg text-xs font-bold tabular transition cursor-pointer disabled:cursor-not-allowed ${
                  item === currentPage
                    ? 'bg-[#1E3A8A] text-white border border-[#1E3A8A] shadow-2xs'
                    : 'bg-white hover:bg-blue-50 text-slate-700 border border-slate-200'
                }`}
              >
                {item + 1}
              </button>
            )
          )}

          <button
            type="button"
            disabled={currentPage >= totalPages - 1 || loading}
            onClick={() => onPageChange?.(currentPage + 1)}
            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white hover:bg-slate-100 text-xs font-semibold text-slate-700 transition cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
          >
            <span className="hidden sm:inline">Sau</span>
            <ChevronRight size={14} />
          </button>
        </nav>
      )}
    </div>
  );
}
