import React, { useState, useEffect, useMemo, useCallback, useRef } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate, useSearchParams, useLocation } from 'react-router-dom';
import {
  FolderGit2,
  GitBranch,
  Kanban,
  Palette,
  Layers,
  Award,
  RefreshCw,
  AlertTriangle,
  CheckCircle2,
  UserCheck,
  Calendar,
  Eye,
  Search,
  X,
  Activity,
  ShieldCheck,
  Clock,
  Plus,
  Edit3,
  Trash2,
  Flag,
  ExternalLink,
  Lock,
  TrendingUp,
  Users2,
  MessageSquare,
  MessageSquarePlus,
  Loader2,
  Star,
  Video,
  Briefcase,
  CheckSquare,
} from 'lucide-react';
import { MotionConfig, motion, AnimatePresence } from 'framer-motion';
import { ResponsiveContainer, PieChart, Pie, Cell, Tooltip } from 'recharts';
import api from '../../services/api';
import { chatService } from '../../services/chat.service';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../components/common/Toast';
import MyTechProfileTab from './components/MyTechProfileTab';
import MyPerformanceCareerTab from './components/MyPerformanceCareerTab';
import MySprintTasksTab from './components/MySprintTasksTab';
import ProjectDetailModal from './components/ProjectDetailModal';
import WorklogModal from './components/WorklogModal';
import SelfReviewModal from './components/SelfReviewModal';
import TechReviewDetailModal from './components/TechReviewDetailModal';
import TechMonthPicker from './components/TechMonthPicker';
import MentorshipCheckinModal from './components/MentorshipCheckinModal';
import MentorshipDetailModal from './components/MentorshipDetailModal';
import MentorshipGraduationProposalModal from './components/MentorshipGraduationProposalModal';
import {
  PROJECT_STATUS_CONFIG,
  PROJECT_ROLE_LABELS,
  WORKLOG_TYPE_CONFIG,
  WORKLOG_STATUS_CONFIG,
  inferWorklogTypeFromTask,
  formatDateVN,
  formatHours,
  getCurrentMonthStr,
  formatMonthShortVN,
  computeTimelineHealth,
  scrollElementIntoViewCleanly,
  matchWorklogFromFocusRequest,
  sortProjectsByPriority,
} from './techHelpers';
import {
  isMatchingLiveNotificationNavToken,
  clearLiveNotificationNavToken,
} from '../../utils/notificationUtils';

const SLICE_PALETTE = ['#1E3A8A', '#2563EB', '#0284C7', '#0D9488', '#EA580C'];

function WorkloadDonutTooltip({ active, payload }) {
  if (!active || !payload || !payload.length) return null;
  const d = payload[0].payload;
  return (
    <div className="bg-[#0F2557] text-white px-3 py-2 rounded-xl shadow-lg border border-blue-800 text-xs tabular max-w-xs">
      <p className="font-bold truncate">{d.label}</p>
      <p className="text-blue-100 mt-0.5">
        Tỷ trọng công suất: <strong className="text-white">{d.value}%</strong>
      </p>
    </div>
  );
}

const VALID_TABS = ['projects', 'tasks', 'timesheet', 'profile', 'reviews'];

