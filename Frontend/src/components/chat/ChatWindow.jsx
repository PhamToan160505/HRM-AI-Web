import React, { useState, useEffect, useRef, useCallback, useMemo } from 'react';
import { useNavigate } from 'react-router-dom';
import {
    Send,
    Bot,
    Users,
    FolderGit2,
    X,
    MoreVertical,
    Trash2,
    EyeOff,
    ArrowDown,
    Reply,
    Pin,
    PinOff,
    Smile,
    SmilePlus,
    Image as ImageIcon,
    Paperclip,
    BarChart3,
    Search,
    PanelRight,
    UserPlus,
    FileText,
    Download,
    Check,
    ChevronUp,
    ChevronDown,
    ArrowLeft,
    Loader2,
    Lock,
} from 'lucide-react';
import { Client } from '@stomp/stompjs';
import SockJS from 'sockjs-client';
import ReactMarkdown from 'react-markdown';
import { chatService } from '../../services/chat.service';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../common/Toast';
import ChatRightSidebar from './ChatRightSidebar';
import {
    AddChatMembersModal,
    CreatePollModal,
    ImageLightboxModal,
    ConfirmChatActionModal,
} from './ChatGroupModals';

const QUICK_REACTIONS = ['👍', '❤️', '😂', '😮', '😢', '😠'];

const EMOJI_GRID = [
    '👍', '👏', '🎉', '🔥', '✅', '❤️', '😊', '😂',
    '🤝', '🙌', '👌', '💪', '🚀', '💡', '⚡', '📌',
    '😅', '🤔', '😮', '😢', '🙏', '👀', '💯', '⭐',
];

