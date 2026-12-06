import React, { useState, useEffect, useMemo, useCallback, useRef } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate, useSearchParams, useLocation } from 'react-router-dom';
import {
  FolderGit2,
  Plus,
  Users,
  UserPlus,
  Cpu,
  ShieldCheck,
  RefreshCw,
  AlertTriangle,
  Activity,
  Layers,
  CheckCircle2,
  Trash2,
  X,
  Briefcase,
  Clock,
  TrendingUp,
  ArrowLeftRight,
  Sparkles,
  ArrowRight,
} from 'lucide-react';
import { MotionConfig, motion, AnimatePresence } from 'framer-motion';
import { ResponsiveContainer, PieChart, Pie, Cell, Tooltip } from 'recharts';
import api from '../../services/api';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../components/common/Toast';
import { PROJECT_STATUS_CONFIG, PROJECT_ROLE_LABELS, computeTimelineHealth, getCurrentMonthStr, isTechDepartment } from './techHelpers';
import {
  isMatchingLiveNotificationNavToken,
  clearLiveNotificationNavToken,
} from '../../utils/notificationUtils';
import ProjectsPortfolioTab from './components/ProjectsPortfolioTab';
import CapacityBenchTab from './components/CapacityBenchTab';
import SkillsMatrixTab from './components/SkillsMatrixTab';
import TimesheetAnalyticsTab from './components/TimesheetAnalyticsTab';
import PerformanceCareerTab from './components/PerformanceCareerTab';
import ProjectFormModal from './components/ProjectFormModal';
import StaffingModal from './components/StaffingModal';
import ProjectDetailModal from './components/ProjectDetailModal';
import TechProfileModal from './components/TechProfileModal';
import ProjectSelectModal from './components/ProjectSelectModal';
import CreateEvaluationCycleModal from './components/CreateEvaluationCycleModal';
import TechReviewDetailModal from './components/TechReviewDetailModal';
import CrossDeptHandoffPanel, { TECH_HR_TASK_TYPES } from './components/CrossDeptHandoffPanel';
import TechGapRequisitionModal from './components/TechGapRequisitionModal';
import ProvisionProjectFromHandoverModal from './components/ProvisionProjectFromHandoverModal';
import StaffingRequestApprovalModal from './components/StaffingRequestApprovalModal';

function StatusDonutTooltip({ active, payload }) {
  if (!active || !payload || !payload.length) return null;
  const d = payload[0].payload;
  return (
    <div className="bg-[#0F2557] text-white px-3 py-2 rounded-xl shadow-lg border border-blue-800 text-xs tabular">
      <p className="font-bold">{d.label}</p>
      <p className="text-blue-100 mt-0.5">
        <strong className="text-white">{d.value}</strong> dự án ({d.percent}%)
      </p>
    </div>
  );
}

const VALID_TABS = ['projects', 'bench', 'skills', 'timesheet', 'reviews'];

