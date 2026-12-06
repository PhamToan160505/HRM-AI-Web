import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { AlertTriangle, Trash2, X, Pencil, Plus, ShieldAlert } from 'lucide-react';
import { formatDateVN, formatHours } from '../techHelpers';

function computeMilestoneImpactStats(ms) {
  const tasks = ms?.tasks || [];
  let doneCount = 0;
  let activeCount = 0;
  let loggedHours = 0;
  let worklogCount = 0;
  for (const t of tasks) {
    if (t.status === 'DONE') doneCount++;
    else if (t.status === 'IN_PROGRESS' || t.status === 'IN_REVIEW') activeCount++;
    loggedHours += Number(t.loggedHours || 0);
    worklogCount += Number(t.worklogCount || 0);
  }
  return {
    taskCount: tasks.length,
    doneCount,
    activeCount,
    dodCount: Number(ms?.dodTotalCount || 0),
    loggedHours: Math.round(loggedHours * 100) / 100,
    worklogCount,
  };
}

function computeSprintImpactStats(sp) {
  const milestones = sp?.milestones || [];
  let taskCount = 0;
  let doneCount = 0;
  let activeCount = 0;
  let dodCount = 0;
  let loggedHours = 0;
  let worklogCount = 0;
  for (const ms of milestones) {
    const m = computeMilestoneImpactStats(ms);
    taskCount += m.taskCount;
    doneCount += m.doneCount;
    activeCount += m.activeCount;
    dodCount += m.dodCount;
    loggedHours += m.loggedHours;
    worklogCount += m.worklogCount;
  }
  return {
    msCount: milestones.length,
    taskCount,
    doneCount,
    activeCount,
    dodCount,
    loggedHours: Math.round(loggedHours * 100) / 100,
    worklogCount,
  };
}

/**
 * Khung hiển thị danh sách cảnh báo tác động dữ liệu liên quan (dùng cho cả Sửa & Xóa).
 */
export function ImpactWarningBox({ tone = 'amber', title, items = [] }) {
  if (!items || items.length === 0) return null;
  const isDanger = tone === 'rose';
  return (
    <div
      role="alert"
      className={`rounded-xl border p-3 text-[11.5px] space-y-1.5 leading-relaxed ${
        isDanger
          ? 'bg-rose-50/90 border-rose-200 text-rose-950'
          : 'bg-amber-50/90 border-amber-200 text-amber-950'
      }`}
    >
      <div className={`font-extrabold flex items-center gap-1.5 ${isDanger ? 'text-rose-800' : 'text-amber-900'}`}>
        {isDanger ? <ShieldAlert size={14} className="text-rose-600 shrink-0" /> : <AlertTriangle size={14} className="text-amber-600 shrink-0" />}
        <span>{title}</span>
      </div>
      <ul className="list-disc pl-5 space-y-1">
        {items.map((text, idx) => (
          <li key={idx}>{text}</li>
        ))}
      </ul>
    </div>
  );
}

/**
 * Modal Chỉnh sửa Sprint kèm cảnh báo ảnh hưởng trực tiếp theo dữ liệu form.
 */