export default function MyTechProjectsPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const location = useLocation();
  const toast = useToast();
  const toastRef = useRef(toast);
  toastRef.current = toast;

  const initialTabFromQuery = VALID_TABS.includes(searchParams.get('tab'))
    ? searchParams.get('tab')
    : 'projects';
  const queryMonthInit = searchParams.get('month');
  const initialMonthFromQuery =
    queryMonthInit && /^\d{4}-\d{2}$/.test(queryMonthInit)
      ? queryMonthInit
      : getCurrentMonthStr();

  const [activeTab, setActiveTab] = useState(initialTabFromQuery); // 'projects' | 'timesheet' | 'profile' | 'reviews'
  const [projects, setProjects] = useState([]);
  const [myProfile, setMyProfile] = useState(null);
  const [selectedMonth, setSelectedMonth] = useState(initialMonthFromQuery);
  const selectedMonthRef = useRef(selectedMonth);
  selectedMonthRef.current = selectedMonth;
  const [worklogSummary, setWorklogSummary] = useState(null);
  const [myPerfOverview, setMyPerfOverview] = useState(null);
  const [availableSkills, setAvailableSkills] = useState([]);
  const [myMentorshipPrograms, setMyMentorshipPrograms] = useState([]);
  const [myTechInterviews, setMyTechInterviews] = useState([]);
  const [myTasksSummary, setMyTasksSummary] = useState({ open: 0, total: 0 });
  const [interviewActionBusyId, setInterviewActionBusyId] = useState(null);
  const [interviewFeedbackTarget, setInterviewFeedbackTarget] = useState(null);
  const [interviewFeedbackForm, setInterviewFeedbackForm] = useState({ score: '80', recommendation: 'PASS', comments: '' });
  const [interviewCompleteTarget, setInterviewCompleteTarget] = useState(null);
  const [interviewConclusionText, setInterviewConclusionText] = useState('');
  const [viewingMentorship, setViewingMentorship] = useState(null);
  const [checkinTarget, setCheckinTarget] = useState(null); // { program, openAdd }
  const [proposingGraduationTarget, setProposingGraduationTarget] = useState(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [lastUpdated, setLastUpdated] = useState(null);
  const lastFetchTimeRef = useRef(0);

  const [keyword, setKeyword] = useState('');
  const [selectedDetailProject, setSelectedDetailProject] = useState(null);
  const [selfReviewTarget, setSelfReviewTarget] = useState(null);
  const [selectedReviewDetail, setSelectedReviewDetail] = useState(null);
  const [focusWorklogRequest, setFocusWorklogRequest] = useState(null);
  const [focusReviewRequest, setFocusReviewRequest] = useState(null);
  const [highlightState, setHighlightState] = useState(null);
  const highlightedWorklogId = highlightState?.id || null;
  const myWorklogTableRef = useRef(null);
  const lastAppliedFocusRef = useRef(0);
  const lastScrolledFocusRef = useRef(0);

  // Worklog Modal & Filters state
  const [isWorklogModalOpen, setIsWorklogModalOpen] = useState(false);
  const [worklogInitialProjectId, setWorklogInitialProjectId] = useState(null);
  const [worklogInitialPreset, setWorklogInitialPreset] = useState(null);
  const [creatingChatProjectId, setCreatingChatProjectId] = useState(null);
  const [editingWorklog, setEditingWorklog] = useState(null);
  const [tasksRefreshSignal, setTasksRefreshSignal] = useState(0);
  const [wlProjectFilter, setWlProjectFilter] = useState('');
  const [wlStatusFilter, setWlStatusFilter] = useState('');
  const [wlMonthOnly, setWlMonthOnly] = useState(true);
  const [deleteWorklogTarget, setDeleteWorklogTarget] = useState(null);
  const [deletingWorklog, setDeletingWorklog] = useState(false);

  const loadAllData = useCallback(async ({ manual = false, quiet = false } = {}) => {
    try {
      if (manual) setRefreshing(true);
      else if (!quiet) setLoading(true);
      if (!quiet) setErrorMsg('');

      const activeMonth = selectedMonthRef.current || getCurrentMonthStr();
      const [projRes, profRes, wlRes, perfRes, skillsRes, mentorRes, interviewsRes, myTasksRes] = await Promise.all([
        api.get('/api/tech/projects/my-projects'),
        api.get('/api/tech/skills/my-profile'),
        api.get('/api/tech/worklogs/my', { params: { month: activeMonth } }),
        api.get('/api/tech/reviews/my'),
        api.get('/api/tech/skills'),
        api.get('/api/tech/mentorship/my-programs').catch(() => ({ data: { data: [] } })),
        api.get('/api/tech-hr/my-interviews').catch(() => ({ data: { data: [] } })),
        api.get('/api/tech-sales/my-tasks').catch(() => ({ data: { data: [] } })),
      ]);

      const freshProjects = projRes.data?.data || [];
      setProjects(freshProjects);
      setSelectedDetailProject((prev) =>
        prev ? freshProjects.find((p) => String(p.id) === String(prev.id)) || prev : prev
      );
      setMyProfile(profRes.data?.data || null);
      setWorklogSummary(wlRes.data?.data || null);
      setMyPerfOverview(perfRes.data?.data || null);
      setAvailableSkills(skillsRes.data?.data || []);
      setMyMentorshipPrograms(mentorRes.data?.data || []);
      setMyTechInterviews(interviewsRes.data?.data || []);
      const taskList = myTasksRes.data?.data || [];
      setMyTasksSummary({ open: taskList.filter((t) => t.status !== 'DONE').length, total: taskList.length });
      setLastUpdated(new Date());
      lastFetchTimeRef.current = Date.now();
    } catch (err) {
      console.error('Lỗi tải dữ liệu dự án cá nhân:', err);
      const msg = err.response?.data?.message || 'Không thể tải dữ liệu dự án và hồ sơ năng lực của bạn.';
      if (!quiet) setErrorMsg(msg);
      toastRef.current?.show('Lỗi tải dữ liệu', msg, 'error');
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, []);

  const handleMonthChange = useCallback(async (newMonth) => {
    const safeMonth = newMonth || getCurrentMonthStr();
    selectedMonthRef.current = safeMonth;
    setSelectedMonth(safeMonth);
    try {
      const wlRes = await api.get('/api/tech/worklogs/my', { params: { month: safeMonth } });
      setWorklogSummary(wlRes.data?.data || null);
      lastFetchTimeRef.current = Date.now();
    } catch (err) {
      toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể tải nhật ký giờ công theo tháng', 'error');
    }
  }, []);

  const handleSelectTab = useCallback(
    (tabId) => {
      const nextTab = VALID_TABS.includes(tabId) ? tabId : 'projects';
      setActiveTab(nextTab);
      const nextParams = new URLSearchParams();
      if (nextTab !== 'projects') nextParams.set('tab', nextTab);
      setSearchParams(nextParams, { replace: true });
      if (Date.now() - lastFetchTimeRef.current > 1500) {
        loadAllData({ quiet: true });
      }
    },
    [setSearchParams, loadAllData]
  );

  const handleFocusHandled = useCallback(
    (handledToken) => {
      clearLiveNotificationNavToken(handledToken);
      if (
        searchParams.has('worklogId') ||
        searchParams.has('userId') ||
        searchParams.has('reviewId') ||
        location.state?.fromNotificationAt
      ) {
        const cleaned = new URLSearchParams(searchParams);
        cleaned.delete('worklogId');
        cleaned.delete('userId');
        cleaned.delete('reviewId');
        const cleanSearch = cleaned.toString();
        navigate(
          { pathname: location.pathname, search: cleanSearch ? `?${cleanSearch}` : '' },
          { replace: true, state: null }
        );
      }
    },
    [searchParams, location.pathname, location.state, navigate]
  );

  // Đồng bộ URL query (?tab=timesheet&worklogId=..., ?tab=reviews&reviewId=..., hoặc ?tab=profile / projects) CHỈ khi bấm "Xem chi tiết" từ Thông báo
  useEffect(() => {
    const queryTab = searchParams.get('tab');
    const queryWorklogId = searchParams.get('worklogId');
    const queryUserId = searchParams.get('userId');
    const queryReviewId = searchParams.get('reviewId');
    const queryMonth = searchParams.get('month');
    const fromNotifAt = location.state?.fromNotificationAt;
    const isLiveNotifClick = isMatchingLiveNotificationNavToken(fromNotifAt);

    if (queryMonth && /^\d{4}-\d{2}$/.test(queryMonth) && queryMonth !== selectedMonthRef.current) {
      selectedMonthRef.current = queryMonth;
      setSelectedMonth(queryMonth);
    }

    if (queryTab && VALID_TABS.includes(queryTab)) {
      setActiveTab(queryTab);
    }

    if (isLiveNotifClick) {
      if (queryTab === 'timesheet') {
        setFocusWorklogRequest({
          worklogId: queryWorklogId || null,
          requestedAt: fromNotifAt,
          notificationContent: location.state?.notificationContent || '',
        });
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true });
        }
      } else if (queryTab === 'reviews') {
        setFocusReviewRequest({
          reviewId: queryReviewId || null,
          requestedAt: fromNotifAt,
        });
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true });
        }
      } else {
        clearLiveNotificationNavToken(fromNotifAt);
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true });
        }
        if (queryWorklogId || queryUserId || queryReviewId || fromNotifAt) {
          const cleaned = new URLSearchParams(searchParams);
          cleaned.delete('worklogId');
          cleaned.delete('userId');
          cleaned.delete('reviewId');
          const cleanSearch = cleaned.toString();
          navigate(
            { pathname: location.pathname, search: cleanSearch ? `?${cleanSearch}` : '' },
            { replace: true, state: null }
          );
        }
      }
    } else if (queryWorklogId || queryUserId || queryReviewId || fromNotifAt) {
      // Sau F5 hoặc không bấm "Xem chi tiết": không tự cuộn và làm sạch tham số focus cũ trên URL
      const cleaned = new URLSearchParams(searchParams);
      cleaned.delete('worklogId');
      cleaned.delete('userId');
      cleaned.delete('reviewId');
      const cleanSearch = cleaned.toString();
      navigate(
        { pathname: location.pathname, search: cleanSearch ? `?${cleanSearch}` : '' },
        { replace: true, state: null }
      );
    }
  }, [searchParams, location.pathname, location.state, navigate, loadAllData]);

  useEffect(() => {
    loadAllData();
  }, [loadAllData]);

  // Đồng bộ dữ liệu Realtime qua WebSocket (Worklog đã duyệt/từ chối, kỹ năng mới xác thực, phân bổ dự án mới)
  useEffect(() => {
    let timerId = null;
    const scheduleQuietRefresh = () => {
      if (timerId) clearTimeout(timerId);
      timerId = setTimeout(() => {
        loadAllData({ quiet: true });
      }, 180);
    };

    const handleRealtimeNotification = (e) => {
      const detail = e?.detail || {};
      const notifType = String(detail.loai || '').toUpperCase();
      if (notifType === 'TECH_STAFFING_REQUEST_APPROVED') {
        toastRef.current?.show(
          detail.tieuDe || 'Yêu cầu xin cấp nhân sự đã được duyệt',
          detail.noiDung || 'Đội ngũ Kỹ thuật tham gia dự án của bạn vừa được bổ sung thành viên mới.',
          'success'
        );
      } else if (notifType === 'TECH_STAFFING_REQUEST_REJECTED') {
        toastRef.current?.show(
          detail.tieuDe || 'Yêu cầu xin cấp nhân sự chưa được duyệt',
          detail.noiDung || 'Quản lý Công nghệ đã phản hồi yêu cầu xin cấp nhân sự của bạn.',
          'warning'
        );
      }
      if (notifType.startsWith('TECH_') || notifType.startsWith('RECRUITMENT_')) {
        scheduleQuietRefresh();
      }
    };

    const handleTechSync = () => {
      scheduleQuietRefresh();
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible' && Date.now() - lastFetchTimeRef.current > 3000) {
        scheduleQuietRefresh();
      }
    };

    window.addEventListener('hrm:notification', handleRealtimeNotification);
    window.addEventListener('hrm:tech-sync', handleTechSync);
    window.addEventListener('hrm:recruitment-sync', handleTechSync);
    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      if (timerId) clearTimeout(timerId);
      window.removeEventListener('hrm:notification', handleRealtimeNotification);
      window.removeEventListener('hrm:tech-sync', handleTechSync);
      window.removeEventListener('hrm:recruitment-sync', handleTechSync);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [loadAllData]);

  const handleCreateProjectChat = async (project) => {
    if (!project?.id || creatingChatProjectId) return;
    try {
      setCreatingChatProjectId(project.id);
      const res = await chatService.createProjectGroup(project.id);
      const created = res?.data;
      if (created?.id) {
        setProjects((prev) =>
          prev.map((p) => (p.id === project.id ? { ...p, chatGroupId: created.id } : p))
        );
        window.dispatchEvent(new Event('chatRead'));
        const supCount = Number(created.supervisorsCount || 0);
        const projMemCount = Number(created.projectMembersCount || 0);
        toastRef.current?.show(
          created.alreadyExisted ? 'Đã đồng bộ nhóm thảo luận dự án' : 'Đã tạo nhóm thảo luận dự án',
          `Nhóm "${created.name}" đã sẵn sàng tại Tab Thảo luận (${projMemCount} thành viên dự án${
            supCount > 0 ? ` + ${supCount} quản lý Công nghệ giám sát` : ''
          }).`,
          'success'
        );
      }
    } catch (err) {
      toastRef.current?.show(
        'Không thể tạo nhóm thảo luận',
        err.response?.data?.message || 'Đã có lỗi xảy ra khi khởi tạo nhóm dự án.',
        'error'
      );
    } finally {
      setCreatingChatProjectId(null);
    }
  };

  useEffect(() => {
    if (!deleteWorklogTarget) return;
    document.body.style.overflow = 'hidden';
    return () => {
      setTimeout(() => {
        const remaining = document.querySelectorAll('[data-tech-modal="true"]');
        if (remaining.length === 0) {
          document.body.style.overflow = 'unset';
        }
      }, 50);
    };
  }, [deleteWorklogTarget, deletingWorklog]);

  const handleRespondTechInterview = async (interviewId, decision) => {
    setInterviewActionBusyId(interviewId);
    try {
      await api.post(`/api/recruitment/interviews/${interviewId}/invitation`, { decision });
      toastRef.current?.show(
        'Thành công',
        decision === 'ACCEPTED' ? 'Đã chấp nhận lời mời tham gia phỏng vấn.' : 'Đã từ chối lời mời phỏng vấn.',
        'success'
      );
      await loadAllData({ quiet: true });
    } catch (err) {
      toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể phản hồi lời mời phỏng vấn.', 'error');
    } finally {
      setInterviewActionBusyId(null);
    }
  };

  const handleSubmitTechInterviewFeedback = async () => {
    if (!interviewFeedbackTarget) return;
    if (!interviewFeedbackForm.comments.trim()) {
      toastRef.current?.show('Thiếu nhận xét', 'Vui lòng nhập nhận xét chuyên môn về ứng viên.', 'warning');
      return;
    }
    setInterviewActionBusyId(interviewFeedbackTarget.interviewId);
    try {
      await api.put(`/api/recruitment/interviews/${interviewFeedbackTarget.interviewId}/feedback`, {
        criteriaScores: { overall: Number(interviewFeedbackForm.score || 0) },
        overallScore: Number(interviewFeedbackForm.score || 0),
        recommendation: interviewFeedbackForm.recommendation,
        comments: interviewFeedbackForm.comments.trim(),
      });
      toastRef.current?.show('Đã lưu đánh giá', 'Phiếu chấm điểm & nhận xét phỏng vấn đã được gửi về Phòng Nhân sự.', 'success');
      setInterviewFeedbackTarget(null);
      await loadAllData({ quiet: true });
    } catch (err) {
      toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể gửi phiếu đánh giá phỏng vấn.', 'error');
    } finally {
      setInterviewActionBusyId(null);
    }
  };

  const handleCompleteTechInterview = async () => {
    if (!interviewCompleteTarget) return;
    if (!interviewConclusionText.trim()) {
      toastRef.current?.show('Thiếu kết luận', 'Vui lòng nhập kết luận tổng hợp của người chủ trì.', 'warning');
      return;
    }
    setInterviewActionBusyId(interviewCompleteTarget.interviewId);
    try {
      await api.post(`/api/recruitment/interviews/${interviewCompleteTarget.interviewId}/complete`, {
        conclusion: interviewConclusionText.trim(),
      });
      toastRef.current?.show('Đã hoàn tất phỏng vấn', 'Kết luận buổi phỏng vấn đã được đồng bộ cho Phòng Nhân sự.', 'success');
      setInterviewCompleteTarget(null);
      setInterviewConclusionText('');
      await loadAllData({ quiet: true });
    } catch (err) {
      toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể hoàn tất buổi phỏng vấn.', 'error');
    } finally {
      setInterviewActionBusyId(null);
    }
  };

  const handleConfirmDeleteWorklog = async () => {
    if (!deleteWorklogTarget || deletingWorklog) return;
    try {
      setDeletingWorklog(true);
      await api.delete(`/api/tech/worklogs/${deleteWorklogTarget.id}`);
      toastRef.current?.show('Đã xóa', 'Đã xóa bản ghi nhật ký giờ công', 'success');
      setDeleteWorklogTarget(null);
      setTasksRefreshSignal((s) => s + 1);
      await loadAllData({ quiet: true });
    } catch (err) {
      toastRef.current?.show('Thất bại', err.response?.data?.message || 'Không thể xóa nhật ký giờ công', 'error');
    } finally {
      setDeletingWorklog(false);
    }
  };

  const getMyMembership = useCallback(
    (project) => {
      return (project.members || []).find(
        (m) => m.isActive && (m.userEmail === user?.email || m.userId === user?.userId)
      );
    },
    [user]
  );

  const telemetry = useMemo(() => {
    const activeAlloc = projects.reduce((sum, p) => {
      const mem = getMyMembership(p);
      return sum + (mem?.allocationPercent || 0);
    }, 0);

    const inProgressCount = projects.filter((p) => p.status === 'IN_PROGRESS').length;
    const leadCount = projects.filter((p) => getMyMembership(p)?.projectRole === 'TECH_LEAD').length;
    const freeCapacity = Math.max(0, 100 - activeAlloc);

    const skills = myProfile?.skills || [];
    const totalSkills = myProfile?.totalSkills ?? skills.length;
    const verifiedSkills = myProfile?.verifiedSkills ?? skills.filter((s) => s.isVerified).length;
    const verifyRate = totalSkills > 0 ? Math.round((verifiedSkills / totalSkills) * 100) : 0;

    const certs = myProfile?.certificates || [];
    const todayStr = new Date().toISOString().split('T')[0];
    const validCertCount = certs.filter((c) => !c.expiryDate || c.expiryDate >= todayStr).length;

    // Donut slices directly from real memberships + free Bench
    const slices = projects
      .map((p, idx) => {
        const mem = getMyMembership(p);
        const val = mem?.allocationPercent || 0;
        if (val <= 0) return null;
        return {
          key: `proj-${p.id}`,
          project: p,
          label: p.projectName,
          code: p.projectCode,
          value: val,
          color: SLICE_PALETTE[idx % SLICE_PALETTE.length],
        };
      })
      .filter(Boolean);

    if (freeCapacity > 0) {
      slices.push({
        key: 'free-bench',
        project: null,
        label: 'Dung lượng trống (Bench)',
        code: 'BENCH',
        value: freeCapacity,
        color: '#E2E8F0',
      });
    }

    return {
      activeAlloc,
      freeCapacity,
      inProgressCount,
      leadCount,
      totalSkills,
      verifiedSkills,
      verifyRate,
      totalCerts: certs.length,
      validCertCount,
      slices,
    };
  }, [projects, myProfile, getMyMembership]);

  const filteredProjects = useMemo(() => {
    const kw = keyword.trim().toLowerCase();
    const list = !kw
      ? projects
      : projects.filter((p) => {
          const matchName = p.projectName?.toLowerCase().includes(kw);
          const matchCode = p.projectCode?.toLowerCase().includes(kw);
          const matchLead = p.techLeadName?.toLowerCase().includes(kw);
          const matchTech = (p.techStack || []).some((t) => t.toLowerCase().includes(kw));
          return matchName || matchCode || matchLead || matchTech;
        });
    return sortProjectsByPriority(list);
  }, [projects, keyword]);

  const filteredWorklogs = useMemo(() => {
    const list = worklogSummary?.worklogs || [];
    return list.filter((w) => {
      if (wlMonthOnly && selectedMonth && w.workDate && !String(w.workDate).startsWith(selectedMonth)) {
        return false;
      }
      if (wlProjectFilter && String(w.projectId) !== String(wlProjectFilter)) return false;
      if (wlStatusFilter && w.approvalStatus !== wlStatusFilter) return false;
      return true;
    });
  }, [worklogSummary, wlMonthOnly, selectedMonth, wlProjectFilter, wlStatusFilter]);

  useEffect(() => {
    const reqAt = focusWorklogRequest?.requestedAt;
    if (!reqAt || reqAt === lastAppliedFocusRef.current) return;
    lastAppliedFocusRef.current = reqAt;
    setWlProjectFilter('');
    setWlStatusFilter('');
    setWlMonthOnly(true);
  }, [focusWorklogRequest]);

  const hasWlSubFilters = Boolean(wlProjectFilter || wlStatusFilter);

  const matchedWorklogId = useMemo(() => {
    if (!focusWorklogRequest?.requestedAt || hasWlSubFilters) return null;
    const row = matchWorklogFromFocusRequest(filteredWorklogs, focusWorklogRequest, 'engineer');
    return row ? String(row.id) : null;
  }, [focusWorklogRequest, hasWlSubFilters, filteredWorklogs]);

  const hiddenInOtherMonth = useMemo(() => {
    const targetId = focusWorklogRequest?.worklogId ? String(focusWorklogRequest.worklogId) : null;
    if (!targetId || !wlMonthOnly || matchedWorklogId) return false;
    const allWorklogs = worklogSummary?.worklogs || [];
    return allWorklogs.some((w) => String(w.id) === targetId);
  }, [focusWorklogRequest, wlMonthOnly, matchedWorklogId, worklogSummary]);

  useEffect(() => {
    if (activeTab !== 'timesheet' || loading || hasWlSubFilters) return;
    const reqAt = focusWorklogRequest?.requestedAt;
    if (!reqAt || lastScrolledFocusRef.current === reqAt) return;

    if (hiddenInOtherMonth) {
      setWlMonthOnly(false);
      return;
    }

    if (focusWorklogRequest.worklogId && !matchedWorklogId) {
      const waitTimer = setTimeout(() => {
        if (lastScrolledFocusRef.current !== reqAt && myWorklogTableRef.current) {
          lastScrolledFocusRef.current = reqAt;
          scrollElementIntoViewCleanly(myWorklogTableRef.current, 'start');
          handleFocusHandled(reqAt);
        }
      }, 2200);
      return () => clearTimeout(waitTimer);
    }

    const targetId = matchedWorklogId;
    let initialTimer = null;
    let retryTimer = null;
    let realignTimer = null;

    const attemptScroll = (retryCount = 0) => {
      const rowEl = targetId ? document.getElementById(`my-worklog-row-${targetId}`) : null;
      const anchorEl = rowEl || myWorklogTableRef.current;
      if (!anchorEl || (targetId && !rowEl && retryCount < 8)) {
        if (retryCount < 8) {
          retryTimer = setTimeout(() => attemptScroll(retryCount + 1), 100);
        }
        return;
      }

      lastScrolledFocusRef.current = reqAt;
      if (targetId) {
        setHighlightState({ id: targetId, at: reqAt });
      }
      scrollElementIntoViewCleanly(anchorEl, rowEl ? 'center' : 'start');
      handleFocusHandled(reqAt);

      realignTimer = setTimeout(() => {
        const freshRowEl = targetId ? document.getElementById(`my-worklog-row-${targetId}`) : null;
        const freshAnchor = freshRowEl || myWorklogTableRef.current;
        if (freshAnchor) {
          scrollElementIntoViewCleanly(freshAnchor, freshRowEl ? 'center' : 'start');
        }
      }, 320);
    };

    initialTimer = setTimeout(() => attemptScroll(0), 220);

    return () => {
      clearTimeout(initialTimer);
      if (retryTimer) clearTimeout(retryTimer);
      if (realignTimer) clearTimeout(realignTimer);
    };
  }, [
    activeTab,
    loading,
    focusWorklogRequest,
    matchedWorklogId,
    hiddenInOtherMonth,
    hasWlSubFilters,
    handleFocusHandled,
  ]);

  useEffect(() => {
    if (!highlightState?.id) return;
    const clearTimer = setTimeout(() => {
      setHighlightState((prev) => (prev && prev.at === highlightState.at ? null : prev));
    }, 5000);
    return () => clearTimeout(clearTimer);
  }, [highlightState]);

  const tabs = [
    {
      id: 'projects',
      label: 'Dự án đang tham gia',
      count: projects.length,
      icon: FolderGit2,
    },
    {
      id: 'tasks',
      label: 'Quản lý Task',
      count: myTasksSummary.total,
      pendingCount: myTasksSummary.open,
      icon: CheckSquare,
    },
    {
      id: 'timesheet',
      label: 'Nhật ký Giờ công',
      count: (worklogSummary?.worklogs || []).length,
      icon: Clock,
    },
    {
      id: 'profile',
      label: 'Hồ sơ Năng lực Kỹ thuật',
      count: telemetry.totalSkills,
      icon: Award,
    },
    {
      id: 'reviews',
      label: 'Đánh giá & Lộ trình',
      count: (myPerfOverview?.reviews || []).length,
      pendingCount: Number(myPerfOverview?.pendingSelfReviewCount ?? 0),
      icon: TrendingUp,
    },
  ];

  const isOverloaded = telemetry.activeAlloc > 100;
  const isFull = telemetry.activeAlloc === 100;

  return (
    <MotionConfig reducedMotion="user">
      <div className="space-y-6 max-w-7xl mx-auto pb-2">
        {/* 1. Command Header */}
        <motion.div
          initial={{ opacity: 0, y: 8 }}
          animate={{ opacity: 1, y: 0 }}
          transition={{ duration: 0.28, ease: [0.22, 1, 0.36, 1] }}
          className="flex flex-col md:flex-row md:items-center justify-between gap-4"
        >
          <div className="flex items-start sm:items-center gap-3.5">
            <div className="w-11 h-11 rounded-2xl bg-[#1E3A8A] text-white flex items-center justify-center shadow-sm shrink-0">
              <FolderGit2 size={22} />
            </div>
            <div>
              <h1 className="text-xl sm:text-2xl font-extrabold text-slate-900 tracking-tight text-balance">
                Dự án Công nghệ &amp; Năng lực của tôi
              </h1>
              <p className="text-xs text-slate-500 mt-0.5 text-pretty">
                Theo dõi các dự án phần mềm đang tham gia, vai trò chuyên môn, tài nguyên kỹ thuật và hồ sơ năng lực cá nhân
              </p>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5 shrink-0">
            {lastUpdated && (
              <span className="text-[11px] text-slate-400 tabular hidden sm:inline">
                Cập nhật lúc{' '}
                {lastUpdated.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })}
              </span>
            )}

            <button
              type="button"
              onClick={() => loadAllData({ manual: true })}
              disabled={refreshing || loading}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 text-xs font-semibold transition cursor-pointer disabled:opacity-60"
            >
              <RefreshCw size={14} className={refreshing ? 'animate-spin text-blue-600' : 'text-slate-500'} />
              <span>{refreshing ? 'Đang đồng bộ' : 'Làm mới'}</span>
            </button>

            <div
              className={`inline-flex items-center gap-2 px-3.5 py-2 rounded-xl border text-xs font-bold tabular shrink-0 ${
                isOverloaded
                  ? 'bg-rose-50 text-rose-700 border-rose-200'
                  : isFull
                  ? 'bg-blue-50 text-[#1E3A8A] border-blue-200'
                  : 'bg-emerald-50 text-emerald-700 border-emerald-200'
              }`}
            >
              <Activity size={14} className="shrink-0" />
              <span>
                Tải cá nhân: {telemetry.activeAlloc}% / 100%
              </span>
            </div>
          </div>
        </motion.div>

        {/* Error Banner */}
        {errorMsg && (
          <div className="bg-rose-50 border border-rose-200 rounded-2xl p-4 flex flex-col sm:flex-row sm:items-center justify-between gap-3 text-xs text-rose-800">
            <div className="flex items-center gap-2.5">
              <AlertTriangle size={18} className="text-rose-600 shrink-0" />
              <span>{errorMsg}</span>
            </div>
            <button
              type="button"
              onClick={() => loadAllData()}
              className="px-3.5 py-1.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white font-semibold transition cursor-pointer shrink-0"
            >
              Thử lại
            </button>
          </div>
        )}

        {loading ? (
          <div className="space-y-5">
            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
              <div className="lg:col-span-7 h-52 skeleton rounded-2xl" />
              <div className="lg:col-span-5 h-52 skeleton rounded-2xl" />
            </div>
            <div className="h-12 skeleton rounded-2xl" />
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="h-64 skeleton rounded-2xl" />
              <div className="h-64 skeleton rounded-2xl" />
            </div>
          </div>
        ) : (
          <>
            {/* 2. Personal Telemetry & Workload Breakdown Bento */}
            <motion.div
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.3, delay: 0.05, ease: [0.22, 1, 0.36, 1] }}
              className="grid grid-cols-1 lg:grid-cols-12 gap-5"
            >
              {/* Left (7 cols): 4 Personal KPI Wells */}
              <div className="lg:col-span-7 bg-white rounded-2xl border border-slate-200/90 shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] p-4 sm:p-5 grid grid-cols-1 sm:grid-cols-2 gap-3.5">
                {/* Well 1 */}
                <button
                  type="button"
                  onClick={() => handleSelectTab('projects')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Dự án đang tham gia</span>
                    <div className="w-8 h-8 rounded-lg bg-blue-100/80 text-blue-700 flex items-center justify-center">
                      <Layers size={16} />
                    </div>
                  </div>
                  <div className="tabular">
                    <p className="text-3xl font-extrabold text-slate-900">{projects.length}</p>
                    <p className="text-[11px] text-slate-500 mt-1">
                      <strong className="text-emerald-700">{telemetry.inProgressCount} đang phát triển</strong>
                      {telemetry.leadCount > 0 && ` • ${telemetry.leadCount} vai trò Tech Lead`}
                    </p>
                  </div>
                </button>

                {/* Well 2 */}
                <div className="p-4 rounded-xl bg-slate-50/75 border border-slate-200/75 flex flex-col justify-between gap-2.5">
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Công suất Công việc</span>
                    <span
                      className={`text-[11px] font-bold px-2 py-0.5 rounded-full border whitespace-nowrap ${
                        isOverloaded
                          ? 'bg-rose-50 text-rose-700 border-rose-200'
                          : isFull
                          ? 'bg-blue-50 text-blue-700 border-blue-200'
                          : 'bg-emerald-50 text-emerald-700 border-emerald-200'
                      }`}
                    >
                      {isOverloaded ? 'Quá tải' : isFull ? 'Full 100%' : `Còn trống ${telemetry.freeCapacity}%`}
                    </span>
                  </div>
                  <div className="space-y-2 tabular">
                    <div className="flex items-baseline justify-between">
                      <p
                        className={`text-2xl font-extrabold ${
                          isOverloaded ? 'text-rose-600' : 'text-[#1E3A8A]'
                        }`}
                      >
                        {telemetry.activeAlloc}%
                      </p>
                      <span className="text-[11px] font-medium text-slate-500">Định mức 100%</span>
                    </div>
                    <div className="w-full h-2 rounded-full bg-slate-200 overflow-hidden">
                      <div
                        className={`h-full rounded-full ${
                          isOverloaded ? 'bg-rose-600' : isFull ? 'bg-blue-600' : 'bg-emerald-500'
                        }`}
                        style={{ width: `${Math.min(100, telemetry.activeAlloc)}%` }}
                      />
                    </div>
                  </div>
                </div>

                {/* Well 3 */}
                <button
                  type="button"
                  onClick={() => handleSelectTab('profile')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Kỹ năng đã Xác thực</span>
                    <div className="w-8 h-8 rounded-lg bg-emerald-100 text-emerald-700 flex items-center justify-center">
                      <CheckCircle2 size={16} />
                    </div>
                  </div>
                  <div className="tabular">
                    <p className="text-2xl font-extrabold text-slate-900">
                      {telemetry.verifiedSkills}{' '}
                      <span className="text-sm font-semibold text-slate-400">/ {telemetry.totalSkills}</span>
                    </p>
                    <p className="text-[11px] text-slate-500 mt-1">
                      Đạt tỷ lệ thẩm định <strong className="text-blue-700">{telemetry.verifyRate}%</strong>
                    </p>
                  </div>
                </button>

                {/* Well 4 */}
                <button
                  type="button"
                  onClick={() => handleSelectTab('profile')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Chứng chỉ Quốc tế</span>
                    <div className="w-8 h-8 rounded-lg bg-orange-100 text-orange-600 flex items-center justify-center">
                      <Award size={16} />
                    </div>
                  </div>
                  <div className="tabular">
                    <p className="text-2xl font-extrabold text-slate-900">{telemetry.totalCerts}</p>
                    <p className="text-[11px] text-slate-500 mt-1">
                      <strong className="text-emerald-700">{telemetry.validCertCount} chứng chỉ</strong> đang còn hiệu lực
                    </p>
                  </div>
                </button>
              </div>

              {/* Right (5 cols): Interactive Personal Workload Breakdown Donut */}
              <div className="lg:col-span-5 bg-white rounded-2xl border border-slate-200/90 shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] p-5 flex flex-col justify-between space-y-3">
                <div>
                  <h2 className="text-sm font-bold text-slate-900">Cơ cấu Công suất theo Dự án</h2>
                  <p className="text-[11px] text-slate-500 mt-0.5">
                    Bấm vào tên dự án bên phải để mở xem thông tin chi tiết
                  </p>
                </div>

                {telemetry.slices.length === 0 ? (
                  <div className="flex-1 flex items-center justify-center text-xs text-slate-400 py-8">
                    Chưa có dữ liệu phân bổ công việc.
                  </div>
                ) : (
                  <div className="grid grid-cols-1 sm:grid-cols-12 items-center gap-3 flex-1">
                    <div className="sm:col-span-5 h-44 relative flex items-center justify-center">
                      <ResponsiveContainer width="100%" height="100%">
                        <PieChart>
                          <Pie
                            data={telemetry.slices}
                            cx="50%"
                            cy="50%"
                            innerRadius={48}
                            outerRadius={70}
                            paddingAngle={3}
                            dataKey="value"
                            stroke="none"
                            onClick={(entry) => {
                              if (entry?.project?.id) navigate(`/employee/my-projects/${entry.project.id}`);
                            }}
                            className="cursor-pointer"
                          >
                            {telemetry.slices.map((entry) => (
                              <Cell key={entry.key} fill={entry.color} />
                            ))}
                          </Pie>
                          <Tooltip content={<WorkloadDonutTooltip />} />
                        </PieChart>
                      </ResponsiveContainer>
                      <div className="absolute inset-0 flex flex-col items-center justify-center pointer-events-none tabular">
                        <span
                          className={`text-xl font-extrabold leading-none ${
                            isOverloaded ? 'text-rose-600' : 'text-slate-900'
                          }`}
                        >
                          {telemetry.activeAlloc}%
                        </span>
                        <span className="text-[10px] font-semibold text-slate-400 mt-1">Tổng tải</span>
                      </div>
                    </div>

                    <div className="sm:col-span-7 space-y-1.5 max-h-44 overflow-y-auto pr-1">
                      {telemetry.slices.map((item) => {
                        const ClickTag = item.project ? 'button' : 'div';
                        return (
                          <ClickTag
                            key={item.key}
                            {...(item.project
                              ? { type: 'button', onClick: () => navigate(`/employee/my-projects/${item.project.id}`) }
                              : {})}
                            className={`w-full px-3 py-2 rounded-xl border text-left transition flex items-center justify-between gap-2 text-xs ${
                              item.project
                                ? 'bg-slate-50/80 border-slate-200/80 hover:border-blue-300 hover:bg-blue-50/40 cursor-pointer'
                                : 'bg-slate-50/40 border-slate-200/60'
                            }`}
                          >
                            <div className="flex items-center gap-2 min-w-0">
                              <span
                                className="w-2.5 h-2.5 rounded-full shrink-0"
                                style={{ backgroundColor: item.color }}
                              />
                              <span className="font-semibold text-slate-800 truncate">{item.label}</span>
                            </div>
                            <span className="font-bold text-slate-900 shrink-0 tabular">{item.value}%</span>
                          </ClickTag>
                        );
                      })}
                    </div>
                  </div>
                )}
              </div>
            </motion.div>

            {/* 3. Segmented Navigation Tabs */}
            <div className="bg-white rounded-2xl border border-slate-200/90 p-1.5 inline-flex flex-wrap items-center gap-1 shadow-2xs">
              {tabs.map((tab) => {
                const IconComp = tab.icon;
                const isActive = activeTab === tab.id;
                return (
                  <button
                    type="button"
                    key={tab.id}
                    onClick={() => handleSelectTab(tab.id)}
                    className={`relative px-4 py-2.5 rounded-xl text-xs sm:text-sm font-bold transition-colors flex items-center gap-2 cursor-pointer ${
                      isActive ? 'text-white' : 'text-slate-600 hover:text-slate-900 hover:bg-slate-50'
                    }`}
                  >
                    {isActive && (
                      <motion.span
                        layoutId="emp-tech-active-tab-pill"
                        transition={{ type: 'spring', stiffness: 420, damping: 34 }}
                        className="absolute inset-0 bg-[#1E3A8A] rounded-xl shadow-xs"
                      />
                    )}
                    <span className="relative z-10 flex items-center gap-2">
                      <IconComp size={16} />
                      <span>{tab.label}</span>
                      <span
                        className={`text-[11px] px-2 py-0.5 rounded-full tabular ${
                          isActive ? 'bg-white/20 text-white' : 'bg-slate-100 text-slate-600'
                        }`}
                      >
                        {tab.count}
                      </span>
                      {tab.pendingCount > 0 && (
                        <span
                          className={`text-[10px] font-bold px-2 py-0.5 rounded-full tabular ${
                            isActive
                              ? 'bg-orange-500 text-white'
                              : 'bg-orange-50 text-orange-700 border border-orange-200'
                          }`}
                          title={tab.id === 'tasks' ? 'Task chưa hoàn tất' : 'Phiếu đánh giá kỳ mới đang chờ bạn tự đánh giá'}
                        >
                          {tab.id === 'tasks' ? `${tab.pendingCount} đang mở` : `${tab.pendingCount} cần nộp`}
                        </span>
                      )}
                    </span>
                  </button>
                );
              })}
            </div>

            {/* 4. Tab Content */}
            <AnimatePresence mode="wait">
              <motion.div
                key={activeTab}
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.2, ease: [0.22, 1, 0.36, 1] }}
              >
                {activeTab === 'projects' && (
                  <div className="space-y-4">
                    {/* Phân hệ 4: Kèm cặp 1-1 Active Card */}
                    {myMentorshipPrograms.length > 0 && (
                      <div className="bg-[#0F2557] rounded-2xl p-4 text-white shadow-sm border border-blue-900/60 space-y-2.5">
                        <div className="flex items-center justify-between">
                          <span className="text-xs font-bold flex items-center gap-1.5 text-blue-200">
                            <Users2 size={15} className="text-blue-300" />
                            <span>Chương trình Kèm cặp 1-1 của bạn ({myMentorshipPrograms.length})</span>
                          </span>
                          <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-blue-500/20 border border-blue-400/30 text-blue-100">
                            Engineering Mentorship Active
                          </span>
                        </div>
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                          {myMentorshipPrograms.map((p) => {
                            const currentUid = user?.userId ?? user?.id;
                            const isMentor = currentUid != null && String(p.mentorId) === String(currentUid);
                            return (
                              <div
                                key={p.id}
                                role="button"
                                tabIndex={0}
                                onClick={() => setViewingMentorship(p)}
                                onKeyDown={(e) => {
                                  if (e.key === 'Enter' || e.key === ' ') {
                                    e.preventDefault();
                                    setViewingMentorship(p);
                                  }
                                }}
                                title="Bấm để xem thông tin chi tiết lộ trình"
                                className="p-3 bg-white/10 hover:bg-white/15 border border-white/15 hover:border-white/35 rounded-xl space-y-1.5 text-xs transition cursor-pointer group"
                              >
                                <div className="flex items-center justify-between gap-2">
                                  <span className="font-bold text-white truncate group-hover:underline">{p.programTitle}</span>
                                  <div className="flex items-center gap-1.5 shrink-0">
                                    {p.graduationProposed && p.status === 'ACTIVE' && (
                                      <span className="text-[10px] font-bold px-2 py-0.5 rounded-full bg-amber-500/25 text-amber-200 border border-amber-400/40">
                                        Chờ duyệt Tốt nghiệp
                                      </span>
                                    )}
                                    <span className={`text-[10px] font-bold px-2 py-0.5 rounded-full text-white ${
                                      isMentor ? 'bg-emerald-600' : 'bg-blue-600'
                                    }`}>
                                      {isMentor ? 'Bạn là Mentor' : 'Bạn là Mentee'}
                                    </span>
                                  </div>
                                </div>
                                <p className="text-[11px] text-blue-200/90 truncate">
                                  {isMentor ? `Mentee: ${p.menteeName}` : `Mentor dẫn dắt: ${p.mentorName}`}
                                  {p.focusSkillName && ` • Trọng tâm: ${p.focusSkillName}`}
                                </p>
                                <div className="flex items-center justify-between text-[10px] text-blue-200/80 pt-1 tabular border-t border-white/10">
                                  <div className="flex items-center gap-2.5">
                                    <span>Đã check-in: <strong className="text-white">{p.checkinCount || 0} buổi</strong></span>
                                    {p.averageRating ? (
                                      <span className="inline-flex items-center gap-1 font-bold text-amber-300 bg-amber-500/20 px-1.5 py-0.5 rounded border border-amber-400/30">
                                        <Star size={10} className="fill-amber-300 text-amber-300" />
                                        <span>{Number(p.averageRating).toFixed(1)}/5.0</span>
                                      </span>
                                    ) : null}
                                  </div>
                                  <span>Hạn: {formatDateVN(p.endDate)}</span>
                                </div>
                                <div className="flex items-center justify-between gap-2 pt-2 border-t border-white/10 flex-wrap">
                                  <button
                                    type="button"
                                    onClick={(e) => {
                                      e.stopPropagation();
                                      setCheckinTarget({ program: p, openAdd: false });
                                    }}
                                    className="inline-flex items-center gap-1 text-[11px] font-semibold text-blue-200 hover:text-white transition cursor-pointer"
                                  >
                                    <MessageSquare size={12} />
                                    <span>Lịch sử Check-in</span>
                                  </button>
                                  {p.status === 'ACTIVE' && (
                                    <div className="flex items-center gap-1.5 flex-wrap">
                                      <button
                                        type="button"
                                        onClick={(e) => {
                                          e.stopPropagation();
                                          setCheckinTarget({ program: p, openAdd: true });
                                        }}
                                        className="inline-flex items-center gap-1 px-2.5 py-1 bg-white text-[#0F2557] hover:bg-blue-50 rounded-lg text-[11px] font-bold shadow-xs transition cursor-pointer"
                                      >
                                        <Plus size={12} />
                                        <span>Ghi nhận Check-in 1-1</span>
                                      </button>
                                      {isMentor && (
                                        <button
                                          type="button"
                                          onClick={(e) => {
                                            e.stopPropagation();
                                            setProposingGraduationTarget(p);
                                          }}
                                          className="inline-flex items-center gap-1 px-2.5 py-1 bg-emerald-500 text-white hover:bg-emerald-600 rounded-lg text-[11px] font-bold shadow-xs transition cursor-pointer"
                                        >
                                          <Award size={12} />
                                          <span>{p.graduationProposed ? 'Cập nhật Đề xuất' : 'Đề xuất Tốt nghiệp'}</span>
                                        </button>
                                      )}
                                    </div>
                                  )}
                                </div>
                              </div>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {/* Module 2 (HR ↔ Tech): Lịch Phỏng vấn Kỹ thuật được HR mời */}
                    {myTechInterviews.length > 0 && (
                      <div className="bg-white rounded-2xl p-4 border border-blue-200/90 shadow-2xs space-y-3">
                        <div className="flex items-center justify-between gap-2 flex-wrap">
                          <div className="flex items-center gap-2">
                            <div className="w-8 h-8 rounded-xl bg-blue-50 text-[#1E3A8A] border border-blue-200 flex items-center justify-center shrink-0">
                              <Briefcase size={15} />
                            </div>
                            <div>
                              <h3 className="text-xs font-extrabold text-slate-900">
                                Lịch Phỏng vấn Kỹ thuật được Phòng Nhân sự mời ({myTechInterviews.length})
                              </h3>
                              <p className="text-[11px] text-slate-500">
                                Tham gia hội đồng chuyên môn đánh giá ứng viên tuyển dụng cho Phòng Công nghệ
                              </p>
                            </div>
                          </div>
                          <span className="text-[10px] font-bold px-2.5 py-1 rounded-full bg-blue-50 text-[#1E3A8A] border border-blue-200">
                            HR ↔ Tech Interview Sync
                          </span>
                        </div>

                        <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
                          {myTechInterviews.map((iv) => {
                            const isBusy = interviewActionBusyId === iv.interviewId;
                            const isDone = iv.status === 'DONE' || iv.status === 'COMPLETED';
                            const isScheduled = iv.status === 'SCHEDULED';
                            const invLabel =
                              iv.invitationStatus === 'ACCEPTED'
                                ? 'Đã chấp nhận'
                                : iv.invitationStatus === 'DECLINED'
                                ? 'Đã từ chối'
                                : 'Chờ xác nhận';
                            return (
                              <div
                                key={iv.interviewId}
                                className="p-3.5 rounded-xl bg-slate-50/80 border border-slate-200/90 space-y-2.5 text-xs"
                              >
                                <div className="flex items-start justify-between gap-2">
                                  <div className="min-w-0">
                                    <p className="font-bold text-slate-900 truncate">
                                      Ứng viên: {iv.candidateName || 'Ứng viên'}
                                    </p>
                                    <p className="text-[11px] text-slate-600 truncate">
                                      {iv.jobTitle || 'Vị trí kỹ thuật'} • Vòng {iv.roundNumber || 1} ({iv.interviewMode || 'ONLINE'})
                                    </p>
                                  </div>
                                  <span
                                    className={`text-[10px] font-bold px-2 py-0.5 rounded-full border shrink-0 ${
                                      isDone
                                        ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                                        : iv.feedbackSubmitted
                                        ? 'bg-blue-50 text-blue-700 border-blue-200'
                                        : 'bg-amber-50 text-amber-800 border-amber-200'
                                    }`}
                                  >
                                    {isDone ? 'Đã hoàn tất' : iv.feedbackSubmitted ? 'Đã chấm điểm' : 'Chờ chấm điểm'}
                                  </span>
                                </div>

                                <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-slate-500 pt-1 border-t border-slate-200/70 tabular">
                                  <span className="inline-flex items-center gap-1">
                                    <Calendar size={12} className="text-blue-600" />
                                    {iv.scheduledStart
                                      ? new Date(iv.scheduledStart).toLocaleString('vi-VN', {
                                          day: '2-digit',
                                          month: '2-digit',
                                          year: 'numeric',
                                          hour: '2-digit',
                                          minute: '2-digit',
                                        })
                                      : 'Chưa chốt giờ'}
                                  </span>
                                  <span className="font-semibold text-slate-700">
                                    Vai trò: {iv.participantRole === 'LEAD' ? 'Chủ trì kỹ thuật' : 'Thành viên chuyên môn'}
                                  </span>
                                </div>

                                <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5">
                                  {iv.meetingUrl ? (
                                    <a
                                      href={iv.meetingUrl}
                                      target="_blank"
                                      rel="noreferrer"
                                      className="inline-flex items-center gap-1 text-[11px] font-bold text-blue-700 hover:underline"
                                    >
                                      <Video size={12} />
                                      <span>Vào phòng phỏng vấn trực tuyến</span>
                                      <ExternalLink size={11} />
                                    </a>
                                  ) : iv.location ? (
                                    <span className="text-[11px] text-slate-600">Địa điểm: {iv.location}</span>
                                  ) : (
                                    <span className="text-[11px] text-slate-400">Chưa gắn link họp</span>
                                  )}
                                  <span
                                    className={`text-[10px] font-semibold px-2 py-0.5 rounded-full border ${
                                      iv.invitationStatus === 'ACCEPTED'
                                        ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                                        : iv.invitationStatus === 'DECLINED'
                                        ? 'bg-rose-50 text-rose-700 border-rose-200'
                                        : 'bg-indigo-50 text-indigo-700 border-indigo-200'
                                    }`}
                                  >
                                    Lời mời: {invLabel}
                                  </span>
                                </div>

                                {isScheduled && iv.invitationStatus === 'PENDING' && (
                                  <div className="flex flex-wrap items-center gap-2 pt-2 border-t border-slate-200/70">
                                    <button
                                      type="button"
                                      disabled={isBusy}
                                      onClick={() => handleRespondTechInterview(iv.interviewId, 'ACCEPTED')}
                                      className="flex-1 inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-lg bg-emerald-600 hover:bg-emerald-700 text-white text-[11px] font-bold transition cursor-pointer disabled:opacity-50"
                                    >
                                      <CheckCircle2 size={13} />
                                      <span>Chấp nhận lời mời</span>
                                    </button>
                                    <button
                                      type="button"
                                      disabled={isBusy}
                                      onClick={() => handleRespondTechInterview(iv.interviewId, 'DECLINED')}
                                      className="inline-flex items-center justify-center gap-1 px-3 py-1.5 rounded-lg bg-white hover:bg-rose-50 text-rose-600 border border-rose-200 text-[11px] font-bold transition cursor-pointer disabled:opacity-50"
                                    >
                                      <X size={13} />
                                      <span>Từ chối</span>
                                    </button>
                                  </div>
                                )}

                                {isScheduled && iv.invitationStatus === 'ACCEPTED' && (() => {
                                  const canCompleteNow = Boolean(iv.allRequiredFeedbackDone);
                                  const reqCount = Number(iv.requiredFeedbackCount || 0);
                                  const doneCount = Number(iv.submittedFeedbackCount || 0);
                                  return (
                                    <div className="space-y-2 pt-2 border-t border-slate-200/70">
                                      <div className="flex flex-wrap items-center gap-2">
                                        <button
                                          type="button"
                                          disabled={isBusy}
                                          onClick={() => {
                                            setInterviewFeedbackForm({ score: '80', recommendation: 'PASS', comments: '' });
                                            setInterviewFeedbackTarget(iv);
                                          }}
                                          className="flex-1 inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-lg bg-blue-600 hover:bg-blue-700 text-white text-[11px] font-bold transition cursor-pointer disabled:opacity-50"
                                        >
                                          <MessageSquare size={13} />
                                          <span>{iv.feedbackSubmitted ? 'Cập nhật chấm điểm' : 'Chấm điểm & Nhận xét'}</span>
                                        </button>
                                        {iv.participantRole === 'LEAD' && iv.feedbackSubmitted && (
                                          <button
                                            type="button"
                                            disabled={isBusy || !canCompleteNow}
                                            title={
                                              !canCompleteNow
                                                ? `Chưa đủ phiếu feedback hội đồng (${doneCount}/${reqCount})${iv.pendingFeedbackNames ? ` — Chưa gửi: ${iv.pendingFeedbackNames}` : ''}`
                                                : undefined
                                            }
                                            onClick={() => {
                                              setInterviewConclusionText('');
                                              setInterviewCompleteTarget(iv);
                                            }}
                                            className={`inline-flex items-center justify-center gap-1.5 px-3 py-1.5 rounded-lg text-[11px] font-bold transition ${
                                              canCompleteNow
                                                ? 'bg-emerald-600 hover:bg-emerald-700 text-white cursor-pointer disabled:opacity-50'
                                                : 'bg-slate-100 text-slate-400 border border-slate-200 cursor-not-allowed'
                                            }`}
                                          >
                                            {canCompleteNow ? <CheckCircle2 size={13} /> : <Lock size={12} />}
                                            <span>Hoàn tất phỏng vấn</span>
                                          </button>
                                        )}
                                      </div>
                                      {iv.participantRole === 'LEAD' && iv.feedbackSubmitted && !canCompleteNow && (
                                        <p className="text-[11px] text-amber-800 bg-amber-50 border border-amber-200 rounded-lg px-2.5 py-1.5 leading-relaxed">
                                          Chờ đủ phiếu đánh giá hội đồng ({doneCount}/{reqCount}) để mở khóa nút &ldquo;Hoàn tất phỏng vấn&rdquo;
                                          {iv.pendingFeedbackNames ? `: còn thiếu ${iv.pendingFeedbackNames}.` : '.'}
                                        </p>
                                      )}
                                    </div>
                                  );
                                })()}
                              </div>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {projects.length > 0 && (
                      <div className="bg-white rounded-2xl border border-slate-200/90 shadow-2xs p-3.5 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div className="relative flex-1 max-w-md">
                          <Search size={15} className="absolute left-3.5 top-1/2 -translate-y-1/2 text-slate-400" />
                          <input
                            type="text"
                            value={keyword}
                            onChange={(e) => setKeyword(e.target.value)}
                            placeholder="Tìm tên dự án, mã PRJ-, công nghệ Tech Stack..."
                            className="w-full pl-9 pr-8 py-2 text-xs bg-slate-50/70 border border-slate-200 rounded-xl outline-none focus:bg-white focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15"
                          />
                          {keyword && (
                            <button
                              type="button"
                              onClick={() => setKeyword('')}
                              className="absolute right-2.5 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600 cursor-pointer"
                              aria-label="Xóa tìm kiếm"
                            >
                              <X size={13} />
                            </button>
                          )}
                        </div>
                        <span className="text-xs text-slate-500 tabular">
                          Hiển thị <strong className="text-slate-800">{filteredProjects.length}</strong> / {projects.length} dự án
                        </span>
                      </div>
                    )}

                    {projects.length === 0 ? (
                      <div className="text-center py-14 bg-white rounded-2xl border border-dashed border-slate-300 p-8 space-y-3">
                        <Layers size={42} className="mx-auto text-slate-300" />
                        <h3 className="text-base font-bold text-slate-800">Bạn hiện chưa tham gia dự án nào</h3>
                        <p className="text-xs text-slate-500 max-w-md mx-auto leading-relaxed">
                          Hiện tại bạn đang ở trạng thái <strong>Ghế chờ (Bench)</strong> với 100% dung lượng sẵn sàng. Hãy cập nhật đầy đủ kỹ năng và chứng chỉ để Trưởng phòng ghép nối dự án phù hợp nhất!
                        </p>
                        <button
                          type="button"
                          onClick={() => handleSelectTab('profile')}
                          className="inline-flex items-center gap-1.5 px-4 py-2 bg-[#1E3A8A] hover:bg-blue-700 text-white rounded-xl text-xs font-bold shadow-xs transition cursor-pointer"
                        >
                          <Award size={14} />
                          <span>Cập nhật Hồ sơ Kỹ năng ngay</span>
                        </button>
                      </div>
                    ) : filteredProjects.length === 0 ? (
                      <div className="text-center py-12 bg-white rounded-2xl border border-dashed border-slate-300 p-6 space-y-2">
                        <FolderGit2 size={34} className="mx-auto text-slate-300" />
                        <p className="text-sm font-bold text-slate-700">Không tìm thấy dự án khớp từ khóa</p>
                        <button
                          type="button"
                          onClick={() => setKeyword('')}
                          className="text-xs font-semibold text-blue-600 hover:underline cursor-pointer"
                        >
                          Xóa tìm kiếm
                        </button>
                      </div>
                    ) : (
                      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                        {filteredProjects.map((project) => {
                          const statusInfo = PROJECT_STATUS_CONFIG[project.status] || {
                            label: project.status,
                            badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
                          };
                          const myMem = getMyMembership(project);
                          const roleConfig = myMem
                            ? PROJECT_ROLE_LABELS[myMem.projectRole] || {
                                label: myMem.projectRole,
                                shortLabel: myMem.projectRole,
                                badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
                              }
                            : null;
                          const isLead = myMem?.projectRole === 'TECH_LEAD';
                          const teammates = (project.members || []).filter((m) => m.isActive);
                          const timeline = computeTimelineHealth(project);

                          return (
                            <div
                              key={project.id}
                              onClick={() => navigate(`/employee/my-projects/${project.id}`)}
                              role="button"
                              tabIndex={0}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter' || e.key === ' ') {
                                  e.preventDefault();
                                  navigate(`/employee/my-projects/${project.id}`);
                                }
                              }}
                              className="bg-white rounded-2xl border border-slate-200/90 hover:border-blue-400 shadow-[0_2px_12px_-4px_rgba(15,23,42,0.05)] hover:shadow-[0_10px_28px_-6px_rgba(37,99,235,0.14)] transition flex flex-col overflow-hidden group cursor-pointer text-left"
                            >
                              <div className="p-5 flex-1 space-y-4">
                                {/* Top Badges & My Role */}
                                <div className="flex items-start justify-between gap-3">
                                  <div className="space-y-1.5 min-w-0">
                                    <div className="flex items-center gap-2 flex-wrap">
                                      <span className="font-mono text-[11px] font-bold px-2 py-0.5 rounded-md bg-slate-100 text-slate-700 border border-slate-200 tabular">
                                        {project.projectCode}
                                      </span>
                                      <span className={`text-[11px] font-bold px-2.5 py-0.5 rounded-full border whitespace-nowrap ${statusInfo.badgeClass}`}>
                                        {statusInfo.label}
                                      </span>
                                    </div>
                                    <h2 className="text-base font-bold text-slate-900 group-hover:text-blue-700 transition-colors leading-snug">
                                      {project.projectName}
                                    </h2>
                                  </div>

                                  {roleConfig && (
                                    <div className="text-right shrink-0 flex flex-col items-end gap-1">
                                      <span className={`text-[11px] font-bold px-2.5 py-1 rounded-lg border whitespace-nowrap ${roleConfig.badgeClass}`}>
                                        {isLead && <ShieldCheck size={11} className="inline mr-1 -mt-0.5" />}
                                        {roleConfig.shortLabel || roleConfig.label}
                                      </span>
                                      <span className="text-[11px] font-bold text-blue-700 tabular">
                                        Phân bổ: {myMem.allocationPercent}% tải
                                      </span>
                                    </div>
                                  )}
                                </div>

                                <p className="text-xs text-slate-600 line-clamp-2 leading-relaxed min-h-[2.25rem]">
                                  {project.description || 'Chưa có mô tả chi tiết cho dự án này.'}
                                </p>

                                {/* Tech Stack */}
                                {project.techStack && project.techStack.length > 0 && (
                                  <div className="flex flex-wrap gap-1.5">
                                    {project.techStack.map((tech, idx) => (
                                      <span
                                        key={idx}
                                        className="text-[11px] font-medium px-2.5 py-0.5 rounded-md bg-slate-50 text-slate-700 border border-slate-200/80"
                                      >
                                        {tech}
                                      </span>
                                    ))}
                                  </div>
                                )}

                                {/* Timeline Progress & Tech Lead */}
                                <div className="p-3 rounded-xl bg-slate-50/80 border border-slate-200/60 space-y-2">
                                  <div className="flex items-center justify-between gap-2 text-[11px]">
                                    <span className="inline-flex items-center gap-1.5 text-slate-600 font-medium tabular">
                                      <Calendar size={13} className="text-slate-400 shrink-0" />
                                      <span>
                                        {formatDateVN(project.startDate)} → {formatDateVN(project.endDate)}
                                      </span>
                                    </span>
                                    <span
                                      className={`font-bold tabular whitespace-nowrap ${
                                        timeline.tone === 'overdue'
                                          ? 'text-rose-600'
                                          : timeline.tone === 'dueSoon'
                                          ? 'text-orange-600'
                                          : timeline.tone === 'completed'
                                          ? 'text-blue-700'
                                          : 'text-emerald-700'
                                      }`}
                                    >
                                      {timeline.text}
                                    </span>
                                  </div>

                                  <div className="w-full h-1.5 rounded-full bg-slate-200/80 overflow-hidden">
                                    <div
                                      className={`h-full rounded-full ${
                                        timeline.tone === 'overdue'
                                          ? 'bg-rose-500'
                                          : timeline.tone === 'dueSoon'
                                          ? 'bg-orange-500'
                                          : timeline.tone === 'completed'
                                          ? 'bg-emerald-600'
                                          : 'bg-blue-600'
                                      }`}
                                      style={{ width: `${timeline.elapsedPercent}%` }}
                                    />
                                  </div>

                                  {(project.milestonesCount > 0 || (project.totalApprovedHours || 0) > 0) && (
                                    <div className="flex items-center justify-between gap-2 text-[11px] pt-0.5 border-t border-slate-200/60 tabular">
                                      <span className="inline-flex items-center gap-1 text-[#1E3A8A] font-semibold">
                                        <Flag size={11} className="shrink-0" />
                                        <span>
                                          {project.actualProgressPercent !== null && project.actualProgressPercent !== undefined
                                            ? `Nghiệm thu: ${project.actualProgressPercent}% (${project.completedMilestonesCount || 0}/${project.milestonesCount} mốc)`
                                            : 'Chưa có mốc'}
                                        </span>
                                      </span>
                                      <span className="inline-flex items-center gap-1 text-slate-600 font-semibold">
                                        <Clock size={11} className="text-slate-400 shrink-0" />
                                        <span>{formatHours(project.totalApprovedHours || 0)} dự án</span>
                                      </span>
                                    </div>
                                  )}

                                  <div className="flex items-center gap-1.5 text-[11px] text-slate-600 pt-0.5">
                                    <UserCheck size={13} className="text-blue-600 shrink-0" />
                                    <span>
                                      Tech Lead:{' '}
                                      <strong className={project.techLeadName ? 'text-slate-900' : 'text-orange-600'}>
                                        {project.techLeadName || 'Chưa chỉ định'}
                                      </strong>
                                    </span>
                                  </div>
                                </div>

                                {/* Teammates List */}
                                <div className="space-y-1.5">
                                  <span className="text-[11px] font-bold text-slate-500 block">
                                    Đồng đội cùng dự án ({teammates.length} người)
                                  </span>
                                  <div className="flex flex-wrap gap-1.5">
                                    {teammates.map((m) => {
                                      const tmRole = PROJECT_ROLE_LABELS[m.projectRole]?.shortLabel || m.projectRole;
                                      return (
                                        <div
                                          key={m.id}
                                          className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-slate-50 border border-slate-200/80 text-xs text-slate-700"
                                        >
                                          <div className="w-5 h-5 rounded-full bg-[#1E3A8A] text-white text-[10px] font-bold flex items-center justify-center shrink-0">
                                            {m.userName ? m.userName.charAt(0).toUpperCase() : 'U'}
                                          </div>
                                          <span className="font-semibold text-slate-800">{m.userName}</span>
                                          <span className="text-[10px] text-slate-500">({tmRole})</span>
                                        </div>
                                      );
                                    })}
                                  </div>
                                </div>
                              </div>

                              {/* External Links + View Detail Footer */}
                              <div className="px-5 py-3 bg-slate-50 border-t border-slate-100 flex items-center justify-between gap-2 text-xs">
                                <div className="flex items-center gap-3 text-slate-600 flex-wrap">
                                  {project.gitRepoUrl && (
                                    <a
                                      href={project.gitRepoUrl}
                                      target="_blank"
                                      rel="noreferrer"
                                      onClick={(e) => e.stopPropagation()}
                                      className="inline-flex items-center gap-1 hover:text-blue-600 font-medium transition"
                                    >
                                      <GitBranch size={13} />
                                      <span>Git</span>
                                    </a>
                                  )}

                                  {project.jiraUrl && (
                                    <a
                                      href={project.jiraUrl}
                                      target="_blank"
                                      rel="noreferrer"
                                      onClick={(e) => e.stopPropagation()}
                                      className="inline-flex items-center gap-1 hover:text-blue-600 font-medium transition"
                                    >
                                      <Kanban size={13} />
                                      <span>Jira</span>
                                    </a>
                                  )}

                                  {project.figmaUrl && (
                                    <a
                                      href={project.figmaUrl}
                                      target="_blank"
                                      rel="noreferrer"
                                      onClick={(e) => e.stopPropagation()}
                                      className="inline-flex items-center gap-1 hover:text-blue-600 font-medium transition"
                                    >
                                      <Palette size={13} />
                                      <span>Figma Design</span>
                                    </a>
                                  )}

                                  {!project.gitRepoUrl && !project.jiraUrl && !project.figmaUrl && (
                                    <span className="text-[11px] text-slate-400 italic">Chưa gắn link công cụ</span>
                                  )}
                                </div>

                                <div className="flex items-center gap-2 shrink-0 flex-wrap justify-end">
                                  {project.chatGroupId ? (
                                    <button
                                      type="button"
                                      onClick={(e) => {
                                        e.stopPropagation();
                                        navigate(`/employee/chat?groupId=${project.chatGroupId}`);
                                      }}
                                      className="px-3 py-1.5 text-xs font-bold bg-emerald-50 hover:bg-emerald-100 text-emerald-800 border border-emerald-200 rounded-xl transition flex items-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap"
                                      title="Mở nhóm thảo luận của dự án này trong Tab Thảo luận"
                                    >
                                      <MessageSquare size={13} />
                                      <span>Nhóm chat</span>
                                    </button>
                                  ) : isLead ? (
                                    <button
                                      type="button"
                                      disabled={creatingChatProjectId === project.id}
                                      onClick={(e) => {
                                        e.stopPropagation();
                                        handleCreateProjectChat(project);
                                      }}
                                      className="px-3 py-1.5 text-xs font-bold bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 rounded-xl transition flex items-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap disabled:opacity-60"
                                      title="Tạo nhóm thảo luận dự án bên Tab Thảo luận (tự động thêm thành viên dự án cùng Giám đốc & Trưởng phòng Công nghệ)"
                                    >
                                      {creatingChatProjectId === project.id ? (
                                        <Loader2 size={13} className="animate-spin" />
                                      ) : (
                                        <MessageSquarePlus size={13} />
                                      )}
                                      <span>
                                        {creatingChatProjectId === project.id ? 'Đang tạo...' : 'Tạo nhóm'}
                                      </span>
                                    </button>
                                  ) : null}

                                  <button
                                    type="button"
                                    onClick={(e) => {
                                      e.stopPropagation();
                                      setEditingWorklog(null);
                                      setWorklogInitialPreset(null);
                                      setWorklogInitialProjectId(project.id);
                                      setIsWorklogModalOpen(true);
                                    }}
                                    className="px-3 py-1.5 text-xs font-bold bg-[#1E3A8A] hover:bg-blue-700 text-white rounded-xl shadow-2xs transition flex items-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap"
                                  >
                                    <Plus size={13} />
                                    <span>Ghi giờ công</span>
                                  </button>

                                  <button
                                    type="button"
                                    onClick={(e) => {
                                      e.stopPropagation();
                                      navigate(`/employee/my-projects/${project.id}`);
                                    }}
                                    className="px-3 py-1.5 text-xs font-semibold bg-white hover:bg-slate-100 text-[#1E3A8A] border border-blue-200 rounded-xl transition flex items-center gap-1.5 shrink-0 cursor-pointer whitespace-nowrap"
                                  >
                                    <Eye size={13} />
                                    <span>Chi tiết</span>
                                  </button>
                                </div>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                )}

                {activeTab === 'timesheet' && (
                  <div className="space-y-5">
                    {/* Personal Worklog Control Bar */}
                    <div className="bg-white rounded-2xl border border-slate-200/90 shadow-2xs p-4 flex flex-col lg:flex-row lg:items-center justify-between gap-3">
                      <div className="flex flex-wrap items-center gap-2.5">
                        <TechMonthPicker
                          id="my-wl-month"
                          label="Tháng KPI:"
                          value={selectedMonth}
                          onChange={handleMonthChange}
                          align="left"
                        />

                        <label className="inline-flex items-center gap-2 px-3 py-1.5 rounded-xl bg-slate-50 border border-slate-200 text-xs font-semibold text-slate-700 cursor-pointer select-none">
                          <input
                            type="checkbox"
                            checked={wlMonthOnly}
                            onChange={(e) => setWlMonthOnly(e.target.checked)}
                            className="w-3.5 h-3.5 accent-[#1E3A8A]"
                          />
                          <span className="tabular">Chỉ lọc tháng {formatMonthShortVN(selectedMonth)}</span>
                        </label>

                        <select
                          value={wlProjectFilter}
                          onChange={(e) => setWlProjectFilter(e.target.value)}
                          className="px-3 py-1.5 text-xs font-semibold text-slate-700 bg-slate-50 border border-slate-200 rounded-xl outline-none focus:border-blue-500 cursor-pointer"
                        >
                          <option value="">Tất cả dự án</option>
                          {projects.map((p) => (
                            <option key={p.id} value={String(p.id)}>
                              [{p.projectCode}] {p.projectName}
                            </option>
                          ))}
                        </select>

                        <select
                          value={wlStatusFilter}
                          onChange={(e) => setWlStatusFilter(e.target.value)}
                          className="px-3 py-1.5 text-xs font-semibold text-slate-700 bg-slate-50 border border-slate-200 rounded-xl outline-none focus:border-blue-500 cursor-pointer"
                        >
                          <option value="">Tất cả trạng thái</option>
                          <option value="PENDING">Chờ thẩm định</option>
                          <option value="APPROVED">Đã phê duyệt</option>
                          <option value="REJECTED">Từ chối</option>
                        </select>
                      </div>

                      <button
                        type="button"
                        disabled={projects.length === 0}
                        onClick={() => {
                          setEditingWorklog(null);
                          setWorklogInitialPreset(null);
                          setWorklogInitialProjectId(projects[0]?.id || null);
                          setIsWorklogModalOpen(true);
                        }}
                        className="inline-flex items-center justify-center gap-1.5 px-4 py-2 bg-[#1E3A8A] hover:bg-blue-700 text-white rounded-xl text-xs font-bold shadow-xs transition cursor-pointer disabled:opacity-50 whitespace-nowrap shrink-0"
                      >
                        <Plus size={14} />
                        <span>Ghi giờ công</span>
                      </button>
                    </div>

                    {/* 4 Personal Timesheet KPI Wells */}
                    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3.5">
                      <div className="bg-white rounded-2xl border border-slate-200/90 p-4 space-y-1.5 shadow-2xs">
                        <span className="text-xs font-semibold text-slate-500 tabular">
                          Đã duyệt tháng {formatMonthShortVN(selectedMonth)}
                        </span>
                        <div className="flex items-baseline justify-between gap-2 tabular">
                          <p className="text-2xl font-extrabold text-[#1E3A8A]">
                            {formatHours(worklogSummary?.currentMonthApprovedHours ?? 0)}
                          </p>
                          <span className="text-xs font-bold text-slate-600">
                            {worklogSummary?.currentMonthManDays ?? 0} Man-days
                          </span>
                        </div>
                        <p className="text-[11px] text-slate-400 tabular">
                          Tổng lũy kế: {formatHours(worklogSummary?.totalApprovedHours ?? 0)}
                        </p>
                      </div>

                      <div className="bg-white rounded-2xl border border-slate-200/90 p-4 space-y-1.5 shadow-2xs">
                        <span className="text-xs font-semibold text-slate-500">Chờ thẩm định (Tháng)</span>
                        <div className="flex items-baseline justify-between gap-2 tabular">
                          <p className="text-2xl font-extrabold text-orange-600">
                            {formatHours(worklogSummary?.currentMonthPendingHours ?? 0)}
                          </p>
                          <span className="text-[11px] font-semibold text-slate-500">
                            Bị từ chối: {formatHours(worklogSummary?.totalRejectedHours ?? 0)}
                          </span>
                        </div>
                        <p className="text-[11px] text-slate-400">
                          Tổng chờ duyệt: {formatHours(worklogSummary?.totalPendingHours ?? 0)}
                        </p>
                      </div>

                      <div className="bg-white rounded-2xl border border-slate-200/90 p-4 space-y-1.5 shadow-2xs">
                        <span className="text-xs font-semibold text-slate-500">Giờ công tuần hiện tại</span>
                        <div className="flex items-baseline justify-between gap-2 tabular">
                          <p className="text-2xl font-extrabold text-slate-900">
                            {formatHours(worklogSummary?.currentWeekHours ?? 0)}
                          </p>
                          <span className="text-[11px] font-medium text-slate-500">Định mức 40h/tuần</span>
                        </div>
                        <div className="w-full h-1.5 rounded-full bg-slate-100 overflow-hidden">
                          <div
                            className="h-full rounded-full bg-[#1E3A8A]"
                            style={{ width: `${Math.min(100, Math.round(((worklogSummary?.currentWeekHours || 0) / 40) * 100))}%` }}
                          />
                        </div>
                      </div>

                      <div className="bg-white rounded-2xl border border-slate-200/90 p-4 space-y-1.5 shadow-2xs">
                        <span className="text-xs font-semibold text-slate-500">Tỷ lệ Billable tháng</span>
                        <div className="flex items-baseline justify-between gap-2 tabular">
                          <p className="text-2xl font-extrabold text-emerald-700">
                            {worklogSummary?.billablePercent ?? 0}%
                          </p>
                          <span className="text-[11px] font-semibold text-slate-500">
                            {formatHours(worklogSummary?.billableApprovedHours ?? 0)} tính phí
                          </span>
                        </div>
                        <div className="w-full h-1.5 rounded-full bg-slate-100 overflow-hidden">
                          <div
                            className="h-full rounded-full bg-emerald-600"
                            style={{ width: `${Math.min(100, worklogSummary?.billablePercent ?? 0)}%` }}
                          />
                        </div>
                      </div>
                    </div>

                    {/* Personal Worklogs Table */}
                    <div
                      ref={myWorklogTableRef}
                      className="bg-white rounded-2xl border border-slate-200/90 shadow-2xs overflow-hidden"
                    >
                      <div className="px-5 py-3.5 border-b border-slate-200 flex items-center justify-between">
                        <h3 className="text-sm font-bold text-slate-900 flex items-center gap-2">
                          <Clock size={16} className="text-[#1E3A8A]" />
                          <span>Danh sách Nhật ký Giờ công ({filteredWorklogs.length} bản ghi)</span>
                        </h3>
                      </div>

                      {filteredWorklogs.length === 0 ? (
                        <div className="p-10 text-center space-y-2.5">
                          <Clock size={36} className="mx-auto text-slate-300" />
                          <p className="text-sm font-bold text-slate-700">Chưa có nhật ký giờ công phù hợp</p>
                          <p className="text-xs text-slate-400">
                            {projects.length === 0
                              ? 'Bạn cần đang tham gia ít nhất một dự án để ghi nhận giờ công.'
                              : 'Bấm "Ghi giờ công" để báo cáo giờ làm việc kỹ thuật hoặc bỏ lọc tháng để xem các tháng trước.'}
                          </p>
                        </div>
                      ) : (
                        <div className="overflow-x-auto">
                          <table className="w-full text-left border-collapse">
                            <thead>
                              <tr className="bg-slate-50 border-b border-slate-200 text-[11px] font-bold text-slate-500 uppercase tracking-wider">
                                <th className="py-3 px-4 whitespace-nowrap">Ngày</th>
                                <th className="py-3 px-4">Dự án &amp; Hạng mục kỹ thuật</th>
                                <th className="py-3 px-4 whitespace-nowrap">Số giờ</th>
                                <th className="py-3 px-4 whitespace-nowrap">Trạng thái</th>
                                <th className="py-3 px-4 text-right whitespace-nowrap">Thao tác</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 text-xs text-slate-700">
                              {filteredWorklogs.map((w) => {
                                const typeCfg = WORKLOG_TYPE_CONFIG[w.workType] || {
                                  shortLabel: w.workType,
                                  badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
                                };
                                const statusCfg = WORKLOG_STATUS_CONFIG[w.approvalStatus] || {
                                  label: w.approvalStatus,
                                  badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
                                };
                                const isLocked = w.approvalStatus === 'APPROVED';
                                const isHighlighted = highlightedWorklogId === String(w.id);

                                return (
                                  <tr
                                    key={w.id}
                                    id={`my-worklog-row-${w.id}`}
                                    className={`transition duration-300 ${
                                      isHighlighted
                                        ? 'bg-blue-50/95 ring-2 ring-inset ring-blue-500'
                                        : 'hover:bg-blue-50/30'
                                    }`}
                                  >
                                    <td className="py-3.5 px-4 align-top whitespace-nowrap tabular font-bold text-slate-900">
                                      {formatDateVN(w.workDate)}
                                    </td>
                                    <td className="py-3.5 px-4 align-top max-w-lg space-y-1.5">
                                      <div className="flex items-center gap-1.5 flex-wrap">
                                        <span className="font-mono text-[10px] font-bold px-2 py-0.5 rounded bg-blue-50 text-[#1E3A8A] border border-blue-200">
                                          {w.projectCode}
                                        </span>
                                        <span className={`text-[10px] font-bold px-2 py-0.5 rounded-md border whitespace-nowrap ${typeCfg.badgeClass}`}>
                                          {typeCfg.shortLabel}
                                        </span>
                                        <span
                                          className={`text-[10px] font-bold px-2 py-0.5 rounded-md border whitespace-nowrap ${
                                            w.isBillable
                                              ? 'bg-emerald-50 text-emerald-700 border-emerald-200'
                                              : 'bg-slate-100 text-slate-600 border-slate-200'
                                          }`}
                                        >
                                          {w.isBillable ? 'Billable' : 'Internal'}
                                        </span>
                                      </div>

                                      {w.milestoneTitle && (
                                        <p className="text-[11px] font-semibold text-blue-700">
                                          Mốc: {w.milestoneTitle}
                                        </p>
                                      )}

                                      <p className="text-slate-700 leading-relaxed text-pretty">{w.taskSummary}</p>

                                      {w.referenceUrl && (
                                        <a
                                          href={w.referenceUrl}
                                          target="_blank"
                                          rel="noreferrer"
                                          className="inline-flex items-center gap-1 text-[11px] font-semibold text-blue-600 hover:underline"
                                        >
                                          <span>Link PR / Task</span>
                                          <ExternalLink size={11} />
                                        </a>
                                      )}

                                      {w.approvalStatus === 'REJECTED' && w.rejectionReason && (
                                        <div className="p-2.5 rounded-lg bg-rose-50 border border-rose-200 text-[11px] text-rose-700 space-y-1">
                                          <p className="font-bold text-rose-800">Lý do từ chối:</p>
                                          <p className="whitespace-pre-line leading-relaxed">{w.rejectionReason}</p>
                                          <p className="text-[10px] font-medium text-rose-600/90">
                                            Vui lòng sửa và gửi duyệt lại.
                                          </p>
                                        </div>
                                      )}
                                    </td>

                                    <td className="py-3.5 px-4 align-top whitespace-nowrap tabular">
                                      <strong className="text-sm text-[#1E3A8A]">{formatHours(w.hoursSpent)}</strong>
                                    </td>

                                    <td className="py-3.5 px-4 align-top whitespace-nowrap">
                                      <span className={`inline-block text-[11px] font-bold px-2.5 py-0.5 rounded-full border whitespace-nowrap shrink-0 ${statusCfg.badgeClass}`}>
                                        {statusCfg.label}
                                      </span>
                                      {w.approverName && (
                                        <p className="text-[10px] text-slate-400 mt-1">Bởi {w.approverName}</p>
                                      )}
                                    </td>

                                    <td className="py-3.5 px-4 align-top text-right whitespace-nowrap">
                                      {isLocked ? (
                                        <span className="inline-flex items-center gap-1 text-[11px] font-semibold text-slate-400">
                                          <Lock size={12} />
                                          <span>Đã khóa duyệt</span>
                                        </span>
                                      ) : (
                                        <div className="inline-flex items-center gap-1">
                                          <button
                                            type="button"
                                            onClick={() => {
                                              setEditingWorklog(w);
                                              setWorklogInitialPreset(null);
                                              setWorklogInitialProjectId(w.projectId);
                                              setIsWorklogModalOpen(true);
                                            }}
                                            className="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg text-[11px] font-semibold text-blue-700 bg-blue-50 hover:bg-blue-100 border border-blue-200 transition cursor-pointer"
                                          >
                                            <Edit3 size={12} />
                                            <span>{w.approvalStatus === 'REJECTED' ? 'Sửa & Gửi lại' : 'Sửa'}</span>
                                          </button>
                                          <button
                                            type="button"
                                            onClick={() => setDeleteWorklogTarget(w)}
                                            className="p-1.5 text-slate-400 hover:text-rose-600 hover:bg-rose-50 rounded-lg transition cursor-pointer"
                                            title="Xóa bản ghi"
                                          >
                                            <Trash2 size={14} />
                                          </button>
                                        </div>
                                      )}
                                    </td>
                                  </tr>
                                );
                              })}
                            </tbody>
                          </table>
                        </div>
                      )}
                    </div>
                  </div>
                )}

                {activeTab === 'tasks' && (
                  <MySprintTasksTab
                    refreshSignal={tasksRefreshSignal}
                    onTasksCountChange={(open, total) =>
                      setMyTasksSummary((prev) =>
                        prev.open === open && prev.total === total ? prev : { open, total }
                      )
                    }
                    onQuickWorklog={(task) => {
                      setEditingWorklog(null);
                      setWorklogInitialProjectId(task.projectId);
                      setWorklogInitialPreset({
                        projectId: task.projectId,
                        milestoneId: task.milestoneId || null,
                        milestoneTitle: task.milestoneTitle || '',
                        taskId: task.id || null,
                        workType: inferWorklogTypeFromTask(task),
                        taskTitle: task.title || '',
                        sprintCode: task.sprintCode || '',
                        referenceUrl: task.deliverableUrl || '',
                      });
                      setIsWorklogModalOpen(true);
                    }}
                  />
                )}

                {activeTab === 'profile' && (
                  <MyTechProfileTab
                    externalProfile={myProfile}
                    onRefreshProfile={() => loadAllData({ quiet: true })}
                  />
                )}

                {activeTab === 'reviews' && (
                  <MyPerformanceCareerTab
                    overview={myPerfOverview}
                    onOpenSelfReview={setSelfReviewTarget}
                    onSelectReviewDetail={setSelectedReviewDetail}
                    onGoToProfileTab={() => handleSelectTab('profile')}
                    focusReviewRequest={focusReviewRequest}
                    onFocusHandled={handleFocusHandled}
                  />
                )}
              </motion.div>
            </AnimatePresence>
          </>
        )}

        {/* Popup Xem Chi tiết Dự án (Chế độ Read-Only cho Kỹ sư — Không hiển thị Sửa / Phân bổ / AI Health Brief) */}
        <ProjectDetailModal
          isOpen={!!selectedDetailProject}
          onClose={() => setSelectedDetailProject(null)}
          project={selectedDetailProject}
          canManageMilestones={false}
          canAnalyzeHealth={false}
          hasTopModalOpen={
            !!selfReviewTarget || !!selectedReviewDetail || isWorklogModalOpen || !!deleteWorklogTarget
          }
        />

        {/* Modal Tự đánh giá & Đề xuất Nâng bậc Kỹ năng */}
        <SelfReviewModal
          isOpen={!!selfReviewTarget}
          onClose={() => setSelfReviewTarget(null)}
          review={selfReviewTarget}
          availableSkills={availableSkills}
          mySkills={myProfile?.skills || []}
          onSuccess={() => loadAllData({ quiet: true })}
        />

        {/* Modal Xem chi tiết Phiếu Đánh giá (Chế độ Chỉ xem cho Kỹ sư - Ẩn mọi thông tin lương B-10) */}
        <TechReviewDetailModal
          isOpen={!!selectedReviewDetail}
          onClose={() => setSelectedReviewDetail(null)}
          reviewId={selectedReviewDetail?.id}
          initialReview={selectedReviewDetail}
          viewerRole="nhan_vien"
          currentUserId={user?.userId}
          readOnlyMode={true}
        />

        {/* Modal Ghi nhận / Chỉnh sửa Giờ công */}
        <WorklogModal
          isOpen={isWorklogModalOpen}
          onClose={() => {
            setIsWorklogModalOpen(false);
            setEditingWorklog(null);
            setWorklogInitialProjectId(null);
            setWorklogInitialPreset(null);
          }}
          projects={projects}
          existingWorklogs={worklogSummary?.worklogs || []}
          initialProjectId={worklogInitialProjectId}
          initialPreset={worklogInitialPreset}
          initialData={editingWorklog}
          onSuccess={async () => {
            setTasksRefreshSignal((s) => s + 1);
            await loadAllData({ quiet: true });
          }}
        />

        {/* Modal Xem Chi tiết Chương trình Kèm cặp 1-1 */}
        {viewingMentorship && (
          <MentorshipDetailModal
            program={
              myMentorshipPrograms.find((item) => item.id === viewingMentorship.id) || viewingMentorship
            }
            onClose={() => setViewingMentorship(null)}
            onOpenCheckins={(prog, openAdd) => setCheckinTarget({ program: prog, openAdd })}
            onProposeGraduation={(prog) => setProposingGraduationTarget(prog)}
            isMentor={
              (user?.userId ?? user?.id) != null &&
              String(viewingMentorship.mentorId) === String(user?.userId ?? user?.id)
            }
            canCheckin={true}
          />
        )}

        {/* Modal Nhật ký & Ghi nhận Check-in 1-1 */}
        {checkinTarget?.program && (
          <MentorshipCheckinModal
            program={checkinTarget.program}
            initialOpenAddForm={checkinTarget.openAdd}
            onClose={() => setCheckinTarget(null)}
            onCheckinAdded={() => loadAllData({ quiet: true })}
            toast={toast}
          />
        )}

        {/* Modal Mentor gửi Nhận xét tổng kết & Đề xuất Tốt nghiệp */}
        {proposingGraduationTarget && (
          <MentorshipGraduationProposalModal
            program={
              myMentorshipPrograms.find((item) => item.id === proposingGraduationTarget.id) ||
              proposingGraduationTarget
            }
            onClose={() => setProposingGraduationTarget(null)}
            onProposed={() => loadAllData({ quiet: true })}
            toast={toast}
          />
        )}

        {/* Modal Kỹ sư chấm điểm & nhận xét phỏng vấn (Module 2 HR ↔ Tech) */}
        {interviewFeedbackTarget &&
          createPortal(
            <div
              data-tech-modal="true"
              className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
            >
              <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden"
              >
                <div className="flex items-center justify-between px-5 py-4 border-b border-slate-100 bg-slate-50/70">
                  <div>
                    <h3 className="text-sm font-extrabold text-slate-900">Phiếu đánh giá chuyên môn Phỏng vấn</h3>
                    <p className="text-[11px] text-slate-500 mt-0.5">
                      Ứng viên: <strong className="text-slate-700">{interviewFeedbackTarget.candidateName}</strong> • {interviewFeedbackTarget.jobTitle} (Vòng {interviewFeedbackTarget.roundNumber || 1})
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => setInterviewFeedbackTarget(null)}
                    className="p-1.5 rounded-lg text-slate-400 hover:text-slate-600 hover:bg-slate-200/60 transition cursor-pointer"
                  >
                    <X size={16} />
                  </button>
                </div>

                <div className="p-5 space-y-4">
                  {interviewFeedbackTarget.scheduledStart &&
                    Date.now() < new Date(interviewFeedbackTarget.scheduledStart).getTime() && (
                      <div className="flex items-start gap-2 rounded-xl border border-amber-300 bg-amber-50 px-3 py-2.5 text-[11px] text-amber-900">
                        <AlertTriangle size={14} className="text-amber-600 shrink-0 mt-0.5" />
                        <span>
                          <strong>Lưu ý kiểm toán:</strong> Lịch phỏng vấn dự kiến lúc{' '}
                          <strong>
                            {new Date(interviewFeedbackTarget.scheduledStart).toLocaleString('vi-VN', {
                              hour: '2-digit',
                              minute: '2-digit',
                              day: '2-digit',
                              month: '2-digit',
                              year: 'numeric',
                            })}
                          </strong>
                          . Bạn đang gửi phiếu đánh giá trước giờ hẹn — hệ thống sẽ lưu dấu vết thời điểm gửi.
                        </span>
                      </div>
                    )}
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
                    <div>
                      <label className="block text-xs font-bold text-slate-700 mb-1">Điểm chuyên môn (0–100) *</label>
                      <input
                        type="number"
                        min="0"
                        max="100"
                        value={interviewFeedbackForm.score}
                        onChange={(e) => setInterviewFeedbackForm((prev) => ({ ...prev, score: e.target.value }))}
                        className="w-full px-3 py-2 text-xs rounded-xl border border-slate-200 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15"
                      />
                    </div>
                    <div>
                      <label className="block text-xs font-bold text-slate-700 mb-1">Khuyến nghị tuyển dụng *</label>
                      <select
                        value={interviewFeedbackForm.recommendation}
                        onChange={(e) => setInterviewFeedbackForm((prev) => ({ ...prev, recommendation: e.target.value }))}
                        className="w-full px-3 py-2 text-xs rounded-xl border border-slate-200 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15 bg-white"
                      >
                        <option value="PASS">Đạt (PASS)</option>
                        <option value="HOLD">Cần cân nhắc (HOLD)</option>
                        <option value="FAIL">Không đạt (FAIL)</option>
                      </select>
                    </div>
                  </div>
                  <div>
                    <label className="block text-xs font-bold text-slate-700 mb-1">Nhận xét kỹ thuật chi tiết *</label>
                    <textarea
                      rows={4}
                      value={interviewFeedbackForm.comments}
                      onChange={(e) => setInterviewFeedbackForm((prev) => ({ ...prev, comments: e.target.value }))}
                      placeholder="Đánh giá kiến thức nền tảng, giải quyết vấn đề, tư duy thiết kế hệ thống và mức độ phù hợp team..."
                      className="w-full px-3 py-2 text-xs rounded-xl border border-slate-200 outline-none focus:border-blue-500 focus:ring-2 focus:ring-blue-500/15"
                    />
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2 px-5 py-3.5 border-t border-slate-100 bg-slate-50/50">
                  <button
                    type="button"
                    disabled={interviewActionBusyId === interviewFeedbackTarget.interviewId}
                    onClick={() => setInterviewFeedbackTarget(null)}
                    className="px-4 py-2 text-xs font-semibold text-slate-700 bg-white border border-slate-200 hover:bg-slate-100 rounded-xl transition cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="button"
                    disabled={interviewActionBusyId === interviewFeedbackTarget.interviewId || !interviewFeedbackForm.comments.trim()}
                    onClick={handleSubmitTechInterviewFeedback}
                    className="px-4 py-2 text-xs font-bold text-white bg-blue-600 hover:bg-blue-700 rounded-xl shadow-xs transition cursor-pointer disabled:opacity-50"
                  >
                    {interviewActionBusyId === interviewFeedbackTarget.interviewId ? 'Đang gửi...' : 'Gửi phiếu đánh giá'}
                  </button>
                </div>
              </motion.div>
            </div>,
            document.body
          )}

        {/* Modal Chủ trì Kỹ thuật hoàn tất buổi phỏng vấn */}
        {interviewCompleteTarget &&
          createPortal(
            <div
              data-tech-modal="true"
              className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
            >
              <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-lg border border-slate-200 overflow-hidden"
              >
                <div className="flex items-center justify-between px-5 py-4 border-b border-slate-100 bg-emerald-50/60">
                  <div>
                    <h3 className="text-sm font-extrabold text-slate-900">Hoàn tất &amp; Kết luận buổi phỏng vấn</h3>
                    <p className="text-[11px] text-slate-600 mt-0.5">
                      Ứng viên: <strong>{interviewCompleteTarget.candidateName}</strong> • {interviewCompleteTarget.jobTitle} (Vòng {interviewCompleteTarget.roundNumber || 1})
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => setInterviewCompleteTarget(null)}
                    className="p-1.5 rounded-lg text-slate-400 hover:text-slate-600 hover:bg-slate-200/60 transition cursor-pointer"
                  >
                    <X size={16} />
                  </button>
                </div>

                <div className="p-5 space-y-3">
                  {interviewCompleteTarget.scheduledStart &&
                    Date.now() < new Date(interviewCompleteTarget.scheduledStart).getTime() && (
                      <div className="flex items-start gap-2 rounded-xl border border-amber-300 bg-amber-50 px-3 py-2.5 text-[11px] text-amber-900">
                        <AlertTriangle size={14} className="text-amber-600 shrink-0 mt-0.5" />
                        <span>
                          <strong>Cảnh báo hoàn tất sớm:</strong> Lịch phỏng vấn dự kiến lúc{' '}
                          <strong>
                            {new Date(interviewCompleteTarget.scheduledStart).toLocaleString('vi-VN', {
                              hour: '2-digit',
                              minute: '2-digit',
                              day: '2-digit',
                              month: '2-digit',
                              year: 'numeric',
                            })}
                          </strong>
                          . Chỉ xác nhận hoàn tất nếu buổi phỏng vấn đã thực sự diễn ra sớm hơn lịch; hệ thống sẽ gắn dấu vết kiểm toán.
                        </span>
                      </div>
                    )}
                  <label className="block text-xs font-bold text-slate-700">Kết luận tổng hợp của người chủ trì *</label>
                  <textarea
                    rows={4}
                    value={interviewConclusionText}
                    onChange={(e) => setInterviewConclusionText(e.target.value)}
                    placeholder="VD: Ứng viên nắm chắc Java Core, Spring Boot và xử lý giao dịch thực tế tốt. Đề xuất chuyển sang Vòng 2."
                    className="w-full px-3 py-2 text-xs rounded-xl border border-slate-200 outline-none focus:border-emerald-500 focus:ring-2 focus:ring-emerald-500/15"
                  />
                </div>

                <div className="flex items-center justify-end gap-2 px-5 py-3.5 border-t border-slate-100 bg-slate-50/50">
                  <button
                    type="button"
                    disabled={interviewActionBusyId === interviewCompleteTarget.interviewId}
                    onClick={() => setInterviewCompleteTarget(null)}
                    className="px-4 py-2 text-xs font-semibold text-slate-700 bg-white border border-slate-200 hover:bg-slate-100 rounded-xl transition cursor-pointer"
                  >
                    Hủy
                  </button>
                  <button
                    type="button"
                    disabled={interviewActionBusyId === interviewCompleteTarget.interviewId || !interviewConclusionText.trim()}
                    onClick={handleCompleteTechInterview}
                    className="px-4 py-2 text-xs font-bold text-white bg-emerald-600 hover:bg-emerald-700 rounded-xl shadow-xs transition cursor-pointer disabled:opacity-50"
                  >
                    {interviewActionBusyId === interviewCompleteTarget.interviewId ? 'Đang lưu...' : 'Xác nhận hoàn tất'}
                  </button>
                </div>
              </motion.div>
            </div>,
            document.body
          )}

        {/* Dialog xác nhận xóa bản ghi giờ công */}
        {deleteWorklogTarget &&
          createPortal(
            <div
              data-tech-modal="true"
              className="fixed inset-0 z-[10000] flex items-center justify-center p-4 bg-slate-900/60 backdrop-blur-xs"
            >
              <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
                onClick={(e) => e.stopPropagation()}
                className="bg-white rounded-2xl shadow-2xl w-full max-w-md p-6 border border-slate-200 space-y-4"
              >
                <div className="flex items-start gap-3.5">
                  <div className="w-11 h-11 rounded-2xl bg-rose-50 text-rose-600 border border-rose-100 flex items-center justify-center shrink-0">
                    <Trash2 size={20} />
                  </div>
                  <div className="space-y-1">
                    <h3 className="text-sm font-bold text-slate-900">Xác nhận xóa nhật ký giờ công</h3>
                    <p className="text-xs text-slate-600 leading-relaxed">
                      Bạn có chắc muốn xóa bản ghi{' '}
                      <strong className="text-slate-900">{formatHours(deleteWorklogTarget.hoursSpent)}</strong> ngày{' '}
                      <strong className="text-slate-900 tabular">{formatDateVN(deleteWorklogTarget.workDate)}</strong> tại dự án{' '}
                      <strong>{deleteWorklogTarget.projectCode}</strong> không?
                    </p>
                  </div>
                </div>

                <div className="flex items-center justify-end gap-2.5 pt-2 border-t border-slate-100">
                  <button
                    type="button"
                    disabled={deletingWorklog}
                    onClick={() => setDeleteWorklogTarget(null)}
                    className="px-4 py-2 text-xs font-semibold text-slate-700 bg-slate-100 hover:bg-slate-200 rounded-xl transition cursor-pointer"
                  >
                    Hủy bỏ
                  </button>
                  <button
                    type="button"
                    disabled={deletingWorklog}
                    onClick={handleConfirmDeleteWorklog}
                    className="px-4 py-2 text-xs font-bold text-white bg-rose-600 hover:bg-rose-700 rounded-xl shadow-xs transition cursor-pointer disabled:opacity-50"
                  >
                    {deletingWorklog ? 'Đang xóa...' : 'Xác nhận xóa'}
                  </button>
                </div>
              </motion.div>
            </div>,
            document.body
          )}
      </div>
    </MotionConfig>
  );
}