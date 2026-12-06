import React, { useState } from 'react';
import {
    Users,
    FolderGit2,
    UserPlus,
    UserMinus,
    Pin,
    PinOff,
    Image as ImageIcon,
    FileText,
    Link2,
    ExternalLink,
    LogOut,
    Trash2,
    ChevronDown,
    ChevronRight,
    ShieldCheck,
    X,
    Download,
} from 'lucide-react';

function formatFileSize(bytes) {
    if (!bytes || bytes <= 0) return '';
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

/**
 * Bảng Thông tin nhóm bên phải chuẩn Zalo PC:
 * - Thông tin nhóm & chuyển nhanh tới trang Chi tiết Dự án
 * - Quản lý Thành viên (Thêm / Xóa theo phân quyền Tech Lead + Trưởng phòng CN + Giám đốc CN)
 * - Tin nhắn đã ghim
 * - Kho lưu trữ 3 tab: Ảnh / File / Link
 * - Hành động quản trị: Rời nhóm (mọi thành viên) & Giải tán nhóm (duy nhất Tech Lead dự án)
 */
export default function ChatRightSidebar({
    group,
    members = [],
    pinnedMessages = [],
    media = { images: [], files: [], links: [] },
    currentUserId,
    onClose,
    onOpenAddMembers,
    onRequestRemoveMember,
    onRequestLeaveGroup,
    onRequestDisbandGroup,
    onJumpToMessage,
    onOpenImage,
    onOpenProjectDetail,
    onTogglePinGroup,
}) {
    const [openSections, setOpenSections] = useState({
        members: true,
        pinned: true,
        media: true,
    });
    const [mediaTab, setMediaTab] = useState('images'); // 'images' | 'files' | 'links'

    if (!group) return null;

    const toggleSection = (key) => {
        setOpenSections((prev) => ({ ...prev, [key]: !prev[key] }));
    };

    const isProjectGroup = group.type === 'PROJECT';

    return (
        <aside className="w-80 shrink-0 border-l border-slate-200 bg-slate-50/70 flex flex-col min-h-0 h-full overflow-hidden">
            {/* Header */}
            <div className="h-16 px-4 bg-white border-b border-slate-200 flex items-center justify-between gap-2 shrink-0">
                <h3 className="text-sm font-bold text-slate-900">Thông tin hội thoại</h3>
                {onClose && (
                    <button
                        type="button"
                        onClick={onClose}
                        aria-label="Đóng bảng thông tin"
                        className="p-1.5 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-100 transition-colors cursor-pointer"
                    >
                        <X size={16} />
                    </button>
                )}
            </div>

            <div className="flex-1 overflow-y-auto custom-scrollbar divide-y divide-slate-200/80">
                {/* 1. Group Overview */}
                <div className="p-4 bg-white flex flex-col items-center text-center gap-2.5">
                    <div
                        className={`size-14 rounded-2xl flex items-center justify-center shadow-xs border ${
                            isProjectGroup
                                ? 'bg-[#0F2557] text-white border-blue-900/20'
                                : 'bg-blue-50 text-[#1E3A8A] border-blue-200'
                        }`}
                    >
                        {isProjectGroup ? <FolderGit2 size={24} /> : <Users size={24} />}
                    </div>
                    <div className="space-y-0.5 max-w-full">
                        <h4 className="text-sm font-bold text-slate-900 leading-snug break-words text-balance">
                            {group.name}
                        </h4>
                        <p className="text-xs text-slate-500">
                            {group.type === 'EXECUTIVE'
                                ? 'Nhóm Ban Giám Đốc'
                                : isProjectGroup
                                  ? `Nhóm Dự án • ${members.length} thành viên`
                                  : `Nhóm Phòng ban • ${members.length} thành viên`}
                        </p>
                    </div>

                    <div className="flex items-center justify-center gap-2 flex-wrap pt-1">
                        {onTogglePinGroup && (
                            <button
                                type="button"
                                onClick={() => onTogglePinGroup(group.id)}
                                title={
                                    group.isPinned
                                        ? 'Bỏ ghim nhóm trên danh sách của bạn'
                                        : 'Ghim nhóm lên đầu danh sách của bạn'
                                }
                                className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl border text-xs font-bold transition-colors cursor-pointer ${
                                    group.isPinned
                                        ? 'bg-[#0F2557] text-white border-[#0F2557] hover:bg-[#1E3A8A]'
                                        : 'bg-slate-100 hover:bg-blue-50 text-slate-700 hover:text-[#0F2557] border-slate-200 hover:border-blue-200'
                                }`}
                            >
                                {group.isPinned ? <PinOff size={13} /> : <Pin size={13} />}
                                <span>{group.isPinned ? 'Bỏ ghim nhóm' : 'Ghim nhóm'}</span>
                            </button>
                        )}
                        {group.canManageMembers && (
                            <button
                                type="button"
                                onClick={onOpenAddMembers}
                                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold transition-colors cursor-pointer"
                            >
                                <UserPlus size={13} />
                                <span>Thêm thành viên</span>
                            </button>
                        )}
                        {isProjectGroup && group.techProjectId && onOpenProjectDetail && (
                            <button
                                type="button"
                                onClick={() => onOpenProjectDetail(group.techProjectId)}
                                className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-100 hover:bg-slate-200 text-slate-700 text-xs font-semibold transition-colors cursor-pointer"
                            >
                                <ExternalLink size={12} />
                                <span>Xem dự án</span>
                            </button>
                        )}
                    </div>
                </div>

                {/* 2. Members Section */}
                <div className="bg-white">
                    <button
                        type="button"
                        onClick={() => toggleSection('members')}
                        className="w-full px-4 py-3 flex items-center justify-between text-xs font-bold text-slate-800 hover:bg-slate-50 transition-colors cursor-pointer"
                    >
                        <span className="flex items-center gap-2">
                            <Users size={14} className="text-[#1E3A8A]" />
                            <span className="tabular-nums">Thành viên nhóm ({members.length})</span>
                        </span>
                        {openSections.members ? <ChevronDown size={15} className="text-slate-400" /> : <ChevronRight size={15} className="text-slate-400" />}
                    </button>

                    {openSections.members && (
                        <div className="px-3 pb-3 space-y-1 max-h-64 overflow-y-auto custom-scrollbar">
                            {members.map((m) => {
                                const isMe = String(m.userId) === String(currentUserId);
                                return (
                                    <div
                                        key={m.userId}
                                        className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-xl hover:bg-slate-50 transition-colors group"
                                    >
                                        <div className="flex items-center gap-2.5 min-w-0 flex-1">
                                            <div
                                                className={`size-8 rounded-full flex items-center justify-center text-xs font-bold shrink-0 overflow-hidden border ${
                                                    m.isTechLead
                                                        ? 'bg-[#0F2557] text-white border-[#0F2557]'
                                                        : m.isSupervisor
                                                          ? 'bg-amber-50 text-amber-800 border-amber-300'
                                                          : 'bg-blue-50 text-[#1E3A8A] border-blue-200'
                                                }`}
                                            >
                                                {m.avatarUrl ? (
                                                    <img src={m.avatarUrl} alt={m.hoTen} className="size-full object-cover" />
                                                ) : (
                                                    (m.hoTen || 'U').charAt(0).toUpperCase()
                                                )}
                                            </div>
                                            <div className="min-w-0 flex-1">
                                                <div className="flex items-center gap-1">
                                                    <span className="text-xs font-semibold text-slate-900 truncate">
                                                        {m.hoTen}
                                                    </span>
                                                    {isMe && (
                                                        <span className="text-[10px] font-semibold text-slate-400 shrink-0">(Bạn)</span>
                                                    )}
                                                    {(m.isTechLead || m.isSupervisor) && (
                                                        <ShieldCheck
                                                            size={12}
                                                            className={m.isTechLead ? 'text-[#1E3A8A] shrink-0' : 'text-amber-600 shrink-0'}
                                                        />
                                                    )}
                                                </div>
                                                <p className="text-[11px] text-slate-500 truncate">{m.role}</p>
                                            </div>
                                        </div>

                                        {m.canBeRemoved && (
                                            <button
                                                type="button"
                                                onClick={() => onRequestRemoveMember?.(m)}
                                                title={`Xóa ${m.hoTen} khỏi nhóm`}
                                                aria-label={`Xóa ${m.hoTen} khỏi nhóm`}
                                                className="p-1.5 rounded-lg text-slate-400 hover:text-rose-600 hover:bg-rose-50 opacity-80 group-hover:opacity-100 transition-colors cursor-pointer shrink-0"
                                            >
                                                <UserMinus size={14} />
                                            </button>
                                        )}
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </div>

                {/* 3. Pinned Messages Section */}
                <div className="bg-white">
                    <button
                        type="button"
                        onClick={() => toggleSection('pinned')}
                        className="w-full px-4 py-3 flex items-center justify-between text-xs font-bold text-slate-800 hover:bg-slate-50 transition-colors cursor-pointer"
                    >
                        <span className="flex items-center gap-2">
                            <Pin size={14} className="text-amber-600" />
                            <span className="tabular-nums">Tin nhắn đã ghim ({pinnedMessages.length})</span>
                        </span>
                        {openSections.pinned ? <ChevronDown size={15} className="text-slate-400" /> : <ChevronRight size={15} className="text-slate-400" />}
                    </button>

                    {openSections.pinned && (
                        <div className="px-3 pb-3 space-y-1.5">
                            {pinnedMessages.length === 0 ? (
                                <p className="text-[11px] text-slate-400 px-1 py-1">
                                    Chưa có tin nhắn nào được ghim trong nhóm.
                                </p>
                            ) : (
                                pinnedMessages.map((pm) => (
                                    <button
                                        key={pm.id}
                                        type="button"
                                        onClick={() => onJumpToMessage?.(pm.id)}
                                        className="w-full text-left p-2.5 rounded-xl bg-amber-50/70 hover:bg-amber-100/70 border border-amber-200/80 transition-colors cursor-pointer space-y-0.5"
                                    >
                                        <p className="text-[11px] font-bold text-amber-900 truncate">
                                            {pm.senderName}
                                        </p>
                                        <p className="text-xs text-slate-700 line-clamp-2">{pm.content}</p>
                                    </button>
                                ))
                            )}
                        </div>
                    )}
                </div>

                {/* 4. Media / File / Link Vault (Zalo PC style) */}
                <div className="bg-white">
                    <button
                        type="button"
                        onClick={() => toggleSection('media')}
                        className="w-full px-4 py-3 flex items-center justify-between text-xs font-bold text-slate-800 hover:bg-slate-50 transition-colors cursor-pointer"
                    >
                        <span className="flex items-center gap-2">
                            <ImageIcon size={14} className="text-[#1E3A8A]" />
                            <span>Kho lưu trữ Ảnh / File / Link</span>
                        </span>
                        {openSections.media ? <ChevronDown size={15} className="text-slate-400" /> : <ChevronRight size={15} className="text-slate-400" />}
                    </button>

                    {openSections.media && (
                        <div className="px-3 pb-3 space-y-2.5">
                            <div className="grid grid-cols-3 gap-1 p-1 rounded-xl bg-slate-100 text-[11px] font-bold">
                                <button
                                    type="button"
                                    onClick={() => setMediaTab('images')}
                                    className={`py-1.5 rounded-lg transition-colors cursor-pointer tabular-nums ${
                                        mediaTab === 'images' ? 'bg-white text-[#0F2557] shadow-2xs' : 'text-slate-500 hover:text-slate-800'
                                    }`}
                                >
                                    Ảnh ({media.images?.length || 0})
                                </button>
                                <button
                                    type="button"
                                    onClick={() => setMediaTab('files')}
                                    className={`py-1.5 rounded-lg transition-colors cursor-pointer tabular-nums ${
                                        mediaTab === 'files' ? 'bg-white text-[#0F2557] shadow-2xs' : 'text-slate-500 hover:text-slate-800'
                                    }`}
                                >
                                    File ({media.files?.length || 0})
                                </button>
                                <button
                                    type="button"
                                    onClick={() => setMediaTab('links')}
                                    className={`py-1.5 rounded-lg transition-colors cursor-pointer tabular-nums ${
                                        mediaTab === 'links' ? 'bg-white text-[#0F2557] shadow-2xs' : 'text-slate-500 hover:text-slate-800'
                                    }`}
                                >
                                    Link ({media.links?.length || 0})
                                </button>
                            </div>

                            {mediaTab === 'images' && (
                                (media.images || []).length === 0 ? (
                                    <p className="text-[11px] text-slate-400 text-center py-4">Chưa có hình ảnh nào được gửi.</p>
                                ) : (
                                    <div className="grid grid-cols-3 gap-1.5 max-h-52 overflow-y-auto custom-scrollbar">
                                        {media.images.slice(0, 18).map((img) => (
                                            <button
                                                key={`${img.messageId}-${img.url}`}
                                                type="button"
                                                onClick={() => onOpenImage?.(img)}
                                                className="aspect-square rounded-lg overflow-hidden border border-slate-200 bg-slate-100 hover:opacity-90 transition-opacity cursor-pointer"
                                                title={img.name}
                                            >
                                                <img src={img.url} alt={img.name} className="size-full object-cover" />
                                            </button>
                                        ))}
                                    </div>
                                )
                            )}

                            {mediaTab === 'files' && (
                                (media.files || []).length === 0 ? (
                                    <p className="text-[11px] text-slate-400 text-center py-4">Chưa có tệp tài liệu nào được gửi.</p>
                                ) : (
                                    <div className="space-y-1.5 max-h-52 overflow-y-auto custom-scrollbar">
                                        {media.files.slice(0, 15).map((f) => (
                                            <a
                                                key={`${f.messageId}-${f.url}`}
                                                href={f.url}
                                                target="_blank"
                                                rel="noreferrer"
                                                download={f.name}
                                                className="flex items-center gap-2.5 p-2 rounded-xl border border-slate-200 hover:border-blue-300 hover:bg-blue-50/40 transition-colors"
                                            >
                                                <div className="size-8 rounded-lg bg-blue-50 text-[#1E3A8A] flex items-center justify-center shrink-0">
                                                    <FileText size={15} />
                                                </div>
                                                <div className="min-w-0 flex-1">
                                                    <p className="text-xs font-semibold text-slate-800 truncate">{f.name}</p>
                                                    <p className="text-[10.5px] text-slate-400 tabular-nums truncate">
                                                        {formatFileSize(f.size)} {f.senderName ? `• ${f.senderName}` : ''}
                                                    </p>
                                                </div>
                                                <Download size={13} className="text-slate-400 shrink-0" />
                                            </a>
                                        ))}
                                    </div>
                                )
                            )}

                            {mediaTab === 'links' && (
                                (media.links || []).length === 0 ? (
                                    <p className="text-[11px] text-slate-400 text-center py-4">Chưa có đường link nào được chia sẻ.</p>
                                ) : (
                                    <div className="space-y-1.5 max-h-52 overflow-y-auto custom-scrollbar">
                                        {media.links.slice(0, 15).map((lk, idx) => (
                                            <a
                                                key={`${lk.messageId}-${idx}`}
                                                href={lk.url}
                                                target="_blank"
                                                rel="noreferrer"
                                                className="flex items-start gap-2 p-2 rounded-xl border border-slate-200 hover:border-blue-300 hover:bg-blue-50/40 transition-colors"
                                            >
                                                <Link2 size={14} className="text-[#1E3A8A] shrink-0 mt-0.5" />
                                                <div className="min-w-0 flex-1">
                                                    <p className="text-xs font-medium text-blue-700 truncate">{lk.url}</p>
                                                    <p className="text-[10.5px] text-slate-400 truncate">{lk.senderName}</p>
                                                </div>
                                            </a>
                                        ))}
                                    </div>
                                )
                            )}
                        </div>
                    )}
                </div>

                {/* 5. Governance Actions: Rời nhóm (mọi thành viên) & Giải tán nhóm (chỉ Tech Lead) */}
                {isProjectGroup && (group.canLeave || group.canDisband) && (
                    <div className="p-4 bg-white space-y-2">
                        <p className="text-[11px] font-bold text-slate-400 uppercase">Quản trị nhóm</p>
                        {group.canLeave && (
                            <button
                                type="button"
                                onClick={() => onRequestLeaveGroup?.()}
                                className="w-full px-3.5 py-2.5 rounded-xl border border-slate-200 bg-white hover:bg-rose-50 hover:border-rose-200 text-rose-700 text-xs font-bold flex items-center justify-center gap-2 transition-colors cursor-pointer"
                            >
                                <LogOut size={14} />
                                <span>Rời khỏi nhóm</span>
                            </button>
                        )}
                        {group.canDisband && (
                            <button
                                type="button"
                                onClick={() => onRequestDisbandGroup?.()}
                                className="w-full px-3.5 py-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-bold flex items-center justify-center gap-2 transition-colors cursor-pointer shadow-2xs"
                            >
                                <Trash2 size={14} />
                                <span>Giải tán nhóm</span>
                            </button>
                        )}
                    </div>
                )}
            </div>
        </aside>
    );
}
