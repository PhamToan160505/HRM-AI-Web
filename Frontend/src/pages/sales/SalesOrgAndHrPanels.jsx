import React, { useMemo, useState } from 'react';
import { Plus, Briefcase, AlertTriangle, ClipboardList, UserPlus, Send, ArrowRight } from 'lucide-react';
import api from '../../services/api';
import { DataTable, Dialog, Field, Select, Status, buttonClass, primaryClass, inputClass } from './SalesComponents';
import { dateText, labels, money } from './salesUtils';

const TASK_TYPE_OPTIONS = [
  { value: 'PROSPECTING', label: 'Tìm kiếm khách hàng' },
  { value: 'FOLLOW_UP', label: 'Chăm sóc khách hàng' },
  { value: 'PROPOSAL', label: 'Đề xuất / Báo giá' },
  { value: 'NEGOTIATION', label: 'Đàm phán' },
  { value: 'CONTRACT', label: 'Hợp đồng' },
  { value: 'HANDOVER', label: 'Bàn giao liên phòng' },
  { value: 'OTHER', label: 'Công việc khác' },
];

const PRIORITY_OPTIONS = [
  { value: 'LOW', label: 'Thấp' },
  { value: 'MEDIUM', label: 'Trung bình' },
  { value: 'HIGH', label: 'Cao' },
  { value: 'URGENT', label: 'Khẩn cấp' },
];

const URGENCY_OPTIONS = [
  { value: 'LOW', label: 'Thấp' },
  { value: 'NORMAL', label: 'Bình thường' },
  { value: 'HIGH', label: 'Cao' },
  { value: 'CRITICAL', label: 'Rất khẩn cấp' },
];

const ROLE_OPTIONS = [
  { value: 'NHAN_VIEN', label: 'Nhân viên Kinh doanh' },
  { value: 'TRUONG_PHONG', label: 'Trưởng phòng Kinh doanh' },
  { value: 'GIAM_DOC_PHONG_BAN', label: 'Giám đốc Phòng Kinh doanh' },
];

function PermissionBadges({ row }) {
  const perms = [
    ['KH', row.can_manage_customers],
    ['BG', row.can_create_quotations],
    ['HĐ', row.can_create_contracts],
    ['Bàn giao', row.can_send_handovers],
    ['Giao việc', row.can_assign_tasks],
  ];
  return (
    <div className="flex flex-wrap gap-1">
      {perms.map(([label, enabled]) => (
        <span
          key={label}
          className={`rounded px-1.5 py-0.5 text-[11px] font-semibold ${
            enabled ? 'bg-blue-50 text-blue-800 border border-blue-200' : 'bg-slate-100 text-slate-400 line-through'
          }`}
        >
          {label}
        </span>
      ))}
    </div>
  );
}