function formatFileSize(bytes) {
    if (!bytes || bytes <= 0) return '';
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function formatDayLabel(dateStr) {
    if (!dateStr) return '';
    const d = new Date(dateStr);
    if (Number.isNaN(d.getTime())) return '';
    const now = new Date();
    const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const target = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    const diffDays = Math.round((today - target) / 86400000);
    if (diffDays === 0) return 'Hôm nay';
    if (diffDays === 1) return 'Hôm qua';
    return d.toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
}

function formatShortTime(dateStr) {
    if (!dateStr) return '';
    const d = new Date(dateStr);
    if (Number.isNaN(d.getTime())) return '';
    return d.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
}

function isSameDay(a, b) {
    if (!a || !b) return false;
    const da = new Date(a);
    const db = new Date(b);
    return (
        da.getFullYear() === db.getFullYear() &&
        da.getMonth() === db.getMonth() &&
        da.getDate() === db.getDate()
    );
}

function isWithinMinutes(a, b, mins = 3) {
    if (!a || !b) return false;
    return Math.abs(new Date(b).getTime() - new Date(a).getTime()) <= mins * 60 * 1000;
}

function hydrateReactionsForViewer(reactions, viewerId) {
    return (reactions || []).map((r) => ({
        ...r,
        reactedByMe: Array.isArray(r.userIds) && r.userIds.some((id) => String(id) === String(viewerId)),
    }));
}

function hydratePollForViewer(poll, viewerId) {
    if (!poll) return null;
    return {
        ...poll,
        options: (poll.options || []).map((opt) => ({
            ...opt,
            votedByMe: Array.isArray(opt.voterIds) && opt.voterIds.some((id) => String(id) === String(viewerId)),
        })),
    };
}

export default function ChatWindow({ group, onBackMobile, onGroupListRefresh, onGroupExited, onTogglePinGroup }) {
    const { user, token } = useAuth();
    const toast = useToast();
    const navigate = useNavigate();
    const currentUserId = user?.userId ?? user?.id;

    // Messages & workspace state
    const [messages, setMessages] = useState([]);
    const [members, setMembers] = useState([]);
    const [pinnedMessages, setPinnedMessages] = useState([]);
    const [media, setMedia] = useState({ images: [], files: [], links: [] });
    const [loading, setLoading] = useState(false);

    // UI panels & popovers
    const [showRightPanel, setShowRightPanel] = useState(false);
    const [showPinnedList, setShowPinnedList] = useState(false);
    const [showSearchBar, setShowSearchBar] = useState(false);
    const [searchQuery, setSearchQuery] = useState('');
    const [searchResults, setSearchResults] = useState([]);
    const [searchIdx, setSearchIdx] = useState(0);
    const [searching, setSearching] = useState(false);
    const [highlightedMsgId, setHighlightedMsgId] = useState(null);

    // Composer & interactive states
    const [inputValue, setInputValue] = useState('');
    const [replyTarget, setReplyTarget] = useState(null);
    const [pendingAttachment, setPendingAttachment] = useState(null);
    const [uploadingFile, setUploadingFile] = useState(false);
    const [showEmojiPicker, setShowEmojiPicker] = useState(false);
    const [reactionPickerMsgId, setReactionPickerMsgId] = useState(null);
    const [activeMenuId, setActiveMenuId] = useState(null);
    const [showMentionOptions, setShowMentionOptions] = useState(false);
    const [mentionFilter, setMentionFilter] = useState('');
    const [selectedMentionIdx, setSelectedMentionIdx] = useState(0);
    const [selectedTags, setSelectedTags] = useState([]);
    const [unreadTargetId, setUnreadTargetId] = useState(null);
    const [showScrollBottom, setShowScrollBottom] = useState(false);
    const [typingUsers, setTypingUsers] = useState({}); // { [userId]: userName }
    const [aiThinkingLabel, setAiThinkingLabel] = useState(null);
    const aiThinkingTimerRef = useRef(null);

    // Modals
    const [isAddMembersOpen, setIsAddMembersOpen] = useState(false);
    const [isCreatePollOpen, setIsCreatePollOpen] = useState(false);
    const [lightboxImage, setLightboxImage] = useState(null);
    const [confirmAction, setConfirmAction] = useState(null);
    const [confirmBusy, setConfirmBusy] = useState(false);

    const messagesEndRef = useRef(null);
    const scrollContainerRef = useRef(null);
    const clientRef = useRef(null);
    const highlightRef = useRef(null);
    const inputRef = useRef(null);
    const imageInputRef = useRef(null);
    const fileInputRef = useRef(null);
    const typingTimerRef = useRef(null);
    const lastTypingSentRef = useRef(0);
    const typingTimeoutsRef = useRef({});
    const toastRef = useRef(toast);
    toastRef.current = toast;

    const scrollToBottom = useCallback((smooth = true) => {
        messagesEndRef.current?.scrollIntoView({ behavior: smooth ? 'smooth' : 'auto' });
    }, []);

    const jumpToMessage = useCallback((messageId) => {
        if (!messageId) return;
        const el = document.getElementById(`message-${messageId}`);
        if (el) {
            el.scrollIntoView({ behavior: 'smooth', block: 'center' });
            setHighlightedMsgId(messageId);
            setTimeout(() => {
                setHighlightedMsgId((prev) => (prev === messageId ? null : prev));
            }, 1800);
        } else {
            toastRef.current?.show('Tin nhắn nằm ở trang cũ hơn', 'Tin nhắn này không nằm trong 50 tin gần nhất.', 'info');
        }
    }, []);

    const refreshSidebarData = useCallback(async (gid) => {
        if (!gid) return;
        try {
            const [memRes, pinRes, medRes] = await Promise.allSettled([
                chatService.getGroupMembers(gid),
                chatService.getPinnedMessages(gid),
                chatService.getGroupMedia(gid),
            ]);
            if (memRes.status === 'fulfilled' && memRes.value?.success) {
                setMembers(memRes.value.data || []);
            }
            if (pinRes.status === 'fulfilled' && pinRes.value?.success) {
                setPinnedMessages(pinRes.value.data || []);
            }
            if (medRes.status === 'fulfilled' && medRes.value?.success) {
                setMedia(medRes.value.data || { images: [], files: [], links: [] });
            }
        } catch {
            // Bỏ qua lỗi mạng tạm thời
        }
    }, []);

    useEffect(() => {
        if (!group?.id) return;
        let cancelled = false;

        const loadInitialData = async () => {
            setLoading(true);
            setReplyTarget(null);
            setPendingAttachment(null);
            setSelectedTags([]);
            setShowSearchBar(false);
            setSearchQuery('');
            setSearchResults([]);
            setShowPinnedList(false);
            setTypingUsers({});
            setAiThinkingLabel(null);
            setUnreadTargetId(null);

            try {
                const [msgRes, memRes, pinRes, medRes] = await Promise.allSettled([
                    chatService.getGroupMessages(group.id, 0, 50),
                    chatService.getGroupMembers(group.id),
                    chatService.getPinnedMessages(group.id),
                    chatService.getGroupMedia(group.id),
                ]);

                if (cancelled) return;

                if (msgRes.status === 'fulfilled' && msgRes.value?.success) {
                    const loaded = [...(msgRes.value.data?.content || [])].reverse();
                    setMessages(loaded);

                    if (group.latestMessageId && group.latestMessageId > (group.lastReadMessageId || 0)) {
                        chatService
                            .markAsRead(group.id, group.latestMessageId)
                            .then(() => window.dispatchEvent(new Event('chatRead')))
                            .catch(() => {});

                        const firstUnread = loaded.find((m) => m.id > (group.lastReadMessageId || 0));
                        if (firstUnread) setUnreadTargetId(firstUnread.id);
                    }
                }
                if (memRes.status === 'fulfilled' && memRes.value?.success) {
                    setMembers(memRes.value.data || []);
                }
                if (pinRes.status === 'fulfilled' && pinRes.value?.success) {
                    setPinnedMessages(pinRes.value.data || []);
                }
                if (medRes.status === 'fulfilled' && medRes.value?.success) {
                    setMedia(medRes.value.data || { images: [], files: [], links: [] });
                }
            } catch (error) {
                console.error('Error loading chat group data', error);
            } finally {
                if (!cancelled) {
                    setLoading(false);
                    setTimeout(() => scrollToBottom(false), 80);
                }
            }
        };

        loadInitialData();

        const client = new Client({
            webSocketFactory: () => new SockJS(import.meta.env.VITE_WS_URL || '/ws'),
            connectHeaders: {
                Authorization: `Bearer ${token}`,
            },
            onConnect: () => {
                client.subscribe(`/topic/group/${group.id}`, (frame) => {
                    const evt = JSON.parse(frame.body);

                    if (evt.type === 'RECALL') {
                        setMessages((prev) => {
                            if (evt.mode === 'SENDER') {
                                return String(evt.senderId) === String(currentUserId)
                                    ? prev.filter((m) => m.id !== evt.messageId)
                                    : prev;
                            }
                            if (evt.mode === 'EVERYONE') {
                                return prev.map((m) =>
                                    m.id === evt.messageId
                                        ? {
                                              ...m,
                                              isRecalled: true,
                                              isPinned: false,
                                              attachmentUrl: null,
                                              attachmentName: null,
                                              content: 'Tin nhắn đã bị thu hồi',
                                          }
                                        : m
                                );
                            }
                            return prev;
                        });
                        setPinnedMessages((prev) => prev.filter((p) => p.id !== evt.messageId));
                        return;
                    }

                    if (evt.type === 'REACTION') {
                        setMessages((prev) =>
                            prev.map((m) =>
                                m.id === evt.messageId
                                    ? { ...m, reactions: hydrateReactionsForViewer(evt.reactions, currentUserId) }
                                    : m
                            )
                        );
                        return;
                    }

                    if (evt.type === 'PIN') {
                        setMessages((prev) =>
                            prev.map((m) =>
                                m.id === evt.messageId
                                    ? {
                                          ...m,
                                          isPinned: Boolean(evt.isPinned),
                                          pinnedBy: evt.pinnedBy,
                                          pinnedByName: evt.pinnedByName,
                                          pinnedAt: evt.pinnedAt,
                                      }
                                    : m
                            )
                        );
                        chatService
                            .getPinnedMessages(group.id)
                            .then((res) => {
                                if (res?.success) setPinnedMessages(res.data || []);
                            })
                            .catch(() => {});
                        return;
                    }

                    if (evt.type === 'POLL_UPDATED') {
                        const hydrated = hydratePollForViewer(evt.poll, currentUserId);
                        setMessages((prev) =>
                            prev.map((m) => (m.id === evt.messageId ? { ...m, poll: hydrated } : m))
                        );
                        return;
                    }

                    if (evt.type === 'AI_THINKING') {
                        if (evt.isPrivate && evt.privateUserId && String(evt.privateUserId) !== String(currentUserId)) {
                            return;
                        }
                        if (aiThinkingTimerRef.current) {
                            clearTimeout(aiThinkingTimerRef.current);
                            aiThinkingTimerRef.current = null;
                        }
                        if (evt.thinking) {
                            setAiThinkingLabel(evt.label || 'Trợ lý AI');
                            aiThinkingTimerRef.current = setTimeout(() => setAiThinkingLabel(null), 25000);
                            setTimeout(() => scrollToBottom(true), 60);
                        } else {
                            setAiThinkingLabel(null);
                        }
                        return;
                    }

                    if (evt.type === 'TYPING') {
                        if (String(evt.userId) === String(currentUserId)) return;
                        setTypingUsers((prev) => {
                            const next = { ...prev };
                            if (evt.typing) {
                                next[evt.userId] = evt.userName || 'Thành viên';
                            } else {
                                delete next[evt.userId];
                            }
                            return next;
                        });
                        if (typingTimeoutsRef.current[evt.userId]) {
                            clearTimeout(typingTimeoutsRef.current[evt.userId]);
                        }
                        if (evt.typing) {
                            typingTimeoutsRef.current[evt.userId] = setTimeout(() => {
                                setTypingUsers((prev) => {
                                    const next = { ...prev };
                                    delete next[evt.userId];
                                    return next;
                                });
                            }, 3600);
                        }
                        return;
                    }

                    if (evt.type === 'READ') {
                        setMembers((prev) =>
                            prev.map((mem) =>
                                String(mem.userId) === String(evt.userId)
                                    ? { ...mem, lastReadMessageId: Math.max(mem.lastReadMessageId || 0, evt.lastReadMessageId || 0) }
                                    : mem
                            )
                        );
                        return;
                    }

                    if (evt.type === 'MEMBERS_UPDATED' || evt.type === 'MEMBER_LEFT') {
                        refreshSidebarData(group.id);
                        onGroupListRefresh?.();
                        return;
                    }

                    if (evt.type === 'MEMBER_REMOVED') {
                        if (String(evt.targetUserId) === String(currentUserId)) {
                            toastRef.current?.show(
                                'Bạn đã được gỡ khỏi nhóm',
                                `Bạn không còn là thành viên của nhóm "${group.name}".`,
                                'warning'
                            );
                            onGroupExited?.(group.id);
                            return;
                        }
                        refreshSidebarData(group.id);
                        onGroupListRefresh?.();
                        return;
                    }

                    if (evt.type === 'GROUP_DISBANDED') {
                        toastRef.current?.show(
                            'Nhóm thảo luận đã giải tán',
                            `Nhóm "${evt.groupName || group.name}" đã được ${evt.disbandedBy || 'Tech Lead'} giải tán.`,
                            'info'
                        );
                        onGroupExited?.(group.id);
                        return;
                    }

                    // Standard CHAT message
                    if (evt.privateUserId && evt.privateUserId !== -1 && String(evt.privateUserId) !== String(currentUserId)) {
                        return;
                    }

                    const hydratedMsg = {
                        ...evt,
                        reactions: hydrateReactionsForViewer(evt.reactions, currentUserId),
                        poll: hydratePollForViewer(evt.poll, currentUserId),
                    };

                    setMessages((prev) => {
                        if (prev.some((m) => m.id === hydratedMsg.id)) return prev;
                        return [...prev, hydratedMsg];
                    });

                    if (hydratedMsg.isAi) {
                        setAiThinkingLabel(null);
                    }

                    // Xóa trạng thái đang soạn tin của người vừa gửi
                    if (evt.senderId) {
                        setTypingUsers((prev) => {
                            if (!prev[evt.senderId]) return prev;
                            const next = { ...prev };
                            delete next[evt.senderId];
                            return next;
                        });
                    }

                    setTimeout(() => scrollToBottom(true), 60);

                    if (hydratedMsg.messageType === 'IMAGE' || hydratedMsg.messageType === 'FILE' || /https?:\/\//i.test(hydratedMsg.content || '')) {
                        chatService
                            .getGroupMedia(group.id)
                            .then((res) => {
                                if (res?.success) setMedia(res.data || { images: [], files: [], links: [] });
                            })
                            .catch(() => {});
                    }

                    if (hydratedMsg.id) {
                        chatService
                            .markAsRead(group.id, hydratedMsg.id)
                            .then(() => window.dispatchEvent(new Event('chatRead')))
                            .catch(() => {});
                    }
                    onGroupListRefresh?.();
                });
            },
        });

        client.activate();
        clientRef.current = client;

        const handleTechSync = () => {
            if (group?.type === 'PROJECT' && group?.id) {
                refreshSidebarData(group.id);
            }
        };
        window.addEventListener('hrm:tech-sync', handleTechSync);

        return () => {
            cancelled = true;
            window.removeEventListener('hrm:tech-sync', handleTechSync);
            Object.values(typingTimeoutsRef.current).forEach((t) => clearTimeout(t));
            if (aiThinkingTimerRef.current) clearTimeout(aiThinkingTimerRef.current);
            typingTimeoutsRef.current = {};
            if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
            if (clientRef.current) {
                clientRef.current.deactivate();
            }
        };
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [group?.id, token, currentUserId]);

    // Click outside to close floating popovers
    useEffect(() => {
        const handleOutside = (e) => {
            if (!e.target.closest('.chat-popover-anchor')) {
                setActiveMenuId(null);
                setReactionPickerMsgId(null);
                setShowEmojiPicker(false);
            }
        };
        document.addEventListener('mousedown', handleOutside);
        return () => document.removeEventListener('mousedown', handleOutside);
    }, []);

    // Debounced in-chat search
    useEffect(() => {
        if (!showSearchBar || !group?.id) return;
        const q = searchQuery.trim();
        if (!q) {
            setSearchResults([]);
            setSearchIdx(0);
            return;
        }
        const timer = setTimeout(async () => {
            try {
                setSearching(true);
                const res = await chatService.searchMessages(group.id, q);
                if (res?.success) {
                    const list = res.data || [];
                    setSearchResults(list);
                    setSearchIdx(0);
                    if (list.length > 0) jumpToMessage(list[0].id);
                }
            } catch {
                setSearchResults([]);
            } finally {
                setSearching(false);
            }
        }, 260);
        return () => clearTimeout(timer);
    }, [searchQuery, showSearchBar, group?.id, jumpToMessage]);

    const sendTypingSignal = (typing) => {
        if (!clientRef.current?.connected || !group?.id) return;
        try {
            clientRef.current.publish({
                destination: '/app/chat.typing',
                body: JSON.stringify({ groupId: group.id, typing }),
            });
        } catch {
            // Bỏ qua lỗi mạng nhỏ
        }
    };

    const handleUploadSelectedFile = async (file) => {
        if (!file || !group?.id) return;
        if (file.size > 15 * 1024 * 1024) {
            toast?.show('Tệp quá lớn', 'Dung lượng ảnh/tệp đính kèm tối đa 15MB.', 'warning');
            return;
        }
        try {
            setUploadingFile(true);
            const res = await chatService.uploadAttachment(group.id, file);
            if (res?.success && res.data) {
                setPendingAttachment(res.data);
                inputRef.current?.focus();
            }
        } catch (err) {
            toast?.show('Không thể tải tệp lên', err.response?.data?.message || 'Định dạng tệp không hợp lệ', 'error');
        } finally {
            setUploadingFile(false);
        }
    };

    // Hỗ trợ dán ảnh chụp màn hình trực tiếp (Ctrl + V) chuẩn Zalo PC
    const handleInputPaste = (e) => {
        const items = e.clipboardData?.items;
        if (!items) return;
        for (const item of items) {
            if (item.kind === 'file' && item.type.startsWith('image/')) {
                const pastedFile = item.getAsFile();
                if (pastedFile) {
                    e.preventDefault();
                    const ext = (pastedFile.type.split('/')[1] || 'png').replace(/[^a-z0-9]/gi, '');
                    const namedFile = new File([pastedFile], `screenshot_${Date.now()}.${ext}`, {
                        type: pastedFile.type,
                    });
                    handleUploadSelectedFile(namedFile);
                    return;
                }
            }
        }
    };

    const handleSendMessage = (e) => {
        e.preventDefault();
        const text = inputValue.trim();
        if (!text && !pendingAttachment) return;
        if (!clientRef.current?.connected) {
            toast?.show('Mất kết nối', 'Đang kết nối lại máy chủ thảo luận, vui lòng thử lại sau giây lát.', 'warning');
            return;
        }

        clientRef.current.publish({
            destination: '/app/chat.sendMessage',
            body: JSON.stringify({
                groupId: group.id,
                content: text,
                taggedUserIds: selectedTags,
                replyToMessageId: replyTarget?.id || null,
                messageType: pendingAttachment ? pendingAttachment.messageType : 'TEXT',
                attachmentUrl: pendingAttachment?.url || null,
                attachmentName: pendingAttachment?.name || null,
                attachmentType: pendingAttachment?.contentType || null,
                attachmentSize: pendingAttachment?.size || null,
            }),
        });

        setInputValue('');
        setSelectedTags([]);
        setReplyTarget(null);
        setPendingAttachment(null);
        setShowMentionOptions(false);
        setShowEmojiPicker(false);
        sendTypingSignal(false);
    };

    const handleRecall = (messageId, mode) => {
        if (clientRef.current?.connected) {
            clientRef.current.publish({
                destination: '/app/chat.recallMessage',
                body: JSON.stringify({ messageId, mode }),
            });
            setActiveMenuId(null);
        }
    };

    const handleToggleReaction = async (messageId, emoji) => {
        setReactionPickerMsgId(null);
        try {
            await chatService.toggleReaction(group.id, messageId, emoji);
        } catch (err) {
            toast?.show('Lỗi cảm xúc', err.response?.data?.message || 'Không thể thả cảm xúc', 'error');
        }
    };

    const handleTogglePin = async (messageId) => {
        setActiveMenuId(null);
        try {
            await chatService.togglePin(group.id, messageId);
        } catch (err) {
            toast?.show('Lỗi ghim tin nhắn', err.response?.data?.message || 'Không thể ghim tin nhắn này', 'error');
        }
    };

    const handleVotePoll = async (pollId, optionId) => {
        try {
            await chatService.votePoll(group.id, pollId, optionId);
        } catch (err) {
            toast?.show('Không thể bình chọn', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
        }
    };

    const handleClosePoll = async (pollId) => {
        try {
            await chatService.closePoll(group.id, pollId);
            toast?.show('Đã đóng bình chọn', 'Cuộc bình chọn đã kết thúc.', 'info');
        } catch (err) {
            toast?.show('Không thể đóng bình chọn', err.response?.data?.message || 'Đã có lỗi xảy ra', 'error');
        }
    };

    const handleConfirmGroupAction = async (actionState) => {
        if (!actionState || !group?.id) return;
        try {
            setConfirmBusy(true);
            if (actionState.type === 'REMOVE_MEMBER') {
                await chatService.removeMember(group.id, actionState.member.userId);
                toast?.show('Đã xóa thành viên', `Đã gỡ ${actionState.member.hoTen} khỏi nhóm.`, 'success');
                setConfirmAction(null);
                await refreshSidebarData(group.id);
                onGroupListRefresh?.();
            } else if (actionState.type === 'LEAVE_GROUP') {
                await chatService.leaveGroup(group.id);
                toast?.show('Đã rời khỏi nhóm', `Bạn đã rời khỏi nhóm ${group.name}.`, 'info');
                setConfirmAction(null);
                onGroupExited?.(group.id);
            } else if (actionState.type === 'DISBAND_GROUP') {
                await chatService.disbandGroup(group.id);
                toast?.show('Đã giải tán nhóm', `Nhóm thảo luận "${group.name}" đã được giải tán.`, 'info');
                setConfirmAction(null);
                onGroupExited?.(group.id);
            }
        } catch (err) {
            toast?.show('Thao tác thất bại', err.response?.data?.message || 'Không thể thực hiện yêu cầu', 'error');
        } finally {
            setConfirmBusy(false);
        }
    };

    const allMentions = useMemo(
        () => [
            { id: 'ai-pv', name: 'AI-pv', label: 'Hỏi AI (Riêng tư — chỉ bạn thấy)', role: 'AI Assistant', isAi: true },
            { id: 'ai-pl', name: 'AI-pl', label: 'Hỏi AI (Công khai — cả nhóm thấy)', role: 'AI Assistant', isAi: true },
            { id: 'all', name: 'All', label: 'Nhắc tất cả thành viên (gửi Email)', role: 'Mọi người' },
            ...members
                .filter((m) => String(m.userId) !== String(currentUserId))
                .map((m) => ({
                    id: m.userId,
                    name: m.hoTen,
                    label: m.hoTen,
                    role: m.role,
                })),
        ],
        [members, currentUserId]
    );

    const filteredMentions = useMemo(
        () => allMentions.filter((m) => m.name.toLowerCase().includes(mentionFilter)),
        [allMentions, mentionFilter]
    );

    const handleInputChange = (e) => {
        const val = e.target.value;
        setInputValue(val);

        const match = val.match(/(?:^|\s)@([^@]*)$/);
        if (match) {
            setMentionFilter(match[1].toLowerCase());
            setShowMentionOptions(true);
            setSelectedMentionIdx(0);
        } else {
            setShowMentionOptions(false);
        }

        const now = Date.now();
        if (val.trim().length > 0 && now - lastTypingSentRef.current > 1800) {
            lastTypingSentRef.current = now;
            sendTypingSignal(true);
        }
        if (typingTimerRef.current) clearTimeout(typingTimerRef.current);
        typingTimerRef.current = setTimeout(() => sendTypingSignal(false), 2400);
    };

    const insertMention = (mention) => {
        const val = inputValue;
        const lastAtIndex = val.lastIndexOf('@');
        const beforeAt = lastAtIndex >= 0 ? val.substring(0, lastAtIndex) : val;
        const nextText = `${beforeAt}@${mention.name} `;
        setInputValue(nextText);
        setShowMentionOptions(false);

        if (mention.id === 'all') {
            setSelectedTags((prev) => [...prev.filter((id) => id !== -1), -1]);
        } else if (!mention.isAi) {
            setSelectedTags((prev) => (prev.includes(mention.id) ? prev : [...prev, mention.id]));
        }
        inputRef.current?.focus();
    };

    const insertQuickAi = (tag) => {
        setInputValue((prev) => (prev.includes(tag) ? prev : `${tag} ${prev}`));
        inputRef.current?.focus();
    };

    const handleKeyDown = (e) => {
        if (showMentionOptions && filteredMentions.length > 0) {
            if (e.key === 'ArrowDown') {
                e.preventDefault();
                setSelectedMentionIdx((prev) => (prev < filteredMentions.length - 1 ? prev + 1 : prev));
            } else if (e.key === 'ArrowUp') {
                e.preventDefault();
                setSelectedMentionIdx((prev) => (prev > 0 ? prev - 1 : prev));
            } else if (e.key === 'Enter') {
                e.preventDefault();
                insertMention(filteredMentions[selectedMentionIdx]);
            } else if (e.key === 'Escape') {
                setShowMentionOptions(false);
            }
        }
    };

    const handleScroll = (e) => {
        const el = e.currentTarget;
        const distFromBottom = el.scrollHeight - el.scrollTop - el.clientHeight;
        setShowScrollBottom(distFromBottom > 260);
    };

    const renderHighlightedInput = (text) => {
        if (!text) return null;
        const names = allMentions.map((m) => m.name).filter(Boolean);
        if (names.length === 0) return <span className="text-slate-800">{text}</span>;
        const escapeRegExp = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
        const pattern = new RegExp(`(@(?:${names.map(escapeRegExp).join('|')}))\\b`, 'g');
        return text.split(pattern).map((part, idx) => {
            if (part === '@AI-pv') return <span key={idx} className="bg-amber-100 text-amber-800 rounded-xs">{part}</span>;
            if (part === '@AI-pl') return <span key={idx} className="bg-emerald-100 text-emerald-800 rounded-xs">{part}</span>;
            if (part === '@All' || (part.startsWith('@') && names.includes(part.substring(1)))) {
                return <span key={idx} className="bg-blue-100 text-[#0F2557] rounded-xs font-semibold">{part}</span>;
            }
            return <span key={idx}>{part}</span>;
        });
    };

    const renderMessageText = (content, isMe, isAi) => {
        if (!content) return null;
        const names = allMentions.map((m) => m.name).filter(Boolean);
        const escapeRegExp = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
        const mentionSource = names.length > 0 ? `(@(?:${names.map(escapeRegExp).join('|')}))\\b|` : '';
        const combinedPattern = new RegExp(`${mentionSource}(https?:\\/\\/[^\\s<>"')]+)`, 'gi');

        const nodes = [];
        let lastIndex = 0;
        let match;
        let keyIdx = 0;
        while ((match = combinedPattern.exec(content)) !== null) {
            if (match.index > lastIndex) {
                const plain = content.slice(lastIndex, match.index);
                nodes.push(renderPlainSegment(plain, isAi, keyIdx++));
            }
            const token = match[0];
            if (/^https?:\/\//i.test(token)) {
                nodes.push(
                    <a
                        key={`lnk-${keyIdx++}`}
                        href={token}
                        target="_blank"
                        rel="noreferrer"
                        className={`underline underline-offset-2 break-all ${
                            isMe ? 'text-blue-100 hover:text-white' : 'text-blue-700 hover:text-blue-900'
                        }`}
                    >
                        {token}
                    </a>
                );
            } else if (token === '@AI-pv') {
                nodes.push(
                    <span
                        key={`m-${keyIdx++}`}
                        className={`font-semibold px-1.5 py-0.5 rounded mx-0.5 text-[11px] inline-block ${
                            isMe ? 'bg-amber-300 text-amber-950' : 'bg-amber-100 text-amber-800 border border-amber-200'
                        }`}
                    >
                        {token}
                    </span>
                );
            } else if (token === '@AI-pl') {
                nodes.push(
                    <span
                        key={`m-${keyIdx++}`}
                        className={`font-semibold px-1.5 py-0.5 rounded mx-0.5 text-[11px] inline-block ${
                            isMe ? 'bg-emerald-300 text-emerald-950' : 'bg-emerald-100 text-emerald-800 border border-emerald-200'
                        }`}
                    >
                        {token}
                    </span>
                );
            } else {
                nodes.push(
                    <span
                        key={`m-${keyIdx++}`}
                        className={`font-semibold px-1.5 py-0.5 rounded mx-0.5 text-[11px] inline-block ${
                            isMe ? 'bg-white/20 text-white' : 'bg-blue-100 text-[#0F2557]'
                        }`}
                    >
                        {token}
                    </span>
                );
            }
            lastIndex = combinedPattern.lastIndex;
        }
        if (lastIndex < content.length) {
            nodes.push(renderPlainSegment(content.slice(lastIndex), isAi, keyIdx++));
        }
        return nodes;
    };

    const renderPlainSegment = (text, isAi, keyBase) => {
        if (!isAi) return <span key={`t-${keyBase}`}>{text}</span>;
        return (
            <span key={`ai-${keyBase}`}>
                {text.split(/(\*\*.*?\*\*)/g).map((md, i) =>
                    md.startsWith('**') && md.endsWith('**') && md.length >= 4 ? (
                        <strong key={i} className="font-bold text-slate-900">
                            {md.slice(2, -2)}
                        </strong>
                    ) : (
                        <span key={i}>{md}</span>
                    )
                )}
            </span>
        );
    };

    const lastMessage = messages.length > 0 ? messages[messages.length - 1] : null;
    const seenByOthers = useMemo(() => {
        if (!lastMessage?.id) return [];
        return members.filter(
            (m) =>
                String(m.userId) !== String(currentUserId) &&
                String(m.userId) !== String(lastMessage.senderId) &&
                Number(m.lastReadMessageId || 0) >= Number(lastMessage.id)
        );
    }, [members, lastMessage, currentUserId]);

    const typingNames = Object.values(typingUsers);
    const latestPinned = pinnedMessages.length > 0 ? pinnedMessages[0] : null;

    const handleOpenProjectDetail = (techProjectId) => {
        const roleLower = String(user?.role || '').toLowerCase();
        if (roleLower === 'ceo') navigate(`/ceo/tech-projects/${techProjectId}`);
        else if (roleLower === 'giam_doc_phong_ban') navigate(`/director/tech-projects/${techProjectId}`);
        else if (roleLower === 'truong_phong') navigate(`/manager/tech-projects/${techProjectId}`);
        else navigate(`/employee/my-projects/${techProjectId}`);
    };

    return (
        <div className="flex-1 flex min-w-0 min-h-0 h-full bg-white relative overflow-hidden">
            {/* Center Pane: Conversation */}
            <div className="flex-1 flex flex-col min-w-0 min-h-0 relative">
                {/* 1. Conversation Header */}
                <header className="h-16 px-4 border-b border-slate-200 bg-white flex items-center justify-between gap-3 shrink-0 z-10">
                    <div className="flex items-center gap-3 min-w-0">
                        {onBackMobile && (
                            <button
                                type="button"
                                onClick={onBackMobile}
                                aria-label="Quay lại danh sách nhóm"
                                className="md:hidden p-1.5 rounded-lg text-slate-500 hover:bg-slate-100 cursor-pointer shrink-0"
                            >
                                <ArrowLeft size={18} />
                            </button>
                        )}
                        <div
                            className={`size-10 rounded-xl flex items-center justify-center shrink-0 border ${
                                group.type === 'PROJECT'
                                    ? 'bg-[#0F2557] text-white border-[#0F2557]'
                                    : 'bg-blue-50 text-[#1E3A8A] border-blue-200'
                            }`}
                        >
                            {group.type === 'PROJECT' ? <FolderGit2 size={18} /> : <Users size={18} />}
                        </div>
                        <div className="min-w-0">
                            <h2 className="text-sm sm:text-base font-bold text-slate-900 truncate leading-tight">
                                {group.name}
                            </h2>
                            <div className="flex items-center gap-1.5 mt-0.5 text-xs text-slate-500">
                                <span className="truncate">
                                    {group.type === 'EXECUTIVE'
                                        ? 'Ban Giám Đốc'
                                        : group.type === 'PROJECT'
                                          ? 'Thảo luận dự án'
                                          : 'Nội bộ phòng ban'}
                                </span>
                                <span className="text-slate-300">•</span>
                                <button
                                    type="button"
                                    onClick={() => setShowRightPanel(true)}
                                    className="inline-flex items-center gap-1 font-semibold text-[#1E3A8A] hover:underline cursor-pointer tabular-nums shrink-0"
                                >
                                    <Users size={12} />
                                    <span>{members.length || group.memberCount || 0} thành viên</span>
                                </button>
                            </div>
                        </div>
                    </div>

                    {/* Header action tools */}
                    <div className="flex items-center gap-1 shrink-0">
                        {onTogglePinGroup && (
                            <button
                                type="button"
                                onClick={() => onTogglePinGroup(group.id)}
                                title={
                                    group.isPinned
                                        ? 'Bỏ ghim nhóm (chỉ áp dụng cho bạn)'
                                        : 'Ghim nhóm lên đầu danh sách (chỉ áp dụng cho bạn)'
                                }
                                aria-label={group.isPinned ? 'Bỏ ghim nhóm' : 'Ghim nhóm'}
                                className={`p-2 rounded-xl transition-colors cursor-pointer ${
                                    group.isPinned
                                        ? 'bg-blue-50 text-[#0F2557] hover:bg-blue-100'
                                        : 'text-slate-600 hover:text-[#0F2557] hover:bg-slate-100'
                                }`}
                            >
                                {group.isPinned ? <PinOff size={18} /> : <Pin size={18} />}
                            </button>
                        )}
                        {group.canManageMembers && (
                            <button
                                type="button"
                                onClick={() => setIsAddMembersOpen(true)}
                                title="Thêm thành viên vào nhóm"
                                aria-label="Thêm thành viên vào nhóm"
                                className="p-2 rounded-xl text-slate-600 hover:text-[#0F2557] hover:bg-blue-50 transition-colors cursor-pointer"
                            >
                                <UserPlus size={18} />
                            </button>
                        )}
                        <button
                            type="button"
                            onClick={() => {
                                setShowSearchBar((v) => !v);
                                if (showSearchBar) {
                                    setSearchQuery('');
                                    setSearchResults([]);
                                }
                            }}
                            title="Tìm kiếm tin nhắn trong nhóm"
                            aria-label="Tìm kiếm tin nhắn"
                            className={`p-2 rounded-xl transition-colors cursor-pointer ${
                                showSearchBar
                                    ? 'bg-blue-50 text-[#0F2557]'
                                    : 'text-slate-600 hover:text-[#0F2557] hover:bg-slate-100'
                            }`}
                        >
                            <Search size={18} />
                        </button>
                        <button
                            type="button"
                            onClick={() => setShowRightPanel((v) => !v)}
                            title={showRightPanel ? 'Ẩn bảng thông tin nhóm' : 'Mở bảng thông tin nhóm'}
                            aria-label="Bật/tắt bảng thông tin nhóm"
                            className={`p-2 rounded-xl transition-colors cursor-pointer ${
                                showRightPanel
                                    ? 'bg-blue-50 text-[#0F2557]'
                                    : 'text-slate-600 hover:text-[#0F2557] hover:bg-slate-100'
                            }`}
                        >
                            <PanelRight size={18} />
                        </button>
                    </div>
                </header>

                {/* 2. In-Chat Search Bar */}
                {showSearchBar && (
                    <div className="px-4 py-2.5 bg-slate-50 border-b border-slate-200 flex items-center gap-2 text-xs shrink-0 z-10">
                        <Search size={14} className="text-slate-400 shrink-0" />
                        <input
                            type="text"
                            autoFocus
                            value={searchQuery}
                            onChange={(e) => setSearchQuery(e.target.value)}
                            placeholder="Tìm nội dung tin nhắn hoặc tên tệp trong nhóm..."
                            className="flex-1 bg-transparent outline-none text-slate-800 placeholder:text-slate-400"
                        />
                        {searching && <Loader2 size={14} className="animate-spin text-[#1E3A8A]" />}
                        {searchQuery.trim() && !searching && (
                            <span className="text-[11px] font-semibold text-slate-500 tabular-nums shrink-0">
                                {searchResults.length > 0 ? `${searchIdx + 1}/${searchResults.length}` : '0 kết quả'}
                            </span>
                        )}
                        {searchResults.length > 1 && (
                            <div className="flex items-center gap-0.5 shrink-0">
                                <button
                                    type="button"
                                    aria-label="Kết quả trước"
                                    onClick={() => {
                                        const next = (searchIdx - 1 + searchResults.length) % searchResults.length;
                                        setSearchIdx(next);
                                        jumpToMessage(searchResults[next].id);
                                    }}
                                    className="p-1 rounded-lg hover:bg-slate-200 text-slate-600 cursor-pointer"
                                >
                                    <ChevronUp size={14} />
                                </button>
                                <button
                                    type="button"
                                    aria-label="Kết quả tiếp theo"
                                    onClick={() => {
                                        const next = (searchIdx + 1) % searchResults.length;
                                        setSearchIdx(next);
                                        jumpToMessage(searchResults[next].id);
                                    }}
                                    className="p-1 rounded-lg hover:bg-slate-200 text-slate-600 cursor-pointer"
                                >
                                    <ChevronDown size={14} />
                                </button>
                            </div>
                        )}
                        <button
                            type="button"
                            aria-label="Đóng thanh tìm kiếm"
                            onClick={() => {
                                setShowSearchBar(false);
                                setSearchQuery('');
                                setSearchResults([]);
                            }}
                            className="p-1 rounded-lg text-slate-400 hover:text-slate-700 hover:bg-slate-200 cursor-pointer"
                        >
                            <X size={14} />
                        </button>
                    </div>
                )}

                {/* 3. Pinned Message Banner (Zalo PC style) */}
                {latestPinned && (
                    <div className="px-4 py-2 bg-amber-50/90 border-b border-amber-200/90 shrink-0 z-10 relative">
                        <div className="flex items-center justify-between gap-2 text-xs">
                            <button
                                type="button"
                                onClick={() => jumpToMessage(latestPinned.id)}
                                className="flex items-center gap-2 min-w-0 flex-1 text-left hover:opacity-85 cursor-pointer"
                            >
                                <Pin size={14} className="text-amber-600 shrink-0" />
                                <div className="min-w-0 flex-1">
                                    <span className="font-bold text-amber-950 mr-1.5">Tin ghim · {latestPinned.senderName}:</span>
                                    <span className="text-slate-700 truncate inline-block max-w-full align-bottom">
                                        {latestPinned.content}
                                    </span>
                                </div>
                            </button>

                            <div className="flex items-center gap-1 shrink-0">
                                {pinnedMessages.length > 1 && (
                                    <button
                                        type="button"
                                        onClick={() => setShowPinnedList((v) => !v)}
                                        className="px-2 py-0.5 rounded-lg bg-amber-200/70 hover:bg-amber-200 text-amber-950 text-[11px] font-bold cursor-pointer tabular-nums"
                                    >
                                        +{pinnedMessages.length - 1} ghim khác
                                    </button>
                                )}
                                <button
                                    type="button"
                                    onClick={() => handleTogglePin(latestPinned.id)}
                                    title="Bỏ ghim tin nhắn này"
                                    aria-label="Bỏ ghim tin nhắn"
                                    className="p-1 rounded-lg text-amber-700 hover:bg-amber-200/70 cursor-pointer"
                                >
                                    <PinOff size={13} />
                                </button>
                            </div>
                        </div>

                        {showPinnedList && pinnedMessages.length > 1 && (
                            <div className="mt-2 pt-2 border-t border-amber-200/80 space-y-1.5 max-h-44 overflow-y-auto">
                                {pinnedMessages.map((pm) => (
                                    <div
                                        key={pm.id}
                                        className="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-xl bg-white border border-amber-200/80 text-xs"
                                    >
                                        <button
                                            type="button"
                                            onClick={() => {
                                                setShowPinnedList(false);
                                                jumpToMessage(pm.id);
                                            }}
                                            className="min-w-0 flex-1 text-left cursor-pointer"
                                        >
                                            <p className="font-bold text-slate-800 text-[11px]">{pm.senderName}</p>
                                            <p className="text-slate-600 truncate">{pm.content}</p>
                                        </button>
                                        <button
                                            type="button"
                                            onClick={() => handleTogglePin(pm.id)}
                                            aria-label="Bỏ ghim"
                                            className="p-1 text-slate-400 hover:text-rose-600 rounded-lg cursor-pointer shrink-0"
                                        >
                                            <PinOff size={13} />
                                        </button>
                                    </div>
                                ))}
                            </div>
                        )}
                    </div>
                )}

                {/* 4. Messages Canvas */}
                <div
                    ref={scrollContainerRef}
                    onScroll={handleScroll}
                    className="flex-1 overflow-y-auto px-4 py-4 custom-scrollbar bg-slate-100/70 relative space-y-1.5"
                >
                    {unreadTargetId && (
                        <div className="sticky top-2 z-20 flex justify-center pointer-events-none mb-3">
                            <button
                                type="button"
                                onClick={() => {
                                    jumpToMessage(unreadTargetId);
                                    setUnreadTargetId(null);
                                }}
                                className="pointer-events-auto px-3.5 py-1.5 bg-[#0F2557] hover:bg-blue-900 text-white rounded-full shadow-md text-xs font-bold flex items-center gap-1.5 transition-colors cursor-pointer"
                            >
                                <ArrowDown size={14} />
                                <span>Xem tin nhắn chưa đọc</span>
                            </button>
                        </div>
                    )}

                    {loading ? (
                        <div className="space-y-4 py-6">
                            {[1, 2, 3, 4].map((n) => (
                                <div key={n} className={`flex ${n % 2 === 0 ? 'justify-end' : 'justify-start'}`}>
                                    <div className="w-64 h-14 rounded-2xl bg-slate-200/80 animate-pulse" />
                                </div>
                            ))}
                        </div>
                    ) : messages.length === 0 ? (
                        <div className="h-full flex flex-col items-center justify-center text-center py-14 px-6 space-y-2.5">
                            <div className="size-14 rounded-2xl bg-white border border-slate-200 shadow-xs flex items-center justify-center text-[#1E3A8A]">
                                {group.type === 'PROJECT' ? <FolderGit2 size={26} /> : <Users size={26} />}
                            </div>
                            <div className="space-y-1 max-w-sm">
                                <p className="text-sm font-bold text-slate-800">Bắt đầu cuộc thảo luận tại {group.name}</p>
                                <p className="text-xs text-slate-500 text-pretty">
                                    Gửi tin nhắn, dán ảnh chụp màn hình (Ctrl+V), tạo bình chọn, hoặc gõ{' '}
                                    <strong className="text-[#0F2557]">@AI-pl</strong> /{' '}
                                    <strong className="text-amber-700">@AI-pv</strong> để hỏi Trợ lý AI ngay trong nhóm.
                                </p>
                            </div>
                        </div>
                    ) : (
                        messages.map((msg, idx) => {
                            const prevMsg = idx > 0 ? messages[idx - 1] : null;
                            const showDateDivider = !prevMsg || !isSameDay(prevMsg.createdAt, msg.createdAt);

                            // Tin nhắn hệ thống (thêm/xóa/rời/ghim)
                            if (msg.messageType === 'SYSTEM') {
                                return (
                                    <React.Fragment key={msg.id || idx}>
                                        {showDateDivider && (
                                            <div className="flex justify-center my-4">
                                                <span className="px-3 py-1 rounded-full bg-slate-200/90 text-slate-600 text-[11px] font-semibold tabular-nums">
                                                    {formatDayLabel(msg.createdAt)}
                                                </span>
                                            </div>
                                        )}
                                        <div id={`message-${msg.id}`} className="flex justify-center py-1.5">
                                            <span className="px-3 py-1 rounded-full bg-white/90 border border-slate-200 text-slate-600 text-[11px] font-medium text-center max-w-md shadow-2xs">
                                                {msg.content}
                                            </span>
                                        </div>
                                    </React.Fragment>
                                );
                            }

                            const isMe = !msg.isAi && String(msg.senderId) === String(currentUserId);
                            const isCompactGroup =
                                !showDateDivider &&
                                prevMsg &&
                                prevMsg.messageType !== 'SYSTEM' &&
                                prevMsg.isAi === msg.isAi &&
                                String(prevMsg.senderId) === String(msg.senderId) &&
                                isWithinMinutes(prevMsg.createdAt, msg.createdAt, 3);
                            const isHighlighted = highlightedMsgId === msg.id;

                            return (
                                <React.Fragment key={msg.id || idx}>
                                    {showDateDivider && (
                                        <div className="flex justify-center my-4">
                                            <span className="px-3 py-1 rounded-full bg-slate-200/90 text-slate-600 text-[11px] font-semibold tabular-nums">
                                                {formatDayLabel(msg.createdAt)}
                                            </span>
                                        </div>
                                    )}

                                    <div
                                        id={`message-${msg.id}`}
                                        className={`group flex gap-2.5 w-full rounded-xl transition-colors px-1.5 py-0.5 ${
                                            isMe ? 'justify-end' : 'justify-start'
                                        } ${isCompactGroup ? 'mt-0.5' : 'mt-3'} ${
                                            isHighlighted ? 'bg-amber-100/80 ring-2 ring-amber-400' : ''
                                        }`}
                                    >
                                        {/* Avatar for incoming messages */}
                                        {!isMe && (
                                            <div className="w-8 shrink-0 flex flex-col justify-start pt-0.5">
                                                {!isCompactGroup && (
                                                    <div
                                                        className={`size-8 rounded-full flex items-center justify-center text-xs font-bold overflow-hidden border ${
                                                            msg.isAi
                                                                ? 'bg-indigo-100 text-indigo-700 border-indigo-200'
                                                                : 'bg-white text-[#0F2557] border-slate-200 shadow-2xs'
                                                        }`}
                                                    >
                                                        {msg.isAi ? (
                                                            <Bot size={15} />
                                                        ) : msg.senderAvatar ? (
                                                            <img src={msg.senderAvatar} alt={msg.senderName} className="size-full object-cover" />
                                                        ) : (
                                                            (msg.senderName || 'U').charAt(0).toUpperCase()
                                                        )}
                                                    </div>
                                                )}
                                            </div>
                                        )}

                                        <div className={`flex flex-col max-w-[78%] sm:max-w-[70%] ${isMe ? 'items-end' : 'items-start'}`}>
                                            {/* Sender name + role */}
                                            {!isCompactGroup && !isMe && (
                                                <div className="flex items-center gap-1.5 mb-1 px-0.5 text-[11.5px]">
                                                    <span className="font-bold text-slate-800">{msg.senderName}</span>
                                                    {msg.senderRole && (
                                                        <span className="text-slate-500 text-[10.5px]">({msg.senderRole})</span>
                                                    )}
                                                </div>
                                            )}

                                            {/* Bubble + Floating Hover Actions */}
                                            <div className={`flex items-center gap-1.5 max-w-full ${isMe ? 'flex-row-reverse' : 'flex-row'}`}>
                                                {msg.isRecalled ? (
                                                    <div className="px-3.5 py-2 rounded-2xl bg-white/80 border border-slate-200 text-slate-400 italic text-xs">
                                                        Tin nhắn đã bị thu hồi
                                                    </div>
                                                ) : (
                                                    <div
                                                        className={`rounded-2xl px-3.5 py-2.5 shadow-2xs text-[13.5px] leading-relaxed max-w-full break-words space-y-2 ${
                                                            msg.isAi
                                                                ? 'bg-indigo-50 border border-indigo-200/80 text-slate-800 rounded-tl-md'
                                                                : isMe
                                                                  ? 'bg-[#0F2557] text-white rounded-tr-md'
                                                                  : 'bg-white border border-slate-200/90 text-slate-800 rounded-tl-md'
                                                        }`}
                                                    >
                                                        {/* AI / Pinned micro-badges */}
                                                        {(msg.isAi || msg.isPinned) && (
                                                            <div className="flex items-center gap-1.5 flex-wrap">
                                                                {msg.isAi && (
                                                                    <span className="inline-flex items-center gap-1 text-[11px] font-bold text-[#0F2557]">
                                                                        <Bot size={12} />
                                                                        <span>Trợ lý AI</span>
                                                                    </span>
                                                                )}
                                                                {msg.isAi && String(msg.privateUserId) === String(currentUserId) ? (
                                                                    <span className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-amber-100 text-amber-800 text-[10px] font-bold">
                                                                        <Lock size={9} /> @AI-pv • Riêng tư
                                                                    </span>
                                                                ) : msg.isAi ? (
                                                                    <span className="inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded bg-emerald-100 text-emerald-800 text-[10px] font-bold">
                                                                        @AI-pl • Công khai
                                                                    </span>
                                                                ) : null}
                                                                {msg.isAi &&
                                                                    (msg.aiFallback ||
                                                                        String(msg.content || '').includes('Chế độ dự phòng cục bộ')) && (
                                                                        <span className="inline-flex items-center px-1.5 py-0.5 rounded bg-slate-200/80 text-slate-700 text-[10px] font-semibold">
                                                                            Dự phòng cục bộ
                                                                        </span>
                                                                    )}
                                                                {msg.isPinned && (
                                                                    <span
                                                                        className={`inline-flex items-center gap-0.5 px-1.5 py-0.5 rounded text-[10px] font-bold ${
                                                                            isMe
                                                                                ? 'bg-white/15 text-amber-200'
                                                                                : 'bg-amber-50 text-amber-700 border border-amber-200'
                                                                        }`}
                                                                    >
                                                                        <Pin size={9} /> Đã ghim
                                                                    </span>
                                                                )}
                                                            </div>
                                                        )}

                                                        {/* Reply Quote Block */}
                                                        {msg.replyTo && (
                                                            <button
                                                                type="button"
                                                                onClick={() => jumpToMessage(msg.replyTo.id)}
                                                                className={`w-full text-left px-2.5 py-1.5 rounded-xl text-xs border transition-colors cursor-pointer ${
                                                                    isMe
                                                                        ? 'bg-white/10 border-white/20 text-blue-100 hover:bg-white/15'
                                                                        : 'bg-slate-50 border-slate-200 text-slate-600 hover:bg-slate-100'
                                                                }`}
                                                            >
                                                                <p className={`font-bold text-[11px] ${isMe ? 'text-white' : 'text-[#0F2557]'}`}>
                                                                    Trả lời {msg.replyTo.senderName}
                                                                </p>
                                                                <p className="truncate text-[11.5px] opacity-90">{msg.replyTo.content}</p>
                                                            </button>
                                                        )}

                                                        {/* Attachment: IMAGE */}
                                                        {msg.messageType === 'IMAGE' && msg.attachmentUrl && (
                                                            <button
                                                                type="button"
                                                                onClick={() =>
                                                                    setLightboxImage({
                                                                        url: msg.attachmentUrl,
                                                                        name: msg.attachmentName,
                                                                        senderName: msg.senderName,
                                                                    })
                                                                }
                                                                className="block rounded-xl overflow-hidden border border-black/10 max-w-xs sm:max-w-sm cursor-pointer hover:opacity-95 transition-opacity"
                                                            >
                                                                <img
                                                                    src={msg.attachmentUrl}
                                                                    alt={msg.attachmentName || 'Hình ảnh'}
                                                                    className="max-h-72 w-auto object-contain bg-slate-900/5"
                                                                />
                                                            </button>
                                                        )}

                                                        {/* Attachment: FILE */}
                                                        {msg.messageType === 'FILE' && msg.attachmentUrl && (
                                                            <a
                                                                href={msg.attachmentUrl}
                                                                target="_blank"
                                                                rel="noreferrer"
                                                                download={msg.attachmentName || 'file'}
                                                                className={`flex items-center gap-2.5 p-2.5 rounded-xl border transition-colors ${
                                                                    isMe
                                                                        ? 'bg-white/10 border-white/20 text-white hover:bg-white/15'
                                                                        : 'bg-slate-50 border-slate-200 text-slate-800 hover:bg-blue-50/50'
                                                                }`}
                                                            >
                                                                <div
                                                                    className={`size-9 rounded-lg flex items-center justify-center shrink-0 ${
                                                                        isMe ? 'bg-white/15 text-white' : 'bg-blue-50 text-[#1E3A8A]'
                                                                    }`}
                                                                >
                                                                    <FileText size={17} />
                                                                </div>
                                                                <div className="min-w-0 flex-1">
                                                                    <p className="text-xs font-bold truncate">{msg.attachmentName || 'Tệp đính kèm'}</p>
                                                                    <p className={`text-[10.5px] tabular-nums ${isMe ? 'text-blue-200' : 'text-slate-500'}`}>
                                                                        {formatFileSize(msg.attachmentSize)}
                                                                    </p>
                                                                </div>
                                                                <Download size={14} className="shrink-0 opacity-80" />
                                                            </a>
                                                        )}

                                                        {/* POLL Card */}
                                                        {msg.messageType === 'POLL' && msg.poll ? (
                                                            <div
                                                                className={`w-72 sm:w-80 rounded-xl p-3 space-y-2.5 border ${
                                                                    isMe
                                                                        ? 'bg-white text-slate-800 border-white/20'
                                                                        : 'bg-slate-50/80 text-slate-800 border-slate-200'
                                                                }`}
                                                            >
                                                                <div className="flex items-start justify-between gap-2">
                                                                    <div className="space-y-0.5">
                                                                        <span className="inline-flex items-center gap-1 text-[10.5px] font-bold text-[#1E3A8A]">
                                                                            <BarChart3 size={12} />
                                                                            <span>
                                                                                Bình chọn • {msg.poll.allowMultiple ? 'Chọn nhiều' : 'Chọn một'}
                                                                            </span>
                                                                        </span>
                                                                        <p className="text-xs font-bold text-slate-900 leading-snug">
                                                                            {msg.poll.question}
                                                                        </p>
                                                                    </div>
                                                                    {msg.poll.isClosed && (
                                                                        <span className="px-2 py-0.5 rounded-full bg-slate-200 text-slate-600 text-[10px] font-bold shrink-0">
                                                                            Đã đóng
                                                                        </span>
                                                                    )}
                                                                </div>

                                                                <div className="space-y-1.5">
                                                                    {(msg.poll.options || []).map((opt) => (
                                                                        <button
                                                                            key={opt.id}
                                                                            type="button"
                                                                            disabled={msg.poll.isClosed}
                                                                            onClick={() => handleVotePoll(msg.poll.id, opt.id)}
                                                                            title={(opt.voterNames || []).length > 0 ? `Đã chọn: ${opt.voterNames.join(', ')}` : 'Bấm để bình chọn'}
                                                                            className={`w-full text-left relative rounded-lg border overflow-hidden transition-colors cursor-pointer disabled:cursor-default ${
                                                                                opt.votedByMe
                                                                                    ? 'border-blue-500 bg-blue-50/50'
                                                                                    : 'border-slate-200 bg-white hover:border-blue-300'
                                                                            }`}
                                                                        >
                                                                            <div
                                                                                className={`absolute inset-y-0 left-0 transition-transform origin-left duration-200 ${
                                                                                    opt.votedByMe ? 'bg-blue-200/55' : 'bg-slate-200/50'
                                                                                }`}
                                                                                style={{
                                                                                    width: '100%',
                                                                                    transform: `scaleX(${(opt.percent || 0) / 100})`,
                                                                                }}
                                                                            />
                                                                            <div className="relative px-2.5 py-2 flex items-center justify-between gap-2 text-xs">
                                                                                <span className="flex items-center gap-1.5 min-w-0 font-medium text-slate-800">
                                                                                    <span
                                                                                        className={`size-4 rounded-full border flex items-center justify-center shrink-0 ${
                                                                                            opt.votedByMe
                                                                                                ? 'bg-[#0F2557] border-[#0F2557] text-white'
                                                                                                : 'bg-white border-slate-300'
                                                                                        }`}
                                                                                    >
                                                                                        {opt.votedByMe && <Check size={10} />}
                                                                                    </span>
                                                                                    <span className="truncate">{opt.optionText}</span>
                                                                                </span>
                                                                                <span className="text-[11px] font-bold text-slate-600 tabular-nums shrink-0">
                                                                                    {opt.voteCount} ({opt.percent}%)
                                                                                </span>
                                                                            </div>
                                                                        </button>
                                                                    ))}
                                                                </div>

                                                                <div className="flex items-center justify-between pt-1 text-[11px] text-slate-500 tabular-nums">
                                                                    <span>{msg.poll.totalVoters || 0} người tham gia ({msg.poll.totalVotes || 0} lượt)</span>
                                                                    {!msg.poll.isClosed &&
                                                                        (String(msg.poll.createdBy) === String(currentUserId) || group.canManageMembers) && (
                                                                            <button
                                                                                type="button"
                                                                                onClick={() => handleClosePoll(msg.poll.id)}
                                                                                className="font-bold text-rose-600 hover:underline cursor-pointer"
                                                                            >
                                                                                Đóng bình chọn
                                                                            </button>
                                                                        )}
                                                                </div>
                                                            </div>
                                                        ) : (
                                                            /* Text Content (hide default placeholder when pure image/file) */
                                                            !(
                                                                (msg.messageType === 'IMAGE' && msg.content === '[Hình ảnh]') ||
                                                                (msg.messageType === 'FILE' && msg.content === msg.attachmentName)
                                                            ) &&
                                                            (msg.isAi ? (
                                                                <div className="prose prose-sm max-w-none text-[13px] leading-relaxed text-slate-800 prose-p:my-1 prose-ul:my-1 prose-ol:my-1 prose-li:my-0.5 prose-strong:text-slate-900 prose-hr:my-2 prose-hr:border-indigo-200/80 prose-code:text-[#0F2557] prose-code:bg-white/80 prose-code:px-1 prose-code:py-0.5 prose-code:rounded">
                                                                    <ReactMarkdown>{msg.content || ''}</ReactMarkdown>
                                                                </div>
                                                            ) : (
                                                                <div className="whitespace-pre-wrap break-words">
                                                                    {renderMessageText(msg.content, isMe, msg.isAi)}
                                                                </div>
                                                            ))
                                                        )}

                                                        {/* Timestamp inside bubble footer */}
                                                        <div
                                                            className={`text-[10px] tabular-nums flex items-center justify-end gap-1 ${
                                                                isMe ? 'text-blue-200/85' : 'text-slate-400'
                                                            }`}
                                                        >
                                                            <span>{formatShortTime(msg.createdAt)}</span>
                                                        </div>
                                                    </div>
                                                )}

                                                {/* Hover Quick Action Bar (Zalo PC style) */}
                                                {!msg.isRecalled && (
                                                    <div className="chat-popover-anchor relative opacity-0 group-hover:opacity-100 focus-within:opacity-100 transition-opacity duration-150 flex items-center gap-0.5 bg-white border border-slate-200 rounded-xl p-0.5 shadow-sm shrink-0">
                                                        <button
                                                            type="button"
                                                            onClick={() =>
                                                                setReactionPickerMsgId(reactionPickerMsgId === msg.id ? null : msg.id)
                                                            }
                                                            title="Thả cảm xúc"
                                                            aria-label="Thả cảm xúc"
                                                            className="p-1.5 rounded-lg text-slate-500 hover:text-amber-600 hover:bg-amber-50 cursor-pointer"
                                                        >
                                                            <SmilePlus size={14} />
                                                        </button>
                                                        <button
                                                            type="button"
                                                            onClick={() => {
                                                                setReplyTarget(msg);
                                                                inputRef.current?.focus();
                                                            }}
                                                            title="Trả lời tin nhắn"
                                                            aria-label="Trả lời tin nhắn"
                                                            className="p-1.5 rounded-lg text-slate-500 hover:text-[#0F2557] hover:bg-blue-50 cursor-pointer"
                                                        >
                                                            <Reply size={14} />
                                                        </button>
                                                        {(!msg.privateUserId || msg.privateUserId === -1) && (
                                                            <button
                                                                type="button"
                                                                onClick={() => handleTogglePin(msg.id)}
                                                                title={msg.isPinned ? 'Bỏ ghim tin nhắn' : 'Ghim tin nhắn'}
                                                                aria-label={msg.isPinned ? 'Bỏ ghim tin nhắn' : 'Ghim tin nhắn'}
                                                                className="p-1.5 rounded-lg text-slate-500 hover:text-amber-700 hover:bg-amber-50 cursor-pointer"
                                                            >
                                                                {msg.isPinned ? <PinOff size={14} /> : <Pin size={14} />}
                                                            </button>
                                                        )}
                                                        {isMe && !msg.isAi && (
                                                            <button
                                                                type="button"
                                                                onClick={() => setActiveMenuId(activeMenuId === msg.id ? null : msg.id)}
                                                                title="Tùy chọn tin nhắn"
                                                                aria-label="Tùy chọn tin nhắn"
                                                                className="p-1.5 rounded-lg text-slate-500 hover:text-slate-800 hover:bg-slate-100 cursor-pointer"
                                                            >
                                                                <MoreVertical size={14} />
                                                            </button>
                                                        )}

                                                        {/* Quick Reaction Popover */}
                                                        {reactionPickerMsgId === msg.id && (
                                                            <div
                                                                className={`absolute bottom-full mb-1.5 ${
                                                                    isMe ? 'right-0' : 'left-0'
                                                                } bg-white border border-slate-200 rounded-full shadow-lg px-2 py-1 flex items-center gap-1 z-30`}
                                                            >
                                                                {QUICK_REACTIONS.map((em) => (
                                                                    <button
                                                                        key={em}
                                                                        type="button"
                                                                        onClick={() => handleToggleReaction(msg.id, em)}
                                                                        className="size-7 rounded-full hover:bg-slate-100 hover:scale-110 transition-transform text-base flex items-center justify-center cursor-pointer"
                                                                    >
                                                                        {em}
                                                                    </button>
                                                                ))}
                                                            </div>
                                                        )}

                                                        {/* Recall Dropdown */}
                                                        {activeMenuId === msg.id && (
                                                            <div
                                                                className={`absolute bottom-full mb-1.5 ${
                                                                    isMe ? 'right-0' : 'left-0'
                                                                } w-48 bg-white rounded-xl shadow-xl border border-slate-200 py-1 z-30`}
                                                            >
                                                                <button
                                                                    type="button"
                                                                    onClick={() => handleRecall(msg.id, 'EVERYONE')}
                                                                    className="w-full text-left px-3.5 py-2 text-xs font-semibold text-rose-600 hover:bg-rose-50 flex items-center gap-2 cursor-pointer"
                                                                >
                                                                    <Trash2 size={14} />
                                                                    <span>Thu hồi với mọi người</span>
                                                                </button>
                                                                <button
                                                                    type="button"
                                                                    onClick={() => handleRecall(msg.id, 'SENDER')}
                                                                    className="w-full text-left px-3.5 py-2 text-xs font-semibold text-slate-700 hover:bg-slate-50 flex items-center gap-2 cursor-pointer"
                                                                >
                                                                    <EyeOff size={14} />
                                                                    <span>Xóa ở phía bạn</span>
                                                                </button>
                                                            </div>
                                                        )}
                                                    </div>
                                                )}
                                            </div>

                                            {/* Reactions Pills Row */}
                                            {(msg.reactions || []).length > 0 && !msg.isRecalled && (
                                                <div className={`flex flex-wrap gap-1 mt-1 px-0.5 ${isMe ? 'justify-end' : 'justify-start'}`}>
                                                    {msg.reactions.map((r) => (
                                                        <button
                                                            key={r.emoji}
                                                            type="button"
                                                            onClick={() => handleToggleReaction(msg.id, r.emoji)}
                                                            title={(r.userNames || []).join(', ')}
                                                            className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-bold border transition-colors cursor-pointer tabular-nums ${
                                                                r.reactedByMe
                                                                    ? 'bg-blue-50 text-[#0F2557] border-blue-300'
                                                                    : 'bg-white text-slate-600 border-slate-200 hover:bg-slate-50'
                                                            }`}
                                                        >
                                                            <span>{r.emoji}</span>
                                                            <span>{r.count}</span>
                                                        </button>
                                                    ))}
                                                </div>
                                            )}
                                        </div>
                                    </div>
                                </React.Fragment>
                            );
                        })
                    )}

                    {/* Seen Avatars Row (Zalo PC style) */}
                    {seenByOthers.length > 0 && (
                        <div className="flex items-center justify-end gap-1 pt-1 pr-2">
                            <span className="text-[10.5px] text-slate-400 mr-1">Đã xem</span>
                            <div className="flex -space-x-1.5">
                                {seenByOthers.slice(0, 5).map((m) => (
                                    <div
                                        key={m.userId}
                                        title={`Đã xem bởi ${m.hoTen}`}
                                        className="size-4.5 rounded-full bg-[#0F2557] text-white text-[9px] font-bold flex items-center justify-center ring-2 ring-slate-100 overflow-hidden"
                                    >
                                        {m.avatarUrl ? (
                                            <img src={m.avatarUrl} alt={m.hoTen} className="size-full object-cover" />
                                        ) : (
                                            (m.hoTen || 'U').charAt(0).toUpperCase()
                                        )}
                                    </div>
                                ))}
                                {seenByOthers.length > 5 && (
                                    <span className="size-4.5 rounded-full bg-slate-300 text-slate-700 text-[9px] font-bold flex items-center justify-center ring-2 ring-slate-100 tabular-nums">
                                        +{seenByOthers.length - 5}
                                    </span>
                                )}
                            </div>
                        </div>
                    )}

                    {/* AI Thinking Indicator (@AI-pv / @AI-pl) */}
                    {aiThinkingLabel && (
                        <div className="flex items-center gap-2 px-3 py-1.5 text-xs text-[#0F2557]">
                            <span className="size-6 rounded-full bg-indigo-100 text-indigo-700 border border-indigo-200 flex items-center justify-center shrink-0">
                                <Bot size={13} />
                            </span>
                            <span className="inline-flex gap-0.5">
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse" />
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse [animation-delay:150ms]" />
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse [animation-delay:300ms]" />
                            </span>
                            <span>
                                <strong>{aiThinkingLabel}</strong> đang phân tích và tổng hợp dữ liệu...
                            </span>
                        </div>
                    )}

                    {/* Typing Indicator */}
                    {typingNames.length > 0 && (
                        <div className="flex items-center gap-2 px-3 py-1 text-xs text-slate-500">
                            <span className="inline-flex gap-0.5">
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse" />
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse [animation-delay:150ms]" />
                                <span className="size-1.5 rounded-full bg-[#1E3A8A] animate-pulse [animation-delay:300ms]" />
                            </span>
                            <span>
                                <strong className="text-slate-700">{typingNames.slice(0, 2).join(', ')}</strong>
                                {typingNames.length > 2 ? ` và ${typingNames.length - 2} người khác` : ''} đang soạn tin...
                            </span>
                        </div>
                    )}

                    <div ref={messagesEndRef} />

                    {/* Floating Scroll to Bottom button */}
                    {showScrollBottom && (
                        <button
                            type="button"
                            onClick={() => scrollToBottom(true)}
                            aria-label="Cuộn xuống tin nhắn mới nhất"
                            className="sticky bottom-3 left-full -translate-x-2 size-9 rounded-full bg-white hover:bg-slate-50 border border-slate-200 shadow-md text-[#0F2557] flex items-center justify-center cursor-pointer z-20"
                        >
                            <ArrowDown size={16} />
                        </button>
                    )}
                </div>

                {/* 5. Composer Area (Zalo PC Multi-tool Bar + Paste Screenshot + @Mention + AI) */}
                <div className="bg-white border-t border-slate-200 shrink-0 z-10 relative">
                    {/* Reply preview bar */}
                    {replyTarget && (
                        <div className="px-4 py-2 bg-blue-50/70 border-b border-blue-200/70 flex items-center justify-between gap-2 text-xs">
                            <div className="flex items-center gap-2 min-w-0">
                                <Reply size={14} className="text-[#1E3A8A] shrink-0" />
                                <div className="min-w-0">
                                    <p className="font-bold text-[#0F2557] text-[11px]">
                                        Đang trả lời {replyTarget.senderName}
                                    </p>
                                    <p className="text-slate-600 truncate text-[11.5px]">{replyTarget.content}</p>
                                </div>
                            </div>
                            <button
                                type="button"
                                onClick={() => setReplyTarget(null)}
                                aria-label="Hủy trả lời"
                                className="p-1 text-slate-400 hover:text-slate-700 rounded-lg cursor-pointer"
                            >
                                <X size={14} />
                            </button>
                        </div>
                    )}

                    {/* Pending attachment preview */}
                    {(pendingAttachment || uploadingFile) && (
                        <div className="px-4 py-2 bg-slate-50 border-b border-slate-200 flex items-center justify-between gap-3 text-xs">
                            {uploadingFile ? (
                                <div className="flex items-center gap-2 text-slate-600">
                                    <Loader2 size={14} className="animate-spin text-[#1E3A8A]" />
                                    <span>Đang tải tệp đính kèm lên...</span>
                                </div>
                            ) : (
                                <>
                                    <div className="flex items-center gap-2.5 min-w-0">
                                        {pendingAttachment.messageType === 'IMAGE' ? (
                                            <img
                                                src={pendingAttachment.url}
                                                alt={pendingAttachment.name}
                                                className="size-11 rounded-lg object-cover border border-slate-200 shrink-0"
                                            />
                                        ) : (
                                            <div className="size-10 rounded-lg bg-blue-50 text-[#1E3A8A] flex items-center justify-center shrink-0">
                                                <FileText size={18} />
                                            </div>
                                        )}
                                        <div className="min-w-0">
                                            <p className="font-bold text-slate-800 truncate">{pendingAttachment.name}</p>
                                            <p className="text-[11px] text-slate-500 tabular-nums">
                                                {formatFileSize(pendingAttachment.size)} • Sẵn sàng gửi
                                            </p>
                                        </div>
                                    </div>
                                    <button
                                        type="button"
                                        onClick={() => setPendingAttachment(null)}
                                        aria-label="Xóa tệp đính kèm"
                                        className="p-1.5 text-slate-400 hover:text-rose-600 rounded-lg cursor-pointer"
                                    >
                                        <X size={15} />
                                    </button>
                                </>
                            )}
                        </div>
                    )}

                    {/* Toolbar Row */}
                    <div className="px-3 py-1.5 border-b border-slate-100 flex items-center justify-between gap-2 flex-wrap">
                        <div className="flex items-center gap-1 chat-popover-anchor relative">
                            <input
                                ref={imageInputRef}
                                type="file"
                                accept="image/png,image/jpeg,image/webp,image/gif"
                                className="hidden"
                                onChange={(e) => {
                                    const f = e.target.files?.[0];
                                    if (f) handleUploadSelectedFile(f);
                                    e.target.value = '';
                                }}
                            />
                            <input
                                ref={fileInputRef}
                                type="file"
                                className="hidden"
                                onChange={(e) => {
                                    const f = e.target.files?.[0];
                                    if (f) handleUploadSelectedFile(f);
                                    e.target.value = '';
                                }}
                            />
                            <button
                                type="button"
                                disabled={uploadingFile}
                                onClick={() => imageInputRef.current?.click()}
                                title="Gửi hình ảnh (hoặc Ctrl+V để dán ảnh chụp màn hình)"
                                aria-label="Gửi hình ảnh"
                                className="p-1.5 rounded-lg text-slate-600 hover:text-[#0F2557] hover:bg-slate-100 transition-colors cursor-pointer"
                            >
                                <ImageIcon size={17} />
                            </button>
                            <button
                                type="button"
                                disabled={uploadingFile}
                                onClick={() => fileInputRef.current?.click()}
                                title="Đính kèm tệp tài liệu (tối đa 15MB)"
                                aria-label="Đính kèm tệp tài liệu"
                                className="p-1.5 rounded-lg text-slate-600 hover:text-[#0F2557] hover:bg-slate-100 transition-colors cursor-pointer"
                            >
                                <Paperclip size={17} />
                            </button>
                            <button
                                type="button"
                                onClick={() => setIsCreatePollOpen(true)}
                                title="Tạo cuộc bình chọn (Poll)"
                                aria-label="Tạo cuộc bình chọn"
                                className="p-1.5 rounded-lg text-slate-600 hover:text-[#0F2557] hover:bg-slate-100 transition-colors cursor-pointer"
                            >
                                <BarChart3 size={17} />
                            </button>
                            <button
                                type="button"
                                onClick={() => setShowEmojiPicker((v) => !v)}
                                title="Chọn biểu tượng cảm xúc"
                                aria-label="Chọn biểu tượng cảm xúc"
                                className={`p-1.5 rounded-lg transition-colors cursor-pointer ${
                                    showEmojiPicker ? 'bg-blue-50 text-[#0F2557]' : 'text-slate-600 hover:text-[#0F2557] hover:bg-slate-100'
                                }`}
                            >
                                <Smile size={17} />
                            </button>

                            {showEmojiPicker && (
                                <div className="absolute bottom-full left-0 mb-2 bg-white border border-slate-200 rounded-2xl shadow-xl p-2.5 grid grid-cols-8 gap-1 w-64 z-30">
                                    {EMOJI_GRID.map((em) => (
                                        <button
                                            key={em}
                                            type="button"
                                            onClick={() => {
                                                setInputValue((prev) => prev + em);
                                                inputRef.current?.focus();
                                            }}
                                            className="size-7 rounded-lg hover:bg-slate-100 text-base flex items-center justify-center cursor-pointer"
                                        >
                                            {em}
                                        </button>
                                    ))}
                                </div>
                            )}
                        </div>

                        {/* Quick AI triggers */}
                        <div className="flex items-center gap-1.5 text-[11px]">
                            <button
                                type="button"
                                onClick={() => insertQuickAi('@AI-pl')}
                                className="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-emerald-50 hover:bg-emerald-100 text-emerald-800 border border-emerald-200 font-bold cursor-pointer"
                                title="Gọi Trợ lý AI trả lời công khai cho cả nhóm"
                            >
                                <Bot size={12} />
                                <span>@AI-pl</span>
                            </button>
                            <button
                                type="button"
                                onClick={() => insertQuickAi('@AI-pv')}
                                className="inline-flex items-center gap-1 px-2 py-1 rounded-lg bg-amber-50 hover:bg-amber-100 text-amber-800 border border-amber-200 font-bold cursor-pointer"
                                title="Gọi Trợ lý AI trả lời riêng tư (chỉ mình bạn thấy)"
                            >
                                <Lock size={11} />
                                <span>@AI-pv</span>
                            </button>
                        </div>
                    </div>

                    {/* @Mention Autocomplete Popover */}
                    {showMentionOptions && filteredMentions.length > 0 && (
                        <div className="absolute bottom-full mb-2 left-4 bg-white border border-slate-200 shadow-xl rounded-xl overflow-hidden z-40 min-w-[290px] max-h-64 overflow-y-auto custom-scrollbar">
                            <div className="px-3 py-1.5 bg-slate-50 border-b border-slate-100 text-[11px] font-bold text-slate-500 sticky top-0">
                                Gắn thẻ thành viên hoặc gọi AI
                            </div>
                            {filteredMentions.map((mention, idx) => (
                                <button
                                    key={mention.id}
                                    type="button"
                                    onClick={() => insertMention(mention)}
                                    onMouseEnter={() => setSelectedMentionIdx(idx)}
                                    className={`w-full text-left px-3.5 py-2 border-b border-slate-50 transition-colors flex items-center gap-2.5 cursor-pointer ${
                                        selectedMentionIdx === idx ? 'bg-blue-50' : 'hover:bg-slate-50'
                                    }`}
                                >
                                    {mention.isAi ? (
                                        <Bot size={15} className={mention.id === 'ai-pv' ? 'text-amber-600' : 'text-emerald-600'} />
                                    ) : mention.id === 'all' ? (
                                        <Users size={15} className="text-[#1E3A8A]" />
                                    ) : (
                                        <div className="size-6 rounded-full bg-slate-200 text-slate-700 text-[11px] font-bold flex items-center justify-center shrink-0">
                                            {mention.name.charAt(0).toUpperCase()}
                                        </div>
                                    )}
                                    <div className="min-w-0">
                                        <p className="text-xs font-bold text-slate-900 truncate">@{mention.name}</p>
                                        <p className="text-[11px] text-slate-500 truncate">
                                            {mention.isAi || mention.id === 'all' ? mention.label : mention.role}
                                        </p>
                                    </div>
                                </button>
                            ))}
                        </div>
                    )}

                    {/* Input + Send */}
                    <form onSubmit={handleSendMessage} className="px-4 py-3 flex items-center gap-2.5 pr-16">
                        <div className="relative flex-1 bg-slate-50 border border-slate-200 rounded-xl focus-within:bg-white focus-within:border-[#1E3A8A] focus-within:ring-2 focus-within:ring-blue-500/15 transition-colors flex items-center overflow-hidden">
                            <div
                                ref={highlightRef}
                                className="absolute inset-0 px-3.5 py-2.5 text-sm text-slate-800 whitespace-pre overflow-hidden pointer-events-none"
                                style={{ fontFamily: 'inherit' }}
                                aria-hidden="true"
                            >
                                {renderHighlightedInput(inputValue)}
                            </div>
                            <input
                                ref={inputRef}
                                type="text"
                                value={inputValue}
                                onChange={handleInputChange}
                                onKeyDown={handleKeyDown}
                                onPaste={handleInputPaste}
                                onScroll={(e) => {
                                    if (highlightRef.current) highlightRef.current.scrollLeft = e.target.scrollLeft;
                                }}
                                placeholder={`Nhắn tin tới ${group.name}... (Gõ @ để gắn thẻ / gọi AI, Ctrl+V dán ảnh)`}
                                className={`w-full px-3.5 py-2.5 bg-transparent outline-none border-none text-sm relative z-10 ${
                                    inputValue ? 'text-transparent' : 'text-slate-800 placeholder:text-slate-400'
                                }`}
                                style={{ caretColor: '#0F2557' }}
                            />
                        </div>
                        <button
                            type="submit"
                            disabled={(!inputValue.trim() && !pendingAttachment) || uploadingFile}
                            aria-label="Gửi tin nhắn"
                            className="size-10 bg-[#0F2557] hover:bg-blue-900 disabled:bg-slate-300 text-white rounded-xl flex items-center justify-center transition-colors shadow-2xs shrink-0 cursor-pointer disabled:cursor-not-allowed"
                        >
                            <Send size={17} />
                        </button>
                    </form>
                </div>
            </div>

            {/* Right Pane: Zalo PC Group Info Sidebar */}
            {showRightPanel && (
                <div className="hidden xl:flex h-full">
                    <ChatRightSidebar
                        group={group}
                        members={members}
                        pinnedMessages={pinnedMessages}
                        media={media}
                        currentUserId={currentUserId}
                        onClose={() => setShowRightPanel(false)}
                        onOpenAddMembers={() => setIsAddMembersOpen(true)}
                        onRequestRemoveMember={(m) =>
                            setConfirmAction({ type: 'REMOVE_MEMBER', group, member: m })
                        }
                        onRequestLeaveGroup={() => setConfirmAction({ type: 'LEAVE_GROUP', group })}
                        onRequestDisbandGroup={() => setConfirmAction({ type: 'DISBAND_GROUP', group })}
                        onJumpToMessage={jumpToMessage}
                        onOpenImage={setLightboxImage}
                        onOpenProjectDetail={handleOpenProjectDetail}
                        onTogglePinGroup={onTogglePinGroup}
                    />
                </div>
            )}

            {/* Overlay Right Drawer for screens < xl */}
            {showRightPanel && (
                <div
                    onClick={() => setShowRightPanel(false)}
                    className="xl:hidden absolute inset-0 bg-slate-900/30 z-30 flex justify-end"
                >
                    <div onClick={(e) => e.stopPropagation()} className="h-full shadow-2xl">
                        <ChatRightSidebar
                            group={group}
                            members={members}
                            pinnedMessages={pinnedMessages}
                            media={media}
                            currentUserId={currentUserId}
                            onClose={() => setShowRightPanel(false)}
                            onOpenAddMembers={() => setIsAddMembersOpen(true)}
                            onRequestRemoveMember={(m) =>
                                setConfirmAction({ type: 'REMOVE_MEMBER', group, member: m })
                            }
                            onRequestLeaveGroup={() => setConfirmAction({ type: 'LEAVE_GROUP', group })}
                            onRequestDisbandGroup={() => setConfirmAction({ type: 'DISBAND_GROUP', group })}
                            onJumpToMessage={(id) => {
                                setShowRightPanel(false);
                                jumpToMessage(id);
                            }}
                            onOpenImage={setLightboxImage}
                            onOpenProjectDetail={handleOpenProjectDetail}
                            onTogglePinGroup={onTogglePinGroup}
                        />
                    </div>
                </div>
            )}

            {/* Modals */}
            <AddChatMembersModal
                isOpen={isAddMembersOpen}
                onClose={() => setIsAddMembersOpen(false)}
                group={group}
                onAdded={() => {
                    refreshSidebarData(group.id);
                    onGroupListRefresh?.();
                }}
            />

            <CreatePollModal
                isOpen={isCreatePollOpen}
                onClose={() => setIsCreatePollOpen(false)}
                group={group}
                onCreated={() => onGroupListRefresh?.()}
            />

            <ImageLightboxModal image={lightboxImage} onClose={() => setLightboxImage(null)} />

            <ConfirmChatActionModal
                actionState={confirmAction}
                busy={confirmBusy}
                onClose={() => setConfirmAction(null)}
                onConfirm={handleConfirmGroupAction}
            />
        </div>
    );
}
