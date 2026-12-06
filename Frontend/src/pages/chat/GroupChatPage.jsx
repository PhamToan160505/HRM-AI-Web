import React, { useState, useEffect, useCallback, useMemo } from 'react';
import { useSearchParams } from 'react-router-dom';
import { MotionConfig } from 'framer-motion';
import { Users, MessageSquare, FolderGit2, ShieldCheck, Search, Pin, PinOff } from 'lucide-react';
import { chatService } from '../../services/chat.service';
import { useToast } from '../../components/common/Toast';
import ChatWindow from '../../components/chat/ChatWindow';

function sortGroupsList(list) {
    return [...(list || [])].sort((a, b) => {
        const pa = Boolean(a.isPinned);
        const pb = Boolean(b.isPinned);
        if (pa !== pb) return pa ? -1 : 1;
        if (pa) {
            const pinA = a.pinnedAt ? String(a.pinnedAt) : '';
            const pinB = b.pinnedAt ? String(b.pinnedAt) : '';
            const pinCmp = pinB.localeCompare(pinA);
            if (pinCmp !== 0) return pinCmp;
        }
        const ta = a.latestMessageAt ? String(a.latestMessageAt) : '';
        const tb = b.latestMessageAt ? String(b.latestMessageAt) : '';
        return tb.localeCompare(ta);
    });
}

function formatRelativeTime(dateStr) {
    if (!dateStr) return '';
    const d = new Date(dateStr);
    if (Number.isNaN(d.getTime())) return '';
    const now = new Date();
    const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const target = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    const diffDays = Math.round((today - target) / 86400000);
    if (diffDays === 0) {
        return d.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
    }
    if (diffDays === 1) return 'Hôm qua';
    return d.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit' });
}

