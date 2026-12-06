import React, { useEffect, useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'framer-motion';
import {
    X,
    UserPlus,
    Search,
    Check,
    Loader2,
    BarChart3,
    Plus,
    Trash2,
    Download,
    AlertTriangle,
    LogOut,
    UserMinus,
    ShieldAlert,
} from 'lucide-react';
import { chatService } from '../../services/chat.service';
import { useToast } from '../common/Toast';

const MODAL_TRANSITION = { duration: 0.18, ease: [0.23, 1, 0.32, 1] };

/**
 * Modal Thêm thành viên vào Nhóm Dự án (tìm kiếm toàn bộ nhân sự đang hoạt động trong công ty, có lọc phòng ban).
 */
export function AddChatMembersModal({ isOpen, onClose, group, onAdded }) {
    const toast = useToast();
    const [candidates, setCandidates] = useState([]);
    const [loading, setLoading] = useState(false);
    const [keyword, setKeyword] = useState('');
    const [selectedDept, setSelectedDept] = useState('ALL');
    const [selectedIds, setSelectedIds] = useState([]);
    const [submitting, setSubmitting] = useState(false);

    useEffect(() => {
        if (!isOpen || !group?.id) return;
        setKeyword('');
        setSelectedDept('ALL');
        setSelectedIds([]);
        setLoading(true);
        chatService
            .getAddableCandidates(group.id, '')
            .then((res) => {
                if (res?.success) setCandidates(res.data || []);
            })
            .catch((err) => {
                toast?.show('Lỗi tải danh sách nhân sự', err.response?.data?.message || 'Không thể tải danh sách nhân sự', 'error');
            })
            .finally(() => setLoading(false));
    }, [isOpen, group?.id, toast]);

    const departments = useMemo(() => {
        const set = new Set();
        for (const c of candidates) {
            if (c.departmentName) set.add(c.departmentName);
        }
        return Array.from(set).sort((a, b) => a.localeCompare(b, 'vi'));
    }, [candidates]);

    const filtered = useMemo(() => {
        const q = keyword.trim().toLowerCase();
        return candidates.filter((c) => {
            if (selectedDept !== 'ALL' && c.departmentName !== selectedDept) return false;
            if (!q) return true;
            return (
                String(c.hoTen || '').toLowerCase().includes(q) ||
                String(c.maNhanVien || '').toLowerCase().includes(q) ||
                String(c.email || '').toLowerCase().includes(q) ||
                String(c.departmentName || '').toLowerCase().includes(q)
            );
        });
    }, [candidates, keyword, selectedDept]);

    const toggleSelect = (uid) => {
        setSelectedIds((prev) => (prev.includes(uid) ? prev.filter((id) => id !== uid) : [...prev, uid]));
    };

    const handleSubmit = async () => {
        if (!group?.id || selectedIds.length === 0) return;
        try {
            setSubmitting(true);
            const res = await chatService.addMembers(group.id, selectedIds);
            toast?.show(
                'Đã thêm thành viên',
                `Đã thêm ${res?.data?.addedCount || selectedIds.length} thành viên vào nhóm ${group.name}.`,
                'success'
            );
            onAdded?.();
            onClose?.();
        } catch (err) {
            toast?.show('Không thể thêm thành viên', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
        } finally {
            setSubmitting(false);
        }
    };

    if (!isOpen || !group || typeof document === 'undefined') return null;

    return createPortal(
        <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
        >
            <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={MODAL_TRANSITION}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden flex flex-col max-h-[86vh] my-auto"
            >
                <div className="bg-[#0F2557] px-5 py-4 text-white flex items-center justify-between gap-3 shrink-0">
                    <div className="flex items-center gap-2.5 min-w-0">
                        <div className="size-9 rounded-xl bg-white/10 border border-white/15 flex items-center justify-center shrink-0">
                            <UserPlus size={17} />
                        </div>
                        <div className="min-w-0">
                            <h3 className="text-sm font-bold text-white text-balance">Thêm thành viên vào nhóm</h3>
                            <p className="text-xs text-blue-100/85 truncate">{group.name}</p>
                        </div>
                    </div>
                    <button
                        type="button"
                        disabled={submitting}
                        onClick={onClose}
                        aria-label="Đóng"
                        className="p-1.5 rounded-lg text-blue-100/80 hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
                    >
                        <X size={18} />
                    </button>
                </div>

                {/* Search & Department Filter */}
                <div className="p-4 border-b border-slate-200 bg-slate-50/70 space-y-2.5 shrink-0">
                    <div className="relative">
                        <Search size={14} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                        <input
                            type="text"
                            value={keyword}
                            onChange={(e) => setKeyword(e.target.value)}
                            placeholder="Tìm theo tên, mã nhân viên, email hoặc phòng ban..."
                            className="w-full pl-9 pr-3 py-2 text-xs rounded-xl border border-slate-300 bg-white focus:border-[#1E3A8A] focus:ring-2 focus:ring-blue-500/15 outline-none"
                        />
                    </div>
                    {departments.length > 0 && (
                        <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5">
                            <button
                                type="button"
                                onClick={() => setSelectedDept('ALL')}
                                className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition-colors shrink-0 cursor-pointer ${
                                    selectedDept === 'ALL'
                                        ? 'bg-[#0F2557] text-white border-[#0F2557]'
                                        : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-100'
                                }`}
                            >
                                Tất cả ({candidates.length})
                            </button>
                            {departments.map((d) => (
                                <button
                                    key={d}
                                    type="button"
                                    onClick={() => setSelectedDept(d)}
                                    className={`px-2.5 py-1 rounded-full text-[11px] font-semibold border transition-colors shrink-0 cursor-pointer ${
                                        selectedDept === d
                                            ? 'bg-[#0F2557] text-white border-[#0F2557]'
                                            : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-100'
                                    }`}
                                >
                                    {d}
                                </button>
                            ))}
                        </div>
                    )}
                </div>

                {/* Candidate list */}
                <div className="flex-1 overflow-y-auto p-3 space-y-1.5">
                    {loading ? (
                        <div className="py-12 flex items-center justify-center gap-2 text-xs text-slate-500">
                            <Loader2 size={16} className="animate-spin text-[#1E3A8A]" />
                            <span>Đang tải danh sách nhân sự...</span>
                        </div>
                    ) : filtered.length === 0 ? (
                        <div className="py-12 text-center text-xs text-slate-400">
                            Không còn nhân sự nào phù hợp để thêm vào nhóm.
                        </div>
                    ) : (
                        filtered.map((c) => {
                            const checked = selectedIds.includes(c.userId);
                            return (
                                <button
                                    key={c.userId}
                                    type="button"
                                    onClick={() => toggleSelect(c.userId)}
                                    className={`w-full text-left p-2.5 rounded-xl border transition-colors flex items-center gap-3 cursor-pointer ${
                                        checked
                                            ? 'bg-blue-50/70 border-blue-300'
                                            : 'bg-white border-slate-200/80 hover:bg-slate-50'
                                    }`}
                                >
                                    <div
                                        className={`size-5 rounded-md border flex items-center justify-center shrink-0 transition-colors ${
                                            checked
                                                ? 'bg-[#0F2557] border-[#0F2557] text-white'
                                                : 'bg-white border-slate-300'
                                        }`}
                                    >
                                        {checked && <Check size={12} />}
                                    </div>
                                    <div className="size-9 rounded-full bg-slate-100 text-[#0F2557] font-bold text-xs flex items-center justify-center shrink-0 overflow-hidden border border-slate-200">
                                        {c.avatarUrl ? (
                                            <img src={c.avatarUrl} alt={c.hoTen} className="size-full object-cover" />
                                        ) : (
                                            (c.hoTen || 'U').charAt(0).toUpperCase()
                                        )}
                                    </div>
                                    <div className="min-w-0 flex-1">
                                        <div className="flex items-center gap-1.5 flex-wrap">
                                            <span className="text-xs font-bold text-slate-900 truncate">{c.hoTen}</span>
                                            {c.maNhanVien && (
                                                <span className="text-[10.5px] text-slate-400 tabular-nums">({c.maNhanVien})</span>
                                            )}
                                        </div>
                                        <p className="text-[11px] text-slate-500 truncate">
                                            {c.role} {c.departmentName ? `• ${c.departmentName}` : ''}
                                        </p>
                                    </div>
                                </button>
                            );
                        })
                    )}
                </div>

                {/* Footer */}
                <div className="px-5 py-3.5 bg-slate-50 border-t border-slate-200 flex items-center justify-between gap-2 shrink-0">
                    <span className="text-xs font-semibold text-slate-600 tabular-nums">
                        Đã chọn: <strong className="text-[#0F2557]">{selectedIds.length}</strong> người
                    </span>
                    <div className="flex items-center gap-2">
                        <button
                            type="button"
                            disabled={submitting}
                            onClick={onClose}
                            className="px-3.5 py-2 rounded-xl border border-slate-300 bg-white hover:bg-slate-50 text-slate-700 text-xs font-bold cursor-pointer"
                        >
                            Hủy
                        </button>
                        <button
                            type="button"
                            disabled={submitting || selectedIds.length === 0}
                            onClick={handleSubmit}
                            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
                        >
                            <UserPlus size={13} />
                            <span>{submitting ? 'Đang thêm...' : `Thêm vào nhóm (${selectedIds.length})`}</span>
                        </button>
                    </div>
                </div>
            </motion.div>
        </div>,
        document.body
    );
}

/**
 * Modal Tạo Bình chọn (Poll) kiểu Zalo PC ngay trong nhóm chat.
 */
export function CreatePollModal({ isOpen, onClose, group, onCreated }) {
    const toast = useToast();
    const [question, setQuestion] = useState('');
    const [options, setOptions] = useState(['', '']);
    const [allowMultiple, setAllowMultiple] = useState(false);
    const [submitting, setSubmitting] = useState(false);

    useEffect(() => {
        if (!isOpen) return;
        setQuestion('');
        setOptions(['', '']);
        setAllowMultiple(false);
    }, [isOpen]);

    const addOption = () => {
        if (options.length >= 10) return;
        setOptions((prev) => [...prev, '']);
    };

    const removeOption = (idx) => {
        if (options.length <= 2) return;
        setOptions((prev) => prev.filter((_, i) => i !== idx));
    };

    const handleSubmit = async (e) => {
        e.preventDefault();
        const validOpts = options.map((o) => o.trim()).filter(Boolean);
        if (question.trim().length < 3) {
            toast?.show('Thiếu câu hỏi', 'Vui lòng nhập nội dung câu hỏi bình chọn (ít nhất 3 ký tự).', 'warning');
            return;
        }
        if (validOpts.length < 2) {
            toast?.show('Thiếu phương án', 'Vui lòng nhập tối thiểu 2 phương án bình chọn.', 'warning');
            return;
        }
        try {
            setSubmitting(true);
            await chatService.createPoll(group.id, {
                question: question.trim(),
                options: validOpts,
                allowMultiple,
            });
            toast?.show('Đã tạo bình chọn', 'Bình chọn mới đã được đăng vào nhóm thảo luận.', 'success');
            onCreated?.();
            onClose?.();
        } catch (err) {
            toast?.show('Không thể tạo bình chọn', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
        } finally {
            setSubmitting(false);
        }
    };

    if (!isOpen || !group || typeof document === 'undefined') return null;

    return createPortal(
        <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs overflow-y-auto"
        >
            <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={MODAL_TRANSITION}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-slate-200 overflow-hidden my-auto"
            >
                <div className="bg-[#0F2557] px-5 py-4 text-white flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2.5">
                        <div className="size-9 rounded-xl bg-white/10 border border-white/15 flex items-center justify-center">
                            <BarChart3 size={17} />
                        </div>
                        <div>
                            <h3 className="text-sm font-bold text-white">Tạo bình chọn mới</h3>
                            <p className="text-[11px] text-blue-100/80 truncate max-w-[260px]">{group.name}</p>
                        </div>
                    </div>
                    <button
                        type="button"
                        disabled={submitting}
                        onClick={onClose}
                        aria-label="Đóng"
                        className="p-1.5 rounded-lg text-blue-100/80 hover:text-white hover:bg-white/10 transition-colors cursor-pointer"
                    >
                        <X size={18} />
                    </button>
                </div>

                <form onSubmit={handleSubmit} className="p-5 space-y-4 text-xs">
                    <div>
                        <label className="block font-bold text-slate-800 mb-1.5">Câu hỏi bình chọn *</label>
                        <textarea
                            required
                            rows={2}
                            maxLength={500}
                            value={question}
                            onChange={(e) => setQuestion(e.target.value)}
                            placeholder="VD: Chốt khung giờ họp Review Sprint 2 chiều nay?"
                            className="w-full px-3 py-2 rounded-xl border border-slate-300 focus:border-[#1E3A8A] focus:ring-2 focus:ring-blue-500/15 outline-none"
                        />
                    </div>

                    <div className="space-y-2">
                        <div className="flex items-center justify-between">
                            <label className="font-bold text-slate-800">Các phương án lựa chọn *</label>
                            {options.length < 10 && (
                                <button
                                    type="button"
                                    onClick={addOption}
                                    className="inline-flex items-center gap-1 text-[#1E3A8A] hover:underline font-bold cursor-pointer"
                                >
                                    <Plus size={12} /> Thêm phương án
                                </button>
                            )}
                        </div>
                        <div className="space-y-2 max-h-52 overflow-y-auto pr-0.5">
                            {options.map((opt, idx) => (
                                <div key={idx} className="flex items-center gap-2">
                                    <input
                                        type="text"
                                        maxLength={255}
                                        value={opt}
                                        onChange={(e) =>
                                            setOptions((prev) => prev.map((v, i) => (i === idx ? e.target.value : v)))
                                        }
                                        placeholder={`Phương án ${idx + 1}...`}
                                        className="flex-1 px-3 py-2 rounded-xl border border-slate-300 focus:border-[#1E3A8A] outline-none"
                                    />
                                    {options.length > 2 && (
                                        <button
                                            type="button"
                                            onClick={() => removeOption(idx)}
                                            aria-label={`Xóa phương án ${idx + 1}`}
                                            className="p-2 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg cursor-pointer"
                                        >
                                            <Trash2 size={14} />
                                        </button>
                                    )}
                                </div>
                            ))}
                        </div>
                    </div>

                    <label className="flex items-center gap-2 p-2.5 rounded-xl bg-slate-50 border border-slate-200 cursor-pointer select-none">
                        <input
                            type="checkbox"
                            checked={allowMultiple}
                            onChange={(e) => setAllowMultiple(e.target.checked)}
                            className="size-4 rounded border-slate-300 text-[#0F2557]"
                        />
                        <span className="font-semibold text-slate-700">Cho phép chọn nhiều phương án cùng lúc</span>
                    </label>

                    <div className="flex justify-end gap-2 pt-2 border-t border-slate-100">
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
                            disabled={submitting}
                            className="px-4 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white font-bold cursor-pointer disabled:opacity-50"
                        >
                            {submitting ? 'Đang tạo...' : 'Đăng bình chọn'}
                        </button>
                    </div>
                </form>
            </motion.div>
        </div>,
        document.body
    );
}

/**
 * Lightbox xem ảnh phóng to khi bấm vào hình ảnh trong khung chat hoặc Kho ảnh.
 */
export function ImageLightboxModal({ image, onClose }) {
    if (!image || typeof document === 'undefined') return null;

    return createPortal(
        <div
            data-tech-modal="true"
            onClick={onClose}
            className="fixed inset-0 z-[10020] bg-slate-950/88 backdrop-blur-xs flex flex-col items-center justify-center p-4 sm:p-8"
        >
            <div
                onClick={(e) => e.stopPropagation()}
                className="w-full max-w-5xl flex items-center justify-between gap-3 text-white mb-3"
            >
                <div className="min-w-0">
                    <p className="text-sm font-bold truncate">{image.name || 'Hình ảnh đính kèm'}</p>
                    {image.senderName && (
                        <p className="text-xs text-slate-300">Gửi bởi {image.senderName}</p>
                    )}
                </div>
                <div className="flex items-center gap-2 shrink-0">
                    <a
                        href={image.url}
                        download={image.name || 'image'}
                        target="_blank"
                        rel="noreferrer"
                        className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-white/15 hover:bg-white/25 text-xs font-semibold text-white transition-colors"
                    >
                        <Download size={14} />
                        <span>Tải về</span>
                    </a>
                    <button
                        type="button"
                        onClick={onClose}
                        aria-label="Đóng xem ảnh"
                        className="p-2 rounded-xl bg-white/15 hover:bg-white/25 text-white transition-colors cursor-pointer"
                    >
                        <X size={18} />
                    </button>
                </div>
            </div>

            <motion.img
                initial={{ opacity: 0, scale: 0.96 }}
                animate={{ opacity: 1, scale: 1 }}
                transition={MODAL_TRANSITION}
                src={image.url}
                alt={image.name || 'Ảnh đính kèm'}
                onClick={(e) => e.stopPropagation()}
                className="max-h-[80dvh] max-w-full rounded-xl shadow-2xl object-contain bg-slate-900"
            />
        </div>,
        document.body
    );
}

/**
 * Hộp thoại xác nhận hành động nhạy cảm: Xóa thành viên, Rời nhóm, hoặc Giải tán nhóm.
 */
export function ConfirmChatActionModal({ actionState, busy = false, onClose, onConfirm }) {
    // actionState: { type: 'REMOVE_MEMBER' | 'LEAVE_GROUP' | 'DISBAND_GROUP', group, member? }
    const [ackChecked, setAckChecked] = useState(false);

    useEffect(() => {
        setAckChecked(false);
    }, [actionState]);

    if (!actionState || typeof document === 'undefined') return null;

    const isDisband = actionState.type === 'DISBAND_GROUP';
    const isLeave = actionState.type === 'LEAVE_GROUP';
    const isRemove = actionState.type === 'REMOVE_MEMBER';

    const title = isDisband
        ? 'Giải tán nhóm thảo luận dự án'
        : isLeave
          ? 'Rời khỏi nhóm thảo luận'
          : 'Xóa thành viên khỏi nhóm';

    const confirmText = isDisband
        ? 'Xác nhận giải tán nhóm'
        : isLeave
          ? 'Rời khỏi nhóm'
          : 'Xóa khỏi nhóm';

    const IconComp = isDisband ? ShieldAlert : isLeave ? LogOut : UserMinus;

    return createPortal(
        <div
            data-tech-modal="true"
            className="fixed inset-0 z-[10010] flex items-center justify-center p-4 bg-slate-900/65 backdrop-blur-xs overflow-y-auto"
        >
            <motion.div
                role="alertdialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={MODAL_TRANSITION}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-md border border-rose-200 overflow-hidden my-auto"
            >
                <div className="px-5 py-4 bg-rose-50 border-b border-rose-200 flex items-center justify-between gap-2">
                    <h3 className="text-sm font-bold text-rose-900 flex items-center gap-2">
                        <IconComp size={16} className="text-rose-600 shrink-0" />
                        <span>{title}</span>
                    </h3>
                    <button
                        type="button"
                        disabled={busy}
                        onClick={onClose}
                        aria-label="Đóng"
                        className="p-1.5 text-rose-400 hover:text-rose-700 hover:bg-rose-100 rounded-lg cursor-pointer"
                    >
                        <X size={17} />
                    </button>
                </div>

                <div className="p-5 space-y-4 text-xs">
                    {isRemove && (
                        <div className="space-y-2 text-slate-700 leading-relaxed text-pretty">
                            <p>
                                Bạn có chắc chắn muốn xóa <strong className="text-slate-900">{actionState.member?.hoTen}</strong> khỏi nhóm{' '}
                                <strong className="text-slate-900">{actionState.group?.name}</strong> không?
                            </p>
                            <div className="rounded-xl bg-amber-50 border border-amber-200 p-3 text-[11.5px] text-amber-950 flex items-start gap-2">
                                <AlertTriangle size={14} className="text-amber-600 shrink-0 mt-0.5" />
                                <span>
                                    Người này sẽ ngay lập tức không thể xem hay nhắn tin trong nhóm chat nữa. Thao tác này <strong>không xóa</strong> nhân sự khỏi đội ngũ dự án công nghệ hay ảnh hưởng Worklog/Task.
                                </span>
                            </div>
                        </div>
                    )}

                    {isLeave && (
                        <div className="space-y-2 text-slate-700 leading-relaxed text-pretty">
                            <p>
                                Bạn có chắc chắn muốn rời khỏi nhóm <strong className="text-slate-900">{actionState.group?.name}</strong> không?
                            </p>
                            <div className="rounded-xl bg-slate-50 border border-slate-200 p-3 text-[11.5px] text-slate-700">
                                Bạn sẽ không còn nhận tin nhắn từ nhóm này (chỉ Tech Lead / Trưởng phòng CN / Giám đốc CN mới có thể thêm bạn vào lại). Tư cách thành viên trên dự án công nghệ vẫn được giữ nguyên.
                            </div>
                        </div>
                    )}

                    {isDisband && (
                        <div className="space-y-3 text-slate-700 leading-relaxed text-pretty">
                            <p>
                                Bạn đang thực hiện giải tán vĩnh viễn nhóm <strong className="text-slate-900">{actionState.group?.name}</strong>.
                            </p>
                            <div className="rounded-xl bg-rose-50 border border-rose-200 p-3 text-[11.5px] text-rose-950 space-y-1">
                                <p className="font-bold text-rose-800">Cảnh báo không thể hoàn tác:</p>
                                <ul className="list-disc pl-4 space-y-0.5">
                                    <li>Toàn bộ tin nhắn, hình ảnh, tệp đính kèm, tin đã ghim và bình chọn trong nhóm sẽ bị xóa vĩnh viễn.</li>
                                    <li>Mọi thành viên (kể cả Giám đốc &amp; Trưởng phòng Công nghệ) sẽ nhận thông báo nhóm đã giải tán.</li>
                                    <li>Dữ liệu Dự án, Sprint, Task và Worklog hoàn toàn không bị ảnh hưởng — bạn vẫn có thể bấm &ldquo;Tạo nhóm&rdquo; mới trên thẻ dự án sau này.</li>
                                </ul>
                            </div>
                            <label className="flex items-start gap-2.5 p-3 rounded-xl bg-slate-50 border border-slate-200 cursor-pointer select-none">
                                <input
                                    type="checkbox"
                                    checked={ackChecked}
                                    onChange={(e) => setAckChecked(e.target.checked)}
                                    className="mt-0.5 size-4 rounded border-slate-300 text-rose-600 cursor-pointer"
                                />
                                <span className="text-[11.5px] font-semibold text-slate-800">
                                    Tôi hiểu thao tác này sẽ xóa toàn bộ lịch sử trò chuyện của nhóm và xác nhận giải tán.
                                </span>
                            </label>
                        </div>
                    )}

                    <div className="flex justify-end gap-2 pt-2 border-t border-slate-100">
                        <button
                            type="button"
                            disabled={busy}
                            onClick={onClose}
                            className="px-4 py-2 rounded-xl border border-slate-300 font-bold text-slate-700 hover:bg-slate-50 cursor-pointer"
                        >
                            Hủy
                        </button>
                        <button
                            type="button"
                            disabled={busy || (isDisband && !ackChecked)}
                            onClick={() => onConfirm?.(actionState)}
                            className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl bg-rose-600 hover:bg-rose-700 text-white font-bold cursor-pointer disabled:opacity-45 disabled:cursor-not-allowed"
                        >
                            <IconComp size={13} />
                            <span>{busy ? 'Đang xử lý...' : confirmText}</span>
                        </button>
                    </div>
                </div>
            </motion.div>
        </div>,
        document.body
    );
}
