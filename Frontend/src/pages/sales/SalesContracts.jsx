import React, { useEffect, useState } from 'react';
import { CalendarCheck2, AlertTriangle } from 'lucide-react';
import api from '../../services/api';
import { Field, Select, Status, inputClass } from './SalesComponents';
import { money, dateText, labels } from './salesUtils';
import { ContractDeliveryBlock } from './SalesDeliveryAndCrPanels';

const todayIsoLocal = () => {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
};

const toIsoDateLocal = (value) => {
  if (!value) return '';
  const text = String(value).trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(text)) return text;
  const parsed = new Date(text);
  if (Number.isNaN(parsed.getTime())) return '';
  return `${parsed.getFullYear()}-${String(parsed.getMonth() + 1).padStart(2, '0')}-${String(parsed.getDate()).padStart(2, '0')}`;
};

export function getSignedDateBounds(contract, quotation) {
  const today = todayIsoLocal();
  const validUntil = toIsoDateLocal(quotation?.valid_until);
  const endDate = toIsoDateLocal(contract?.end_date);
  const createdDate = toIsoDateLocal(contract?.created_at);
  const maxCandidates = [today, validUntil, endDate].filter(Boolean).sort();
  const maxDate = maxCandidates[0] || today;
  const minDate = createdDate && createdDate <= maxDate ? createdDate : '';
  return { today, validUntil, endDate, minDate, maxDate };
}

export function validateSignedDate(signedDate, bounds) {
  if (!signedDate) return '';
  const { today, validUntil, endDate, minDate } = bounds;
  if (signedDate > today) return `Ngày ký thực tế không được ở tương lai (tối đa hôm nay ${dateText(today)}).`;
  if (validUntil && signedDate > validUntil) return `Ngày ký thực tế không được vượt quá hạn hiệu lực báo giá (${dateText(validUntil)}).`;
  if (endDate && signedDate > endDate) return `Ngày ký thực tế không được sau ngày kết thúc dự kiến của hợp đồng (${dateText(endDate)}).`;
  if (minDate && signedDate < minDate) return `Ngày ký thực tế không được trước ngày lập hợp đồng (${dateText(minDate)}).`;
  return '';
}

const addWorkingDaysIso = (workingDays) => {
  const target = Math.max(1, Math.ceil(Number(workingDays) || 1));
  const cur = new Date();
  cur.setHours(0, 0, 0, 0);
  let added = 0;
  while (added < target) {
    cur.setDate(cur.getDate() + 1);
    const day = cur.getDay();
    if (day !== 0 && day !== 6) added += 1;
  }
  return `${cur.getFullYear()}-${String(cur.getMonth() + 1).padStart(2, '0')}-${String(cur.getDate()).padStart(2, '0')}`;
};