export default function GroupChatPage() {
    const [searchParams, setSearchParams] = useSearchParams();
    const toast = useToast();
    const requestedGroupId = searchParams.get('groupId');
    const [groups, setGroups] = useState([]);
    const [activeGroupId, setActiveGroupId] = useState(null);
    const [loading, setLoading] = useState(true);
    const [pinningGroupId, setPinningGroupId] = useState(null);
    const [searchKeyword, setSearchKeyword] = useState('');
    const [filterType, setFilterType] = useState('ALL'); // 'ALL' | 'UNREAD' | 'PROJECT'
    const [mobileShowChat, setMobileShowChat] = useState(false);

    const fetchGroups = useCallback(async () => {
        try {
            const res = await chatService.getMyGroups();
            if (res.success) {
                const list = sortGroupsList(res.data || []);
                setGroups(list);
                setActiveGroupId((prev) => {
                    if (requestedGroupId) {
                        const target = list.find((g) => String(g.id) === String(requestedGroupId));
                        if (target) return target.id;
                    }
                    if (prev && list.some((g) => g.id === prev)) return prev;
                    return list.length > 0 ? list[0].id : null;
                });
            }
        } catch (error) {
            console.error('Error fetching chat groups', error);
        } finally {
            setLoading(false);
        }
    }, [requestedGroupId]);

    const handleTogglePinGroup = useCallback(
        async (groupId) => {
            if (!groupId || pinningGroupId === groupId) return;
            const target = groups.find((g) => g.id === groupId);
            if (!target) return;

            const nextPinned = !target.isPinned;
            const optimisticPinnedAt = nextPinned ? new Date().toISOString() : null;
            const snapshot = groups;

            setPinningGroupId(groupId);
            setGroups((prev) =>
                sortGroupsList(
                    prev.map((g) =>
                        g.id === groupId ? { ...g, isPinned: nextPinned, pinnedAt: optimisticPinnedAt } : g
                    )
                )
            );

            try {
                const res = await chatService.togglePinGroup(groupId);
                if (res?.success && res?.data) {
                    const serverPinned = Boolean(res.data.isPinned);
                    const serverPinnedAt = res.data.pinnedAt || null;
                    setGroups((prev) =>
                        sortGroupsList(
                            prev.map((g) =>
                                g.id === groupId
                                    ? { ...g, isPinned: serverPinned, pinnedAt: serverPinnedAt }
                                    : g
                            )
                        )
                    );
                    toast.success(
                        serverPinned
                            ? 'Đã ghim nhóm lên đầu danh sách (chỉ áp dụng cho bạn)'
                            : 'Đã bỏ ghim nhóm'
                    );
                }
            } catch (error) {
                setGroups(snapshot);
                toast.error(error?.response?.data?.message || 'Không thể cập nhật trạng thái ghim nhóm');
            } finally {
                setPinningGroupId(null);
            }
        },
        [groups, pinningGroupId, toast]
    );

    useEffect(() => {
        fetchGroups();

        const handleNotif = (e) => {
            const t = String(e?.detail?.loai || '').toUpperCase();
            if (t.startsWith('TECH_PROJECT_CHAT_')) {
                fetchGroups();
            }
        };

        window.addEventListener('chatRead', fetchGroups);
        window.addEventListener('hrm:tech-sync', fetchGroups);
        window.addEventListener('hrm:notification', handleNotif);
        return () => {
            window.removeEventListener('chatRead', fetchGroups);
            window.removeEventListener('hrm:tech-sync', fetchGroups);
            window.removeEventListener('hrm:notification', handleNotif);
        };
    }, [fetchGroups]);

    useEffect(() => {
        if (!requestedGroupId || groups.length === 0) return;
        const target = groups.find((g) => String(g.id) === String(requestedGroupId));
        if (target) {
            setActiveGroupId(target.id);
            setMobileShowChat(true);
            const next = new URLSearchParams(searchParams);
            next.delete('groupId');
            setSearchParams(next, { replace: true });
        }
    }, [requestedGroupId, groups, searchParams, setSearchParams]);

    const handleGroupExited = useCallback(
        async (exitedGroupId) => {
            setGroups((prev) => {
                const remaining = prev.filter((g) => g.id !== exitedGroupId);
                setActiveGroupId((cur) => (cur === exitedGroupId ? (remaining[0]?.id ?? null) : cur));
                return remaining;
            });
            setMobileShowChat(false);
            window.dispatchEvent(new Event('chatRead'));
            await fetchGroups();
        },
        [fetchGroups]
    );

    const filteredGroups = useMemo(() => {
        const q = searchKeyword.trim().toLowerCase();
        return sortGroupsList(
            groups.filter((g) => {
                const unreadCount = Number(g.unreadCount || 0);
                if (filterType === 'UNREAD' && unreadCount <= 0) return false;
                if (filterType === 'PROJECT' && g.type !== 'PROJECT') return false;
                if (!q) return true;
                return (
                    String(g.name || '').toLowerCase().includes(q) ||
                    String(g.latestMessageContent || '').toLowerCase().includes(q)
                );
            })
        );
    }, [groups, searchKeyword, filterType]);

    const pinnedFilteredCount = useMemo(
        () => filteredGroups.filter((g) => Boolean(g.isPinned)).length,
        [filteredGroups]
    );
    const hasBothPinnedAndUnpinned =
        pinnedFilteredCount > 0 && pinnedFilteredCount < filteredGroups.length;

    const totalUnreadGroups = useMemo(
        () => groups.filter((g) => Number(g.unreadCount || 0) > 0).length,
        [groups]
    );
    const projectGroupsCount = useMemo(
        () => groups.filter((g) => g.type === 'PROJECT').length,
        [groups]
    );

    const activeGroup = groups.find((g) => g.id === activeGroupId) || null;

    if (loading) {
        return (
            <div className="flex h-[calc(100dvh-100px)] bg-white rounded-2xl border border-slate-200 overflow-hidden">
                <div className="w-80 border-r border-slate-200 p-4 space-y-3 bg-slate-50/70">
                    <div className="h-9 rounded-xl bg-slate-200 animate-pulse" />
                    {[1, 2, 3].map((i) => (
                        <div key={i} className="h-16 rounded-xl bg-slate-200/70 animate-pulse" />
                    ))}
                </div>
                <div className="flex-1 bg-slate-100/60 p-6 space-y-4">
                    <div className="h-12 w-72 rounded-xl bg-slate-200/70 animate-pulse" />
                    <div className="h-24 w-96 rounded-2xl bg-slate-200/60 animate-pulse" />
                </div>
            </div>
        );
    }

    return (
        <MotionConfig reducedMotion="user">
            <div className="flex h-[calc(100dvh-100px)] bg-white rounded-2xl border border-slate-200 overflow-hidden">
                {/* Left Pane: Zalo PC Conversation List */}
                <aside
                    className={`${
                        mobileShowChat ? 'hidden md:flex' : 'flex'
                    } w-full md:w-80 shrink-0 border-r border-slate-200 bg-slate-50/60 flex-col min-h-0`}
                >
                    <div className="p-4 border-b border-slate-200 bg-white space-y-3 shrink-0">
                        <div className="flex items-center justify-between gap-2">
                            <h1 className="text-base font-bold text-slate-900 flex items-center gap-2">
                                <MessageSquare size={18} className="text-[#0F2557]" />
                                <span>Thảo luận</span>
                            </h1>
                            <span className="text-[11px] font-bold text-slate-500 tabular-nums">
                                {groups.length} nhóm
                            </span>
                        </div>

                        {/* Search input */}
                        <div className="relative">
                            <Search size={14} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
                            <input
                                type="text"
                                value={searchKeyword}
                                onChange={(e) => setSearchKeyword(e.target.value)}
                                placeholder="Tìm kiếm nhóm thảo luận..."
                                className="w-full pl-9 pr-3 py-2 text-xs rounded-xl border border-slate-200 bg-slate-50 focus:bg-white focus:border-[#1E3A8A] focus:ring-2 focus:ring-blue-500/15 outline-none transition-colors"
                            />
                        </div>

                        {/* Filter tabs */}
                        <div className="grid grid-cols-3 gap-1 p-1 rounded-xl bg-slate-100 text-[11px] font-bold">
                            <button
                                type="button"
                                onClick={() => setFilterType('ALL')}
                                className={`py-1.5 rounded-lg transition-colors cursor-pointer ${
                                    filterType === 'ALL'
                                        ? 'bg-white text-[#0F2557] shadow-2xs'
                                        : 'text-slate-500 hover:text-slate-800'
                                }`}
                            >
                                Tất cả
                            </button>
                            <button
                                type="button"
                                onClick={() => setFilterType('UNREAD')}
                                className={`py-1.5 rounded-lg transition-colors cursor-pointer tabular-nums ${
                                    filterType === 'UNREAD'
                                        ? 'bg-white text-[#0F2557] shadow-2xs'
                                        : 'text-slate-500 hover:text-slate-800'
                                }`}
                            >
                                Chưa đọc{totalUnreadGroups > 0 ? ` (${totalUnreadGroups})` : ''}
                            </button>
                            <button
                                type="button"
                                onClick={() => setFilterType('PROJECT')}
                                className={`py-1.5 rounded-lg transition-colors cursor-pointer tabular-nums ${
                                    filterType === 'PROJECT'
                                        ? 'bg-white text-[#0F2557] shadow-2xs'
                                        : 'text-slate-500 hover:text-slate-800'
                                }`}
                            >
                                Dự án ({projectGroupsCount})
                            </button>
                        </div>
                    </div>

                    {/* Group list */}
                    <div className="flex-1 overflow-y-auto custom-scrollbar p-2 space-y-1">
                        {filteredGroups.map((group, idx) => {
                            const unreadCount = Number(group.unreadCount || 0);
                            const isUnread =
                                unreadCount > 0 ||
                                (group.latestMessageId > 0 &&
                                    (group.lastReadMessageId == null || group.lastReadMessageId < group.latestMessageId));
                            const isSelected = activeGroupId === group.id;
                            const isPinned = Boolean(group.isPinned);
                            const showPinnedHeader = hasBothPinnedAndUnpinned && idx === 0 && isPinned;
                            const showOthersHeader =
                                hasBothPinnedAndUnpinned && idx === pinnedFilteredCount && !isPinned;

                            const previewLine = group.latestMessageContent
                                ? group.latestMessageSenderName
                                    ? `${group.latestMessageSenderName}: ${group.latestMessageContent}`
                                    : group.latestMessageContent
                                : group.type === 'EXECUTIVE'
                                  ? 'Nhóm Ban Giám Đốc'
                                  : group.type === 'PROJECT'
                                    ? `Nhóm Dự án • ${group.memberCount || 0} thành viên`
                                    : `Nhóm Phòng ban • ${group.memberCount || 0} thành viên`;

                            return (
                                <React.Fragment key={group.id}>
                                    {showPinnedHeader && (
                                        <div className="px-2.5 pt-1 pb-0.5 flex items-center gap-1.5 text-[10.5px] font-bold uppercase tracking-wide text-[#1E3A8A]/80">
                                            <Pin size={11} className="shrink-0" />
                                            <span className="tabular-nums">Đã ghim ({pinnedFilteredCount})</span>
                                        </div>
                                    )}
                                    {showOthersHeader && (
                                        <div className="px-2.5 pt-2.5 pb-0.5 mt-1 border-t border-slate-200/80 text-[10.5px] font-bold uppercase tracking-wide text-slate-400">
                                            Hội thoại khác
                                        </div>
                                    )}

                                    <div className="relative group/item">
                                        <button
                                            type="button"
                                            onClick={() => {
                                                setActiveGroupId(group.id);
                                                setMobileShowChat(true);
                                                setGroups((prev) =>
                                                    prev.map((g) =>
                                                        g.id === group.id
                                                            ? {
                                                                  ...g,
                                                                  unreadCount: 0,
                                                                  lastReadMessageId: Math.max(
                                                                      g.lastReadMessageId || 0,
                                                                      g.latestMessageId || 0
                                                                  ),
                                                              }
                                                            : g
                                                    )
                                                );
                                            }}
                                            className={`w-full text-left p-2.5 rounded-xl border transition-colors flex items-center gap-3 cursor-pointer ${
                                                isSelected
                                                    ? 'bg-blue-50/90 border-blue-200'
                                                    : isPinned
                                                      ? 'bg-white/90 border-blue-100/90 hover:bg-white hover:border-blue-200/80'
                                                      : 'bg-transparent border-transparent hover:bg-white hover:border-slate-200/80'
                                            }`}
                                        >
                                            <div
                                                className={`size-11 rounded-xl flex items-center justify-center shrink-0 border relative ${
                                                    group.type === 'PROJECT'
                                                        ? 'bg-[#0F2557] text-white border-[#0F2557]'
                                                        : group.type === 'EXECUTIVE'
                                                          ? 'bg-indigo-50 text-indigo-700 border-indigo-200'
                                                          : 'bg-blue-50 text-[#1E3A8A] border-blue-200'
                                                }`}
                                            >
                                                {group.type === 'PROJECT' ? (
                                                    <FolderGit2 size={18} />
                                                ) : group.type === 'EXECUTIVE' ? (
                                                    <ShieldCheck size={18} />
                                                ) : (
                                                    <Users size={18} />
                                                )}
                                                {isPinned && (
                                                    <span
                                                        title="Nhóm đã ghim"
                                                        className="absolute -top-1 -right-1 size-4.5 rounded-full bg-[#1E3A8A] text-white ring-2 ring-white flex items-center justify-center"
                                                    >
                                                        <Pin size={9} />
                                                    </span>
                                                )}
                                            </div>

                                            <div className="flex-1 min-w-0 space-y-0.5">
                                                <div className="flex items-center justify-between gap-2">
                                                    <h3
                                                        className={`text-[13px] truncate ${
                                                            isSelected
                                                                ? 'font-bold text-[#0F2557]'
                                                                : isUnread
                                                                  ? 'font-bold text-slate-900'
                                                                  : 'font-semibold text-slate-800'
                                                        }`}
                                                    >
                                                        {group.name}
                                                    </h3>
                                                    {group.latestMessageAt && (
                                                        <span className="text-[10.5px] text-slate-400 tabular-nums shrink-0 group-hover/item:opacity-0 transition-opacity">
                                                            {formatRelativeTime(group.latestMessageAt)}
                                                        </span>
                                                    )}
                                                </div>

                                                <div className="flex items-center justify-between gap-2">
                                                    <p
                                                        className={`text-xs truncate ${
                                                            isUnread ? 'text-slate-800 font-semibold' : 'text-slate-500'
                                                        }`}
                                                    >
                                                        {previewLine}
                                                    </p>
                                                    {unreadCount > 0 && !isSelected && (
                                                        <span className="px-1.5 min-w-5 h-4.5 rounded-full bg-rose-600 text-white text-[10px] font-bold flex items-center justify-center tabular-nums shrink-0">
                                                            {unreadCount > 9 ? '9+' : unreadCount}
                                                        </span>
                                                    )}
                                                </div>
                                            </div>
                                        </button>

                                        {/* Quick Pin / Unpin button (personal only) */}
                                        <button
                                            type="button"
                                            disabled={pinningGroupId === group.id}
                                            onClick={(e) => {
                                                e.stopPropagation();
                                                handleTogglePinGroup(group.id);
                                            }}
                                            title={
                                                isPinned
                                                    ? 'Bỏ ghim nhóm (chỉ trên trang của bạn)'
                                                    : 'Ghim nhóm lên đầu (chỉ trên trang của bạn)'
                                            }
                                            aria-label={isPinned ? `Bỏ ghim nhóm ${group.name}` : `Ghim nhóm ${group.name}`}
                                            className={`absolute top-2 right-2 size-7 rounded-lg border flex items-center justify-center transition-all cursor-pointer disabled:opacity-50 ${
                                                isPinned
                                                    ? 'opacity-0 group-hover/item:opacity-100 focus-visible:opacity-100 bg-blue-50 text-[#0F2557] border-blue-200 hover:bg-blue-100 shadow-2xs'
                                                    : 'opacity-0 group-hover/item:opacity-100 focus-visible:opacity-100 bg-white/95 text-slate-500 border-slate-200 hover:text-[#0F2557] hover:border-blue-200 hover:bg-blue-50 shadow-2xs'
                                            }`}
                                        >
                                            {isPinned ? <PinOff size={13} /> : <Pin size={13} />}
                                        </button>
                                    </div>
                                </React.Fragment>
                            );
                        })}

                        {filteredGroups.length === 0 && (
                            <div className="p-6 text-center text-slate-400 text-xs">
                                {groups.length === 0
                                    ? 'Bạn chưa tham gia nhóm thảo luận nào.'
                                    : 'Không tìm thấy nhóm thảo luận phù hợp.'}
                            </div>
                        )}
                    </div>
                </aside>

                {/* Center + Right Panes */}
                <div
                    className={`${
                        mobileShowChat ? 'flex' : 'hidden md:flex'
                    } flex-1 flex-col min-w-0 min-h-0 bg-slate-50/50 relative`}
                >
                    {activeGroup ? (
                        <ChatWindow
                            group={activeGroup}
                            onBackMobile={() => setMobileShowChat(false)}
                            onGroupListRefresh={fetchGroups}
                            onGroupExited={handleGroupExited}
                            onTogglePinGroup={handleTogglePinGroup}
                        />
                    ) : (
                        <div className="flex-1 flex flex-col items-center justify-center text-slate-400 p-8 text-center space-y-2">
                            <MessageSquare size={48} className="opacity-25" />
                            <p className="text-sm font-semibold text-slate-500">Chọn một nhóm để bắt đầu thảo luận</p>
                        </div>
                    )}
                </div>
            </div>
        </MotionConfig>
    );
}
