import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import {
  UserPlus,
  X,
  Sparkles,
  Calendar,
  AlertTriangle,
  Search,
  Check,
  Send,
  Layers,
} from 'lucide-react';
import api from '../../../services/api';
import { useToast } from '../../../components/common/Toast';
import { PROJECT_ROLES, PROFICIENCY_CONFIG, formatDateVN } from '../techHelpers';

const getTodayIso = () => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

const getOneYearLaterIso = () => {
  const d = new Date();
  d.setFullYear(d.getFullYear() + 1);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

const URGENCY_OPTIONS = [
  { value: 'NORMAL', label: 'Bình thường', cls: 'bg-slate-50 text-slate-700 border-slate-200' },
  { value: 'HIGH', label: 'Ưu tiên cao', cls: 'bg-amber-50 text-amber-800 border-amber-300' },
  { value: 'CRITICAL', label: 'Khẩn cấp', cls: 'bg-rose-50 text-rose-800 border-rose-300' },
];

const ALLOCATION_PRESETS = [25, 50, 75, 100];

const ROLE_SKILL_CATEGORIES = {
  BACKEND_DEV: ['BACKEND', 'DATABASE', 'ARCHITECTURE'],
  FRONTEND_DEV: ['FRONTEND'],
  FULLSTACK_DEV: ['FRONTEND', 'BACKEND', 'DATABASE'],
  MOBILE_DEV: ['MOBILE'],
  QA_TESTER: ['TESTING'],
  DEVOPS: ['DEVOPS_CLOUD'],
  UI_UX_DESIGNER: ['FRONTEND', 'OTHER'],
  TECH_LEAD: ['ARCHITECTURE', 'BACKEND', 'FRONTEND', 'DEVOPS_CLOUD'],
};

/**
 * Popup Xin cấp nhân sự cho dự án — dành riêng cho Tech Lead của dự án đó.
 * Gửi Realtime sang Trưởng phòng Công nghệ & Giám đốc Công nghệ kèm dữ liệu để hệ thống gợi ý kỹ sư phù hợp.
 */
export default function StaffingRequestCreateModal({
  isOpen,
  onClose,
  project,
  availableSkills = [],
  onCreated,
}) {
  const toast = useToast();

  const [role, setRole] = useState('BACKEND_DEV');
  const [quantity, setQuantity] = useState(1);
  const [allocationPercent, setAllocationPercent] = useState(50);
  const [minProficiencyLevel, setMinProficiencyLevel] = useState('');
  const [urgency, setUrgency] = useState('NORMAL');
  const [neededByDate, setNeededByDate] = useState('');
  const [neededByDateError, setNeededByDateError] = useState('');
  const [selectedSkillIds, setSelectedSkillIds] = useState([]);
  const [skillQuery, setSkillQuery] = useState('');
  const [reason, setReason] = useState('');
  const [submitting, setSubmitting] = useState(false);

  const todayIso = useMemo(() => getTodayIso(), []);
  const oneYearLaterIso = useMemo(() => getOneYearLaterIso(), []);
  const projectEndDateIso = project?.endDate && project.endDate >= todayIso ? project.endDate : null;
  const maxAllowedDateIso = projectEndDateIso || oneYearLaterIso;

  const validateNeededDate = (val) => {
    if (!val) return '';
    if (val < todayIso) {
      return `Ngày cần nhận việc không được nằm trong quá khứ (từ ${formatDateVN(todayIso)} trở đi).`;
    }
    if (projectEndDateIso && val > projectEndDateIso) {
      return `Không được muộn hơn ngày kết thúc dự kiến của dự án (${formatDateVN(projectEndDateIso)}).`;
    }
    if (val > oneYearLaterIso) {
      return `Không được vượt quá 1 năm kể từ hôm nay (${formatDateVN(oneYearLaterIso)}).`;
    }
    return '';
  };

  useEffect(() => {
    if (!isOpen) return;
    setRole('BACKEND_DEV');
    setQuantity(1);
    setAllocationPercent(50);
    setMinProficiencyLevel('');
    setUrgency('NORMAL');
    setNeededByDate('');
    setNeededByDateError('');
    setSelectedSkillIds([]);
    setSkillQuery('');
    setReason('');
  }, [isOpen, project?.id]);

  // Sắp xếp danh sách kỹ năng ưu tiên các kỹ năng thuộc nhóm vai trò đang chọn hoặc khớp Tech Stack của dự án
  const sortedSkills = useMemo(() => {
    const stackLower = (project?.techStack || []).map((s) => String(s).toLowerCase());
    const roleCats = new Set(ROLE_SKILL_CATEGORIES[role] || []);
    const q = skillQuery.trim().toLowerCase();

    return [...(availableSkills || [])]
      .filter((s) => !q || String(s.skillName || '').toLowerCase().includes(q))
      .sort((a, b) => {
        const aSelected = selectedSkillIds.includes(a.id) ? 1 : 0;
        const bSelected = selectedSkillIds.includes(b.id) ? 1 : 0;
        if (aSelected !== bSelected) return bSelected - aSelected;

        const aStack = stackLower.some((t) => t.includes(String(a.skillName || '').toLowerCase())) ? 1 : 0;
        const bStack = stackLower.some((t) => t.includes(String(b.skillName || '').toLowerCase())) ? 1 : 0;
        const aRole = roleCats.has(a.category) ? 1 : 0;
        const bRole = roleCats.has(b.category) ? 1 : 0;
        const scoreDiff = (bRole * 2 + bStack) - (aRole * 2 + aStack);
        if (scoreDiff !== 0) return scoreDiff;
        return String(a.skillName || '').localeCompare(String(b.skillName || ''));
      });
  }, [availableSkills, project?.techStack, role, skillQuery, selectedSkillIds]);

  const toggleSkill = (skillId) => {
    setSelectedSkillIds((prev) =>
      prev.includes(skillId) ? prev.filter((id) => id !== skillId) : [...prev, skillId]
    );
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!project?.id) return;
    const dateErr = validateNeededDate(neededByDate);
    if (dateErr) {
      setNeededByDateError(dateErr);
      toast?.show('Ngày cần nhận việc chưa hợp lệ', dateErr, 'warning');
      return;
    }
    if (reason.trim().length < 5) {
      toast?.show('Thiếu lý do', 'Vui lòng mô tả rõ lý do và đầu việc cần bổ sung nhân sự (tối thiểu 5 ký tự).', 'warning');
      return;
    }

    try {
      setSubmitting(true);
      const res = await api.post(`/api/tech/projects/${project.id}/staffing-requests`, {
        requestedRole: role,
        quantity: Number(quantity) || 1,
        allocationPercent: Number(allocationPercent) || 50,
        minProficiencyLevel: minProficiencyLevel || null,
        requiredSkillIds: selectedSkillIds,
        urgency,
        neededByDate: neededByDate || null,
        reason: reason.trim(),
      });
      toast?.show(
        'Đã gửi yêu cầu xin cấp nhân sự',
        'Yêu cầu đã được gửi ngay tới Trưởng phòng & Giám đốc Công nghệ kèm gợi ý kỹ sư phù hợp.',
        'success'
      );
      onCreated?.(res.data?.data);
      onClose?.();
    } catch (err) {
      toast?.show(
        'Không thể gửi yêu cầu',
        err.response?.data?.message || 'Đã có lỗi xảy ra khi gửi yêu cầu xin cấp nhân sự.',
        'error'
      );
    } finally {
      setSubmitting(false);
    }
  };

  if (!isOpen || !project || typeof document === 'undefined') return null;

  return createPortal(
    <div
      data-tech-modal="true"
      className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
    >
      <motion.div
        role="dialog"
        aria-modal="true"
        initial={{ opacity: 0, scale: 0.96, y: 10 }}
        animate={{ opacity: 1, scale: 1, y: 0 }}
        transition={{ duration: 0.18, ease: [0.22, 1, 0.36, 1] }}
        onClick={(e) => e.stopPropagation()}
        className="bg-white rounded-2xl shadow-2xl w-full max-w-2xl border border-slate-200 overflow-hidden my-auto flex flex-col max-h-[92vh]"
      >
        {/* Header */}
        <div className="bg-[#0F2557] px-6 py-4 text-white flex items-center justify-between gap-3 shrink-0">
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-10 h-10 rounded-xl bg-blue-500/20 border border-blue-400/30 flex items-center justify-center text-blue-200 shrink-0">
              <UserPlus size={19} />
            </div>
            <div className="min-w-0">
              <h3 className="text-base font-extrabold text-white">Xin cấp nhân sự cho dự án</h3>
              <p className="text-xs text-blue-200/90 truncate">
                [{project.projectCode}] {project.projectName}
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

        {/* Form Body */}
        <form noValidate onSubmit={handleSubmit} className="p-6 space-y-5 overflow-y-auto flex-1 text-xs">
          {/* Banner giải thích luồng Realtime */}
          <div className="rounded-xl bg-blue-50/80 border border-blue-200 px-3.5 py-2.5 text-blue-950 flex items-start gap-2.5 leading-relaxed">
            <Sparkles size={15} className="text-blue-700 shrink-0 mt-0.5" />
            <span>
              Yêu cầu sẽ được gửi ngay tới <strong>Trưởng phòng Công nghệ</strong> và{' '}
              <strong>Giám đốc Công nghệ</strong>. Hệ thống sẽ tự động phân tích vai trò, kỹ năng, Tech Stack dự án và công suất trống để gợi ý danh sách kỹ sư phù hợp nhất.
            </span>
          </div>

          {/* 1. Chọn vai trò nhân sự cần bổ sung */}
          <div className="space-y-2">
            <label className="block font-bold text-slate-800">
              Vai trò nhân sự dự án đang cần <span className="text-rose-500">*</span>
            </label>
            <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
              {PROJECT_ROLES.map((opt) => {
                const active = role === opt.value;
                return (
                  <button
                    key={opt.value}
                    type="button"
                    onClick={() => setRole(opt.value)}
                    className={`px-3 py-2.5 rounded-xl border text-left transition cursor-pointer flex items-center justify-between gap-1.5 ${
                      active
                        ? 'bg-[#0F2557] text-white border-[#0F2557] shadow-xs'
                        : 'bg-white hover:bg-slate-50 text-slate-700 border-slate-200'
                    }`}
                  >
                    <span className="font-bold text-[11.5px] truncate">{opt.shortLabel}</span>
                    {active && <Check size={13} className="shrink-0 text-blue-200" />}
                  </button>
                );
              })}
            </div>
          </div>

          {/* 2. Số lượng, % tải, cấp bậc & mức độ ưu tiên */}
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-3.5">
            <div>
              <label className="block font-bold text-slate-700 mb-1.5">Số lượng cần cấp *</label>
              <select
                value={quantity}
                onChange={(e) => setQuantity(Number(e.target.value))}
                className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white font-semibold"
              >
                {[1, 2, 3, 4, 5].map((n) => (
                  <option key={n} value={n}>
                    {n} kỹ sư
                  </option>
                ))}
              </select>
            </div>

            <div>
              <label className="block font-bold text-slate-700 mb-1.5">Cấp bậc tối thiểu</label>
              <select
                value={minProficiencyLevel}
                onChange={(e) => setMinProficiencyLevel(e.target.value)}
                className="w-full px-3 py-2 rounded-xl border border-slate-300 bg-white font-semibold"
              >
                <option value="">— Không yêu cầu bắt buộc —</option>
                {Object.entries(PROFICIENCY_CONFIG).map(([key, cfg]) => (
                  <option key={key} value={key}>
                    Từ {cfg.label} trở lên
                  </option>
                ))}
              </select>
            </div>

            <div>
              <label className="block font-bold text-slate-700 mb-1.5 flex items-center gap-1">
                <Calendar size={12} className="text-blue-600" />
                <span>Ngày cần nhận việc</span>
              </label>
              <input
                type="date"
                min={todayIso}
                max={maxAllowedDateIso}
                value={neededByDate}
                onChange={(e) => {
                  const nextVal = e.target.value;
                  setNeededByDate(nextVal);
                  setNeededByDateError(validateNeededDate(nextVal));
                }}
                aria-invalid={Boolean(neededByDateError)}
                className={`w-full px-3 py-2 rounded-xl border outline-none transition ${
                  neededByDateError
                    ? 'border-rose-400 bg-rose-50/40 text-rose-900 focus:border-rose-500 focus:ring-2 focus:ring-rose-500/15'
                    : 'border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15'
                }`}
              />
              {neededByDateError ? (
                <p role="alert" className="text-[10.5px] font-semibold text-rose-600 mt-1 leading-snug">
                  {neededByDateError}
                </p>
              ) : (
                <p className="text-[10.5px] text-slate-400 mt-1 tabular-nums">
                  Hợp lệ: {formatDateVN(todayIso)} → {formatDateVN(maxAllowedDateIso)}
                </p>
              )}
            </div>
          </div>

          {/* 3. Tỷ lệ phân bổ % tải & Mức độ khẩn cấp */}
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div className="space-y-1.5">
              <div className="flex items-center justify-between">
                <label className="font-bold text-slate-700">% Tải dự kiến cho dự án *</label>
                <span className="font-extrabold text-[#0F2557] tabular-nums">{allocationPercent}%</span>
              </div>
              <div className="flex items-center gap-1.5">
                {ALLOCATION_PRESETS.map((pct) => (
                  <button
                    key={pct}
                    type="button"
                    onClick={() => setAllocationPercent(pct)}
                    className={`flex-1 py-1.5 rounded-lg border text-[11px] font-bold transition cursor-pointer tabular-nums ${
                      allocationPercent === pct
                        ? 'bg-blue-600 text-white border-blue-600'
                        : 'bg-slate-50 text-slate-700 border-slate-200 hover:bg-slate-100'
                    }`}
                  >
                    {pct}%
                  </button>
                ))}
              </div>
            </div>

            <div className="space-y-1.5">
              <label className="block font-bold text-slate-700">Mức độ ưu tiên</label>
              <div className="flex items-center gap-1.5">
                {URGENCY_OPTIONS.map((u) => {
                  const active = urgency === u.value;
                  return (
                    <button
                      key={u.value}
                      type="button"
                      onClick={() => setUrgency(u.value)}
                      className={`flex-1 py-1.5 px-2 rounded-lg border text-[11px] font-bold transition cursor-pointer ${
                        active ? `${u.cls} ring-2 ring-offset-1 ring-blue-500/40` : 'bg-white text-slate-500 border-slate-200 hover:bg-slate-50'
                      }`}
                    >
                      {u.label}
                    </button>
                  );
                })}
              </div>
            </div>
          </div>

          {/* 4. Kỹ năng chuyên môn trọng tâm (tùy chọn) */}
          {availableSkills.length > 0 && (
            <div className="space-y-2">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <label className="font-bold text-slate-800 flex items-center gap-1.5">
                  <Layers size={13} className="text-blue-600" />
                  <span>Kỹ năng chuyên môn ưu tiên (tùy chọn · đã chọn {selectedSkillIds.length})</span>
                </label>
                <div className="relative w-full sm:w-52">
                  <Search size={12} className="absolute left-2.5 top-1/2 -translate-y-1/2 text-slate-400" />
                  <input
                    type="text"
                    value={skillQuery}
                    onChange={(e) => setSkillQuery(e.target.value)}
                    placeholder="Lọc nhanh kỹ năng..."
                    className="w-full pl-7 pr-2.5 py-1 rounded-lg border border-slate-200 text-[11px] bg-slate-50 focus:bg-white focus:border-blue-400 outline-none"
                  />
                </div>
              </div>
              <div className="max-h-32 overflow-y-auto p-2.5 rounded-xl border border-slate-200 bg-slate-50/60 flex flex-wrap gap-1.5">
                {sortedSkills.slice(0, 30).map((sk) => {
                  const active = selectedSkillIds.includes(sk.id);
                  return (
                    <button
                      key={sk.id}
                      type="button"
                      onClick={() => toggleSkill(sk.id)}
                      className={`inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[11px] font-semibold border transition cursor-pointer ${
                        active
                          ? 'bg-[#0F2557] text-white border-[#0F2557]'
                          : 'bg-white text-slate-700 border-slate-200 hover:border-blue-300 hover:text-blue-700'
                      }`}
                    >
                      {active && <Check size={11} />}
                      <span>{sk.skillName}</span>
                    </button>
                  );
                })}
                {sortedSkills.length === 0 && (
                  <span className="text-[11px] text-slate-400 italic">Không tìm thấy kỹ năng khớp từ khóa.</span>
                )}
              </div>
            </div>
          )}

          {/* 5. Lý do xin cấp nhân sự */}
          <div className="space-y-1.5">
            <label className="block font-bold text-slate-800">
              Lý do &amp; khối lượng công việc cần bổ sung <span className="text-rose-500">*</span>
            </label>
            <textarea
              required
              rows={3}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="VD: Sprint 2 phát sinh nhiều API CMS & Media Upload, hiện chỉ có 1 Backend đang 50% tải nên cần bổ sung thêm 1 Backend để kịp hạn bàn giao..."
              className="w-full px-3.5 py-2.5 rounded-xl border border-slate-300 focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15 outline-none leading-relaxed"
            />
            {urgency === 'CRITICAL' && (
              <p className="text-[11px] text-rose-700 flex items-center gap-1 font-semibold">
                <AlertTriangle size={12} />
                <span>Thông báo mức Khẩn cấp sẽ được ưu tiên hiển thị nổi bật cho Trưởng phòng &amp; Giám đốc Công nghệ.</span>
              </p>
            )}
          </div>

          {/* Footer */}
          <div className="flex items-center justify-end gap-2.5 pt-3 border-t border-slate-100">
            <button
              type="button"
              disabled={submitting}
              onClick={onClose}
              className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 hover:bg-slate-50 cursor-pointer"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={submitting || Boolean(neededByDateError)}
              className="inline-flex items-center gap-1.5 px-5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white font-bold shadow-xs cursor-pointer disabled:opacity-50"
            >
              <Send size={13} />
              <span>{submitting ? 'Đang gửi...' : 'Gửi yêu cầu xin cấp nhân sự'}</span>
            </button>
          </div>
        </form>
      </motion.div>
    </div>,
    document.body
  );
}