const computeSuggestedEndFromReview = (reviews = []) => {
  const approved = (reviews || []).filter((r) => Boolean(r.approved));
  if (approved.length === 0) return null;
  const latest = approved[approved.length - 1];
  const planText = String(latest.delivery_plan || '');
  const resourceText = String(latest.resource_needs || '');
  const effortDays = Number(latest.effort_days || 0);

  const parseDurationMatch = (m) => {
    const qty = Number(m[1].replace(',', '.'));
    const unitRaw = m[2].toLowerCase();
    if (!(qty > 0)) return null;
    let workingDays = qty;
    let label = `${qty} ngày làm việc`;
    if (unitRaw.includes('tháng')) {
      workingDays = Math.round(qty * 22);
      label = `${qty} tháng (${workingDays} ngày làm việc)`;
    } else if (unitRaw.includes('tuần')) {
      workingDays = Math.round(qty * 5);
      label = `${qty} tuần (${workingDays} ngày làm việc)`;
    }
    return {
      suggestedIso: addWorkingDaysIso(workingDays),
      workingDays,
      effortDays,
      basisLabel: `thời lượng thẩm định ${label}`,
    };
  };

  const formatWorkingDuration = (workingDays) => {
    if (workingDays >= 22) {
      const months = Math.round((workingDays / 22) * 10) / 10;
      return Number.isInteger(months)
        ? `${workingDays} ngày làm việc (${months} tháng)`
        : `${workingDays} ngày làm việc (~${months} tháng)`;
    }
    if (workingDays >= 5) {
      const weeks = Math.round((workingDays / 5) * 10) / 10;
      return Number.isInteger(weeks)
        ? `${workingDays} ngày làm việc (${weeks} tuần)`
        : `${workingDays} ngày làm việc (~${weeks} tuần)`;
    }
    return `${workingDays} ngày làm việc`;
  };

  // 1. Ưu tiên dòng chuẩn do công cụ gợi ý ngày công tự đồng bộ
  const structuredMatch = planText.match(/Thời lượng triển khai dự kiến:\s*(\d+(?:[.,]\d+)?)\s*(tháng|tuần|ngày\s*làm\s*việc|ngày)/i);
  if (structuredMatch) {
    const parsed = parseDurationMatch(structuredMatch);
    if (parsed) return parsed;
  }

  // 2. Tính chính xác từ effort_days chia cho tổng % FTE đội hình ghi trong thẩm định (VD: 48.4 / 1.1 FTE = 44 ngày = 2 tháng)
  if (effortDays > 0) {
    const pctMatches = [...resourceText.matchAll(/(\d+(?:[.,]\d+)?)\s*%/g)]
      .map((m) => Number(m[1].replace(',', '.')))
      .filter((n) => n > 0 && n <= 100);
    if (pctMatches.length > 0) {
      const totalFte = Math.round((pctMatches.reduce((a, b) => a + b, 0) / 100) * 100) / 100;
      if (totalFte > 0) {
        const workingDays = Math.max(1, Math.round(effortDays / totalFte));
        return {
          suggestedIso: addWorkingDaysIso(workingDays),
          workingDays,
          effortDays,
          includesEffort: true,
          basisLabel: `công thức ${effortDays} ngày công ÷ ${totalFte} FTE = ${formatWorkingDuration(workingDays)}`,
        };
      }
    }

    // 3. Ưu tiên trực tiếp con số effort_days chính thức đã lưu từ Phòng Công nghệ (không bị nhiễu bởi chữ tự do trong văn bản tiến độ)
    const workingDays = Math.max(1, Math.ceil(effortDays));
    return {
      suggestedIso: addWorkingDaysIso(workingDays),
      workingDays,
      effortDays,
      includesEffort: true,
      basisLabel: `công sức thẩm định ${effortDays} ngày công (${formatWorkingDuration(workingDays)})`,
    };
  }

  // 4. Fallback đọc số tháng / tuần / ngày trong kế hoạch triển khai nếu chưa có effort_days
  const looseMatch = planText.match(/(\d+(?:[.,]\d+)?)\s*(tháng|tuần|ngày\s*làm\s*việc|ngày)/i);
  if (looseMatch) {
    const parsed = parseDurationMatch(looseMatch);
    if (parsed) return parsed;
  }
  return null;
};