export function SalesOrganizationTab({ orgData, context, busy, onRun }) {
  const summary = orgData?.summary || {};
  const teams = orgData?.teams || [];
  const members = orgData?.members || [];
  const titleDefs = orgData?.titleDefinitions || [];

  const [teamModal, setTeamModal] = useState(null);
  const [teamForm, setTeamForm] = useState({});
  const [profileModal, setProfileModal] = useState(null);
  const [profileForm, setProfileForm] = useState({});
  const [localError, setLocalError] = useState('');

  const openTeam = (row = null) => {
    setLocalError('');
    setTeamForm({
      id: row?.id || null,
      code: row?.code || '',
      name: row?.name || '',
      leadUserId: row?.lead_user_id ? String(row.lead_user_id) : '',
      description: row?.description || '',
      active: row ? Boolean(row.active) : true,
    });
    setTeamModal(row ? `Sửa nhóm · ${row.name}` : 'Tạo nhóm Kinh doanh');
  };

  const openProfile = (row) => {
    setLocalError('');
    setProfileForm({
      userId: row.id,
      hoTen: row.ho_ten,
      role: row.role,
      teamId: row.team_id ? String(row.team_id) : '',
      salesTitle: row.sales_title || 'ACCOUNT_EXECUTIVE',
      monthlyRevenueTarget: row.monthly_revenue_target ?? 0,
      maxActiveCustomers: row.max_active_customers ?? 20,
      canManageCustomers: Boolean(row.can_manage_customers),
      canCreateQuotations: Boolean(row.can_create_quotations),
      canCreateContracts: Boolean(row.can_create_contracts),
      canSendHandovers: Boolean(row.can_send_handovers),
      canAssignTasks: Boolean(row.can_assign_tasks),
    });
    setProfileModal(`Phân quyền & Chức danh · ${row.ho_ten}`);
  };

  const applyTitlePreset = (code) => {
    const def = titleDefs.find(item => item.code === code);
    setProfileForm(prev => ({
      ...prev,
      salesTitle: code,
      ...(def ? {
        canManageCustomers: def.canManageCustomers,
        canCreateQuotations: def.canCreateQuotations,
        canCreateContracts: def.canCreateContracts,
        canSendHandovers: def.canSendHandovers,
        canAssignTasks: def.canAssignTasks,
      } : {}),
    }));
  };

  const submitTeam = (e) => {
    e.preventDefault();
    setLocalError('');
    const payload = {
      code: teamForm.code,
      name: teamForm.name,
      leadUserId: teamForm.leadUserId ? Number(teamForm.leadUserId) : null,
      description: teamForm.description,
      active: Boolean(teamForm.active),
    };
    const isEdit = Boolean(teamForm.id);
    onRun(
      () => api[isEdit ? 'put' : 'post'](`/api/sales/teams${isEdit ? `/${teamForm.id}` : ''}`, payload),
      isEdit ? 'Đã cập nhật nhóm Kinh doanh.' : 'Đã tạo nhóm Kinh doanh mới.',
      () => setTeamModal(null),
      setLocalError,
    );
  };

  const submitProfile = (e) => {
    e.preventDefault();
    setLocalError('');
    const payload = {
      teamId: profileForm.teamId ? Number(profileForm.teamId) : null,
      salesTitle: profileForm.salesTitle,
      monthlyRevenueTarget: Number(profileForm.monthlyRevenueTarget || 0),
      maxActiveCustomers: Number(profileForm.maxActiveCustomers || 20),
      canManageCustomers: Boolean(profileForm.canManageCustomers),
      canCreateQuotations: Boolean(profileForm.canCreateQuotations),
      canCreateContracts: Boolean(profileForm.canCreateContracts),
      canSendHandovers: Boolean(profileForm.canSendHandovers),
      canAssignTasks: Boolean(profileForm.canAssignTasks),
    };
    onRun(
      () => api.put(`/api/sales/members/${profileForm.userId}/profile`, payload),
      `Đã cập nhật chức danh & phân quyền cho ${profileForm.hoTen}.`,
      () => setProfileModal(null),
      setLocalError,
    );
  };

  const isTargetManager = ['TRUONG_PHONG', 'GIAM_DOC_PHONG_BAN'].includes(profileForm.role);

  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[
          ['Tổng nhân sự Kinh doanh', summary.totalMembers ?? members.length, 'text-slate-900'],
          ['Nhóm đang hoạt động', summary.activeTeams ?? teams.filter(t => t.active).length, 'text-blue-800'],
          ['Nhân sự quá tải khách hàng', summary.overloadedMembers ?? 0, (summary.overloadedMembers || 0) > 0 ? 'text-rose-700' : 'text-emerald-700'],
          ['Kỳ đo lường KPI', summary.month || '—', 'text-slate-900'],
        ].map(([label, value, color]) => (
          <div key={label} className="rounded-xl border border-slate-200 bg-white p-5">
            <p className="text-sm text-slate-600">{label}</p>
            <p className={`mt-2 text-2xl font-bold tabular-nums ${color}`}>{value}</p>
          </div>
        ))}
      </div>

      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-lg font-bold text-slate-900">Đội nhóm Kinh doanh</h2>
            <p className="text-sm text-slate-600">Tổ chức nhóm bán hàng và phân công Trưởng nhóm điều phối công việc.</p>
          </div>
          {context.manager && (
            <button type="button" onClick={() => openTeam()} className={primaryClass}>
              <Plus size={16} />Tạo nhóm mới
            </button>
          )}
        </div>
        <DataTable
          rows={teams}
          empty="Chưa có đội nhóm Kinh doanh. Quản lý có thể tạo nhóm để phân bổ nhân sự và giao việc."
          columns={[
            { key: 'code', label: 'Mã nhóm' },
            { key: 'name', label: 'Tên nhóm' },
            { key: 'lead_name', label: 'Trưởng nhóm', render: row => row.lead_name || 'Chưa gán' },
            { key: 'member_count', label: 'Thành viên', render: row => `${row.member_count || 0} người` },
            { key: 'open_task_count', label: 'Việc đang mở', render: row => row.open_task_count || 0 },
            { key: 'active', label: 'Trạng thái', render: row => <Status value={row.active ? 'APPROVED' : 'CANCELLED'} /> },
            ...(context.manager ? [{
              key: 'action',
              label: 'Thao tác',
              render: row => <button type="button" disabled={busy} onClick={() => openTeam(row)} className={buttonClass}>Sửa nhóm</button>,
            }] : []),
          ]}
        />
      </section>

      <section className="space-y-4">
        <div>
          <h2 className="text-lg font-bold text-slate-900">Chức danh chuyên môn, Phân quyền &amp; Tải công việc KPI</h2>
          <p className="text-sm text-slate-600">Cập nhật chức danh chuyên môn (đồng bộ trực tiếp sang hồ sơ nhân sự), ma trận quyền nghiệp vụ và theo dõi tải khách hàng / KPI doanh số tháng.</p>
        </div>
        <DataTable
          rows={members}
          empty="Chưa có nhân sự nào thuộc Phòng Kinh doanh."
          columns={[
            { key: 'ho_ten', label: 'Nhân sự', render: row => (
              <div>
                <p className="font-semibold text-slate-900">{row.ho_ten}</p>
                <p className="text-xs text-slate-500">{row.ma_nhan_vien || '—'} · {row.role}</p>
              </div>
            ) },
            { key: 'team_name', label: 'Nhóm', render: row => row.team_name || 'Chưa vào nhóm' },
            { key: 'sales_title_label', label: 'Chức danh Sales', render: row => (
              <div>
                <p className="font-medium text-slate-800">{row.sales_title_label}</p>
                <p className="text-xs text-slate-500">{row.chuc_vu || ''}</p>
              </div>
            ) },
            { key: 'perms', label: 'Quyền nghiệp vụ', render: row => <PermissionBadges row={row} /> },
            { key: 'active_customers', label: 'Tải KH', render: row => (
              <div className="space-y-1">
                <p className={`font-semibold tabular-nums ${row.overloaded ? 'text-rose-700' : 'text-slate-800'}`}>
                  {row.active_customers} / {row.max_active_customers}
                </p>
                {row.overloaded && <span className="inline-flex items-center gap-1 rounded bg-rose-50 px-1.5 py-0.5 text-[11px] font-semibold text-rose-700"><AlertTriangle size={12} />Quá tải</span>}
              </div>
            ) },
            { key: 'monthly_revenue', label: 'Doanh số / KPI tháng', render: row => (
              <div className="space-y-0.5 text-xs">
                <p className="font-semibold text-blue-800">{money(row.monthly_revenue)}</p>
                <p className="text-slate-500">Mục tiêu: {money(row.monthly_revenue_target)}</p>
                {row.kpi_percent != null && <p className="font-semibold text-emerald-700">Đạt {row.kpi_percent}%</p>}
              </div>
            ) },
            { key: 'open_tasks', label: 'Công việc', render: row => (
              <div className="text-xs">
                <p>Đang mở: <strong>{row.open_tasks}</strong> · Xong: <strong>{row.completed_tasks}</strong></p>
                {Number(row.overdue_tasks) > 0 && <p className="font-semibold text-rose-700">Quá hạn: {row.overdue_tasks}</p>}
              </div>
            ) },
            ...(context.manager ? [{
              key: 'action',
              label: 'Thao tác',
              render: row => <button type="button" disabled={busy} onClick={() => openProfile(row)} className={buttonClass}>Phân quyền &amp; KPI</button>,
            }] : []),
          ]}
        />
      </section>

      {teamModal && (
        <Dialog title={teamModal} busy={busy} onClose={() => setTeamModal(null)}>
          <form onSubmit={submitTeam} className="space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Mã nhóm" required value={teamForm.code} onChange={e => setTeamForm(p => ({ ...p, code: e.target.value }))} placeholder="VD: B2B-HCM" />
              <Field label="Tên nhóm" required value={teamForm.name} onChange={e => setTeamForm(p => ({ ...p, name: e.target.value }))} placeholder="VD: Nhóm Kinh doanh B2B" />
            </div>
            <Field label="Trưởng nhóm (Team Lead)">
              <Select
                value={teamForm.leadUserId}
                onChange={e => setTeamForm(p => ({ ...p, leadUserId: e.target.value }))}
                options={members.map(m => ({ value: String(m.id), label: `${m.ho_ten} (${m.sales_title_label})` }))}
              />
            </Field>
            <Field label="Mô tả phạm vi phụ trách">
              <textarea rows={3} className={inputClass} value={teamForm.description} onChange={e => setTeamForm(p => ({ ...p, description: e.target.value }))} />
            </Field>
            <label className="flex items-center gap-2 text-sm text-slate-700">
              <input type="checkbox" checked={Boolean(teamForm.active)} onChange={e => setTeamForm(p => ({ ...p, active: e.target.checked }))} />
              Nhóm đang hoạt động
            </label>
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setTeamModal(null)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang lưu…' : 'Lưu nhóm'}<ArrowRight size={16} /></button>
            </div>
          </form>
        </Dialog>
      )}

      {profileModal && (
        <Dialog title={profileModal} busy={busy} onClose={() => setProfileModal(null)}>
          <form onSubmit={submitProfile} className="space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Chức danh chuyên môn Sales" required>
                <Select
                  required
                  value={profileForm.salesTitle}
                  onChange={e => applyTitlePreset(e.target.value)}
                  options={titleDefs.map(def => ({ value: def.code, label: def.label }))}
                />
              </Field>
              <Field label="Đội nhóm trực thuộc">
                <Select
                  value={profileForm.teamId}
                  onChange={e => setProfileForm(p => ({ ...p, teamId: e.target.value }))}
                  options={teams.map(t => ({ value: String(t.id), label: `${t.code} · ${t.name}` }))}
                />
              </Field>
              <Field label="Chỉ tiêu doanh số tháng (VNĐ)" required type="number" min="0" step="1000000"
                value={profileForm.monthlyRevenueTarget}
                onChange={e => setProfileForm(p => ({ ...p, monthlyRevenueTarget: e.target.value }))} />
              <Field label="Ngưỡng khách hàng tối đa (cảnh báo quá tải)" required type="number" min="1" max="500"
                value={profileForm.maxActiveCustomers}
                onChange={e => setProfileForm(p => ({ ...p, maxActiveCustomers: e.target.value }))} />
            </div>

            <div className="rounded-xl border border-slate-200 bg-slate-50 p-4 space-y-2.5">
              <p className="text-sm font-semibold text-slate-900">Ma trận phân quyền nghiệp vụ Kinh doanh</p>
              {isTargetManager && (
                <p className="text-xs text-blue-700">Tài khoản cấp Quản lý (Trưởng phòng / Giám đốc) luôn có đủ toàn bộ quyền nghiệp vụ.</p>
              )}
              <div className="grid gap-2 sm:grid-cols-2">
                {[
                  ['canManageCustomers', 'Quản lý khách hàng & cơ hội'],
                  ['canCreateQuotations', 'Lập & gửi phiên bản báo giá'],
                  ['canCreateContracts', 'Lập & quản lý nháp hợp đồng'],
                  ['canSendHandovers', 'Gửi bàn giao liên phòng ban'],
                  ['canAssignTasks', 'Giao & duyệt công việc trong nhóm (Team Lead)'],
                ].map(([field, text]) => (
                  <label key={field} className="flex items-center gap-2 text-sm text-slate-700">
                    <input
                      type="checkbox"
                      disabled={isTargetManager}
                      checked={isTargetManager ? true : Boolean(profileForm[field])}
                      onChange={e => setProfileForm(p => ({ ...p, [field]: e.target.checked }))}
                    />
                    {text}
                  </label>
                ))}
              </div>
            </div>

            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setProfileModal(null)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang lưu…' : 'Lưu phân quyền'}<ArrowRight size={16} /></button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}

export function SalesTasksTab({ tasks, orgData, data, context, userId, busy, onRun }) {
  const [statusFilter, setStatusFilter] = useState('');
  const [taskModal, setTaskModal] = useState(false);
  const [taskForm, setTaskForm] = useState({});
  const [actionModal, setActionModal] = useState(null);
  const [actionNote, setActionNote] = useState('');
  const [localError, setLocalError] = useState('');

  const members = orgData?.members || [];
  const teams = orgData?.teams || [];
  const canAssignOthers = context.manager || context.teamLead || context.myCapabilities?.canAssignTasks;

  const assignableMembers = useMemo(() => {
    if (context.manager) return members;
    if (canAssignOthers) {
      const myTeamId = context.myCapabilities?.teamId;
      return members.filter(m => m.id === userId || (myTeamId && m.team_id === myTeamId));
    }
    return members.filter(m => m.id === userId);
  }, [members, context, canAssignOthers, userId]);

  const todayStr = new Date().toISOString().slice(0, 10);
  const filteredTasks = tasks.filter(t => !statusFilter || t.status === statusFilter);
  const overdueCount = tasks.filter(t => ['TODO', 'IN_PROGRESS', 'IN_REVIEW'].includes(t.status) && t.due_date && t.due_date < todayStr).length;

  const openCreateTask = () => {
    setLocalError('');
    setTaskForm({
      title: '',
      description: '',
      taskType: 'FOLLOW_UP',
      priority: 'MEDIUM',
      assigneeId: String(assignableMembers[0]?.id || userId || ''),
      teamId: context.myCapabilities?.teamId ? String(context.myCapabilities.teamId) : '',
      customerId: '',
      opportunityId: '',
      dueDate: todayStr,
    });
    setTaskModal(true);
  };

  const submitTask = (e) => {
    e.preventDefault();
    setLocalError('');
    const payload = {
      title: taskForm.title,
      description: taskForm.description,
      taskType: taskForm.taskType,
      priority: taskForm.priority,
      assigneeId: Number(taskForm.assigneeId),
      teamId: taskForm.teamId ? Number(taskForm.teamId) : null,
      customerId: taskForm.customerId ? Number(taskForm.customerId) : null,
      opportunityId: taskForm.opportunityId ? Number(taskForm.opportunityId) : null,
      dueDate: taskForm.dueDate,
    };
    onRun(
      () => api.post('/api/sales/tasks', payload),
      'Đã giao công việc Kinh doanh.',
      () => setTaskModal(false),
      setLocalError,
    );
  };

  const runDirectTransition = (row, action, successMsg) => {
    onRun(
      () => api.post(`/api/sales/tasks/${row.id}/transition`, { action, note: '', version: row.version }),
      successMsg,
    );
  };

  const submitActionModal = (e) => {
    e.preventDefault();
    setLocalError('');
    if (actionModal.noteRequired && !actionNote.trim()) {
      setLocalError('Vui lòng nhập nội dung ghi chú.');
      return;
    }
    onRun(
      () => api.post(`/api/sales/tasks/${actionModal.row.id}/transition`, {
        action: actionModal.action,
        note: actionNote.trim(),
        version: actionModal.row.version,
      }),
      actionModal.successMsg,
      () => { setActionModal(null); setActionNote(''); },
      setLocalError,
    );
  };

  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-5">
        {[
          ['Chờ làm', tasks.filter(t => t.status === 'TODO').length, 'text-slate-900'],
          ['Đang làm', tasks.filter(t => t.status === 'IN_PROGRESS').length, 'text-blue-800'],
          ['Chờ duyệt', tasks.filter(t => t.status === 'IN_REVIEW').length, 'text-amber-700'],
          ['Hoàn thành', tasks.filter(t => t.status === 'DONE').length, 'text-emerald-700'],
          ['Quá hạn', overdueCount, overdueCount > 0 ? 'text-rose-700' : 'text-slate-900'],
        ].map(([label, value, color]) => (
          <div key={label} className="rounded-xl border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium text-slate-600">{label}</p>
            <p className={`mt-2 text-2xl font-bold tabular-nums ${color}`}>{value}</p>
          </div>
        ))}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-wrap items-center gap-2">
          {[['', 'Tất cả'], ['TODO', 'Chờ làm'], ['IN_PROGRESS', 'Đang làm'], ['IN_REVIEW', 'Chờ duyệt'], ['DONE', 'Hoàn thành']].map(([val, text]) => (
            <button
              key={val || 'ALL'}
              type="button"
              onClick={() => setStatusFilter(val)}
              className={statusFilter === val ? primaryClass : buttonClass}
            >
              {text}
            </button>
          ))}
        </div>
        <button type="button" onClick={openCreateTask} className={primaryClass}>
          <ClipboardList size={16} />{canAssignOthers ? 'Giao việc mới' : 'Tạo việc cá nhân'}
        </button>
      </div>

      <DataTable
        rows={filteredTasks}
        empty="Chưa có công việc nào trong phạm vi của bạn."
        columns={[
          { key: 'title', label: 'Công việc', render: row => (
            <div className="space-y-1">
              <p className="font-semibold text-slate-900">{row.title}</p>
              {row.description && <p className="text-xs text-slate-600 line-clamp-2">{row.description}</p>}
              {(row.customer_name || row.opportunity_title) && (
                <p className="text-xs text-blue-700">{[row.customer_name, row.opportunity_title].filter(Boolean).join(' · ')}</p>
              )}
            </div>
          ) },
          { key: 'task_type', label: 'Phân loại', render: row => labels[row.task_type] || row.task_type },
          { key: 'priority', label: 'Ưu tiên', render: row => <Status value={row.priority} /> },
          { key: 'assignee_name', label: 'Người thực hiện', render: row => (
            <div>
              <p className="font-medium text-slate-800">{row.assignee_name}</p>
              <p className="text-xs text-slate-500">{row.team_name || 'Phòng Kinh doanh'}</p>
            </div>
          ) },
          { key: 'due_date', label: 'Hạn hoàn thành', render: row => {
            const isLate = ['TODO', 'IN_PROGRESS', 'IN_REVIEW'].includes(row.status) && row.due_date && row.due_date < todayStr;
            return <span className={isLate ? 'font-semibold text-rose-700' : ''}>{dateText(row.due_date)}{isLate ? ' (Quá hạn)' : ''}</span>;
          } },
          { key: 'status', label: 'Trạng thái', render: row => (
            <div className="space-y-1">
              <Status value={row.status} />
              {row.result_note && <p className="text-xs text-slate-600">KQ: {row.result_note}</p>}
              {row.review_note && <p className="text-xs text-amber-800">Duyệt: {row.review_note}</p>}
            </div>
          ) },
          { key: 'action', label: 'Thao tác', render: row => (
            <div className="flex flex-wrap gap-2">
              {row.can_start && (
                <button type="button" disabled={busy} className={buttonClass}
                  onClick={() => runDirectTransition(row, 'START', 'Đã bắt đầu thực hiện công việc.')}>Bắt đầu</button>
              )}
              {row.can_submit && (
                <button type="button" disabled={busy} className={primaryClass}
                  onClick={() => { setLocalError(''); setActionNote(''); setActionModal({ row, action: 'SUBMIT', title: `Nộp kết quả · ${row.title}`, label: 'Báo cáo kết quả thực hiện', noteRequired: true, successMsg: 'Đã nộp kết quả công việc chờ duyệt.' }); }}>
                  Nộp kết quả
                </button>
              )}
              {row.can_review && (
                <>
                  <button type="button" disabled={busy} className={primaryClass}
                    onClick={() => { setLocalError(''); setActionNote(''); setActionModal({ row, action: 'APPROVE', title: `Duyệt hoàn thành · ${row.title}`, label: 'Nhận xét nghiệm thu (tùy chọn)', noteRequired: false, successMsg: 'Đã duyệt hoàn thành công việc.' }); }}>
                    Duyệt xong
                  </button>
                  <button type="button" disabled={busy} className={buttonClass}
                    onClick={() => { setLocalError(''); setActionNote(''); setActionModal({ row, action: 'REWORK', title: `Yêu cầu làm lại · ${row.title}`, label: 'Nội dung cần bổ sung', noteRequired: true, successMsg: 'Đã trả lại công việc để bổ sung.' }); }}>
                    Làm lại
                  </button>
                </>
              )}
              {row.can_cancel && (
                <button type="button" disabled={busy} className={buttonClass}
                  onClick={() => { setLocalError(''); setActionNote(''); setActionModal({ row, action: 'CANCEL', title: `Hủy công việc · ${row.title}`, label: 'Lý do hủy (tùy chọn)', noteRequired: false, successMsg: 'Đã hủy công việc.' }); }}>
                  Hủy
                </button>
              )}
            </div>
          ) },
        ]}
      />

      {taskModal && (
        <Dialog title={canAssignOthers ? 'Giao công việc Kinh doanh' : 'Tạo công việc cá nhân'} busy={busy} onClose={() => setTaskModal(false)}>
          <form onSubmit={submitTask} className="space-y-4">
            <Field label="Tiêu đề công việc" required value={taskForm.title} onChange={e => setTaskForm(p => ({ ...p, title: e.target.value }))} placeholder="VD: Gọi chốt phạm vi báo giá với Công ty ABC" />
            <div className="grid gap-4 sm:grid-cols-3">
              <Field label="Loại công việc" required>
                <Select required value={taskForm.taskType} onChange={e => setTaskForm(p => ({ ...p, taskType: e.target.value }))} options={TASK_TYPE_OPTIONS} />
              </Field>
              <Field label="Ưu tiên" required>
                <Select required value={taskForm.priority} onChange={e => setTaskForm(p => ({ ...p, priority: e.target.value }))} options={PRIORITY_OPTIONS} />
              </Field>
              <Field label="Hạn hoàn thành" required type="date" value={taskForm.dueDate} onChange={e => setTaskForm(p => ({ ...p, dueDate: e.target.value }))} />
            </div>
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Người thực hiện" required>
                <Select
                  required
                  value={taskForm.assigneeId}
                  onChange={e => setTaskForm(p => ({ ...p, assigneeId: e.target.value }))}
                  options={assignableMembers.map(m => ({ value: String(m.id), label: `${m.ho_ten} (${m.sales_title_label})` }))}
                />
              </Field>
              <Field label="Nhóm phụ trách">
                <Select
                  value={taskForm.teamId}
                  onChange={e => setTaskForm(p => ({ ...p, teamId: e.target.value }))}
                  options={teams.map(t => ({ value: String(t.id), label: `${t.code} · ${t.name}` }))}
                />
              </Field>
              <Field label="Khách hàng liên quan (tùy chọn)">
                <Select
                  value={taskForm.customerId}
                  onChange={e => setTaskForm(p => ({ ...p, customerId: e.target.value }))}
                  options={(data.customers || []).map(c => ({ value: String(c.id), label: c.name }))}
                />
              </Field>
              <Field label="Cơ hội liên quan (tùy chọn)">
                <Select
                  value={taskForm.opportunityId}
                  onChange={e => setTaskForm(p => ({ ...p, opportunityId: e.target.value }))}
                  options={(data.opportunities || []).map(o => ({ value: String(o.id), label: `${o.title} · ${o.customer_name}` }))}
                />
              </Field>
            </div>
            <Field label="Mô tả chi tiết & tiêu chí hoàn thành">
              <textarea rows={3} className={inputClass} value={taskForm.description} onChange={e => setTaskForm(p => ({ ...p, description: e.target.value }))} />
            </Field>
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setTaskModal(false)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang giao…' : 'Giao việc'}<ArrowRight size={16} /></button>
            </div>
          </form>
        </Dialog>
      )}

      {actionModal && (
        <Dialog title={actionModal.title} busy={busy} onClose={() => setActionModal(null)}>
          <form onSubmit={submitActionModal} className="space-y-4">
            <Field label={actionModal.label} required={actionModal.noteRequired}>
              <textarea rows={4} required={actionModal.noteRequired} className={inputClass} value={actionNote} onChange={e => setActionNote(e.target.value)} />
            </Field>
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setActionModal(null)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang xử lý…' : 'Xác nhận'}</button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}

export function SalesHrTab({ hrData, orgData, context, busy, onRun, onNavigateRecruitment }) {
  const summary = hrData?.summary || {};
  const staffingRequests = hrData?.staffingRequests || [];
  const requisitions = hrData?.requisitions || [];
  const teams = orgData?.teams || [];
  const titleDefs = orgData?.titleDefinitions || [];
  const overloadedCount = orgData?.summary?.overloadedMembers || 0;

  const [staffModal, setStaffModal] = useState(false);
  const [staffForm, setStaffForm] = useState({});
  const [decideModal, setDecideModal] = useState(null);
  const [decideForm, setDecideForm] = useState({});
  const [reqModal, setReqModal] = useState(false);
  const [reqForm, setReqForm] = useState({});
  const [localError, setLocalError] = useState('');

  const openStaffingForm = () => {
    setLocalError('');
    setStaffForm({
      title: '',
      teamId: context.myCapabilities?.teamId ? String(context.myCapabilities.teamId) : '',
      salesTitleNeeded: 'ACCOUNT_EXECUTIVE',
      quantity: 1,
      urgency: overloadedCount > 0 ? 'HIGH' : 'NORMAL',
      reason: '',
    });
    setStaffModal(true);
  };

  const openDecide = (row, action) => {
    setLocalError('');
    setDecideForm({
      action,
      note: '',
      budget: '15000000 - 25000000',
      capBac: 'Chuyên viên',
      hinhThucLamViec: 'Toàn thời gian',
      submitNow: true,
    });
    setDecideModal({ row, action });
  };

  const openHrRequisition = () => {
    setLocalError('');
    setReqForm({
      title: 'Chuyên viên Kinh doanh B2B',
      targetRole: 'NHAN_VIEN',
      soLuong: 1,
      capBac: 'Chuyên viên',
      hinhThucLamViec: 'Toàn thời gian',
      budget: '15000000 - 25000000',
      reason: overloadedCount > 0
        ? `Hiện có ${overloadedCount} nhân sự Kinh doanh đang vượt ngưỡng khách hàng phụ trách và ${summary.openOpportunities || 0} cơ hội mở.`
        : 'Mở rộng đội ngũ Kinh doanh để đáp ứng tăng trưởng pipeline và chăm sóc khách hàng mới.',
      requirements: 'Có kinh nghiệm tư vấn giải pháp B2B/SaaS, kỹ năng đàm phán, lập báo giá và chăm sóc khách hàng doanh nghiệp.',
      description: 'Tìm kiếm khách hàng doanh nghiệp mới, tư vấn giải pháp phần mềm, lập báo giá, đàm phán ký hợp đồng và phối hợp bàn giao triển khai.',
      submitNow: true,
    });
    setReqModal(true);
  };

  const submitStaffing = (e) => {
    e.preventDefault();
    setLocalError('');
    onRun(
      () => api.post('/api/sales/staffing-requests', {
        title: staffForm.title,
        teamId: staffForm.teamId ? Number(staffForm.teamId) : null,
        salesTitleNeeded: staffForm.salesTitleNeeded,
        quantity: Number(staffForm.quantity),
        urgency: staffForm.urgency,
        reason: staffForm.reason,
      }),
      'Đã gửi đề xuất bổ sung nhân sự cho Quản lý Kinh doanh.',
      () => setStaffModal(false),
      setLocalError,
    );
  };

  const submitDecision = (e) => {
    e.preventDefault();
    setLocalError('');
    if (decideForm.action === 'REJECT' && !decideForm.note.trim()) {
      setLocalError('Vui lòng nhập lý do từ chối.');
      return;
    }
    onRun(
      () => api.post(`/api/sales/staffing-requests/${decideModal.row.id}/decision`, {
        action: decideForm.action,
        note: decideForm.note,
        budget: decideForm.budget,
        capBac: decideForm.capBac,
        hinhThucLamViec: decideForm.hinhThucLamViec,
        submitNow: Boolean(decideForm.submitNow),
      }),
      decideForm.action === 'CONVERT_TO_REQUISITION'
        ? 'Đã chuyển đề xuất thành Yêu cầu tuyển dụng HR.'
        : decideForm.action === 'APPROVE'
          ? 'Đã duyệt điều phối nhân sự nội bộ.'
          : 'Đã từ chối đề xuất nhân sự.',
      () => setDecideModal(null),
      setLocalError,
    );
  };

  const submitHrReq = (e) => {
    e.preventDefault();
    setLocalError('');
    onRun(
      () => api.post('/api/sales/hr-requisitions', {
        ...reqForm,
        soLuong: Number(reqForm.soLuong),
        submitNow: Boolean(reqForm.submitNow),
      }),
      reqForm.submitNow
        ? 'Đã tạo & gửi duyệt yêu cầu tuyển dụng (luồng 3 cấp: GĐ Kinh doanh → Tài chính → CEO).'
        : 'Đã lưu nháp yêu cầu tuyển dụng gửi Phòng Nhân sự.',
      () => setReqModal(false),
      setLocalError,
    );
  };

  return (
    <div className="space-y-6">
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        {[
          ['Đề xuất nhân sự chờ duyệt', summary.pendingStaffingRequests ?? 0, 'text-amber-700'],
          ['Phiếu tuyển dụng HR đang mở', summary.activeRequisitions ?? 0, 'text-blue-800'],
          ['Cơ hội mở toàn phòng', summary.openOpportunities ?? 0, 'text-slate-900'],
          ['Nhân sự vượt tải KH', overloadedCount, overloadedCount > 0 ? 'text-rose-700' : 'text-emerald-700'],
        ].map(([label, value, color]) => (
          <div key={label} className="rounded-xl border border-slate-200 bg-white p-5">
            <p className="text-sm text-slate-600">{label}</p>
            <p className={`mt-2 text-2xl font-bold tabular-nums ${color}`}>{value}</p>
          </div>
        ))}
      </div>

      {overloadedCount > 0 && (
        <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-900">
          <div className="flex items-center gap-2">
            <AlertTriangle size={18} className="shrink-0 text-amber-700" />
            <span>Cảnh báo tải công việc: hiện có <strong>{overloadedCount}</strong> nhân sự Kinh doanh đang vượt ngưỡng khách hàng tối đa. Bạn nên điều phối lại khách hàng hoặc tạo yêu cầu tuyển dụng bổ sung.</span>
          </div>
          {context.manager && (
            <button type="button" onClick={openHrRequisition} className={primaryClass}>
              <UserPlus size={16} />Đề xuất tuyển ngay
            </button>
          )}
        </div>
      )}

      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="text-lg font-bold text-slate-900">Đề xuất bổ sung / điều phối nhân sự nội bộ</h2>
            <p className="text-sm text-slate-600">Trưởng nhóm hoặc nhân sự gửi đề xuất hỗ trợ nhân lực; Quản lý có thể duyệt điều phối nội bộ hoặc chuyển thẳng sang Tuyển dụng HR.</p>
          </div>
          <button type="button" onClick={openStaffingForm} className={primaryClass}>
            <Plus size={16} />Tạo đề xuất nhân sự
          </button>
        </div>
        <DataTable
          rows={staffingRequests}
          empty="Chưa có đề xuất bổ sung nhân sự nội bộ nào."
          columns={[
            { key: 'request_code', label: 'Mã phiếu' },
            { key: 'title', label: 'Tiêu đề', render: row => (
              <div>
                <p className="font-semibold text-slate-900">{row.title}</p>
                <p className="text-xs text-slate-600 line-clamp-2">{row.reason}</p>
              </div>
            ) },
            { key: 'sales_title_label', label: 'Vị trí cần', render: row => `${row.sales_title_label} × ${row.quantity}` },
            { key: 'team_name', label: 'Nhóm', render: row => row.team_name || 'Toàn phòng' },
            { key: 'urgency', label: 'Mức độ', render: row => <Status value={row.urgency} /> },
            { key: 'requester_name', label: 'Người đề xuất' },
            { key: 'status', label: 'Trạng thái', render: row => (
              <div className="space-y-1">
                <Status value={row.status} />
                {row.linked_requisition_id && (
                  <p className="text-xs font-medium text-blue-700">Phiếu HR #{row.linked_requisition_id} ({labels[row.linked_requisition_status] || row.linked_requisition_status})</p>
                )}
                {row.decision_note && <p className="text-xs text-slate-600">{row.decision_note}</p>}
              </div>
            ) },
            ...(context.manager ? [{
              key: 'action',
              label: 'Xử lý',
              render: row => row.can_decide ? (
                <div className="flex flex-wrap gap-2">
                  <button type="button" disabled={busy} className={primaryClass} onClick={() => openDecide(row, 'CONVERT_TO_REQUISITION')}>Chuyển Tuyển dụng HR</button>
                  <button type="button" disabled={busy} className={buttonClass} onClick={() => openDecide(row, 'APPROVE')}>Duyệt nội bộ</button>
                  <button type="button" disabled={busy} className={buttonClass} onClick={() => openDecide(row, 'REJECT')}>Từ chối</button>
                </div>
              ) : '—',
            }] : []),
          ]}
        />
      </section>

      {context.manager && (
        <section className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div>
              <h2 className="text-lg font-bold text-slate-900">Yêu cầu Tuyển dụng Phòng Kinh doanh (Luồng duyệt 3 cấp HR)</h2>
              <p className="text-sm text-slate-600">Đồng bộ trực tiếp với module Tuyển dụng: GĐ Phòng Kinh doanh → Phòng Tài chính - Kế toán thẩm định ngân sách → CEO duyệt cuối → HR mở chiến dịch.</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <button type="button" onClick={onNavigateRecruitment} className={buttonClass}>
                <Briefcase size={16} />Mở trang Tuyển dụng
              </button>
              <button type="button" onClick={openHrRequisition} className={primaryClass}>
                <UserPlus size={16} />Tạo yêu cầu tuyển dụng HR
              </button>
            </div>
          </div>
          <DataTable
            rows={requisitions}
            empty="Phòng Kinh doanh chưa có yêu cầu tuyển dụng nào gửi HR."
            columns={[
              { key: 'id', label: 'Mã HR', render: row => `#${row.id}` },
              { key: 'title', label: 'Vị trí tuyển dụng', render: row => (
                <div>
                  <p className="font-semibold text-slate-900">{row.title}</p>
                  <p className="text-xs text-slate-500">{row.capBac || '—'} · {row.hinhThucLamViec || 'Toàn thời gian'}</p>
                </div>
              ) },
              { key: 'soLuong', label: 'Số lượng', render: row => `${row.soLuong} người` },
              { key: 'budget', label: 'Ngân sách dự kiến', render: row => (
                <div className="text-xs">
                  <p className="font-medium text-slate-800">{row.budget || 'Chưa ghi'}</p>
                  {row.estimatedAnnualCost && <p className="text-slate-500">Năm: {money(row.estimatedAnnualCost)}</p>}
                </div>
              ) },
              { key: 'requesterName', label: 'Người lập' },
              { key: 'status', label: 'Trạng thái duyệt', render: row => <Status value={row.status} /> },
              { key: 'action', label: 'Thao tác', render: row => (
                row.status === 'DRAFT' ? (
                  <button
                    type="button"
                    disabled={busy}
                    className={primaryClass}
                    onClick={() => onRun(
                      () => api.post(`/api/sales/hr-requisitions/${row.id}/submit`),
                      `Đã gửi duyệt yêu cầu tuyển dụng #${row.id}.`,
                    )}
                  >
                    <Send size={14} />Gửi duyệt 3 cấp
                  </button>
                ) : <span className="text-xs text-slate-500">{row.hasActiveCampaign ? 'Đã mở chiến dịch' : 'Đang theo dõi'}</span>
              ) },
            ]}
          />
        </section>
      )}

      {staffModal && (
        <Dialog title="Tạo đề xuất bổ sung nhân sự Kinh doanh" busy={busy} onClose={() => setStaffModal(false)}>
          <form onSubmit={submitStaffing} className="space-y-4">
            <Field label="Tiêu đề đề xuất" required value={staffForm.title} onChange={e => setStaffForm(p => ({ ...p, title: e.target.value }))} placeholder="VD: Bổ sung 2 Chuyên viên Kinh doanh nhóm B2B" />
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Chức danh cần bổ sung" required>
                <Select required value={staffForm.salesTitleNeeded} onChange={e => setStaffForm(p => ({ ...p, salesTitleNeeded: e.target.value }))}
                  options={titleDefs.map(def => ({ value: def.code, label: def.label }))} />
              </Field>
              <Field label="Nhóm cần hỗ trợ">
                <Select value={staffForm.teamId} onChange={e => setStaffForm(p => ({ ...p, teamId: e.target.value }))}
                  options={teams.map(t => ({ value: String(t.id), label: `${t.code} · ${t.name}` }))} />
              </Field>
              <Field label="Số lượng" required type="number" min="1" max="50" value={staffForm.quantity} onChange={e => setStaffForm(p => ({ ...p, quantity: e.target.value }))} />
              <Field label="Mức độ khẩn cấp" required>
                <Select required value={staffForm.urgency} onChange={e => setStaffForm(p => ({ ...p, urgency: e.target.value }))} options={URGENCY_OPTIONS} />
              </Field>
            </div>
            <Field label="Lý do & khối lượng công việc thực tế" required>
              <textarea rows={4} required className={inputClass} value={staffForm.reason} onChange={e => setStaffForm(p => ({ ...p, reason: e.target.value }))} placeholder="Nêu rõ số lượng khách hàng, cơ hội đang theo hoặc mục tiêu doanh số cần đáp ứng..." />
            </Field>
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setStaffModal(false)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang gửi…' : 'Gửi đề xuất'}<ArrowRight size={16} /></button>
            </div>
          </form>
        </Dialog>
      )}

      {decideModal && (
        <Dialog
          title={decideModal.action === 'CONVERT_TO_REQUISITION'
            ? `Chuyển sang Tuyển dụng HR · ${decideModal.row.request_code}`
            : decideModal.action === 'APPROVE'
              ? `Duyệt điều phối nội bộ · ${decideModal.row.request_code}`
              : `Từ chối đề xuất · ${decideModal.row.request_code}`}
          busy={busy}
          onClose={() => setDecideModal(null)}
        >
          <form onSubmit={submitDecision} className="space-y-4">
            {decideModal.action === 'CONVERT_TO_REQUISITION' && (
              <div className="grid gap-4 sm:grid-cols-3">
                <Field label="Ngân sách lương (min - max VNĐ)" value={decideForm.budget} onChange={e => setDecideForm(p => ({ ...p, budget: e.target.value }))} placeholder="15000000 - 25000000" />
                <Field label="Cấp bậc" required value={decideForm.capBac} onChange={e => setDecideForm(p => ({ ...p, capBac: e.target.value }))} />
                <Field label="Hình thức làm việc" value={decideForm.hinhThucLamViec} onChange={e => setDecideForm(p => ({ ...p, hinhThucLamViec: e.target.value }))} />
              </div>
            )}
            <Field label={decideModal.action === 'REJECT' ? 'Lý do từ chối' : 'Ghi chú xử lý'} required={decideModal.action === 'REJECT'}>
              <textarea rows={3} required={decideModal.action === 'REJECT'} className={inputClass} value={decideForm.note} onChange={e => setDecideForm(p => ({ ...p, note: e.target.value }))} />
            </Field>
            {decideModal.action === 'CONVERT_TO_REQUISITION' && (
              <label className="flex items-center gap-2 text-sm text-slate-700">
                <input type="checkbox" checked={Boolean(decideForm.submitNow)} onChange={e => setDecideForm(p => ({ ...p, submitNow: e.target.checked }))} />
                Gửi duyệt ngay vào luồng 3 cấp (GĐ Kinh doanh → Tài chính → CEO)
              </label>
            )}
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setDecideModal(null)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang xử lý…' : 'Xác nhận'}</button>
            </div>
          </form>
        </Dialog>
      )}

      {reqModal && (
        <Dialog title="Tạo Yêu cầu Tuyển dụng Phòng Kinh doanh (Gửi HR)" busy={busy} onClose={() => setReqModal(false)}>
          <form onSubmit={submitHrReq} className="space-y-4">
            <div className="grid gap-4 sm:grid-cols-2">
              <Field label="Tiêu đề vị trí tuyển dụng" required value={reqForm.title} onChange={e => setReqForm(p => ({ ...p, title: e.target.value }))} />
              <Field label="Cấp vai trò tuyển dụng" required>
                <Select required value={reqForm.targetRole} onChange={e => setReqForm(p => ({ ...p, targetRole: e.target.value }))} options={ROLE_OPTIONS} />
              </Field>
              <Field label="Số lượng tuyển" required type="number" min="1" max="50" value={reqForm.soLuong} onChange={e => setReqForm(p => ({ ...p, soLuong: e.target.value }))} />
              <Field label="Cấp bậc" required value={reqForm.capBac} onChange={e => setReqForm(p => ({ ...p, capBac: e.target.value }))} />
              <Field label="Ngân sách lương (min - max VNĐ)" value={reqForm.budget} onChange={e => setReqForm(p => ({ ...p, budget: e.target.value }))} placeholder="15000000 - 25000000" />
              <Field label="Hình thức làm việc" value={reqForm.hinhThucLamViec} onChange={e => setReqForm(p => ({ ...p, hinhThucLamViec: e.target.value }))} />
            </div>
            <Field label="Lý do tuyển dụng" required>
              <textarea rows={2} required className={inputClass} value={reqForm.reason} onChange={e => setReqForm(p => ({ ...p, reason: e.target.value }))} />
            </Field>
            <Field label="Mô tả công việc (JD — tối thiểu 10 ký tự)" required>
              <textarea rows={3} required className={inputClass} value={reqForm.description} onChange={e => setReqForm(p => ({ ...p, description: e.target.value }))} />
            </Field>
            <Field label="Yêu cầu ứng viên" required>
              <textarea rows={3} required className={inputClass} value={reqForm.requirements} onChange={e => setReqForm(p => ({ ...p, requirements: e.target.value }))} />
            </Field>
            <label className="flex items-center gap-2 text-sm text-slate-700">
              <input type="checkbox" checked={Boolean(reqForm.submitNow)} onChange={e => setReqForm(p => ({ ...p, submitNow: e.target.checked }))} />
              Gửi duyệt ngay sau khi tạo (đi vào luồng duyệt 3 cấp: GĐ Kinh doanh → Tài chính - Kế toán → CEO)
            </label>
            {localError && <p role="alert" className="rounded-lg border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{localError}</p>}
            <div className="flex justify-end gap-3 border-t border-slate-200 pt-4">
              <button type="button" className={buttonClass} disabled={busy} onClick={() => setReqModal(false)}>Hủy</button>
              <button type="submit" className={primaryClass} disabled={busy}>{busy ? 'Đang gửi…' : 'Tạo phiếu tuyển dụng'}<ArrowRight size={16} /></button>
            </div>
          </form>
        </Dialog>
      )}
    </div>
  );
}