export function EditSprintModal({ sprint, busy = false, onClose, onSubmit }) {
  const [form, setForm] = useState({
    name: '',
    goal: '',
    startDate: '',
    endDate: '',
    plannedEffortDays: 10,
    durationWeeks: 2,
  });

  useEffect(() => {
    if (!sprint) return;
    setForm({
      name: sprint.name || '',
      goal: sprint.goal || '',
      startDate: sprint.startDate || '',
      endDate: sprint.endDate || '',
      plannedEffortDays: sprint.plannedEffortDays ?? 10,
      durationWeeks: sprint.durationWeeks ?? 2,
    });
  }, [sprint]);

  const impactItems = useMemo(() => {
    if (!sprint) return [];
    const st = computeSprintImpactStats(sprint);
    const items = [];

    const effortChanged = Number(form.plannedEffortDays) !== Number(sprint.plannedEffortDays);
    if (effortChanged) {
      items.push(
        `Thay đổi ngày công dự toán (${sprint.plannedEffortDays} → ${form.plannedEffortDays || 0} ngày công) sẽ tự động tính lại tỷ trọng & % tiến độ tổng thể của Dự án (Mô hình B).`
      );
    }

    const datesChanged = form.startDate !== (sprint.startDate || '') || form.endDate !== (sprint.endDate || '');
    if (datesChanged) {
      const outOfRangeMs = (sprint.milestones || []).filter(
        (m) => m.dueDate && ((form.startDate && m.dueDate < form.startDate) || (form.endDate && m.dueDate > form.endDate))
      ).length;
      items.push(
        outOfRangeMs > 0
          ? `Khung ngày mới làm ${outOfRangeMs}/${st.msCount} Milestone có hạn nằm ngoài khoảng ${formatDateVN(form.startDate)} → ${formatDateVN(form.endDate)} — hãy kiểm tra lại hạn các Milestone & Task con.`
          : `Thay đổi ngày bắt đầu / kết thúc có thể ảnh hưởng hạn hoàn thành tổng của Dự án và lịch bàn giao với Phòng Kinh doanh.`
      );
    }

    if (sprint.status === 'IN_PROGRESS' || st.doneCount > 0 || st.loggedHours > 0) {
      items.push(
        `Sprint đang triển khai (hiện có ${st.msCount} Milestone, ${st.doneCount}/${st.taskCount} Task hoàn tất${
          st.loggedHours > 0 ? `, ${formatHours(st.loggedHours)} Worklog đã ghi` : ''
        }): việc chỉnh sửa sẽ cập nhật ngay trên bảng Agile, bảng Quản lý Task của kỹ sư và số liệu báo cáo sang Phòng Kinh doanh.`
      );
    } else if (st.msCount > 0 || st.taskCount > 0) {
      items.push(
        `Sprint đang chứa ${st.msCount} Milestone và ${st.taskCount} Task con — thay đổi tên, mục tiêu hoặc lịch trình sẽ hiển thị đồng bộ cho toàn đội dự án.`
      );
    }
    return items;
  }, [sprint, form]);

  if (!sprint || typeof document === 'undefined') return null;

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
    >
      <div
        role="dialog"
        aria-modal="true"
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden my-auto"
      >
        <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h3 className="text-sm font-extrabold text-slate-900 flex items-center gap-1.5">
              <Pencil size={15} className="text-[#0F2557]" />
              <span>Chỉnh sửa Sprint {sprint.sprintCode}</span>
            </h3>
            <p className="text-[11px] text-slate-500 truncate">{sprint.name}</p>
          </div>
          <button
            type="button"
            disabled={busy}
            onClick={onClose}
            className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
            aria-label="Đóng"
          >
            <X size={17} />
          </button>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            onSubmit?.({
              name: form.name.trim(),
              goal: form.goal.trim(),
              startDate: form.startDate || null,
              endDate: form.endDate || null,
              plannedEffortDays: Number(form.plannedEffortDays) || 10,
              durationWeeks: Number(form.durationWeeks) || 2,
            });
          }}
          className="p-5 space-y-3.5 text-xs"
        >
          <ImpactWarningBox
            tone="amber"
            title="Cảnh báo ảnh hưởng dữ liệu khi sửa Sprint"
            items={impactItems}
          />

          <div>
            <label className="block font-bold text-slate-700 mb-1">Tên Sprint *</label>
            <input
              required
              value={form.name}
              onChange={(e) => setForm((p) => ({ ...p, name: e.target.value }))}
              className="w-full px-3 py-2 rounded-xl border border-slate-300 font-semibold"
              placeholder="VD: Sprint 2: Lõi CMS, Tin tức chuẩn SEO & Phân quyền"
            />
          </div>

          <div>
            <label className="block font-bold text-slate-700 mb-1">Mục tiêu Sprint</label>
            <textarea
              rows={2}
              value={form.goal}
              onChange={(e) => setForm((p) => ({ ...p, goal: e.target.value }))}
              className="w-full px-3 py-2 rounded-xl border border-slate-300"
              placeholder="Mục tiêu nghiệm thu cuối Sprint..."
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block font-bold text-slate-700 mb-1">Từ ngày *</label>
              <input
                required
                type="date"
                value={form.startDate}
                onChange={(e) => setForm((p) => ({ ...p, startDate: e.target.value }))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300"
              />
            </div>
            <div>
              <label className="block font-bold text-slate-700 mb-1">Đến ngày *</label>
              <input
                required
                type="date"
                value={form.endDate}
                onChange={(e) => setForm((p) => ({ ...p, endDate: e.target.value }))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300"
              />
            </div>
            <div>
              <label className="block font-bold text-slate-700 mb-1">Ngày công dự toán *</label>
              <input
                required
                type="number"
                min="0.5"
                step="0.5"
                value={form.plannedEffortDays}
                onChange={(e) => setForm((p) => ({ ...p, plannedEffortDays: e.target.value }))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300"
              />
            </div>
            <div>
              <label className="block font-bold text-slate-700 mb-1">Thời lượng (tuần)</label>
              <select
                value={form.durationWeeks}
                onChange={(e) => setForm((p) => ({ ...p, durationWeeks: Number(e.target.value) }))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white"
              >
                <option value={1}>1 tuần</option>
                <option value={2}>2 tuần</option>
                <option value={3}>3 tuần</option>
                <option value={4}>4 tuần</option>
              </select>
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
            <button
              type="button"
              disabled={busy}
              onClick={onClose}
              className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={busy}
              className="px-4 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white font-bold cursor-pointer disabled:opacity-50"
            >
              {busy ? 'Đang lưu...' : 'Lưu thay đổi Sprint'}
            </button>
          </div>
        </form>
      </div>
    </div>,
    document.body
  );
}

/**
 * Modal Thêm hoặc Chỉnh sửa Milestone trong 1 Sprint (kèm cảnh báo trọng số & tác động Task/DoD/Worklog).
 */
export function SaveSprintMilestoneModal({ modalState, busy = false, onClose, onSubmit }) {
  // modalState: { mode: 'create' | 'edit', sprint, milestone?: ms }
  const isEdit = modalState?.mode === 'edit';
  const sprint = modalState?.sprint;
  const milestone = modalState?.milestone;

  const [form, setForm] = useState({
    title: '',
    description: '',
    dueDate: '',
    weightPercent: 0,
  });

  const otherWeight = useMemo(() => {
    if (!sprint) return 0;
    return (sprint.milestones || [])
      .filter((m) => !isEdit || m.id !== milestone?.id)
      .reduce((sum, m) => sum + (Number(m.weightPercent) || 0), 0);
  }, [sprint, isEdit, milestone]);

  const maxAllowedWeight = Math.max(0, 100 - otherWeight);

  useEffect(() => {
    if (!modalState) return;
    if (isEdit && milestone) {
      setForm({
        title: milestone.title || '',
        description: milestone.description || '',
        dueDate: milestone.dueDate || sprint?.endDate || '',
        weightPercent: milestone.weightPercent ?? 0,
      });
    } else if (sprint) {
      setForm({
        title: '',
        description: '',
        dueDate: sprint.endDate || '',
        weightPercent: maxAllowedWeight,
      });
    }
  }, [modalState, isEdit, milestone, sprint, maxAllowedWeight]);

  const impactItems = useMemo(() => {
    if (!modalState || !sprint) return [];
    const items = [];
    const nextWeight = Number(form.weightPercent) || 0;
    const projectedTotal = otherWeight + nextWeight;

    if (isEdit && milestone) {
      const mStat = computeMilestoneImpactStats(milestone);
      if (nextWeight !== Number(milestone.weightPercent || 0)) {
        items.push(
          `Thay đổi trọng số (${milestone.weightPercent}% → ${nextWeight}%) sẽ tự động tính lại % tiến độ của ${sprint.sprintCode} và Dự án.`
        );
      }
      if (projectedTotal < 100) {
        items.push(
          `Tổng trọng số của ${sprint.sprintCode} sau khi lưu sẽ là ${projectedTotal}% (< 100%) — bạn cần bổ sung trọng số ở các Milestone khác để Sprint đạt đủ 100%.`
        );
      }
      if (form.dueDate && (milestone.tasks || []).length > 0) {
        const laterTasks = (milestone.tasks || []).filter((t) => t.dueDate && t.dueDate > form.dueDate).length;
        if (laterTasks > 0) {
          items.push(
            `Có ${laterTasks}/${mStat.taskCount} Task con đang có hạn muộn hơn hạn Milestone mới (${formatDateVN(form.dueDate)}).`
          );
        }
      }
      if (mStat.taskCount > 0 || mStat.dodCount > 0 || mStat.loggedHours > 0) {
        items.push(
          `Milestone đang gắn với ${mStat.taskCount} Task (${mStat.doneCount} hoàn tất), ${mStat.dodCount} tiêu chí DoD${
            mStat.loggedHours > 0 ? ` và ${formatHours(mStat.loggedHours)} Worklog đã ghi` : ''
          } — thay đổi sẽ đồng bộ ngay trên toàn hệ thống.`
        );
      }
    } else if (projectedTotal < 100) {
      items.push(
        `Tổng trọng số của ${sprint.sprintCode} sau khi thêm là ${projectedTotal}% / 100% (còn dư ${100 - projectedTotal}%).`
      );
    }
    return items;
  }, [modalState, isEdit, milestone, sprint, form, otherWeight]);

  if (!modalState || !sprint || typeof document === 'undefined') return null;
  const projectedTotal = otherWeight + (Number(form.weightPercent) || 0);
  const weightOver = projectedTotal > 100;

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
    >
      <div
        role="dialog"
        aria-modal="true"
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden my-auto"
      >
        <div className="px-5 py-4 border-b border-slate-200 flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h3 className="text-sm font-extrabold text-slate-900 flex items-center gap-1.5">
              {isEdit ? <Pencil size={15} className="text-[#0F2557]" /> : <Plus size={15} className="text-[#0F2557]" />}
              <span>{isEdit ? 'Chỉnh sửa Milestone' : `Thêm Milestone vào ${sprint.sprintCode}`}</span>
            </h3>
            <p className="text-[11px] text-slate-500 truncate">
              {sprint.sprintCode} · {sprint.name} (Quỹ trọng số còn lại: {maxAllowedWeight}%)
            </p>
          </div>
          <button
            type="button"
            disabled={busy}
            onClick={onClose}
            className="p-1.5 text-slate-400 hover:text-slate-700 rounded-lg hover:bg-slate-100 cursor-pointer"
            aria-label="Đóng"
          >
            <X size={17} />
          </button>
        </div>

        <form
          onSubmit={(e) => {
            e.preventDefault();
            if (weightOver) return;
            onSubmit?.({
              title: form.title.trim(),
              description: form.description.trim(),
              dueDate: form.dueDate || sprint.endDate || null,
              weightPercent: Number(form.weightPercent) || 0,
            });
          }}
          className="p-5 space-y-3.5 text-xs"
        >
          <ImpactWarningBox
            tone={weightOver ? 'rose' : 'amber'}
            title={
              weightOver
                ? 'Vượt quỹ trọng số 100% của Sprint (Mô hình B)'
                : isEdit
                  ? 'Cảnh báo ảnh hưởng dữ liệu khi sửa Milestone'
                  : 'Lưu ý quỹ trọng số Sprint'
            }
            items={
              weightOver
                ? [
                    `Các Milestone khác trong ${sprint.sprintCode} đang chiếm ${otherWeight}%. Trọng số tối đa cho mốc này là ${maxAllowedWeight}% (hiện nhập ${form.weightPercent}% → tổng ${projectedTotal}%).`,
                  ]
                : impactItems
            }
          />

          <div>
            <label className="block font-bold text-slate-700 mb-1">Tên Milestone *</label>
            <input
              required
              value={form.title}
              onChange={(e) => setForm((p) => ({ ...p, title: e.target.value }))}
              className="w-full px-3 py-2 rounded-xl border border-slate-300 font-semibold"
              placeholder="VD: Phát triển CSDL & API Lõi CMS"
            />
          </div>

          <div>
            <label className="block font-bold text-slate-700 mb-1">Mô tả phạm vi bàn giao</label>
            <textarea
              rows={3}
              value={form.description}
              onChange={(e) => setForm((p) => ({ ...p, description: e.target.value }))}
              className="w-full px-3 py-2 rounded-xl border border-slate-300"
              placeholder="Các bảng DB, API, giao diện hoặc đầu mục cần hoàn thành..."
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block font-bold text-slate-700 mb-1">Hạn hoàn thành</label>
              <input
                type="date"
                value={form.dueDate}
                onChange={(e) => setForm((p) => ({ ...p, dueDate: e.target.value }))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300"
              />
            </div>
            <div>
              <label className="block font-bold text-slate-700 mb-1">
                Trọng số trong Sprint (%) · Tối đa {maxAllowedWeight}%
              </label>
              <input
                required
                type="number"
                min="0"
                max={maxAllowedWeight}
                value={form.weightPercent}
                onChange={(e) => setForm((p) => ({ ...p, weightPercent: e.target.value }))}
                className={`w-full px-3 py-2 rounded-xl border font-bold ${
                  weightOver ? 'border-rose-400 bg-rose-50 text-rose-800' : 'border-slate-300'
                }`}
              />
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-3 border-t border-slate-100">
            <button
              type="button"
              disabled={busy}
              onClick={onClose}
              className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={busy || weightOver}
              className="px-4 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white font-bold cursor-pointer disabled:opacity-50"
            >
              {busy ? 'Đang lưu...' : isEdit ? 'Lưu thay đổi Milestone' : 'Thêm Milestone'}
            </button>
          </div>
        </form>
      </div>
    </div>,
    document.body
  );
}

/**
 * Modal Xác nhận Xóa thống nhất cho Sprint / Milestone / Task kèm phân tích ảnh hưởng dữ liệu chi tiết.
 */
export function ConfirmDeleteAgileItemModal({ target, busy = false, onClose, onConfirm }) {
  // target: { type: 'SPRINT' | 'MILESTONE' | 'TASK', sprint, milestone?, task? }
  const [ackChecked, setAckChecked] = useState(false);

  useEffect(() => {
    setAckChecked(false);
  }, [target]);

  const analysis = useMemo(() => {
    if (!target) return null;
    if (target.type === 'SPRINT') {
      const sp = target.sprint;
      const st = computeSprintImpactStats(sp);
      const items = [
        `Sẽ xóa vĩnh viễn Sprint ${sp.sprintCode} cùng toàn bộ ${st.msCount} Milestone, ${st.taskCount} Task con${
          st.doneCount > 0 ? ` (gồm ${st.doneCount} Task đã hoàn tất)` : ''
        }${st.activeCount > 0 ? ` (gồm ${st.activeCount} Task đang làm / chờ duyệt)` : ''} và ${st.dodCount} tiêu chí DoD thuộc Sprint này.`,
        `Tự động tính lại % tiến độ tổng thể của Dự án (Mô hình B) và cập nhật lộ trình bàn giao hiển thị với Phòng Kinh doanh.`,
      ];
      if (st.loggedHours > 0 || st.worklogCount > 0) {
        items.push(
          `Hiện có ${formatHours(st.loggedHours)} (${st.worklogCount} lần ghi Worklog) gắn vào các Task/Milestone của Sprint này: các bản ghi Worklog và dữ liệu tính công/lương vẫn được giữ nguyên, nhưng sẽ bị gỡ liên kết khỏi Milestone/Task.`
        );
      }
      if (sp.sprintType === 'CHANGE_REQUEST' && sp.sourceChangeRequestCode) {
        items.push(
          `Đây là Sprint phát sinh gắn với phiếu ${sp.sourceChangeRequestCode}: sau khi xóa, phiếu CR sẽ tự quay về trạng thái "Sẵn sàng mở Sprint CR" để bạn tạo lại khi cần.`
        );
      }
      return {
        heading: `Xác nhận xóa Sprint ${sp.sprintCode}`,
        subject: sp.name,
        items,
        requireAck: st.msCount > 0 || st.taskCount > 0 || st.loggedHours > 0 || sp.sprintType === 'CHANGE_REQUEST',
        confirmLabel: 'Xác nhận xóa Sprint',
      };
    }

    if (target.type === 'MILESTONE') {
      const sp = target.sprint;
      const ms = target.milestone;
      const st = computeMilestoneImpactStats(ms);
      const remainingW = Math.max(0, (Number(sp?.totalWeightPercent) || 0) - (Number(ms?.weightPercent) || 0));
      const items = [
        `Sẽ xóa vĩnh viễn Milestone này cùng toàn bộ ${st.taskCount} Task con${
          st.doneCount > 0 ? ` (gồm ${st.doneCount} Task đã hoàn tất)` : ''
        }${st.activeCount > 0 ? ` (${st.activeCount} Task đang làm / chờ duyệt)` : ''} và ${st.dodCount} tiêu chí Checklist DoD.`,
        `Tổng trọng số của ${sp?.sprintCode || 'Sprint'} sẽ giảm từ ${sp?.totalWeightPercent || 0}% xuống còn ${remainingW}% — bạn sẽ cần phân bổ lại trọng số ở các Milestone còn lại để Sprint đạt đủ 100%.`,
        `Tự động tính lại % tiến độ của ${sp?.sprintCode || 'Sprint'} và Dự án.`,
      ];
      if (st.loggedHours > 0 || st.worklogCount > 0) {
        items.push(
          `Có ${formatHours(st.loggedHours)} (${st.worklogCount} lần ghi Worklog) gắn vào Milestone/Task này: bản ghi Worklog được giữ lại để đối soát giờ công, nhưng sẽ bị gỡ liên kết khỏi Milestone/Task.`
        );
      }
      return {
        heading: 'Xác nhận xóa Milestone',
        subject: `${ms.title} (Trọng số ${ms.weightPercent}% · ${sp?.sprintCode || ''})`,
        items,
        requireAck: st.taskCount > 0 || st.dodCount > 0 || st.loggedHours > 0,
        confirmLabel: 'Xác nhận xóa Milestone',
      };
    }

    if (target.type === 'TASK') {
      const sp = target.sprint;
      const ms = target.milestone;
      const t = target.task;
      const loggedHrs = Number(t.loggedHours || 0);
      const wlCount = Number(t.worklogCount || 0);
      const statusLabel =
        t.status === 'DONE'
          ? 'Đã hoàn tất'
          : t.status === 'IN_REVIEW'
            ? 'Đang chờ duyệt (Quality Gate)'
            : t.status === 'IN_PROGRESS'
              ? 'Đang làm'
              : 'Chờ làm';
      const items = [
        `Task đang ở trạng thái "${statusLabel}" (${t.estimatedHours}h dự toán${
          t.assigneeName ? `, giao cho ${t.assigneeName}` : ''
        }): xóa Task sẽ gỡ ngay khỏi bảng "Quản lý Task" của kỹ sư và tự động tính lại % tiến độ của Milestone "${ms?.title || ''}", ${sp?.sprintCode || 'Sprint'} và Dự án.`,
      ];
      if (t.status === 'DONE') {
        items.push(
          `Vì Task này đã được duyệt Hoàn tất, việc xóa có thể làm giảm % tiến độ hiện tại của Milestone (${ms?.completionPercent ?? 0}%) và Sprint (${sp?.progressPercent ?? 0}%).`
        );
      }
      if (loggedHrs > 0 || wlCount > 0) {
        items.push(
          `Task đã có ${formatHours(loggedHrs)} (${wlCount} lần ghi Worklog): bản ghi Worklog vẫn được giữ lại cho Nhật ký Giờ công & hạch toán, nhưng sẽ mất liên kết tới Task này.`
        );
      }
      return {
        heading: 'Xác nhận xóa Task',
        subject: t.title,
        items,
        requireAck: t.status !== 'TODO' || loggedHrs > 0,
        confirmLabel: 'Xác nhận xóa Task',
      };
    }

    return null;
  }, [target]);

  if (!target || !analysis || typeof document === 'undefined') return null;

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
    >
      <div
        role="dialog"
        aria-modal="true"
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-rose-200 overflow-hidden my-auto"
      >
        <div className="px-5 py-4 bg-rose-50 border-b border-rose-200 flex items-center justify-between gap-2">
          <div className="min-w-0">
            <h3 className="text-sm font-extrabold text-rose-900 flex items-center gap-1.5">
              <Trash2 size={15} className="text-rose-600 shrink-0" />
              <span>{analysis.heading}</span>
            </h3>
            <p className="text-[11px] text-rose-700 font-semibold truncate mt-0.5">{analysis.subject}</p>
          </div>
          <button
            type="button"
            disabled={busy}
            onClick={onClose}
            className="p-1.5 text-rose-400 hover:text-rose-700 rounded-lg hover:bg-rose-100 cursor-pointer"
            aria-label="Đóng"
          >
            <X size={17} />
          </button>
        </div>

        <div className="p-5 space-y-4 text-xs">
          <ImpactWarningBox
            tone="rose"
            title="Cảnh báo ảnh hưởng dữ liệu liên quan (không thể hoàn tác)"
            items={analysis.items}
          />

          {analysis.requireAck && (
            <label className="flex items-start gap-2.5 p-3 rounded-xl bg-slate-50 border border-slate-200 cursor-pointer select-none">
              <input
                type="checkbox"
                checked={ackChecked}
                onChange={(e) => setAckChecked(e.target.checked)}
                className="mt-0.5 h-4 w-4 rounded border-slate-300 text-rose-600 focus:ring-rose-500 cursor-pointer"
              />
              <span className="text-[11.5px] font-semibold text-slate-800 leading-snug">
                Tôi đã đọc kỹ các ảnh hưởng dữ liệu nêu trên và xác nhận vẫn muốn xóa.
              </span>
            </label>
          )}

          <div className="flex justify-end gap-2 pt-2 border-t border-slate-100">
            <button
              type="button"
              disabled={busy}
              onClick={onClose}
              className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="button"
              disabled={busy || (analysis.requireAck && !ackChecked)}
              onClick={() => onConfirm?.(target)}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-700 text-white font-bold cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
            >
              <Trash2 size={13} />
              <span>{busy ? 'Đang xóa...' : analysis.confirmLabel}</span>
            </button>
          </div>
        </div>
      </div>
    </div>,
    document.body
  );
}