export function ContractFields({ type, form, setForm, data, contractId }) {
  const change = (key, value) => setForm(previous => ({ ...previous, [key]: value }));
  const field = (key, label, props = {}) => <Field label={label} value={form[key] || ''} onChange={event => change(key, event.target.value)} {...props} />;
  const [quote, setQuote] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    setQuote(null); setError('');
    if (type === 'contract' && form.quotationId) {
      api.get(`/api/sales/quotations/${form.quotationId}`).then(response => { if (active) setQuote(response.data.data); })
        .catch(() => { if (active) setError('Không tải được nội dung báo giá. Đóng và mở lại biểu mẫu để thử lại.'); });
    }
    return () => { active = false; };
  }, [type, form.quotationId]);

  if (type === 'contractConfirm') return <div className="space-y-4">
    <p className="text-sm text-slate-600">Đối chiếu bản ký với hồ sơ đã được rà soát trước khi xác nhận. Bước này mới ghi nhận cơ hội chốt thành công và cho phép bàn giao.</p>
    <a href={form.fileUrl} target="_blank" rel="noreferrer" className="font-semibold text-blue-800 underline">Mở bản đã ký để đối chiếu</a>
    <p className="text-sm">Người ký phía công ty: {form.companySigner} · Khách hàng: {form.customerSigner}</p>
    {[
      ['matchesApprovedContent', 'Nội dung, giá trị, phạm vi và điều khoản khớp hồ sơ đã duyệt.'],
      ['signerAuthorityConfirmed', 'Đã kiểm tra thẩm quyền người ký của hai bên theo hồ sơ công ty.'],
      ['signedCopyVerified', 'Đã đối chiếu bản ký đầy đủ và đúng hợp đồng này.'],
    ].map(([key, label]) => <label key={key} className="flex items-start gap-3 text-sm"><input required type="checkbox" className="mt-1 accent-blue-700" checked={!!form[key]} onChange={event => change(key, event.target.checked)} />{label}</label>)}
    {field('note', 'Ghi chú đối chiếu', { maxLength: 1000 })}
  </div>;

  if (type === 'signedContract') {
    const activeContract = (data?.contracts || []).find(item => item.id === Number(contractId));
    const activeQuote = activeContract ? (data?.quotations || []).find(q => q.id === activeContract.quotation_id) : null;
    const bounds = getSignedDateBounds(activeContract, activeQuote);
    const signedDateError = validateSignedDate(form.signedDate, bounds);
    const isInvalidHttps = Boolean(form.fileUrl && !/^https:\/\/\S+/i.test(String(form.fileUrl).trim()));
    return <div className="space-y-4">
      <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">Nộp bản đã ký để quản lý khác đối chiếu. Thao tác này ghi nhận hồ sơ ký bên ngoài hệ thống; không thực hiện ký điện tử.</p>
      <div>
        {field('signedDate', 'Ngày ký thực tế', {
          required: true,
          type: 'date',
          ...(bounds.minDate ? { min: bounds.minDate } : {}),
          max: bounds.maxDate,
        })}
        <p className="mt-1 text-xs text-slate-500">
          {bounds.minDate
            ? `Phạm vi hợp lệ: từ ${dateText(bounds.minDate)} đến ${dateText(bounds.maxDate)} (không ở tương lai, không trước ngày lập hợp đồng và không quá hạn báo giá / ngày kết thúc).`
            : `Tối đa đến ${dateText(bounds.maxDate)} (không ở tương lai, không quá hạn báo giá và không sau ngày kết thúc hợp đồng).`}
        </p>
        {signedDateError && <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">{signedDateError}</p>}
      </div>
      {field('customerSigner', 'Người ký phía khách hàng theo bản ký', { required: true, maxLength: 150 })}
      {field('companySigner', 'Người ký phía công ty theo bản ký', { required: true, maxLength: 150 })}
      <div>
        {field('fileUrl', 'Liên kết HTTPS đến bản hợp đồng đã ký', { required: true, type: 'url', maxLength: 1000, placeholder: 'https://...' })}
        {isInvalidHttps && <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">Liên kết bản hợp đồng đã ký phải bắt đầu bằng https://.</p>}
      </div>
      <p className="text-sm text-slate-600">Nhập tên người ký không cấp quyền ký. Người xác nhận hồ sơ phải kiểm tra thẩm quyền và nội dung bản ký.</p>
    </div>;
  }

  const today = todayIsoLocal();
  const isPastEndDate = Boolean(form.endDate && form.endDate < today);
  const suggestion = computeSuggestedEndFromReview(quote?.reviews);
  const isEarlierThanTech = Boolean(form.endDate && !isPastEndDate && suggestion && form.endDate < suggestion.suggestedIso);

  return <div className="space-y-4">
    <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">Số hợp đồng được cấp tự động khi lưu. Giá trị, phạm vi và điều khoản lấy từ báo giá đã chấp thuận. Muốn đổi nội dung thương mại, cần quay lại báo giá để duyệt lại trước khi ký.</p>
    <Field label="Báo giá khách hàng đã chấp thuận"><Select required disabled={!!form.id} value={form.quotationId} onChange={event => change('quotationId', Number(event.target.value) || '')} options={data.quotations.filter(row => row.id === Number(form.quotationId) || row.status === 'ACCEPTED' && !data.contracts.some(contract => contract.quotation_id === row.id)).map(row => ({ value: row.id, label: `#${row.id} · ${row.customer_name} · ${money(row.total_amount)}` }))} /></Field>
    {!form.id && !data.quotations.some(row => row.status === 'ACCEPTED' && !data.contracts.some(contract => contract.quotation_id === row.id)) && <p className="text-sm text-blue-800">Chưa có báo giá đủ điều kiện lập hợp đồng. Hãy hoàn tất duyệt, gửi báo giá và ghi nhận khách hàng chấp thuận tại tab Báo giá trước.</p>}
    {error && <p role="alert" className="text-sm text-rose-700">{error}</p>}
    {form.quotationId && !quote && !error && <p aria-busy="true" className="text-sm text-slate-600">Đang tải nội dung báo giá…</p>}
    {quote && <div className="space-y-3 rounded-lg border border-slate-200 bg-slate-50 p-4 text-sm">
      <p className="font-semibold text-blue-900">Giá trị cố định từ báo giá: {money(quote.quotation.total_amount)}</p>
      <div><b>Phạm vi</b><ul className="mt-1 space-y-1">{quote.lines.map(line => <li key={line.id}>{line.description} · {line.quantity} {line.unit}</li>)}</ul></div>
      <div><b>Điều khoản và thanh toán</b><p className="mt-1 whitespace-pre-wrap">{quote.quotation.terms}</p></div>
      {quote.reviews?.filter(review => review.approved).map(review => <div key={review.id}><b>Tiến độ đã thẩm định ({review.effort_days} ngày công)</b><p className="mt-1 whitespace-pre-wrap">{review.delivery_plan}</p></div>)}
    </div>}
    {suggestion && (
      <div className="rounded-xl border border-indigo-200 bg-indigo-50/50 p-3.5 text-xs flex flex-wrap items-center justify-between gap-3">
        <div className="space-y-0.5 text-slate-700">
          <p className="font-bold text-[#0F2557] flex items-center gap-1.5">
            <CalendarCheck2 size={14} className="text-indigo-600" />
            <span>Gợi ý ngày kết thúc từ thẩm định Phòng Công nghệ</span>
          </p>
          <p>
            Theo {suggestion.basisLabel} (tính 5 ngày/tuần, bỏ T7 &amp; CN)
            {!suggestion.includesEffort && suggestion.effortDays > 0 ? ` · Công sức ${suggestion.effortDays} ngày công` : ''}:
            {' '}nên đặt ngày kết thúc tối thiểu từ <strong className="text-[#0F2557]">{dateText(suggestion.suggestedIso)}</strong>.
          </p>
        </div>
        <button
          type="button"
          onClick={() => change('endDate', suggestion.suggestedIso)}
          className="shrink-0 inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-2xs cursor-pointer"
        >
          <CalendarCheck2 size={13} />
          <span>Áp dụng {dateText(suggestion.suggestedIso)}</span>
        </button>
      </div>
    )}
    <div className="grid gap-4 sm:grid-cols-2">
      {field('signer', 'Người ký phía khách hàng dự kiến', { required: true, maxLength: 150 })}
      <div>
        {field('endDate', 'Ngày kết thúc / gia hạn dự kiến', { required: true, type: 'date', min: today })}
        {isPastEndDate && (
          <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">
            Ngày kết thúc dự kiến phải từ hôm nay ({dateText(today)}) trở đi.
          </p>
        )}
        {isEarlierThanTech && (
          <p className="mt-1 text-xs font-semibold text-amber-800 flex items-start gap-1">
            <AlertTriangle size={13} className="shrink-0 mt-0.5 text-amber-600" />
            <span>Ngày kết thúc sớm hơn gợi ý thẩm định của Phòng Công nghệ ({dateText(suggestion.suggestedIso)}) — cần thống nhất lại tiến độ với Phòng Công nghệ.</span>
          </p>
        )}
      </div>
    </div>
    <Field label="Đầu mối và ghi chú phối hợp triển khai"><textarea rows={3} maxLength={5000} className={inputClass} value={form.implementationNotes || ''} onChange={event => change('implementationNotes', event.target.value)} /></Field>
    <p className="text-sm text-slate-600">Ghi chú phục vụ phối hợp, không bổ sung phạm vi, thay đổi giá hay điều khoản đã duyệt. Ngày ký và tệp bản ký sẽ được nộp sau khi quản lý rà soát.</p>
  </div>;
}

export function ContractDetail({ detail, delivery }) {
  const contract = detail.contract;
  return <div className="space-y-5 text-sm">
    <div className="flex flex-wrap items-center gap-3"><Status value={contract.status} /><b className="text-blue-900">{money(contract.total_amount)}</b><span>Báo giá #{contract.quotation_id}</span></div>
    {contract.status === 'CONFIRMED' && <ContractDeliveryBlock delivery={delivery} />}
    {contract.legacy_record && <p className="rounded-lg bg-blue-50 p-3 text-blue-900">Hồ sơ lịch sử được ghi nhận trước quy trình mới; hệ thống không suy diễn người đã duyệt hoặc xác nhận.</p>}
    <p>Ngày ký: {dateText(contract.signed_date)} · Kết thúc / gia hạn: {dateText(contract.end_date)}</p>
    <div><b>Phạm vi đã chấp thuận</b><p className="mt-1 whitespace-pre-wrap">{contract.scope}</p></div>
    <div><b>Mốc triển khai / điều kiện theo báo giá và thẩm định</b><p className="mt-1 whitespace-pre-wrap">{contract.milestones}</p></div>
    <div><b>Điều khoản và thanh toán</b><p className="mt-1 whitespace-pre-wrap">{contract.payment_terms}</p></div>
    <p className="whitespace-pre-wrap">Ghi chú phối hợp: {contract.implementation_notes || '—'}</p>
    {contract.decision_note && <p className="rounded-lg bg-blue-50 p-3">Phản hồi: {contract.decision_note}</p>}
    {contract.file_url && <a href={contract.file_url} target="_blank" rel="noreferrer" className="block text-blue-800 underline">Mở bản ký đã được ghi nhận</a>}
    <h3 className="font-semibold">Các lần nộp bản ký</h3>
    {!detail.signatures.length && <p className="text-slate-500">Chưa có bản ký nộp qua quy trình mới.</p>}
    {detail.signatures.map(signature => <div key={signature.id} className="space-y-1 border-l-2 border-blue-200 pl-3"><p>{signature.submitter_name} · {dateText(signature.created_at)}</p><p>Ngày ký: {dateText(signature.signed_date)} · Công ty: {signature.company_signer} · Khách hàng: {signature.customer_signer}</p><a href={signature.file_url} target="_blank" rel="noreferrer" className="text-blue-800 underline">Mở bản ký lần #{signature.id}</a></div>)}
    <h3 className="font-semibold">Lịch sử hồ sơ</h3>
    <ol className="space-y-3">{detail.history.map(item => {
      let snapshot = {};
      try { snapshot = typeof item.snapshot === 'string' ? JSON.parse(item.snapshot) : item.snapshot; } catch { /* Display available audit metadata. */ }
      return <li key={item.id} className="border-l-2 border-slate-200 pl-3"><p className="font-medium">v{item.version} · {historyLabel(item.action)}</p><p className="text-slate-500">{item.actor_name} · {dateText(item.created_at)}</p><p>{item.note}</p><details className="mt-1"><summary className="cursor-pointer text-blue-800">Thông tin tại thời điểm này</summary><p>Trạng thái: {labels[snapshot?.status] || snapshot?.status} · Người ký dự kiến: {snapshot?.signer}</p><p>Kết thúc: {dateText(snapshot?.end_date)}</p><p className="whitespace-pre-wrap">Ghi chú: {snapshot?.implementation_notes || '—'}</p></details></li>;
    })}</ol>
  </div>;
}

function historyLabel(action) {
  if (action.includes('_TO_')) return action.split('_TO_').map(value => labels[value] || value).join(' → ');
  return { DRAFT_CREATED: 'Lập nháp', DRAFT_UPDATED: 'Cập nhật thông tin bổ sung', SIGNED_COPY_SUBMITTED: 'Nộp bản ký', LEGACY_IMPORTED: 'Chuyển hồ sơ lịch sử' }[action] || action;
}
