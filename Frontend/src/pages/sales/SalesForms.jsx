import React, { useState } from 'react';
import { Plus, Trash2, Calculator, Sparkles, AlertTriangle, Upload, FileText, X } from 'lucide-react';
import { Field, Select, inputClass, buttonClass } from './SalesComponents';
import { money } from './salesUtils';
import { ContractFields } from './SalesContracts';

const options = (rows, label) => rows.map(row => ({ value: row.id, label: label(row) }));
const numberValue = value => value === '' ? '' : Number(value);
const formatVndDisplay = value => {
  if (value === '' || value === null || value === undefined) return '';
  const num = Number(value);
  if (Number.isNaN(num)) return '';
  return Math.trunc(num).toLocaleString('vi-VN');
};
const parseVndDigits = raw => {
  const digits = String(raw ?? '').replace(/\D/g, '');
  if (!digits) return '';
  return Number(digits);
};
const todayIsoLocal = () => {
  const now = new Date();
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;
};

export function SalesFormFields({ type, form, setForm, data, context, teams = [], autoAssignPreview = null, onLoadAutoAssignPreview, preSalesCapacity, selectedEngineerIds = [], contractId }) {
  const change = (key, value) => setForm(previous => ({ ...previous, [key]: value }));
  const field = (key, label, attributes = {}) => <Field key={key} label={label} value={form[key] ?? ''} onChange={event => change(key, event.target.value)} {...attributes} />;
  const area = (key, label, required = true) => <Field label={label}><textarea required={required} maxLength={10000} rows={3} value={form[key] || ''} onChange={event => change(key, event.target.value)} className={inputClass} /></Field>;
  const check = (key, label) => <label className="flex items-start gap-3 text-sm text-slate-700"><input type="checkbox" className="mt-1 accent-blue-700" checked={!!form[key]} onChange={event => change(key, event.target.checked)} />{label}</label>;
  const select = (key, label, choices, required = true, disabled = false) => <Field label={label}><Select required={required} disabled={disabled} value={form[key] ?? ''} onChange={event => change(key, numberValue(event.target.value))} options={choices} /></Field>;
  const activeCustomers = data.customers.filter(row => row.active || row.id === Number(form.customerId));
  const openOpportunities = data.opportunities.filter(row => !['WON', 'LOST'].includes(row.stage));

  if (type === 'customer') return <div className="grid gap-4 sm:grid-cols-2">
    {field('name', 'Tên công ty / khách hàng', { required: true, maxLength: 200 })}
    {field('taxCode', 'Mã số thuế', { maxLength: 30 })}
    {field('email', 'Email', { type: 'email', maxLength: 150 })}
    {field('phone', 'Điện thoại', { maxLength: 30 })}
    {field('address', 'Địa chỉ', { maxLength: 500 })}
    {field('source', 'Nguồn tiếp cận', { maxLength: 150 })}
    {context.manager && !form.id && (
      <div className="sm:col-span-2 rounded-xl border border-blue-200 bg-blue-50/60 p-4 space-y-3">
        <label className="flex items-start gap-3 text-sm font-semibold text-blue-950 cursor-pointer">
          <input
            type="checkbox"
            className="mt-0.5 accent-blue-700"
            checked={!!form.autoAssign}
            onChange={event => {
              const enabled = event.target.checked;
              setForm(previous => ({ ...previous, autoAssign: enabled, ...(enabled ? { ownerId: '' } : {}) }));
              if (enabled) onLoadAutoAssignPreview?.(form.assignTeamId || '');
            }}
          />
          <span>Tự động phân công cho nhân viên ít tải nhất (Least-Loaded + Round-Robin)</span>
        </label>
        {form.autoAssign && (
          <div className="grid gap-3 sm:grid-cols-2 items-end">
            <Field label="Lọc theo đội nhóm Kinh doanh (tùy chọn)">
              <Select
                value={form.assignTeamId ?? ''}
                onChange={event => {
                  const nextTeam = numberValue(event.target.value);
                  change('assignTeamId', nextTeam);
                  onLoadAutoAssignPreview?.(nextTeam);
                }}
                options={teams.filter(t => t.active).map(t => ({ value: t.id, label: `${t.code} · ${t.name}` }))}
              />
            </Field>
            <div className="rounded-lg border border-blue-200 bg-white px-3.5 py-2.5 text-xs text-slate-700">
              {autoAssignPreview?.recommended ? (
                <>
                  <p className="font-semibold text-blue-900">
                    Dự kiến giao cho: {autoAssignPreview.recommended.ho_ten}
                  </p>
                  <p className="mt-0.5 text-slate-600">
                    {autoAssignPreview.recommended.sales_title_label} · Tải hiện tại:{' '}
                    <strong>{autoAssignPreview.recommended.active_customers}/{autoAssignPreview.recommended.max_active_customers} KH</strong> ({autoAssignPreview.recommended.utilization_percent}%)
                  </p>
                  {autoAssignPreview.allOverloaded && (
                    <p className="mt-1 font-semibold text-amber-700">Lưu ý: Toàn bộ ứng viên đều đã chạm ngưỡng tải, vẫn chọn người ít tải nhất.</p>
                  )}
                </>
              ) : (
                <p className="text-slate-500">Chưa tìm thấy nhân viên phù hợp trong phạm vi đã chọn.</p>
              )}
            </div>
          </div>
        )}
      </div>
    )}
    {select('ownerId', 'Người phụ trách', options(context.owners, row => row.ho_ten), !form.autoAssign, !context.manager || !!form.autoAssign)}
    <Field label="Tình trạng"><select className={inputClass} value={String(form.active)} onChange={event => change('active', event.target.value === 'true')}><option value="true">Hoạt động</option><option value="false">Ngừng hoạt động</option></select></Field>
    <div className="sm:col-span-2">{area('notes', 'Ghi chú', false)}</div>
  </div>;

  if (type === 'contact') return <div className="grid gap-4 sm:grid-cols-2">
    {field('name', 'Họ tên', { required: true, maxLength: 150 })}
    {field('jobTitle', 'Chức vụ', { maxLength: 150 })}
    {field('email', 'Email', { type: 'email', maxLength: 150 })}
    {field('phone', 'Điện thoại', { maxLength: 30 })}
  </div>;

  if (type === 'opportunity') return <div className="space-y-4">
    {select('customerId', 'Khách hàng', options(activeCustomers, row => row.name), true, !!form.id)}
    {field('title', 'Tên cơ hội', { required: true, maxLength: 200 })}
    {area('requirements', 'Nhu cầu và giải pháp dự kiến')}
    <div className="grid gap-4 sm:grid-cols-2">
      {field('expectedValue', 'Giá trị dự kiến (VND)', { required: true, type: 'number', min: 0, step: '0.01', max: '999999999999999' })}
      {field('expectedClose', 'Ngày dự kiến chốt', { required: true, type: 'date' })}
    </div>
  </div>;

  if (type === 'activity') return <div className="space-y-4">
    {select('customerId', 'Khách hàng', options(activeCustomers, row => row.name))}
    {select('opportunityId', 'Cơ hội liên quan (tùy chọn)', options(data.opportunities.filter(row => row.customer_id === Number(form.customerId)), row => row.title), false)}
    {field('subject', 'Công việc / lịch chăm sóc', { required: true, maxLength: 200 })}
    {field('dueAt', 'Thời hạn', { required: true, type: 'datetime-local' })}
    {area('notes', 'Nội dung trao đổi hoặc việc cần làm', false)}
  </div>;

  if (type === 'product') return <div className="grid gap-4 sm:grid-cols-2">
    {field('name', 'Tên sản phẩm / dịch vụ', { required: true, maxLength: 200 })}
    {field('unit', 'Đơn vị tính', { required: true, maxLength: 50 })}
    {field('unitPrice', 'Đơn giá niêm yết (VND)', { required: true, type: 'number', min: 0, step: '0.01', max: '999999999999999' })}
    {field('floorPrice', 'Giá sàn mỗi đơn vị (VND)', { required: true, type: 'number', min: 0, step: '0.01', max: '999999999999999' })}
    <div className="sm:col-span-2">{field('standardScope', 'Phạm vi / mô tả chuẩn của một đơn vị', { required: true, maxLength: 500 })}</div>
    <div className="sm:col-span-2">{check('standardPackage', 'Gói đã chuẩn hóa phạm vi, công nghệ và tiến độ; đủ điều kiện xét gửi trực tiếp theo chính sách.')}</div>
    <Field label="Tình trạng"><select value={String(form.active)} onChange={event => change('active', event.target.value === 'true')} className={inputClass}><option value="true">Đang cung cấp</option><option value="false">Ngừng cung cấp</option></select></Field>
  </div>;

  if (type === 'quotation') {
    const updateLine = (index, key, value) => setForm(previous => ({ ...previous, lines: previous.lines.map((line, position) => position === index ? { ...line, [key]: value } : line) }));
    const subtotal = form.lines.reduce((sum, line) => sum + Number(line.quantity || 0) * Number(line.unitPrice || 0), 0);
    const discountNum = Number(form.discountAmount || 0);
    const netTotal = subtotal - discountNum;
    const today = todayIsoLocal();
    const isPastValidUntil = Boolean(form.validUntil && form.validUntil < today);
    const isDiscountOverSubtotal = discountNum > subtotal && subtotal > 0;
    return <div className="space-y-5">
      <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">Mỗi lần lưu tạo một phiên bản. Hệ thống đối chiếu khung giá, giá sàn, phạm vi và điều khoản để xác định cấp duyệt. Thay đổi sau khi trình duyệt cần phiên bản mới.</p>
      {select('opportunityId', 'Cơ hội bán hàng', options(openOpportunities, row => `${row.customer_name} · ${row.title}`))}
      <div className="grid gap-4 sm:grid-cols-2">
        <div>
          {field('validUntil', 'Có hiệu lực đến', { required: true, type: 'date', min: today })}
          {isPastValidUntil && <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">Hạn báo giá phải từ hôm nay ({today.split('-').reverse().join('/')}) trở đi.</p>}
        </div>
        <div>
          <Field label="Giảm giá toàn báo giá (tùy chọn)">
            <div className="relative">
              <input
                type="text"
                inputMode="numeric"
                value={formatVndDisplay(form.discountAmount)}
                onChange={event => change('discountAmount', parseVndDigits(event.target.value))}
                placeholder="0"
                className={`${inputClass} pr-14 font-medium tabular-nums`}
              />
              <span className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs font-semibold text-slate-500">VNĐ</span>
            </div>
          </Field>
          {isDiscountOverSubtotal && <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">Mức giảm giá không được vượt quá tổng giá trị các hạng mục ({money(subtotal)}).</p>}
        </div>
      </div>
      <div className="space-y-4">{form.lines.map((line, index) => <div key={index} className="grid gap-3 border-t border-slate-200 pt-4 sm:grid-cols-6">
        <div className="sm:col-span-3"><Field label={`Hạng mục ${index + 1}`}><Select required value={line.productId} options={options(data.products.filter(product => product.active), product => `${product.name} · ${product.unit}`)} onChange={event => {
          const product = data.products.find(item => item.id === Number(event.target.value));
          setForm(previous => ({ ...previous, lines: previous.lines.map((item, position) => position === index ? { ...item, productId: product?.id || '', description: product?.standard_scope || product?.name || '', unitPrice: product?.unit_price ?? '' } : item) }));
        }} /></Field></div>
        <Field label="Số lượng"><input required type="number" min="0.01" max="99999999" step="0.01" className={inputClass} value={line.quantity} onChange={event => updateLine(index, 'quantity', event.target.value)} /></Field>
        <div className="sm:col-span-2"><Field label="Đơn giá" required>
          <div className="relative">
            <input
              required
              type="text"
              inputMode="numeric"
              value={formatVndDisplay(line.unitPrice)}
              onChange={event => updateLine(index, 'unitPrice', parseVndDigits(event.target.value))}
              placeholder="0"
              className={`${inputClass} pr-14 font-medium tabular-nums`}
            />
            <span className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs font-semibold text-slate-500">VNĐ</span>
          </div>
        </Field></div>
        <div className="sm:col-span-5"><Field label="Mô tả chi tiết"><input required maxLength={500} className={inputClass} value={line.description} onChange={event => updateLine(index, 'description', event.target.value)} /></Field></div>
        <button type="button" disabled={form.lines.length === 1} onClick={() => change('lines', form.lines.filter((_, position) => position !== index))} className={`${buttonClass} self-end`} aria-label={`Xóa hạng mục ${index + 1}`}><Trash2 size={16} /></button>
      </div>)}</div>
      <div className="flex flex-wrap items-center justify-between gap-4">
        <button type="button" className={buttonClass} disabled={form.lines.length >= 100} onClick={() => change('lines', [...form.lines, { productId: '', quantity: 1, unitPrice: '', description: '' }])}><Plus size={16} />Thêm hạng mục</button>
        <p className={`text-right font-bold tabular-nums ${netTotal < 0 ? 'text-rose-700' : 'text-blue-800'}`}>Tổng dự kiến {money(netTotal)}</p>
      </div>
      {area('terms', 'Điều khoản báo giá và cách thanh toán')}
      {data.policy?.standard_terms && <button type="button" className={buttonClass} onClick={() => change('terms', data.policy.standard_terms)}>Dùng điều khoản chuẩn hiện hành</button>}
      <fieldset className="space-y-3 border-t border-slate-200 pt-4"><legend className="font-semibold">Yêu cầu và ngoại lệ cần khai báo</legend>
        {check('customScope', 'Phạm vi tùy chỉnh hoặc cam kết tiến độ đặc biệt')}
        {check('newTechnology', 'Công nghệ mới / ngoài giải pháp đã chuẩn hóa')}
        {check('resourceException', 'Tuyển thêm người, mua bản quyền hoặc đổi ưu tiên nguồn lực vượt thẩm quyền/ngân sách')}
        {check('exclusiveRights', 'Chuyển giao độc quyền nền tảng / thư viện dùng chung (bàn giao mã nguồn đã có trong gói chuẩn không cần chọn)')}
        {check('strategicException', 'Ngoại lệ chiến lược, miễn phí hoặc chấp nhận bán lỗ')}
      </fieldset>
      {field('exceptionNote', 'Giải trình yêu cầu khác chuẩn / ngoại lệ', { maxLength: 2000, required: ['customScope', 'newTechnology', 'resourceException', 'exclusiveRights', 'strategicException'].some(key => form[key]) })}
      {select('technicalDepartmentId', 'Phòng Công nghệ thẩm định (cần khi tùy chỉnh phạm vi / công nghệ)', options(context.technicalDepartments || [], row => row.ten_phong), false)}
    </div>;
  }

  if (type === 'policy') {
    const vndField = (key, label) => <Field key={key} label={label} required>
      <div className="relative">
        <input
          required
          type="text"
          inputMode="numeric"
          value={formatVndDisplay(form[key])}
          onChange={event => change(key, parseVndDigits(event.target.value))}
          placeholder="0"
          className={`${inputClass} pr-14 font-medium tabular-nums`}
        />
        <span className="pointer-events-none absolute right-3 top-1/2 -translate-y-1/2 text-xs font-semibold text-slate-500">VNĐ</span>
      </div>
    </Field>;
    return <div className="space-y-4">
      <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">Công bố tạo phiên bản mới. Báo giá đã trình giữ nguyên chính sách đã lưu. Mức giảm được tính cả từ đơn giá hạng mục và chiết khấu toàn báo giá.</p>
      {check('enabled', 'Kích hoạt chính sách cho báo giá mới')}
      <div className="grid gap-4 sm:grid-cols-2">
        {vndField('standardMax', 'Hạn mức gửi chuẩn trực tiếp')}
        {vndField('managerMax', 'Hạn mức Trưởng phòng')}
        {vndField('directorMax', 'Hạn mức Giám đốc Kinh doanh')}
        {field('managerDiscount', 'Chiết khấu tối đa Trưởng phòng (%)', { required: true, type: 'number', min: 0, max: 100, step: '0.01' })}
        {field('directorDiscount', 'Chiết khấu tối đa Giám đốc (%)', { required: true, type: 'number', min: 0, max: 100, step: '0.01' })}
      </div>
      {area('standardTerms', 'Điều khoản chuẩn', !!form.enabled)}
      {select('ceoDelegateId', 'Giám đốc Kinh doanh được CEO ủy quyền duyệt ngoại lệ (tùy chọn)', options(data.delegates || [], row => row.ho_ten), false)}
      <p className="text-sm text-slate-600">Ủy quyền cho phép người được chọn duyệt các báo giá thuộc cấp CEO trong phạm vi phòng mình, trừ báo giá do chính họ lập.</p>
      {field('changeReason', 'Lý do công bố / phạm vi ủy quyền', { required: true, maxLength: 1000 })}
    </div>;
  }

  if (type === 'technicalReview') {
    const isInvalidEffort = form.effortDays !== '' && form.effortDays !== null && form.effortDays !== undefined && Number(form.effortDays) <= 0;
    return <div className="space-y-4">
      <p className="whitespace-pre-wrap rounded-lg bg-blue-50 p-3 text-sm text-blue-900">{form.scopeSummary}</p>
      <Field label="Kết luận"><select className={inputClass} value={String(form.approved)} onChange={event => change('approved', event.target.value === 'true')}><option value="true">Khả thi, chuyển duyệt thương mại</option><option value="false">Trả về, cần phiên bản báo giá mới</option></select></Field>
      <PreSalesEffortSuggestionBox
        capacity={preSalesCapacity}
        selectedEngineerIds={selectedEngineerIds}
        onApply={(days, durationSummary) => {
          setForm((prev) => {
            const existingPlan = String(prev.deliveryPlan || '').trim();
            const prefix = durationSummary ? `Thời lượng triển khai dự kiến: ${durationSummary}.` : '';
            let nextPlan = existingPlan;
            if (prefix) {
              if (/^Thời lượng triển khai dự kiến:[^\n]*\.?/i.test(existingPlan)) {
                nextPlan = existingPlan.replace(/^Thời lượng triển khai dự kiến:[^\n]*\.?/i, prefix);
              } else {
                nextPlan = existingPlan ? `${prefix}\n${existingPlan}` : prefix;
              }
            }
            return { ...prev, effortDays: String(days), deliveryPlan: nextPlan };
          });
        }}
      />
      <div>
        <Field label="Ước tính công sức (ngày công)" required>
          <input
            required
            type="number"
            min="0.01"
            max="99999999"
            step="0.01"
            value={form.effortDays ?? ''}
            onChange={event => change('effortDays', event.target.value)}
            className={`${inputClass} ${isInvalidEffort ? '!border-rose-500 focus:!ring-rose-100' : ''}`}
          />
        </Field>
        {isInvalidEffort && (
          <p role="alert" className="mt-1 text-xs font-semibold text-rose-700">
            Ước tính công sức phải lớn hơn 0 ngày công (không được nhập số âm hoặc bằng 0).
          </p>
        )}
      </div>
      <Field label="Đánh giá tính khả thi / lý do trả về" required>
        <textarea required rows={3} maxLength={1000} value={form.feasibility || ''} onChange={event => change('feasibility', event.target.value)} className={`${inputClass} resize-y`} />
      </Field>
      <Field label="Tiến độ và điều kiện triển khai" required>
        <textarea required rows={3} maxLength={2000} value={form.deliveryPlan || ''} onChange={event => change('deliveryPlan', event.target.value)} className={`${inputClass} resize-y`} />
      </Field>
      <Field label="Nhân sự, công nghệ, bản quyền và chi phí cần thiết" required>
        <textarea required rows={3} maxLength={2000} value={form.resourceNeeds || ''} onChange={event => change('resourceNeeds', event.target.value)} className={`${inputClass} resize-y`} />
      </Field>
      {check('requiresExecutive', 'Cần CEO quyết định chi phí hoặc ưu tiên nguồn lực vượt thẩm quyền/ngân sách')}
    </div>;
  }

  if (['contract', 'signedContract', 'contractConfirm'].includes(type)) return <ContractFields type={type} form={form} setForm={setForm} data={data} contractId={contractId} />;

  if (type === 'handover') {
    const selectedFiles = Array.isArray(form.scopeFiles) ? form.scopeFiles : [];
    const recipientObj = (context.recipients || []).find(r => r.id === Number(form.recipientDepartmentId));
    const isTechRecipient = recipientObj && /công nghệ|kỹ thuật/i.test(recipientObj.ten_phong || '');
    const handleAddFiles = (event) => {
      const incoming = Array.from(event.target.files || []);
      event.target.value = '';
      if (incoming.length === 0) return;
      const valid = incoming.filter((f) => {
        const ext = (f.name.split('.').pop() || '').toLowerCase();
        return ['pdf', 'docx', 'txt', 'md'].includes(ext) && f.size <= 5 * 1024 * 1024;
      });
      if (valid.length < incoming.length) {
        change('scopeFileError', 'Chỉ chấp nhận tệp .pdf, .docx, .txt, .md và tối đa 5 MB mỗi tệp.');
      } else {
        change('scopeFileError', '');
      }
      if (valid.length > 0) {
        change('scopeFiles', [...selectedFiles, ...valid]);
      }
    };
    const removeFile = (idx) => {
      change('scopeFiles', selectedFiles.filter((_, i) => i !== idx));
    };
    return <div className="space-y-4">
      <p className="rounded-lg bg-blue-50 p-3 text-sm text-blue-900">
        Phòng nhận sẽ xem thông tin khách hàng, phạm vi, mốc nghiệm thu và tài liệu đính kèm. Giá trị tiền &amp; bản ký gốc được bảo mật theo phân quyền B-10.
      </p>
      {select('recipientDepartmentId', 'Phòng nhận', options(context.recipients, row => row.ten_phong))}
      {context.recipients.length === 0 && <p role="alert" className="text-sm text-rose-700">Cần tạo Phòng Tài chính - Kế toán hoặc Phòng Công nghệ trong quản lý phòng ban trước khi bàn giao.</p>}

      <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-4 space-y-3">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div>
            <p className="text-sm font-bold text-slate-800">
              Đính kèm Phụ lục Phạm vi / Tài liệu BRD (tùy chọn)
            </p>
            <p className="text-xs text-slate-600 mt-0.5">
              {isTechRecipient
                ? 'Khuyến nghị gửi Phụ lục Phạm vi / BRD từ khách hàng (không cần kèm phần giá trị thương mại) để Phòng Công nghệ & AI tự động kế thừa khi chia Sprint.'
                : 'Hỗ trợ .pdf, .docx, .txt, .md (tối đa 5 MB/tệp) để phòng nhận nắm rõ phạm vi triển khai.'}
            </p>
          </div>
          <label className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-2xs transition cursor-pointer shrink-0">
            <Upload size={14} />
            <span>Chọn tệp SOW / BRD</span>
            <input
              type="file"
              multiple
              accept=".pdf,.docx,.txt,.md"
              onChange={handleAddFiles}
              className="sr-only"
            />
          </label>
        </div>

        {form.scopeFileError && (
          <p role="alert" className="text-xs font-semibold text-rose-700">{form.scopeFileError}</p>
        )}

        {selectedFiles.length > 0 ? (
          <ul className="space-y-1.5">
            {selectedFiles.map((file, idx) => (
              <li key={`${file.name}-${idx}`} className="flex items-center justify-between gap-2 rounded-lg bg-white border border-slate-200 px-3 py-2 text-xs">
                <div className="flex items-center gap-2 min-w-0">
                  <FileText size={14} className="text-blue-700 shrink-0" />
                  <span className="font-semibold text-slate-800 truncate">{file.name}</span>
                  <span className="text-slate-400 shrink-0 tabular-nums">
                    ({file.size >= 1024 * 1024 ? `${(file.size / (1024 * 1024)).toFixed(1)} MB` : `${Math.max(1, Math.round(file.size / 1024))} KB`})
                  </span>
                </div>
                <button
                  type="button"
                  onClick={() => removeFile(idx)}
                  aria-label={`Bỏ tệp ${file.name}`}
                  className="p-1 rounded-md text-slate-400 hover:text-rose-600 hover:bg-rose-50 cursor-pointer"
                >
                  <X size={14} />
                </button>
              </li>
            ))}
          </ul>
        ) : (
          <p className="text-xs text-slate-500 italic">Chưa chọn tệp nào — có thể bỏ qua hoặc bổ sung sau tại tab Bàn giao.</p>
        )}

        {selectedFiles.length > 0 && (
          <Field label="Ghi chú cho tài liệu đính kèm (tùy chọn)">
            <input
              type="text"
              maxLength={480}
              value={form.scopeDocNote || ''}
              onChange={event => change('scopeDocNote', event.target.value)}
              placeholder="VD: Phụ lục 01 đã chốt phạm vi với khách hàng ngày 28/11..."
              className={inputClass}
            />
          </Field>
        )}
      </div>
    </div>;
  }

  if (type === 'transition') return <div className="space-y-4">
    <p className="text-sm text-slate-600">{form.description}</p>
    {area('note', form.noteLabel || 'Ghi chú / lý do', form.noteRequired)}
  </div>;
  return null;
}

const DURATION_UNITS = {
  DAYS: { label: 'ngày', multiplier: 1 },
  WEEKS: { label: 'tuần', multiplier: 5 },
  MONTHS: { label: 'tháng', multiplier: 22 },
};

function PreSalesEffortSuggestionBox({ capacity, selectedEngineerIds = [], onApply }) {
  const [durationRaw, setDurationRaw] = useState('');
  const [unit, setUnit] = useState('WEEKS');
  const [inputError, setInputError] = useState('');

  const handleDurationChange = (event) => {
    const raw = event.target.value;
    if (raw === '') {
      setDurationRaw('');
      setInputError('');
      return;
    }
    if (/[^0-9.]/.test(raw) || (raw.match(/\./g) || []).length > 1) {
      setInputError('Chỉ được nhập số dương lớn hơn 0 (không nhập chữ hoặc dấu âm).');
      return;
    }
    setDurationRaw(raw);
    const num = Number(raw);
    if (Number.isNaN(num) || num <= 0) {
      setInputError('Thời lượng dự kiến phải lớn hơn 0.');
    } else {
      setInputError('');
    }
  };

  const durationNum = durationRaw !== '' ? Number(durationRaw) : 0;
  const isValidDuration = !inputError && durationNum > 0;
  const unitInfo = DURATION_UNITS[unit] || DURATION_UNITS.WEEKS;
  const workingDays = isValidDuration ? Math.round(durationNum * unitInfo.multiplier * 10) / 10 : 0;

  const engineers = capacity?.availableEngineers || [];
  const selectedList = engineers.filter((e) => selectedEngineerIds.includes(e.userId));
  const useSelected = selectedList.length > 0;
  const activeFte = useSelected
    ? Math.round(selectedList.reduce((sum, e) => sum + Number(e.remainingPercent || 0) / 100, 0) * 100) / 100
    : Number(capacity?.availableFte || 0);

  const monthlyCap = Number(capacity?.availableManDaysPerMonth || 0);
  const rawManDays = isValidDuration && activeFte > 0 ? Math.round(workingDays * activeFte * 10) / 10 : 0;
  const isCapped = monthlyCap > 0 && rawManDays > monthlyCap;
  const suggestedManDays = monthlyCap > 0 ? Math.min(rawManDays, monthlyCap) : rawManDays;

  return (
    <div className="rounded-xl border border-indigo-200 bg-indigo-50/40 p-3.5 space-y-2.5 text-xs">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span className="font-bold text-[#0F2557] flex items-center gap-1.5">
          <Calculator size={14} className="text-indigo-600" />
          <span>Công cụ gợi ý ngày công theo Thời lượng dự kiến (5 ngày/tuần)</span>
        </span>
        {capacity && (
          <span className="text-[11px] text-slate-600 tabular-nums">
            Trần quỹ tháng: <strong className="text-emerald-800">{monthlyCap} ngày công</strong>
          </span>
        )}
      </div>

      {/* Ô 2 phần: Nhập số dương + Dropdown đơn vị */}
      <div className="flex items-stretch rounded-lg overflow-hidden border border-slate-300 bg-white focus-within:border-blue-600 focus-within:ring-2 focus-within:ring-blue-100">
        <input
          type="text"
          inputMode="decimal"
          value={durationRaw}
          onChange={handleDurationChange}
          placeholder="Nhập thời lượng dự kiến (VD: 6)"
          aria-label="Thời lượng dự kiến làm dự án"
          className="flex-1 min-w-0 px-3 py-2 text-sm text-slate-900 outline-none tabular-nums"
        />
        <select
          value={unit}
          onChange={(e) => setUnit(e.target.value)}
          aria-label="Đơn vị thời lượng"
          className="border-l border-slate-300 bg-slate-50 px-3 py-2 text-sm font-semibold text-slate-700 outline-none cursor-pointer"
        >
          <option value="DAYS">Ngày làm việc</option>
          <option value="WEEKS">Tuần (5 ngày/tuần)</option>
          <option value="MONTHS">Tháng (22 ngày/tháng)</option>
        </select>
      </div>

      {inputError && (
        <p role="alert" className="text-xs font-semibold text-rose-700">
          {inputError}
        </p>
      )}

      {isValidDuration && capacity && (
        <div className="rounded-lg bg-white border border-indigo-200 p-3 space-y-2">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="space-y-0.5 tabular-nums">
              <p className="text-slate-600">
                Quy đổi lịch làm việc:{' '}
                <strong className="text-slate-900">
                  {durationNum} {unitInfo.label} = {workingDays} ngày làm việc
                </strong>
              </p>
              <p className="text-slate-600">
                Công thức theo đội hình:{' '}
                <strong className="text-slate-900">
                  {workingDays} ngày × {activeFte} FTE (
                  {useSelected ? `${selectedList.length} kỹ sư đã chọn` : 'toàn bộ Bench phòng'}) = {rawManDays} ngày công
                </strong>
              </p>
            </div>

            {suggestedManDays > 0 && (
              <button
                type="button"
                onClick={() => onApply(suggestedManDays, `${durationNum} ${unitInfo.label} (${workingDays} ngày làm việc)`)}
                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#1E3A8A] hover:bg-blue-800 text-white text-xs font-bold shadow-2xs transition cursor-pointer shrink-0 tabular-nums"
              >
                <Sparkles size={13} />
                <span>Áp dụng {suggestedManDays} ngày công</span>
              </button>
            )}
          </div>

          {isCapped ? (
            <div className="rounded-lg bg-amber-50 border border-amber-200 px-2.5 py-2 text-[11px] text-amber-900 flex items-start gap-1.5">
              <AlertTriangle size={13} className="text-amber-600 shrink-0 mt-0.5" />
              <span>
                Mức tính theo đội hình (<strong>{rawManDays} ngày công</strong>) vượt trần{' '}
                <strong>Quỹ ngày công/tháng ({monthlyCap} ngày công)</strong> → hệ thống giới hạn gợi ý tối đa{' '}
                <strong>{suggestedManDays} ngày công</strong> để tránh quá tải. Bạn có thể bỏ chọn bớt kỹ sư ở khung trên hoặc giãn lộ trình Sprint.
              </span>
            </div>
          ) : (
            <p className="text-[11px] font-semibold text-emerald-700">
              Gợi ý chuẩn: <strong>{suggestedManDays} ngày công</strong> (nằm gọn trong Quỹ ngày công/tháng {monthlyCap} MD).
            </p>
          )}
        </div>
      )}
    </div>
  );
}