export default function TechProjectListPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const location = useLocation();
  const roleNormalized = user?.role?.toLowerCase() || '';
  const isCeo = roleNormalized === 'ceo';
  const isTechDept = isTechDepartment(user?.tenPhong);
  const isReadOnly = isCeo || (roleNormalized !== 'admin' && !isTechDept);

  const roleBadgeLabel =
    roleNormalized === 'giam_doc_phong_ban'
      ? 'Giám đốc Công nghệ • Điều hành'
      : roleNormalized === 'truong_phong'
      ? 'Trưởng phòng Công nghệ • Điều phối'
      : isCeo
      ? 'Giám sát Điều hành (Chỉ xem)'
      : 'Quản lý Công nghệ';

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

  // Data states
  const [projects, setProjects] = useState([]);
  const [benchUsers, setBenchUsers] = useState([]);
  const [matrixData, setMatrixData] = useState([]);
  const [availableSkills, setAvailableSkills] = useState([]);
  const [selectedMonth, setSelectedMonth] = useState(initialMonthFromQuery);
  const selectedMonthRef = useRef(selectedMonth);
  selectedMonthRef.current = selectedMonth;
  const [worklogs, setWorklogs] = useState([]);
  const [worklogPageData, setWorklogPageData] = useState(null);
  const [worklogQuery, setWorklogQuery] = useState({
    page: 0,
    size: 5,
    projectId: '',
    userId: '',
    status: '',
    auditFilter: '',
  });
  const worklogQueryRef = useRef(worklogQuery);
  worklogQueryRef.current = worklogQuery;
  const [worklogsLoading, setWorklogsLoading] = useState(false);
  const [worklogAnalytics, setWorklogAnalytics] = useState(null);
  const [expiringCerts, setExpiringCerts] = useState([]);
  const [remindingCertId, setRemindingCertId] = useState(null);
  const [reviewCycles, setReviewCycles] = useState([]);
  const [selectedCycleId, setSelectedCycleId] = useState('');
  const selectedCycleIdRef = useRef(selectedCycleId);
  selectedCycleIdRef.current = selectedCycleId;
  const [reviews, setReviews] = useState([]);
  const [reviewPageData, setReviewPageData] = useState(null);
  const [reviewQuery, setReviewQuery] = useState({
    page: 0,
    size: 10,
    status: '',
    grade: '',
    keyword: '',
  });
  const reviewQueryRef = useRef(reviewQuery);
  reviewQueryRef.current = reviewQuery;
  const [reviewsLoading, setReviewsLoading] = useState(false);
  const [reviewAnalytics, setReviewAnalytics] = useState(null);
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');
  const [lastUpdated, setLastUpdated] = useState(null);
  const lastFetchTimeRef = useRef(0);
  const initialLiveFocusWorklogIdRef = useRef(
    initialTabFromQuery === 'timesheet' &&
      isMatchingLiveNotificationNavToken(location.state?.fromNotificationAt)
      ? searchParams.get('worklogId') || null
      : null
  );
  const initialLiveFocusReviewIdRef = useRef(
    initialTabFromQuery === 'reviews' &&
      isMatchingLiveNotificationNavToken(location.state?.fromNotificationAt)
      ? searchParams.get('reviewId') || null
      : null
  );

  // Navigation & filter states
  const [activeTab, setActiveTab] = useState(initialTabFromQuery); // 'projects' | 'bench' | 'skills' | 'timesheet' | 'reviews'
  const [projectStatusFilter, setProjectStatusFilter] = useState('');
  const [focusWorklogRequest, setFocusWorklogRequest] = useState(null);
  const [focusUserRequest, setFocusUserRequest] = useState(null);
  const [focusReviewRequest, setFocusReviewRequest] = useState(null);

  // Nested / Stacked Modals
  const [selectedDetailProject, setSelectedDetailProject] = useState(null);
  const [isFormOpen, setIsFormOpen] = useState(false);
  const [editingProject, setEditingProject] = useState(null);
  const [isHandoffOpen, setIsHandoffOpen] = useState(false);
  const [openHandoffCount, setOpenHandoffCount] = useState(0);
  const [gapReqModalState, setGapReqModalState] = useState({ isOpen: false, project: null, skills: [], reason: '' });
  const [salesInbox, setSalesInbox] = useState(null);
  const [readyHandovers, setReadyHandovers] = useState([]);
  const [provisionHandover, setProvisionHandover] = useState(null);
  const [staffingRequests, setStaffingRequests] = useState([]);
  const [staffingApprovalModal, setStaffingApprovalModal] = useState({ isOpen: false, initialRequestId: null });

  const loadSalesBridge = useCallback(() => {
    api.get('/api/tech-sales/tech-inbox-summary').then((r) => setSalesInbox(r.data?.data || null)).catch(() => {});
    api.get('/api/tech-sales/handovers/ready-for-project').then((r) => setReadyHandovers(r.data?.data || [])).catch(() => {});
  }, []);

  const loadStaffingRequests = useCallback(() => {
    if (isReadOnly) return;
    api
      .get('/api/tech/staffing-requests')
      .then((r) => setStaffingRequests(r.data?.data || []))
      .catch(() => {});
  }, [isReadOnly]);

  useEffect(() => {
    api
      .get('/api/tech-hr/handoff-tasks', { params: { direction: 'INCOMING', status: 'OPEN' } })
      .then((res) =>
        setOpenHandoffCount((res.data?.data || []).filter((t) => TECH_HR_TASK_TYPES.has(t.taskType)).length)
      )
      .catch(() => {});
    loadSalesBridge();
    loadStaffingRequests();
  }, [loadSalesBridge, loadStaffingRequests]);

  // Mở trực tiếp Popup duyệt xin cấp nhân sự khi bấm vào thông báo (?staffingRequestId=...)
  useEffect(() => {
    if (isReadOnly) return;
    const reqIdParam = searchParams.get('staffingRequestId');
    if (reqIdParam) {
      loadStaffingRequests();
      setStaffingApprovalModal({ isOpen: true, initialRequestId: Number(reqIdParam) });
      const cleaned = new URLSearchParams(searchParams);
      cleaned.delete('staffingRequestId');
      const cleanStr = cleaned.toString();
      navigate(
        { pathname: location.pathname, search: cleanStr ? `?${cleanStr}` : '' },
        { replace: true, state: null }
      );
    }
  }, [searchParams, isReadOnly, loadStaffingRequests, navigate, location.pathname]);
  const [staffingProject, setStaffingProject] = useState(null);
  const [staffingInitialUserId, setStaffingInitialUserId] = useState(null);
  const [staffingInitialAllocation, setStaffingInitialAllocation] = useState(null);
  const [isCycleModalOpen, setIsCycleModalOpen] = useState(false);
  const [selectedReview, setSelectedReview] = useState(null);

  // Engineer Tech Profile & Quick Project Selection
  const [selectedProfile, setSelectedProfile] = useState(null);
  const [loadingProfileId, setLoadingProfileId] = useState(null);
  const [verifyingId, setVerifyingId] = useState(null);
  const [projectSelectCandidate, setProjectSelectCandidate] = useState(null);

  // Delete Confirm Modal State
  const [deleteConfirm, setDeleteConfirm] = useState({
    isOpen: false,
    projectId: null,
    projectName: '',
  });
  const [deleting, setDeleting] = useState(false);

  const buildWorklogParams = useCallback((monthStr, queryObj, focusId = null) => {
    const q = queryObj || {};
    return {
      month: monthStr || getCurrentMonthStr(),
      page: q.page ?? 0,
      size: q.size ?? 5,
      ...(q.projectId ? { projectId: Number(q.projectId) } : {}),
      ...(q.userId ? { userId: Number(q.userId) } : {}),
      ...(q.status ? { status: q.status } : {}),
      ...(q.auditFilter ? { auditFilter: q.auditFilter } : {}),
      ...(focusId ? { focusWorklogId: Number(focusId) } : {}),
    };
  }, []);

  const applyWorklogPageResponse = useCallback((pageDto) => {
    setWorklogPageData(pageDto || null);
    setWorklogs(pageDto?.content || []);
    if (
      pageDto &&
      typeof pageDto.number === 'number' &&
      pageDto.number !== worklogQueryRef.current.page
    ) {
      const synced = { ...worklogQueryRef.current, page: pageDto.number };
      worklogQueryRef.current = synced;
      setWorklogQuery(synced);
    }
  }, []);

  const buildReviewParams = useCallback((cycleIdStr, queryObj, focusId = null) => {
    const q = queryObj || {};
    return {
      ...(cycleIdStr ? { cycleId: Number(cycleIdStr) } : {}),
      page: q.page ?? 0,
      size: q.size ?? 10,
      ...(q.status ? { status: q.status } : {}),
      ...(q.grade ? { grade: q.grade } : {}),
      ...(q.keyword && q.keyword.trim() ? { keyword: q.keyword.trim() } : {}),
      ...(focusId ? { focusReviewId: Number(focusId) } : {}),
    };
  }, []);

  const applyReviewPageResponse = useCallback((pageDto) => {
    setReviewPageData(pageDto || null);
    setReviews(pageDto?.content || []);
    if (
      pageDto &&
      typeof pageDto.number === 'number' &&
      pageDto.number !== reviewQueryRef.current.page
    ) {
      const synced = { ...reviewQueryRef.current, page: pageDto.number };
      reviewQueryRef.current = synced;
      setReviewQuery(synced);
    }
  }, []);

  const loadAllData = useCallback(
    async ({ manual = false, quiet = false, focusWorklogId = null, focusReviewId = null } = {}) => {
      try {
        if (manual) setRefreshing(true);
        else if (!quiet) setLoading(true);
        if (!quiet) setErrorMsg('');

        const activeMonth = selectedMonthRef.current || getCurrentMonthStr();
        const [projRes, benchRes, matrixRes, skillsRes, wlRes, analyticsRes, expiringRes, cyclesRes] =
          await Promise.all([
            api.get('/api/tech/projects'),
            api.get('/api/tech/projects/bench'),
            api.get('/api/tech/skills/matrix'),
            api.get('/api/tech/skills'),
            api.get('/api/tech/worklogs/paginated', {
              params: buildWorklogParams(activeMonth, worklogQueryRef.current, focusWorklogId),
            }),
            api.get('/api/tech/worklogs/analytics', { params: { month: activeMonth } }),
            api.get('/api/tech/skills/certificates/expiring'),
            api.get('/api/tech/reviews/cycles'),
          ]);

        const freshProjects = projRes.data?.data || [];
        setProjects(freshProjects);
        setSelectedDetailProject((prev) =>
          prev ? freshProjects.find((p) => String(p.id) === String(prev.id)) || prev : prev
        );
        setBenchUsers(benchRes.data?.data || []);
        setMatrixData(matrixRes.data?.data || []);
        setAvailableSkills(skillsRes.data?.data || []);
        applyWorklogPageResponse(wlRes.data?.data);
        setWorklogAnalytics(analyticsRes.data?.data || null);
        setExpiringCerts(expiringRes.data?.data || []);

        const freshCycles = cyclesRes.data?.data || [];
        setReviewCycles(freshCycles);

        let targetCycleId = selectedCycleIdRef.current;
        if (focusReviewId) {
          try {
            const focusedRevRes = await api.get(`/api/tech/reviews/${focusReviewId}`);
            const revCycleId = focusedRevRes.data?.data?.cycleId;
            if (revCycleId) {
              targetCycleId = String(revCycleId);
            }
          } catch {
            // Keep existing or latest cycle fallback if review lookup fails
          }
        }
        if (
          freshCycles.length > 0 &&
          (!targetCycleId || !freshCycles.some((c) => String(c.id) === String(targetCycleId)))
        ) {
          targetCycleId = String(freshCycles[0].id);
        } else if (freshCycles.length === 0) {
          targetCycleId = '';
        }

        if (targetCycleId !== selectedCycleIdRef.current) {
          selectedCycleIdRef.current = targetCycleId;
          setSelectedCycleId(targetCycleId);
        }

        if (freshCycles.length > 0) {
          const [revPageRes, revAnalyticsRes] = await Promise.all([
            api.get('/api/tech/reviews/paginated', {
              params: buildReviewParams(targetCycleId, reviewQueryRef.current, focusReviewId),
            }),
            api.get('/api/tech/reviews/analytics', {
              params: targetCycleId ? { cycleId: Number(targetCycleId) } : {},
            }),
          ]);
          applyReviewPageResponse(revPageRes.data?.data);
          setReviewAnalytics(revAnalyticsRes.data?.data || null);
        } else {
          applyReviewPageResponse(null);
          setReviewAnalytics(null);
        }

        setLastUpdated(new Date());
        lastFetchTimeRef.current = Date.now();
      } catch (err) {
        console.error('Lỗi tải dữ liệu dự án công nghệ:', err);
        const msg = err.response?.data?.message || 'Không thể kết nối máy chủ để tải dữ liệu phòng Công nghệ.';
        if (!quiet) setErrorMsg(msg);
        toastRef.current?.show('Lỗi tải dữ liệu', msg, 'error');
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [buildWorklogParams, applyWorklogPageResponse, buildReviewParams, applyReviewPageResponse]
  );

  const handleChangeWorklogQuery = useCallback(
    async (nextOrUpdater) => {
      const nextQuery =
        typeof nextOrUpdater === 'function'
          ? nextOrUpdater(worklogQueryRef.current)
          : nextOrUpdater;
      worklogQueryRef.current = nextQuery;
      setWorklogQuery(nextQuery);
      try {
        setWorklogsLoading(true);
        const activeMonth = selectedMonthRef.current || getCurrentMonthStr();
        const wlRes = await api.get('/api/tech/worklogs/paginated', {
          params: buildWorklogParams(activeMonth, nextQuery),
        });
        applyWorklogPageResponse(wlRes.data?.data);
        lastFetchTimeRef.current = Date.now();
      } catch (err) {
        toastRef.current?.show(
          'Lỗi',
          err.response?.data?.message || 'Không thể tải danh sách nhật ký giờ công',
          'error'
        );
      } finally {
        setWorklogsLoading(false);
      }
    },
    [buildWorklogParams, applyWorklogPageResponse]
  );

  const handleMonthChange = useCallback(
    async (newMonth) => {
      const safeMonth = newMonth || getCurrentMonthStr();
      selectedMonthRef.current = safeMonth;
      setSelectedMonth(safeMonth);
      const resetPageQuery = { ...worklogQueryRef.current, page: 0 };
      worklogQueryRef.current = resetPageQuery;
      setWorklogQuery(resetPageQuery);
      try {
        setWorklogsLoading(true);
        const [wlRes, analyticsRes] = await Promise.all([
          api.get('/api/tech/worklogs/paginated', {
            params: buildWorklogParams(safeMonth, resetPageQuery),
          }),
          api.get('/api/tech/worklogs/analytics', { params: { month: safeMonth } }),
        ]);
        applyWorklogPageResponse(wlRes.data?.data);
        setWorklogAnalytics(analyticsRes.data?.data || null);
        lastFetchTimeRef.current = Date.now();
      } catch (err) {
        toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể tải dữ liệu giờ công theo tháng', 'error');
      } finally {
        setWorklogsLoading(false);
      }
    },
    [buildWorklogParams, applyWorklogPageResponse]
  );

  const handleChangeReviewQuery = useCallback(
    async (nextOrUpdater) => {
      const nextQuery =
        typeof nextOrUpdater === 'function'
          ? nextOrUpdater(reviewQueryRef.current)
          : nextOrUpdater;
      reviewQueryRef.current = nextQuery;
      setReviewQuery(nextQuery);
      try {
        setReviewsLoading(true);
        const revPageRes = await api.get('/api/tech/reviews/paginated', {
          params: buildReviewParams(selectedCycleIdRef.current, nextQuery),
        });
        applyReviewPageResponse(revPageRes.data?.data);
        lastFetchTimeRef.current = Date.now();
      } catch (err) {
        toastRef.current?.show(
          'Lỗi',
          err.response?.data?.message || 'Không thể tải danh sách phiếu đánh giá',
          'error'
        );
      } finally {
        setReviewsLoading(false);
      }
    },
    [buildReviewParams, applyReviewPageResponse]
  );

  const handleChangeCycle = useCallback(
    async (nextCycleId) => {
      const safeId = nextCycleId ? String(nextCycleId) : '';
      selectedCycleIdRef.current = safeId;
      setSelectedCycleId(safeId);
      const resetPageQuery = { ...reviewQueryRef.current, page: 0 };
      reviewQueryRef.current = resetPageQuery;
      setReviewQuery(resetPageQuery);
      try {
        setReviewsLoading(true);
        const [revPageRes, revAnalyticsRes] = await Promise.all([
          api.get('/api/tech/reviews/paginated', {
            params: buildReviewParams(safeId, resetPageQuery),
          }),
          api.get('/api/tech/reviews/analytics', {
            params: safeId ? { cycleId: Number(safeId) } : {},
          }),
        ]);
        applyReviewPageResponse(revPageRes.data?.data);
        setReviewAnalytics(revAnalyticsRes.data?.data || null);
        lastFetchTimeRef.current = Date.now();
      } catch (err) {
        toastRef.current?.show(
          'Lỗi',
          err.response?.data?.message || 'Không thể tải dữ liệu kỳ đánh giá',
          'error'
        );
      } finally {
        setReviewsLoading(false);
      }
    },
    [buildReviewParams, applyReviewPageResponse]
  );

  const handleRemindCert = useCallback(async (cert) => {
    if (!cert?.certId || remindingCertId === cert.certId) return;
    try {
      setRemindingCertId(cert.certId);
      await api.post(`/api/tech/skills/certificates/${cert.certId}/remind`);
      toastRef.current?.show(
        'Đã gửi nhắc nhở',
        `Đã gửi thông báo nhắc gia hạn chứng chỉ "${cert.certificateName}" tới ${cert.hoTen}.`,
        'success'
      );
    } catch (err) {
      toastRef.current?.show(
        'Lỗi',
        err.response?.data?.message || 'Không thể gửi nhắc gia hạn chứng chỉ.',
        'error'
      );
    } finally {
      setRemindingCertId(null);
    }
  }, [remindingCertId]);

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

  // Đồng bộ URL query (?tab=timesheet&worklogId=..., ?tab=skills&userId=..., ?tab=reviews&reviewId=...) CHỈ khi bấm "Xem chi tiết" từ Thông báo
  useEffect(() => {
    const queryTab = searchParams.get('tab');
    const queryWorklogId = searchParams.get('worklogId');
    const queryMonth = searchParams.get('month');
    const queryUserId = searchParams.get('userId');
    const queryReviewId = searchParams.get('reviewId');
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
        const resetQuery = {
          ...worklogQueryRef.current,
          page: 0,
          projectId: '',
          userId: '',
          status: '',
          auditFilter: '',
        };
        worklogQueryRef.current = resetQuery;
        setWorklogQuery(resetQuery);
        setFocusWorklogRequest({
          worklogId: queryWorklogId || null,
          requestedAt: fromNotifAt,
          notificationContent: location.state?.notificationContent || '',
        });
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true, focusWorklogId: queryWorklogId || null });
        }
      } else if (queryTab === 'skills') {
        setFocusUserRequest({
          userId: queryUserId || null,
          requestedAt: fromNotifAt,
        });
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true });
        }
      } else if (queryTab === 'reviews') {
        const resetRevQuery = {
          ...reviewQueryRef.current,
          page: 0,
          status: '',
          grade: '',
          keyword: '',
        };
        reviewQueryRef.current = resetRevQuery;
        setReviewQuery(resetRevQuery);
        setFocusReviewRequest({
          reviewId: queryReviewId || null,
          requestedAt: fromNotifAt,
        });
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true, focusReviewId: queryReviewId || null });
        }
      } else {
        clearLiveNotificationNavToken(fromNotifAt);
        if (lastFetchTimeRef.current > 0) {
          loadAllData({ quiet: true });
        }
      }
    } else if (queryWorklogId || queryUserId || queryReviewId || fromNotifAt) {
      // Sau F5 hoặc khi không bấm "Xem chi tiết": không tự động cuộn và làm sạch tham số focus cũ trên URL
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
    loadAllData({
      focusWorklogId: initialLiveFocusWorklogIdRef.current,
      focusReviewId: initialLiveFocusReviewIdRef.current,
    });
  }, [loadAllData]);

  // Đồng bộ dữ liệu Realtime qua WebSocket (không cần F5 khi có Worklog / Kỹ năng mới)
  useEffect(() => {
    let timerId = null;
    const scheduleQuietRefresh = () => {
      if (timerId) clearTimeout(timerId);
      timerId = setTimeout(() => {
        loadAllData({ quiet: true });
        loadStaffingRequests();
        loadSalesBridge();
      }, 180);
    };

    const handleRealtimeNotification = (e) => {
      const detail = e?.detail || {};
      const notifType = String(detail.loai || '').toUpperCase();
      if (notifType === 'TECH_STAFFING_REQUEST_CREATED' && !isReadOnly) {
        toastRef.current?.show(
          detail.tieuDe || 'Yêu cầu xin cấp nhân sự mới từ Tech Lead',
          detail.noiDung || 'Mở danh sách Xin cấp nhân sự để xem gợi ý kỹ sư phù hợp và phê duyệt.',
          'info'
        );
      }
      if (notifType.startsWith('TECH_')) {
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
    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      if (timerId) clearTimeout(timerId);
      window.removeEventListener('hrm:notification', handleRealtimeNotification);
      window.removeEventListener('hrm:tech-sync', handleTechSync);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [loadAllData, loadStaffingRequests, loadSalesBridge, isReadOnly]);

  // Body overflow + Esc key management for Delete Confirm Dialog
  useEffect(() => {
    if (!deleteConfirm.isOpen) return;
    document.body.style.overflow = 'hidden';


    return () => {
      setTimeout(() => {
        const remaining = document.querySelectorAll('[data-tech-modal="true"]');
        if (remaining.length === 0) {
          document.body.style.overflow = 'unset';
        }
      }, 50);
    };
  }, [deleteConfirm.isOpen, deleting]);

  const handleInspectEngineer = useCallback(
    async (userId) => {
      if (!userId || loadingProfileId === userId) return;
      try {
        setLoadingProfileId(userId);
        const res = await api.get(`/api/tech/skills/profile/${userId}`);
        if (res.data?.data) {
          setSelectedProfile(res.data.data);
        }
      } catch (err) {
        console.error('Lỗi tải Tech Profile:', err);
        toastRef.current?.show('Lỗi', 'Không thể tải hồ sơ năng lực kỹ sư', 'error');
      } finally {
        setLoadingProfileId(null);
      }
    },
    [loadingProfileId]
  );

  const handleVerifySkill = useCallback(
    async (userTechSkillId, hoTen, skillName) => {
      if (isReadOnly || !userTechSkillId || verifyingId === userTechSkillId) return;
      try {
        setVerifyingId(userTechSkillId);
        await api.put(`/api/tech/skills/${userTechSkillId}/verify`);
        toastRef.current?.show(
          'Xác thực thành công',
          `Đã cấp tích xanh xác thực kỹ năng "${skillName}" cho ${hoTen}!`,
          'success'
        );

        await loadAllData({ quiet: true });
        if (selectedProfile?.userId) {
          const profileRes = await api.get(`/api/tech/skills/profile/${selectedProfile.userId}`);
          if (profileRes.data?.data) {
            setSelectedProfile(profileRes.data.data);
          }
        }
      } catch (err) {
        console.error('Lỗi xác thực kỹ năng:', err);
        toastRef.current?.show('Thất bại', err.response?.data?.message || 'Không thể xác thực kỹ năng', 'error');
      } finally {
        setVerifyingId(null);
      }
    },
    [isReadOnly, verifyingId, selectedProfile, loadAllData]
  );

  const handleOpenProjectSelect = useCallback((candidate) => {
    if (!candidate) return;
    setProjectSelectCandidate(candidate);
  }, []);

  const handleOpenProjectSelectFromBench = useCallback(
    (benchUser) => {
      if (!benchUser) return;
      const profileMatch = matrixData.find((m) => String(m.userId) === String(benchUser.userId));
      setProjectSelectCandidate({
        ...benchUser,
        skills: profileMatch?.skills || [],
      });
    },
    [matrixData]
  );

  const handleSelectProjectForCandidate = useCallback(
    (selectedProject) => {
      if (!projectSelectCandidate || !selectedProject) return;
      setStaffingInitialUserId(projectSelectCandidate.userId);
      setStaffingInitialAllocation(
        projectSelectCandidate.availableCapacity > 0 ? projectSelectCandidate.availableCapacity : 50
      );
      setStaffingProject(selectedProject);
      setProjectSelectCandidate(null);
    },
    [projectSelectCandidate]
  );

  const requestDeleteProject = useCallback((id, name) => {
    setDeleteConfirm({
      isOpen: true,
      projectId: id,
      projectName: name,
    });
  }, []);

  const handleConfirmDeleteProject = async () => {
    if (!deleteConfirm.projectId) return;
    try {
      setDeleting(true);
      const deletedId = deleteConfirm.projectId;
      await api.delete(`/api/tech/projects/${deletedId}`);
      toastRef.current?.show('Thành công', `Đã xóa dự án "${deleteConfirm.projectName}" thành công!`, 'success');
      setDeleteConfirm({ isOpen: false, projectId: null, projectName: '' });
      if (selectedDetailProject && String(selectedDetailProject.id) === String(deletedId)) {
        setSelectedDetailProject(null);
      }
      await loadAllData({ quiet: true });
    } catch (err) {
      console.error(err);
      toastRef.current?.show('Lỗi', err.response?.data?.message || 'Không thể xóa dự án', 'error');
    } finally {
      setDeleting(false);
    }
  };

  const handleSelectProject = (project) => {
    if (!project?.id) return;
    const basePath = location.pathname.split('?')[0].replace(/\/+$/, '');
    navigate(`${basePath}/${project.id}`);
  };

  // Telemetry KPIs & Real Portfolio Metrics
  const telemetry = useMemo(() => {
    const totalProjects = projects.length;
    const inProgress = projects.filter((p) => p.status === 'IN_PROGRESS').length;
    const planning = projects.filter((p) => p.status === 'PLANNING').length;
    const totalEngineers = benchUsers.length;

    const totalAllocatedPercent = benchUsers.reduce((acc, u) => acc + (u.totalAllocation || 0), 0);
    const totalAvailablePercent = benchUsers.reduce((acc, u) => acc + (u.availableCapacity || 0), 0);
    const benchCount = benchUsers.filter((u) => (u.availableCapacity || 0) > 0).length;
    const overloadedEngineers = benchUsers.filter((u) => (u.totalAllocation || 0) > 100 || u.isOverloaded).length;

    const avgUtilization = totalEngineers > 0 ? Math.round(totalAllocatedPercent / totalEngineers) : 0;
    const totalDeployedFte = (totalAllocatedPercent / 100).toFixed(1);
    const totalBenchFte = (totalAvailablePercent / 100).toFixed(1);

    let overdueProjects = 0;
    let missingLeadProjects = 0;
    let overdueMilestones = 0;
    projects.forEach((p) => {
      if (p.status === 'COMPLETED' || p.status === 'PAUSED') return;
      const health = computeTimelineHealth(p);
      if (health.tone === 'overdue') overdueProjects += 1;
      if (!p.techLeadName) missingLeadProjects += 1;
      if ((p.overdueMilestonesCount || 0) > 0) overdueMilestones += p.overdueMilestonesCount;
    });

    const riskCount = overloadedEngineers + overdueProjects + missingLeadProjects + overdueMilestones;

    const pendingSkillsCount = matrixData.reduce(
      (sum, prof) => sum + (prof.skills || []).filter((s) => !s.isVerified).length,
      0
    );
    const pendingWorklogsCount =
      worklogPageData?.monthPendingCount ??
      worklogs.filter((w) => w.approvalStatus === 'PENDING').length;
    const pendingReviewsCount =
      Number(reviewAnalytics?.managerReviewPendingCount ?? 0) +
      (roleNormalized === 'giam_doc_phong_ban' || roleNormalized === 'admin'
        ? Number(reviewAnalytics?.directorApprovalPendingCount ?? 0)
        : 0);

    const statusOrder = ['IN_PROGRESS', 'PLANNING', 'MAINTENANCE', 'COMPLETED', 'PAUSED'];
    const statusBreakdown = statusOrder
      .map((key) => {
        const count = projects.filter((p) => p.status === key).length;
        const cfg = PROJECT_STATUS_CONFIG[key];
        return {
          key,
          label: cfg.label,
          shortLabel: cfg.shortLabel,
          value: count,
          percent: totalProjects > 0 ? Math.round((count / totalProjects) * 100) : 0,
          color: cfg.chartColor,
        };
      })
      .filter((item) => item.value > 0);

    return {
      totalProjects,
      inProgress,
      planning,
      totalEngineers,
      totalAllocatedPercent,
      benchCount,
      overloadedEngineers,
      riskCount,
      pendingSkillsCount,
      pendingWorklogsCount,
      pendingReviewsCount,
      avgUtilization,
      totalDeployedFte,
      totalBenchFte,
      statusBreakdown,
    };
  }, [projects, benchUsers, matrixData, worklogs, worklogPageData, reviewAnalytics, roleNormalized]);

  const tabs = [
    {
      id: 'projects',
      label: 'Danh mục Dự án',
      count: telemetry.totalProjects,
      icon: FolderGit2,
    },
    {
      id: 'bench',
      label: 'Công suất & Bench',
      count: telemetry.totalEngineers,
      icon: Activity,
    },
    {
      id: 'skills',
      label: 'Ma trận Năng lực',
      count: matrixData.length,
      pendingCount: !isReadOnly ? telemetry.pendingSkillsCount : 0,
      icon: Cpu,
    },
    {
      id: 'timesheet',
      label: 'Giờ công & Hiệu suất',
      count: worklogPageData?.monthTotalCount ?? worklogs.length,
      pendingCount: !isReadOnly ? telemetry.pendingWorklogsCount : 0,
      icon: Clock,
    },
    {
      id: 'reviews',
      label: 'Đánh giá & Nâng bậc',
      count: reviewAnalytics?.totalReviews ?? 0,
      pendingCount: !isReadOnly ? telemetry.pendingReviewsCount : 0,
      icon: TrendingUp,
    },
  ];

  const handleSelectStatusFromChart = (statusKey) => {
    setProjectStatusFilter((prev) => (prev === statusKey ? '' : statusKey));
    handleSelectTab('projects');
  };

  return (
    <MotionConfig reducedMotion="user">
      <div className="space-y-6 max-w-7xl mx-auto pb-12">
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
              <div className="flex items-center gap-2 flex-wrap">
                <h1 className="text-xl sm:text-2xl font-extrabold text-slate-900 tracking-tight text-balance">
                  {isReadOnly ? 'Giám sát Dự án & Nguồn lực Công nghệ' : 'Quản lý Dự án & Đội ngũ Công nghệ'}
                </h1>
                <span className="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full bg-blue-50 text-[#1E3A8A] border border-blue-200 text-[11px] font-bold whitespace-nowrap">
                  {isReadOnly ? <ShieldCheck size={12} /> : <Briefcase size={12} />}
                  <span>{roleBadgeLabel}</span>
                </span>
              </div>
              <p className="text-xs text-slate-500 mt-0.5 text-pretty">
                {isReadOnly
                  ? 'Theo dõi tổng thể tiến độ dự án phần mềm, hiệu suất sử dụng kỹ sư và năng lực chuyên môn toàn phòng'
                  : 'Điều hành danh mục dự án phần mềm, phân bổ kỹ sư, duyệt kỹ năng chuyên môn và tối ưu ghế chờ (Bench)'}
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

            {!isReadOnly && (
              <button
                type="button"
                onClick={() => setStaffingApprovalModal({ isOpen: true, initialRequestId: null })}
                className={`inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border text-xs font-bold transition cursor-pointer ${
                  staffingRequests.filter((r) => r.status === 'PENDING').length > 0
                    ? 'bg-amber-50 hover:bg-amber-100 text-amber-900 border-amber-300 shadow-2xs'
                    : 'bg-white hover:bg-slate-50 text-slate-700 border-slate-200'
                }`}
              >
                <UserPlus
                  size={14}
                  className={
                    staffingRequests.filter((r) => r.status === 'PENDING').length > 0
                      ? 'text-amber-600'
                      : 'text-blue-600'
                  }
                />
                <span>Xin cấp nhân sự</span>
                {staffingRequests.filter((r) => r.status === 'PENDING').length > 0 && (
                  <span className="px-1.5 py-0.5 rounded-full bg-rose-600 text-white text-[10px] font-extrabold tabular">
                    {staffingRequests.filter((r) => r.status === 'PENDING').length}
                  </span>
                )}
              </button>
            )}

            <button
              type="button"
              onClick={() => setIsHandoffOpen(true)}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-blue-50 hover:bg-blue-100 text-[#0F2557] border border-blue-200 text-xs font-bold transition cursor-pointer"
            >
              <ArrowLeftRight size={14} className="text-blue-600" />
              <span>Phối hợp HR</span>
              {openHandoffCount > 0 && (
                <span className="px-1.5 py-0.5 rounded-full bg-rose-600 text-white text-[10px] font-extrabold tabular">
                  {openHandoffCount}
                </span>
              )}
            </button>

            <button
              type="button"
              onClick={() => loadAllData({ manual: true })}
              disabled={refreshing || loading}
              className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl bg-white hover:bg-slate-50 text-slate-700 border border-slate-200 text-xs font-semibold transition cursor-pointer disabled:opacity-60"
            >
              <RefreshCw size={14} className={refreshing ? 'animate-spin text-blue-600' : 'text-slate-500'} />
              <span>{refreshing ? 'Đang đồng bộ' : 'Làm mới'}</span>
            </button>

            {!isReadOnly && (
              <button
                type="button"
                onClick={() => {
                  setEditingProject(null);
                  setIsFormOpen(true);
                }}
                className="inline-flex items-center gap-2 px-4 py-2 bg-[#1E3A8A] hover:bg-blue-700 text-white rounded-xl shadow-xs text-xs sm:text-sm font-bold transition shrink-0 cursor-pointer whitespace-nowrap"
              >
                <Plus size={17} />
                <span>Khởi tạo Dự án Mới</span>
              </button>
            )}
          </div>
        </motion.div>

        {/* Hộp thư Liên kết Phòng Kinh doanh <-> Phòng Công nghệ (Module S1 & S2) */}
        {!isReadOnly &&
          salesInbox &&
          (salesInbox.pendingTechnicalReviewsCount > 0 ||
            salesInbox.pendingHandoversCount > 0 ||
            salesInbox.acceptedHandoversWithoutProjectCount > 0 ||
            salesInbox.pendingTechEstimateCrCount > 0 ||
            salesInbox.approvedCrAwaitingSprintCount > 0) && (
            <div className="bg-gradient-to-r from-[#0F2557] to-[#1E3A8A] rounded-2xl p-4 sm:p-5 text-white shadow-sm space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="space-y-0.5">
                  <div className="inline-flex items-center gap-1.5 text-[11px] font-bold px-2.5 py-0.5 rounded-full bg-white/15 border border-white/25 text-blue-100">
                    <Sparkles size={12} />
                    <span>Liên kết Phòng Kinh doanh ↔ Phòng Công nghệ</span>
                  </div>
                  <p className="text-sm font-extrabold">
                    Có đầu việc thương mại &amp; hợp đồng đang chờ Phòng Công nghệ xử lý
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() =>
                    navigate(roleNormalized === 'giam_doc_phong_ban' ? '/director/sales' : '/manager/sales')
                  }
                  className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-white text-[#0F2557] hover:bg-blue-50 text-xs font-bold shadow-xs cursor-pointer"
                >
                  <span>Mở Thẩm định &amp; Bàn giao Kinh doanh</span>
                  <ArrowRight size={14} />
                </button>
              </div>

              <div className="flex flex-wrap gap-2 text-xs tabular-nums">
                {salesInbox.pendingTechnicalReviewsCount > 0 && (
                  <span className="px-3 py-1 rounded-xl bg-white/15 border border-white/20">
                    Báo giá chờ thẩm định: <strong>{salesInbox.pendingTechnicalReviewsCount}</strong>
                  </span>
                )}
                {salesInbox.pendingHandoversCount > 0 && (
                  <span className="px-3 py-1 rounded-xl bg-white/15 border border-white/20">
                    Hợp đồng chờ tiếp nhận: <strong>{salesInbox.pendingHandoversCount}</strong>
                  </span>
                )}
                {salesInbox.acceptedHandoversWithoutProjectCount > 0 && (
                  <span className="px-3 py-1 rounded-xl bg-emerald-500/25 border border-emerald-300/40 text-emerald-100">
                    Hợp đồng sẵn sàng khởi tạo Dự án (AI): <strong>{salesInbox.acceptedHandoversWithoutProjectCount}</strong>
                  </span>
                )}
                {salesInbox.pendingTechEstimateCrCount > 0 && (
                  <span className="px-3 py-1 rounded-xl bg-amber-500/25 border border-amber-300/40 text-amber-100">
                    Change Request chờ ước lượng ngày công: <strong>{salesInbox.pendingTechEstimateCrCount}</strong>
                  </span>
                )}
                {salesInbox.approvedCrAwaitingSprintCount > 0 && (
                  <span className="px-3 py-1 rounded-xl bg-sky-500/25 border border-sky-300/40 text-sky-100">
                    CR khách đã duyệt chờ tạo Sprint: <strong>{salesInbox.approvedCrAwaitingSprintCount}</strong>
                  </span>
                )}
              </div>

              {readyHandovers.filter((h) => !h.linkedProjectId).length > 0 && (
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5 pt-1">
                  {readyHandovers
                    .filter((h) => !h.linkedProjectId)
                    .slice(0, 4)
                    .map((h) => (
                      <div
                        key={h.handoverId}
                        className="rounded-xl bg-white/10 border border-white/20 px-3.5 py-2.5 flex items-center justify-between gap-3"
                      >
                        <div className="min-w-0">
                          <p className="text-xs font-extrabold text-white truncate">
                            {h.contractNumber} · {h.customerName}
                          </p>
                          <p className="text-[11px] text-blue-100/90 truncate">{h.opportunityTitle}</p>
                        </div>
                        <button
                          type="button"
                          onClick={() => setProvisionHandover(h)}
                          className="shrink-0 inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-emerald-500 hover:bg-emerald-600 text-white text-xs font-bold shadow-xs cursor-pointer"
                        >
                          <Sparkles size={13} />
                          <span>Khởi tạo Dự án</span>
                        </button>
                      </div>
                    ))}
                </div>
              )}
            </div>
          )}

        {/* Hộp thư Realtime: Yêu cầu Xin cấp Nhân sự từ Tech Lead chờ Trưởng phòng / Giám đốc Công nghệ duyệt */}
        {!isReadOnly && staffingRequests.filter((r) => r.status === 'PENDING').length > 0 && (
          <div className="bg-amber-50/85 border border-amber-300 rounded-2xl p-4 sm:p-5 shadow-xs space-y-3">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="space-y-0.5">
                <div className="inline-flex items-center gap-1.5 text-[11px] font-extrabold px-2.5 py-0.5 rounded-full bg-amber-200/80 text-amber-950">
                  <Sparkles size={12} className="text-amber-700" />
                  <span>Yêu cầu Xin cấp Nhân sự Dự án</span>
                </div>
                <p className="text-sm font-extrabold text-slate-900">
                  Có {staffingRequests.filter((r) => r.status === 'PENDING').length} yêu cầu bổ sung kỹ sư từ Tech Lead đang chờ duyệt
                </p>
              </div>
              <button
                type="button"
                onClick={() => setStaffingApprovalModal({ isOpen: true, initialRequestId: null })}
                className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-[#0F2557] hover:bg-blue-900 text-white text-xs font-bold shadow-xs cursor-pointer"
              >
                <span>Mở danh sách &amp; Gợi ý kỹ sư</span>
                <ArrowRight size={14} />
              </button>
            </div>

            <div className="grid grid-cols-1 md:grid-cols-2 gap-2.5">
              {staffingRequests
                .filter((r) => r.status === 'PENDING')
                .slice(0, 4)
                .map((sr) => {
                  const rCfg = PROJECT_ROLE_LABELS[sr.requestedRole] || {
                    shortLabel: sr.requestedRole,
                    badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
                  };
                  return (
                    <div
                      key={sr.id}
                      className="rounded-xl bg-white border border-amber-200/90 px-3.5 py-2.5 flex items-center justify-between gap-3"
                    >
                      <div className="min-w-0 space-y-0.5">
                        <div className="flex items-center gap-1.5 flex-wrap">
                          <span className="font-mono text-[10.5px] font-extrabold text-[#0F2557]">
                            {sr.requestCode}
                          </span>
                          <span className={`text-[10px] font-bold px-2 py-0.5 rounded-md border ${rCfg.badgeClass}`}>
                            +{sr.quantity} {rCfg.shortLabel} · {sr.allocationPercent}%
                          </span>
                          {sr.urgency === 'CRITICAL' && (
                            <span className="text-[10px] font-extrabold px-1.5 py-0.5 rounded-full bg-rose-100 text-rose-800 border border-rose-200">
                              Khẩn cấp
                            </span>
                          )}
                        </div>
                        <p className="text-xs font-extrabold text-slate-900 truncate">
                          [{sr.projectCode}] {sr.projectName}
                        </p>
                        <p className="text-[11px] text-slate-500 truncate">
                          Tech Lead: <strong className="text-slate-700">{sr.requesterName}</strong> · {sr.reason}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => setStaffingApprovalModal({ isOpen: true, initialRequestId: sr.id })}
                        className="shrink-0 inline-flex items-center gap-1 px-3 py-1.5 rounded-xl bg-emerald-600 hover:bg-emerald-700 text-white text-xs font-bold shadow-xs cursor-pointer"
                      >
                        <Sparkles size={12} />
                        <span>Xem gợi ý &amp; Duyệt</span>
                      </button>
                    </div>
                  );
                })}
            </div>
          </div>
        )}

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

        {/* Loading Skeleton */}
        {loading ? (
          <div className="space-y-5">
            <div className="grid grid-cols-1 lg:grid-cols-12 gap-5">
              <div className="lg:col-span-7 h-56 skeleton rounded-2xl" />
              <div className="lg:col-span-5 h-56 skeleton rounded-2xl" />
            </div>
            <div className="h-12 skeleton rounded-2xl" />
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div className="h-60 skeleton rounded-2xl" />
              <div className="h-60 skeleton rounded-2xl" />
            </div>
          </div>
        ) : (
          <>
            {/* 2. Bento Telemetry Overview */}
            <motion.div
              initial={{ opacity: 0, y: 10 }}
              animate={{ opacity: 1, y: 0 }}
              transition={{ duration: 0.3, delay: 0.05, ease: [0.22, 1, 0.36, 1] }}
              className="grid grid-cols-1 lg:grid-cols-12 gap-5"
            >
              {/* Left (7 cols): 4 Architectural Telemetry Wells */}
              <div className="lg:col-span-7 bg-white rounded-2xl border border-slate-200/90 shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] p-4 sm:p-5 grid grid-cols-1 sm:grid-cols-2 gap-3.5">
                {/* Well 1: Portfolio */}
                <button
                  type="button"
                  onClick={() => {
                    setProjectStatusFilter('');
                    handleSelectTab('projects');
                  }}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Danh mục Dự án</span>
                    <div className="w-8 h-8 rounded-lg bg-blue-100/80 text-blue-700 flex items-center justify-center">
                      <Layers size={16} />
                    </div>
                  </div>
                  <div className="tabular">
                    <p className="text-3xl font-extrabold text-slate-900">{telemetry.totalProjects}</p>
                    <p className="text-[11px] text-slate-500 mt-1">
                      <strong className="text-emerald-700">{telemetry.inProgress} đang phát triển</strong> •{' '}
                      {telemetry.planning} lên kế hoạch
                    </p>
                  </div>
                </button>

                {/* Well 2: Deployed FTE */}
                <button
                  type="button"
                  onClick={() => handleSelectTab('bench')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Nguồn lực Huy động</span>
                    <div className="w-8 h-8 rounded-lg bg-[#1E3A8A]/10 text-[#1E3A8A] flex items-center justify-center">
                      <Users size={16} />
                    </div>
                  </div>
                  <div className="tabular">
                    <div className="flex items-baseline gap-2">
                      <p className="text-3xl font-extrabold text-[#1E3A8A]">{telemetry.totalDeployedFte}</p>
                      <span className="text-xs font-bold text-slate-500">FTE đang chạy</span>
                    </div>
                    <p className="text-[11px] text-slate-500 mt-1">
                      Quy mô đội ngũ: <strong className="text-slate-800">{telemetry.totalEngineers} kỹ sư</strong> ({telemetry.totalAllocatedPercent}% tải)
                    </p>
                  </div>
                </button>

                {/* Well 3: Utilization Rate */}
                <button
                  type="button"
                  onClick={() => handleSelectTab('bench')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Hiệu suất Công suất Phòng</span>
                    <span
                      className={`text-xs font-bold px-2 py-0.5 rounded-full border tabular ${
                        telemetry.avgUtilization > 100
                          ? 'bg-rose-50 text-rose-700 border-rose-200'
                          : telemetry.avgUtilization >= 80
                          ? 'bg-blue-50 text-blue-700 border-blue-200'
                          : 'bg-emerald-50 text-emerald-700 border-emerald-200'
                      }`}
                    >
                      {telemetry.avgUtilization > 100 ? 'Căng tải' : telemetry.avgUtilization >= 80 ? 'Tối ưu' : 'Còn trống'}
                    </span>
                  </div>
                  <div className="space-y-2 tabular">
                    <div className="flex items-baseline justify-between">
                      <p className="text-2xl font-extrabold text-slate-900">{telemetry.avgUtilization}%</p>
                      <span className="text-[11px] font-semibold text-emerald-700">
                        Ghế chờ trống: {telemetry.totalBenchFte} FTE
                      </span>
                    </div>
                    <div className="w-full h-2 rounded-full bg-slate-200 overflow-hidden">
                      <div
                        className={`h-full rounded-full ${
                          telemetry.avgUtilization > 100 ? 'bg-rose-600' : 'bg-blue-600'
                        }`}
                        style={{ width: `${Math.min(100, telemetry.avgUtilization)}%` }}
                      />
                    </div>
                  </div>
                </button>

                {/* Well 4: Bench & Actionable Signals */}
                <button
                  type="button"
                  onClick={() => handleSelectTab(telemetry.riskCount > 0 ? 'projects' : telemetry.pendingSkillsCount > 0 && !isReadOnly ? 'skills' : 'bench')}
                  className="p-4 rounded-xl bg-slate-50/75 hover:bg-blue-50/50 border border-slate-200/75 hover:border-blue-300 text-left transition flex flex-col justify-between gap-2.5 cursor-pointer"
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="text-xs font-semibold text-slate-600">Ghế chờ &amp; Tín hiệu Vận hành</span>
                    <div
                      className={`w-8 h-8 rounded-lg flex items-center justify-center ${
                        telemetry.riskCount > 0
                          ? 'bg-orange-100 text-orange-700'
                          : 'bg-emerald-100 text-emerald-700'
                      }`}
                    >
                      {telemetry.riskCount > 0 ? <AlertTriangle size={16} /> : <CheckCircle2 size={16} />}
                    </div>
                  </div>
                  <div className="tabular flex items-end justify-between gap-2">
                    <div>
                      <p className="text-2xl font-extrabold text-emerald-700">
                        {telemetry.benchCount}{' '}
                        <span className="text-xs font-semibold text-slate-500">kỹ sư rảnh</span>
                      </p>
                      <p className="text-[11px] text-slate-500 mt-1">
                        {telemetry.riskCount > 0 ? (
                          <span className="text-orange-700 font-semibold">
                            {telemetry.riskCount} điểm cần xử lý (quá tải / hạn chót)
                          </span>
                        ) : telemetry.pendingSkillsCount > 0 && !isReadOnly ? (
                          <span className="text-blue-700 font-semibold">
                            {telemetry.pendingSkillsCount} kỹ năng đang chờ thẩm định
                          </span>
                        ) : (
                          <span className="text-emerald-700 font-semibold">Vận hành an toàn, không có quá tải</span>
                        )}
                      </p>
                    </div>
                  </div>
                </button>
              </div>

              {/* Right (5 cols): Interactive Project Status Donut */}
              <div className="lg:col-span-5 bg-white rounded-2xl border border-slate-200/90 shadow-[0_4px_24px_-4px_rgba(30,58,138,0.06)] p-5 flex flex-col justify-between space-y-3">
                <div className="flex items-start justify-between gap-2">
                  <div>
                    <h2 className="text-sm font-bold text-slate-900">Phân bổ Trạng thái Dự án</h2>
                    <p className="text-[11px] text-slate-500 mt-0.5">
                      Bấm vào trạng thái bên phải để lọc nhanh danh mục dự án
                    </p>
                  </div>
                  {projectStatusFilter && (
                    <button
                      type="button"
                      onClick={() => setProjectStatusFilter('')}
                      className="text-[11px] font-semibold text-blue-600 hover:underline cursor-pointer shrink-0"
                    >
                      Bỏ lọc
                    </button>
                  )}
                </div>

                {telemetry.statusBreakdown.length === 0 ? (
                  <div className="flex-1 flex items-center justify-center text-xs text-slate-400 py-8">
                    Chưa có dự án công nghệ nào trong hệ thống.
                  </div>
                ) : (
                  <div className="grid grid-cols-1 sm:grid-cols-12 items-center gap-3 flex-1">
                    {/* Donut Chart */}
                    <div className="sm:col-span-5 h-44 relative flex items-center justify-center">
                      <ResponsiveContainer width="100%" height="100%">
                        <PieChart>
                          <Pie
                            data={telemetry.statusBreakdown}
                            cx="50%"
                            cy="50%"
                            innerRadius={50}
                            outerRadius={72}
                            paddingAngle={3}
                            dataKey="value"
                            stroke="none"
                            onClick={(entry) => handleSelectStatusFromChart(entry.key)}
                            className="cursor-pointer"
                          >
                            {telemetry.statusBreakdown.map((entry) => (
                              <Cell
                                key={entry.key}
                                fill={entry.color}
                                opacity={
                                  !projectStatusFilter || projectStatusFilter === entry.key ? 1 : 0.3
                                }
                              />
                            ))}
                          </Pie>
                          <Tooltip content={<StatusDonutTooltip />} />
                        </PieChart>
                      </ResponsiveContainer>
                      <div className="absolute inset-0 flex flex-col items-center justify-center pointer-events-none tabular">
                        <span className="text-2xl font-extrabold text-slate-900 leading-none">
                          {telemetry.totalProjects}
                        </span>
                        <span className="text-[10px] font-semibold text-slate-400 mt-1">Dự án</span>
                      </div>
                    </div>

                    {/* Interactive Status Legend */}
                    <div className="sm:col-span-7 space-y-1.5">
                      {telemetry.statusBreakdown.map((item) => {
                        const isSelected = projectStatusFilter === item.key;
                        return (
                          <button
                            type="button"
                            key={item.key}
                            onClick={() => handleSelectStatusFromChart(item.key)}
                            className={`w-full px-3 py-2 rounded-xl border text-left transition flex items-center justify-between gap-2 text-xs cursor-pointer ${
                              isSelected
                                ? 'bg-blue-50 border-blue-400'
                                : 'bg-slate-50/70 border-slate-200/70 hover:border-blue-300 hover:bg-white'
                            }`}
                          >
                            <div className="flex items-center gap-2 min-w-0">
                              <span
                                className="w-2.5 h-2.5 rounded-full shrink-0"
                                style={{ backgroundColor: item.color }}
                              />
                              <span className="font-semibold text-slate-800 truncate">{item.label}</span>
                            </div>
                            <div className="flex items-center gap-2 shrink-0 tabular">
                              <span className="font-bold text-slate-900">{item.value}</span>
                              <span className="text-[11px] text-slate-400 w-9 text-right">
                                {item.percent}%
                              </span>
                            </div>
                          </button>
                        );
                      })}
                    </div>
                  </div>
                )}
              </div>
            </motion.div>

            {/* 3. Segmented Executive Navigation Tabs */}
            <div className="w-full bg-white rounded-2xl border border-slate-200/90 p-1.5 flex flex-wrap items-center gap-1 shadow-2xs">
              {tabs.map((tab) => {
                const IconComp = tab.icon;
                const isActive = activeTab === tab.id;
                return (
                  <button
                    type="button"
                    key={tab.id}
                    onClick={() => handleSelectTab(tab.id)}
                    className={`relative flex-1 min-w-fit px-3 py-2 rounded-xl text-xs font-bold transition-colors flex items-center justify-center gap-1.5 whitespace-nowrap cursor-pointer ${
                      isActive ? 'text-white' : 'text-slate-600 hover:text-slate-900 hover:bg-slate-50'
                    }`}
                  >
                    {isActive && (
                      <motion.span
                        layoutId="mgr-tech-active-tab-pill"
                        transition={{ type: 'spring', stiffness: 420, damping: 34 }}
                        className="absolute inset-0 bg-[#1E3A8A] rounded-xl shadow-xs"
                      />
                    )}
                    <span className="relative z-10 flex items-center gap-1.5">
                      <IconComp size={15} className="shrink-0" />
                      <span>{tab.label}</span>
                      <span
                        className={`text-[11px] px-1.5 py-0.5 rounded-full tabular ${
                          isActive ? 'bg-white/20 text-white' : 'bg-slate-100 text-slate-600'
                        }`}
                      >
                        {tab.count}
                      </span>
                      {tab.pendingCount > 0 && (
                        <span
                          className={`text-[10px] font-bold px-1.5 py-0.5 rounded-full tabular ${
                            isActive
                              ? 'bg-orange-500 text-white'
                              : 'bg-orange-50 text-orange-700 border border-orange-200'
                          }`}
                          title={`${tab.pendingCount} ${
                            tab.id === 'timesheet'
                              ? 'nhật ký giờ công chờ thẩm định'
                              : tab.id === 'reviews'
                              ? 'phiếu đánh giá chờ thẩm định'
                              : 'kỹ năng chờ duyệt xác thực'
                          }`}
                        >
                          {tab.pendingCount} chờ duyệt
                        </span>
                      )}
                    </span>
                  </button>
                );
              })}
            </div>

            {/* 4. Active Tab Workspace */}
            <AnimatePresence mode="wait">
              <motion.div
                key={activeTab}
                initial={{ opacity: 0, y: 8 }}
                animate={{ opacity: 1, y: 0 }}
                exit={{ opacity: 0, y: -6 }}
                transition={{ duration: 0.2, ease: [0.22, 1, 0.36, 1] }}
              >
                {activeTab === 'projects' && (
                  <ProjectsPortfolioTab
                    projects={projects}
                    statusFilter={projectStatusFilter}
                    onChangeStatusFilter={setProjectStatusFilter}
                    onSelectProject={handleSelectProject}
                    onOpenStaffing={!isReadOnly ? (proj) => setStaffingProject(proj) : undefined}
                    onOpenEdit={
                      !isReadOnly
                        ? (proj) => {
                            setEditingProject(proj);
                            setIsFormOpen(true);
                          }
                        : undefined
                    }
                    onRequestDelete={!isReadOnly ? requestDeleteProject : undefined}
                    onOpenCreate={
                      !isReadOnly
                        ? () => {
                            setEditingProject(null);
                            setIsFormOpen(true);
                          }
                        : undefined
                    }
                    isReadOnly={isReadOnly}
                    expiringCerts={expiringCerts}
                    onRemindCert={!isReadOnly ? handleRemindCert : undefined}
                    remindingCertId={remindingCertId}
                    onInspectEngineer={handleInspectEngineer}
                  />
                )}

                {activeTab === 'bench' && (
                  <CapacityBenchTab
                    benchUsers={benchUsers}
                    onInspectEngineer={handleInspectEngineer}
                    onQuickAssign={!isReadOnly ? handleOpenProjectSelectFromBench : undefined}
                    onGoToMentorship={() => setActiveTab('skills')}
                    onRequestHiring={
                      !isReadOnly
                        ? () =>
                            setGapReqModalState({
                              isOpen: true,
                              project: null,
                              skills: [],
                              reason: 'Công suất đội ngũ Phòng Công nghệ đạt mức cao, cần bổ sung nhân sự từ HR.',
                            })
                        : undefined
                    }
                    isReadOnly={isReadOnly}
                  />
                )}

                {activeTab === 'skills' && (
                  <SkillsMatrixTab
                    matrixData={matrixData}
                    availableSkills={availableSkills}
                    isReadOnly={isReadOnly}
                    onInspectEngineer={handleInspectEngineer}
                    onOpenProjectSelect={!isReadOnly ? handleOpenProjectSelect : undefined}
                    onVerifySkill={!isReadOnly ? handleVerifySkill : undefined}
                    verifyingId={verifyingId}
                    focusUserRequest={focusUserRequest}
                    onFocusHandled={handleFocusHandled}
                    onRequestHiring={
                      !isReadOnly
                        ? (skills, reason) =>
                            setGapReqModalState({
                              isOpen: true,
                              project: null,
                              skills: skills || [],
                              reason: reason || '',
                            })
                        : undefined
                    }
                  />
                )}

                {activeTab === 'timesheet' && (
                  <TimesheetAnalyticsTab
                    analytics={worklogAnalytics}
                    worklogs={worklogs}
                    worklogPageData={worklogPageData}
                    worklogQuery={worklogQuery}
                    worklogsLoading={worklogsLoading}
                    onChangeWorklogQuery={handleChangeWorklogQuery}
                    projects={projects}
                    benchUsers={benchUsers}
                    selectedMonth={selectedMonth}
                    onChangeMonth={handleMonthChange}
                    onRefresh={() => loadAllData({ quiet: true })}
                    onSelectProjectById={(pid) => {
                      const basePath = location.pathname.split('?')[0].replace(/\/+$/, '');
                      navigate(`${basePath}/${pid}`);
                    }}
                    onInspectEngineer={handleInspectEngineer}
                    isReadOnly={isReadOnly}
                    focusWorklogRequest={focusWorklogRequest}
                    onFocusHandled={handleFocusHandled}
                  />
                )}

                {activeTab === 'reviews' && (
                  <PerformanceCareerTab
                    cycles={reviewCycles}
                    selectedCycleId={selectedCycleId}
                    onChangeCycle={handleChangeCycle}
                    onRefreshCycles={() => loadAllData({ quiet: true })}
                    analytics={reviewAnalytics}
                    reviews={reviews}
                    reviewPageData={reviewPageData}
                    reviewQuery={reviewQuery}
                    reviewsLoading={reviewsLoading}
                    onChangeReviewQuery={handleChangeReviewQuery}
                    expiringCerts={expiringCerts}
                    onRemindCert={!isReadOnly ? handleRemindCert : undefined}
                    remindingCertId={remindingCertId}
                    currentUserId={user?.userId}
                    viewerRole={user?.role}
                    isReadOnly={isReadOnly}
                    onOpenCreateCycle={!isReadOnly ? () => setIsCycleModalOpen(true) : undefined}
                    onSelectReview={setSelectedReview}
                    onInspectEngineer={handleInspectEngineer}
                    focusReviewRequest={focusReviewRequest}
                    onFocusHandled={handleFocusHandled}
                  />
                )}
              </motion.div>
            </AnimatePresence>
          </>
        )}

        {/* ── Stacked Operational Modals ───────────────────────────────────── */}
        {!isReadOnly && (
          <>
            <ProjectFormModal
              isOpen={isFormOpen}
              onClose={() => setIsFormOpen(false)}
              initialData={editingProject}
              onSuccess={async () => {
                await loadAllData({ quiet: true });
                if (selectedDetailProject?.id) {
                  try {
                    const res = await api.get(`/api/tech/projects/${selectedDetailProject.id}`);
                    if (res.data?.data) setSelectedDetailProject(res.data.data);
                  } catch (err) {
                    console.error(err);
                  }
                }
              }}
            />

            <StaffingModal
              isOpen={!!staffingProject}
              onClose={() => {
                setStaffingProject(null);
                setStaffingInitialUserId(null);
                setStaffingInitialAllocation(null);
              }}
              project={staffingProject}
              initialUserId={staffingInitialUserId}
              initialAllocation={staffingInitialAllocation}
              onSuccess={async () => {
                const targetProjectId = staffingProject?.id;
                await loadAllData({ quiet: true });
                if (targetProjectId) {
                  try {
                    const res = await api.get(`/api/tech/projects/${targetProjectId}`);
                    if (res.data?.data) {
                      setStaffingProject(res.data.data);
                      if (selectedDetailProject && String(selectedDetailProject.id) === String(targetProjectId)) {
                        setSelectedDetailProject(res.data.data);
                      }
                    }
                  } catch (err) {
                    console.error(err);
                  }
                }
                if (selectedProfile?.userId) {
                  try {
                    const profRes = await api.get(`/api/tech/skills/profile/${selectedProfile.userId}`);
                    if (profRes.data?.data) setSelectedProfile(profRes.data.data);
                  } catch (err) {
                    console.error(err);
                  }
                }
              }}
            />

            <ProjectSelectModal
              isOpen={!!projectSelectCandidate}
              onClose={() => setProjectSelectCandidate(null)}
              candidate={projectSelectCandidate}
              projects={projects}
              onSelectProject={handleSelectProjectForCandidate}
            />
          </>
        )}

        {/* Level 1 Modal: Project Detail (supports nested Tech Profile, Staffing, Form) */}
        <ProjectDetailModal
          isOpen={!!selectedDetailProject}
          onClose={() => setSelectedDetailProject(null)}
          project={selectedDetailProject}
          onInspectEngineer={handleInspectEngineer}
          onOpenStaffing={!isReadOnly ? (proj) => setStaffingProject(proj) : undefined}
          onOpenEdit={
            !isReadOnly
              ? (proj) => {
                  setEditingProject(proj);
                  setIsFormOpen(true);
                }
              : undefined
          }
          canManageMilestones={!isReadOnly}
          canAnalyzeHealth={true}
          onProjectDataUpdated={() => loadAllData({ quiet: true })}
          hasTopModalOpen={
            isFormOpen ||
            !!staffingProject ||
            !!selectedProfile ||
            !!projectSelectCandidate ||
            isCycleModalOpen ||
            !!selectedReview ||
            deleteConfirm.isOpen
          }
        />

        {/* Level 1 Modal: Create Evaluation Cycle */}
        {!isReadOnly && (
          <CreateEvaluationCycleModal
            isOpen={isCycleModalOpen}
            onClose={() => setIsCycleModalOpen(false)}
            benchUsers={benchUsers}
            onSuccess={async (created) => {
              if (created?.id) {
                selectedCycleIdRef.current = String(created.id);
                setSelectedCycleId(String(created.id));
              }
              await loadAllData({ quiet: true });
            }}
          />
        )}

        {/* Level 1 Modal: Performance Review Detail / Evaluate / Escalation Approval */}
        <TechReviewDetailModal
          isOpen={!!selectedReview}
          onClose={() => setSelectedReview(null)}
          reviewId={selectedReview?.id}
          initialReview={selectedReview}
          viewerRole={user?.role}
          currentUserId={user?.userId}
          readOnlyMode={isReadOnly}
          onInspectEngineer={handleInspectEngineer}
          onSuccess={() => loadAllData({ quiet: true })}
          hasTopModalOpen={!!selectedProfile || !!projectSelectCandidate || !!staffingProject}
        />

        {/* Level 1/2 Modal: Engineer 6-Axis Tech Profile (with Verify Skill & Allocate actions) */}
        <TechProfileModal
          profile={selectedProfile}
          onClose={() => setSelectedProfile(null)}
          isReadOnly={isReadOnly}
          onVerifySkill={!isReadOnly ? handleVerifySkill : undefined}
          verifyingId={verifyingId}
          onOpenProjectSelect={!isReadOnly ? handleOpenProjectSelect : undefined}
          zIndexClass={
            selectedReview ? 'z-[9993]' : selectedDetailProject ? 'z-[9990]' : 'z-[9985]'
          }
          hasTopModalOpen={!!projectSelectCandidate || !!staffingProject}
        />

        {/* Level 3 Confirm Dialog: Delete Project */}
        {!isReadOnly &&
          deleteConfirm.isOpen &&
          createPortal(
            <div
              data-tech-modal="true"
              className="fixed inset-0 z-[10000] flex items-center justify-center p-4"
            >
              <div className="fixed inset-0 bg-slate-900/60 backdrop-blur-xs" />
              <motion.div
                role="dialog"
                aria-modal="true"
                initial={{ opacity: 0, scale: 0.96, y: 8 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
                className="relative bg-white rounded-2xl shadow-2xl w-full max-w-md p-6 overflow-hidden border border-slate-200 z-10"
                onClick={(e) => e.stopPropagation()}
              >
                <div className="flex items-start gap-4">
                  <div className="w-12 h-12 rounded-2xl bg-rose-50 text-rose-600 border border-rose-100 flex items-center justify-center shrink-0">
                    <Trash2 size={22} />
                  </div>
                  <div className="flex-1 pt-0.5">
                    <h3 className="text-base font-bold text-slate-900">Xác nhận xóa dự án</h3>
                    <p className="text-xs text-slate-600 mt-1.5 leading-relaxed">
                      Bạn có chắc chắn muốn xóa dự án{' '}
                      <strong className="text-slate-800">{deleteConfirm.projectName}</strong> không? Toàn bộ danh sách thành viên phân bổ sẽ được giải phóng và hoàn trả % công suất về ghế chờ (Bench).
                    </p>
                  </div>
                  <button
                    type="button"
                    disabled={deleting}
                    onClick={() => setDeleteConfirm({ isOpen: false, projectId: null, projectName: '' })}
                    className="text-slate-400 hover:text-slate-600 p-1.5 rounded-xl hover:bg-slate-100 transition disabled:opacity-50 cursor-pointer"
                    aria-label="Đóng hộp thoại"
                  >
                    <X size={18} />
                  </button>
                </div>

                <div className="flex items-center justify-end gap-3 mt-6 pt-4 border-t border-slate-100">
                  <button
                    type="button"
                    disabled={deleting}
                    onClick={() => setDeleteConfirm({ isOpen: false, projectId: null, projectName: '' })}
                    className="px-4 py-2 text-xs font-semibold text-slate-700 bg-slate-100 hover:bg-slate-200 rounded-xl transition disabled:opacity-50 cursor-pointer"
                  >
                    Hủy bỏ
                  </button>
                  <button
                    type="button"
                    disabled={deleting}
                    onClick={handleConfirmDeleteProject}
                    className="inline-flex items-center gap-1.5 px-4 py-2 text-xs font-bold text-white bg-rose-600 hover:bg-rose-700 rounded-xl transition shadow-xs disabled:opacity-50 cursor-pointer"
                  >
                    <Trash2 size={14} />
                    <span>{deleting ? 'Đang xóa...' : 'Xác nhận xóa dự án'}</span>
                  </button>
                </div>
              </motion.div>
            </div>,
            document.body
          )}

        {/* Modal Trung tâm Phối hợp Liên phòng Công nghệ <-> Nhân sự */}
        <CrossDeptHandoffPanel
          isModal={true}
          isOpen={isHandoffOpen}
          onClose={() => setIsHandoffOpen(false)}
          isReadOnly={isReadOnly}
          onTasksUpdated={() => {
            api
              .get('/api/tech-hr/handoff-tasks', { params: { direction: 'INCOMING', status: 'OPEN' } })
              .then((res) =>
                setOpenHandoffCount((res.data?.data || []).filter((t) => TECH_HR_TASK_TYPES.has(t.taskType)).length)
              )
              .catch(() => {});
          }}
        />

        {/* Modal Đề xuất Tuyển dụng sang HR từ Skill Gap / Bench */}
        <TechGapRequisitionModal
          isOpen={gapReqModalState.isOpen}
          onClose={() => setGapReqModalState({ isOpen: false, project: null, skills: [], reason: '' })}
          project={gapReqModalState.project}
          projects={projects}
          availableSkills={availableSkills}
          initialSkills={gapReqModalState.skills}
          initialReason={gapReqModalState.reason}
        />

        {/* Modal AI #1 Khởi tạo Dự án Công nghệ từ Hợp đồng Phòng Kinh doanh */}
        <ProvisionProjectFromHandoverModal
          isOpen={Boolean(provisionHandover)}
          onClose={() => setProvisionHandover(null)}
          handover={provisionHandover}
          onProvisioned={async (created) => {
            await loadAllData({ quiet: true });
            loadSalesBridge();
            if (created?.id) {
              const basePath = location.pathname.split('?')[0].replace(/\/+$/, '');
              navigate(`${basePath}/${created.id}`);
            }
          }}
        />
        {/* Modal Xét duyệt Yêu cầu Xin cấp Nhân sự kèm Hệ thống Tự động Gợi ý Kỹ sư */}
        {!isReadOnly && (
          <StaffingRequestApprovalModal
            isOpen={staffingApprovalModal.isOpen}
            onClose={() => setStaffingApprovalModal({ isOpen: false, initialRequestId: null })}
            requests={staffingRequests}
            initialRequestId={staffingApprovalModal.initialRequestId}
            onInspectEngineer={handleInspectEngineer}
            onOpenGapHiring={(sr) => {
              setStaffingApprovalModal({ isOpen: false, initialRequestId: null });
              const projObj = projects.find((p) => String(p.id) === String(sr.projectId)) || null;
              setGapReqModalState({
                isOpen: true,
                project: projObj,
                skills: (sr.requiredSkills || []).map((s) => ({
                  skillId: s.id,
                  skillName: s.skillName,
                  minLevel: sr.minProficiencyLevel || 'SENIOR',
                })),
                reason: `Bổ sung nhân sự từ phiếu ${sr.requestCode} của Tech Lead ${sr.requesterName}: ${sr.reason}`,
              });
            }}
            onActionSuccess={async () => {
              await loadAllData({ quiet: true });
              loadStaffingRequests();
            }}
          />
        )}
      </div>
    </MotionConfig>
  );
}