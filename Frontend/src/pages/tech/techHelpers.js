export const PROJECT_STATUS_CONFIG = {
  PLANNING: {
    label: 'Lên kế hoạch',
    shortLabel: 'Kế hoạch',
    badgeClass: 'bg-sky-50 text-sky-700 border-sky-200',
    dotClass: 'bg-sky-500',
    chartColor: '#0284C7',
  },
  IN_PROGRESS: {
    label: 'Đang phát triển',
    shortLabel: 'Đang chạy',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dotClass: 'bg-emerald-500',
    chartColor: '#059669',
  },
  MAINTENANCE: {
    label: 'Bảo trì & Hỗ trợ',
    shortLabel: 'Bảo trì',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
    dotClass: 'bg-orange-500',
    chartColor: '#EA580C',
  },
  COMPLETED: {
    label: 'Đã hoàn thành',
    shortLabel: 'Hoàn thành',
    badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
    dotClass: 'bg-blue-600',
    chartColor: '#2563EB',
  },
  PAUSED: {
    label: 'Tạm dừng',
    shortLabel: 'Tạm dừng',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
    dotClass: 'bg-rose-500',
    chartColor: '#E11D48',
  },
};

export const PROJECT_STATUS_SORT_ORDER = {
  IN_PROGRESS: 0,
  PLANNING: 1,
  MAINTENANCE: 2,
  PAUSED: 3,
  COMPLETED: 4,
};

/**
 * Sắp xếp dự án ưu tiên: Đang phát triển -> Lên kế hoạch -> Bảo trì -> Tạm dừng -> Hoàn thành.
 * Trong cùng trạng thái ưu tiên dự án mới tạo trước (createdAt DESC, id DESC).
 */
export const sortProjectsByPriority = (projects = []) => {
  return [...projects].sort((a, b) => {
    const rankA = PROJECT_STATUS_SORT_ORDER[a?.status] ?? 99;
    const rankB = PROJECT_STATUS_SORT_ORDER[b?.status] ?? 99;
    if (rankA !== rankB) return rankA - rankB;
    const timeA = a?.createdAt ? new Date(a.createdAt).getTime() : 0;
    const timeB = b?.createdAt ? new Date(b.createdAt).getTime() : 0;
    if (timeA !== timeB) return timeB - timeA;
    return Number(b?.id || 0) - Number(a?.id || 0);
  });
};

export const PROJECT_ROLE_LABELS = {
  TECH_LEAD: {
    label: 'Tech Lead (Trưởng nhóm kỹ thuật)',
    shortLabel: 'Tech Lead',
    badgeClass: 'bg-blue-100 text-blue-900 border-blue-300',
  },
  BACKEND_DEV: {
    label: 'Backend Developer',
    shortLabel: 'Backend',
    badgeClass: 'bg-sky-50 text-sky-700 border-sky-200',
  },
  FRONTEND_DEV: {
    label: 'Frontend Developer',
    shortLabel: 'Frontend',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  FULLSTACK_DEV: {
    label: 'Fullstack Developer',
    shortLabel: 'Fullstack',
    badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
  },
  MOBILE_DEV: {
    label: 'Mobile Developer (iOS/Android)',
    shortLabel: 'Mobile',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  QA_TESTER: {
    label: 'QA / Automation Tester',
    shortLabel: 'QA / Test',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
  DEVOPS: {
    label: 'DevOps / Cloud Engineer',
    shortLabel: 'DevOps',
    badgeClass: 'bg-teal-50 text-teal-700 border-teal-200',
  },
  UI_UX_DESIGNER: {
    label: 'UI/UX Designer',
    shortLabel: 'UI/UX',
    badgeClass: 'bg-slate-100 text-slate-700 border-slate-300',
  },
};

export const PROJECT_ROLES = [
  { value: 'TECH_LEAD', ...PROJECT_ROLE_LABELS.TECH_LEAD },
  { value: 'BACKEND_DEV', ...PROJECT_ROLE_LABELS.BACKEND_DEV },
  { value: 'FRONTEND_DEV', ...PROJECT_ROLE_LABELS.FRONTEND_DEV },
  { value: 'FULLSTACK_DEV', ...PROJECT_ROLE_LABELS.FULLSTACK_DEV },
  { value: 'MOBILE_DEV', ...PROJECT_ROLE_LABELS.MOBILE_DEV },
  { value: 'QA_TESTER', ...PROJECT_ROLE_LABELS.QA_TESTER },
  { value: 'DEVOPS', ...PROJECT_ROLE_LABELS.DEVOPS },
  { value: 'UI_UX_DESIGNER', ...PROJECT_ROLE_LABELS.UI_UX_DESIGNER },
];

export const PROFICIENCY_CONFIG = {
  FRESHER: {
    label: 'Fresher',
    bg: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dot: 'bg-emerald-500',
  },
  JUNIOR: {
    label: 'Junior',
    bg: 'bg-sky-50 text-sky-700 border-sky-200',
    dot: 'bg-sky-500',
  },
  MIDDLE: {
    label: 'Middle',
    bg: 'bg-blue-50 text-blue-700 border-blue-200',
    dot: 'bg-blue-500',
  },
  SENIOR: {
    label: 'Senior',
    bg: 'bg-orange-50 text-orange-800 border-orange-200 font-semibold',
    dot: 'bg-orange-500',
  },
  EXPERT: {
    label: 'Expert',
    bg: 'bg-slate-900 text-white border-slate-800 font-bold',
    dot: 'bg-blue-400',
    isDark: true,
  },
};

export const PROFICIENCY_OPTIONS = [
  {
    value: 'FRESHER',
    label: 'Fresher (Mới tiếp cận - Dưới 1 năm)',
    desc: 'Nắm nền tảng kỹ thuật, thực hiện task dưới sự hướng dẫn của mentor',
    badgeClass: PROFICIENCY_CONFIG.FRESHER.bg,
  },
  {
    value: 'JUNIOR',
    label: 'Junior (Cơ bản - 1 đến 2 năm)',
    desc: 'Độc lập triển khai các tính năng vừa và nhỏ theo thiết kế có sẵn',
    badgeClass: PROFICIENCY_CONFIG.JUNIOR.bg,
  },
  {
    value: 'MIDDLE',
    label: 'Middle (Thành thạo - 2 đến 4 năm)',
    desc: 'Xử lý nghiệp vụ phức tạp, tối ưu hiệu năng và phối hợp liên nhóm',
    badgeClass: PROFICIENCY_CONFIG.MIDDLE.bg,
  },
  {
    value: 'SENIOR',
    label: 'Senior (Chuyên sâu - 4 đến 6 năm)',
    desc: 'Làm chủ kiến trúc module, giải quyết bottleneck và review code',
    badgeClass: PROFICIENCY_CONFIG.SENIOR.bg,
  },
  {
    value: 'EXPERT',
    label: 'Expert (Chuyên gia - Trên 6 năm)',
    desc: 'Định hướng kiến trúc hệ thống toàn dự án và dẫn dắt công nghệ lõi',
    badgeClass: PROFICIENCY_CONFIG.EXPERT.bg,
  },
];

export const LEVEL_ORDER = {
  FRESHER: 0,
  JUNIOR: 1,
  MIDDLE: 2,
  SENIOR: 3,
  EXPERT: 4,
};

export const RADAR_DIMENSIONS = [
  { key: 'BACKEND', label: 'Backend' },
  { key: 'FRONTEND', label: 'Frontend' },
  { key: 'DATABASE', label: 'Database' },
  { key: 'DEVOPS_CLOUD', label: 'DevOps & Cloud' },
  { key: 'TESTING', label: 'Testing / QA' },
  { key: 'ARCHITECTURE', label: 'Architecture' },
];

// Chuẩn hóa sắp xếp từ thấp đến cao: Fresher -> Junior -> Middle -> Senior -> Expert
export const sortSkillsByLevel = (skills = []) => {
  return [...skills].sort((a, b) => {
    const orderA = LEVEL_ORDER[a.proficiencyLevel] ?? 99;
    const orderB = LEVEL_ORDER[b.proficiencyLevel] ?? 99;
    if (orderA !== orderB) return orderA - orderB;
    const yA = a.yearsOfExperience ?? 0;
    const yB = b.yearsOfExperience ?? 0;
    if (yA !== yB) return yA - yB;
    return (a.skillName || '').localeCompare(b.skillName || '');
  });
};

export const formatDateVN = (dateStr) => {
  if (!dateStr) return 'Chưa định';
  const parts = String(dateStr).split('-');
  if (parts.length !== 3) return dateStr;
  return `${parts[2]}/${parts[1]}/${parts[0]}`;
};

export const formatDateTimeVN = (isoStr) => {
  if (!isoStr) return 'N/A';
  try {
    const d = new Date(isoStr);
    if (isNaN(d.getTime())) return isoStr;
    const day = String(d.getDate()).padStart(2, '0');
    const month = String(d.getMonth() + 1).padStart(2, '0');
    const year = d.getFullYear();
    const hours = String(d.getHours()).padStart(2, '0');
    const mins = String(d.getMinutes()).padStart(2, '0');
    return `${day}/${month}/${year} ${hours}:${mins}`;
  } catch {
    return isoStr;
  }
};

export const computeTimelineHealth = (project) => {
  if (!project) return { daysRemaining: null, elapsedPercent: 0, tone: 'neutral', text: 'Chưa xác định' };
  const now = new Date();
  now.setHours(0, 0, 0, 0);

  const start = project.startDate ? new Date(project.startDate) : null;
  const end = project.endDate ? new Date(project.endDate) : null;
  if (start) start.setHours(0, 0, 0, 0);
  if (end) end.setHours(0, 0, 0, 0);

  let daysRemaining = null;
  if (end && !isNaN(end.getTime())) {
    daysRemaining = Math.ceil((end.getTime() - now.getTime()) / (1000 * 60 * 60 * 24));
  }

  let elapsedPercent = 0;
  if (project.status === 'COMPLETED') {
    elapsedPercent = 100;
  } else if (start && end && !isNaN(start.getTime()) && !isNaN(end.getTime())) {
    const total = end.getTime() - start.getTime();
    const elapsed = now.getTime() - start.getTime();
    if (total <= 0) {
      elapsedPercent = now >= end ? 100 : 0;
    } else {
      elapsedPercent = Math.max(0, Math.min(100, Math.round((elapsed / total) * 100)));
    }
  }

  let tone = 'normal';
  let text = 'Đúng tiến độ';
  if (project.status === 'COMPLETED') {
    tone = 'completed';
    text = 'Đã bàn giao';
  } else if (project.status === 'PAUSED') {
    tone = 'paused';
    text = 'Đang tạm dừng';
  } else if (daysRemaining !== null) {
    if (daysRemaining < 0) {
      tone = 'overdue';
      text = `Quá hạn ${Math.abs(daysRemaining)} ngày`;
    } else if (daysRemaining === 0) {
      tone = 'dueSoon';
      text = 'Đến hạn hôm nay';
    } else if (daysRemaining <= 7) {
      tone = 'dueSoon';
      text = `Còn ${daysRemaining} ngày`;
    } else {
      tone = 'normal';
      text = `Còn ${daysRemaining} ngày`;
    }
  } else {
    tone = 'neutral';
    text = 'Chưa có hạn chót';
  }

  return { daysRemaining, elapsedPercent, tone, text };
};

export const getShortEngineerName = (fullName) => {
  if (!fullName) return 'Kỹ sư';
  const parts = fullName.trim().split(/\s+/);
  if (parts.length <= 2) return fullName;
  return `${parts[parts.length - 2]} ${parts[parts.length - 1]}`;
};

export const MILESTONE_STATUS_CONFIG = {
  NOT_STARTED: {
    label: 'Chưa bắt đầu',
    badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
    dotClass: 'bg-slate-400',
  },
  IN_PROGRESS: {
    label: 'Đang thực hiện',
    badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
    dotClass: 'bg-blue-600',
  },
  COMPLETED: {
    label: 'Đã nghiệm thu',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
    dotClass: 'bg-emerald-600',
  },
  DELAYED: {
    label: 'Chậm tiến độ',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
    dotClass: 'bg-rose-600',
  },
};

export const MILESTONE_STATUS_OPTIONS = [
  { value: 'NOT_STARTED', label: 'Chưa bắt đầu' },
  { value: 'IN_PROGRESS', label: 'Đang thực hiện' },
  { value: 'COMPLETED', label: 'Đã nghiệm thu (100%)' },
  { value: 'DELAYED', label: 'Chậm tiến độ' },
];

export const WORKLOG_TYPE_CONFIG = {
  DEVELOPMENT: {
    label: 'Phát triển tính năng',
    shortLabel: 'Phát triển',
    badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
  },
  CODE_REVIEW: {
    label: 'Review mã nguồn / Hỗ trợ',
    shortLabel: 'Code Review',
    badgeClass: 'bg-sky-50 text-sky-700 border-sky-200',
  },
  TESTING_QA: {
    label: 'Kiểm thử & Automation Test',
    shortLabel: 'QA / Test',
    badgeClass: 'bg-teal-50 text-teal-700 border-teal-200',
  },
  BUG_FIX: {
    label: 'Sửa lỗi / Hotfix',
    shortLabel: 'Bug Fix',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
  ARCHITECTURE: {
    label: 'Thiết kế Kiến trúc & DB',
    shortLabel: 'Kiến trúc',
    badgeClass: 'bg-slate-100 text-slate-800 border-slate-300',
  },
  DEPLOYMENT: {
    label: 'Triển khai CI/CD & Cloud',
    shortLabel: 'Triển khai',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  MEETING: {
    label: 'Họp kỹ thuật / Sprint Planning',
    shortLabel: 'Họp kỹ thuật',
    badgeClass: 'bg-slate-50 text-slate-600 border-slate-200',
  },
};

export const WORKLOG_TYPE_OPTIONS = Object.entries(WORKLOG_TYPE_CONFIG).map(([value, cfg]) => ({
  value,
  label: cfg.label,
  shortLabel: cfg.shortLabel,
}));

/**
 * Suy luận Loại công việc kỹ thuật (WorklogType) phù hợp nhất từ thông tin Task Sprint đang làm.
 * Ưu tiên tiêu đề Task -> vai trò yêu cầu -> mô tả Task, mặc định DEVELOPMENT.
 */
export const inferWorklogTypeFromTask = (task) => {
  if (!task) return 'DEVELOPMENT';
  const title = String(task.title || '').toLowerCase();
  const desc = String(task.description || '').toLowerCase();
  const role = String(task.requiredRole || '').toUpperCase();

  const isBugFix = (txt) =>
    /\b(bug|fix|hotfix|debug|rework|patch)\b|sửa lỗi|khắc phục lỗi|vá lỗi|xử lý lỗi|chỉnh sửa lỗi|fix lỗi/i.test(txt);
  const isTesting = (txt) =>
    /\b(qa|uat|e2e|junit|jest|vitest|pytest|playwright|selenium|cypress|postman|unit\s*test|integration\s*test|automation\s*test|test\s*case|testing)\b|kiểm thử|kiểm định|chạy test|viết test|kịch bản test/i.test(
      txt
    );
  const isDeployment = (txt) =>
    /\b(ci\/cd|cicd|docker|kubernetes|k8s|deploy|deployment|staging|production|go-?live|nginx|ssl|cloud|aws|azure|gcp|terraform|jenkins|github\s*actions|devops)\b|triển khai hạ tầng|triển khai môi trường|triển khai production|cấu hình môi trường|cấu hình server|môi trường staging|backup/i.test(
      txt
    );
  const isCodeReview = (txt) =>
    /\b(code\s*review|pr\s*review|review\s*code|audit\s*code|refactor|mentoring)\b|review mã nguồn|rà soát mã nguồn|đánh giá mã nguồn|thẩm định code|hỗ trợ kỹ thuật/i.test(
      txt
    );
  const isMeeting = (txt) =>
    /\b(meeting|planning|kick-?off|standup|retrospective|sprint\s*review|workshop|training)\b|họp kỹ thuật|họp dự án|đào tạo người dùng|đào tạo vận hành|bàn giao & đào tạo|hướng dẫn sử dụng/i.test(
      txt
    );
  const isArchitecture = (txt) =>
    /\b(architecture|erd|schema|database|db|sql|mysql|postgres|postgresql|mongodb|flyway|liquibase|migration|figma|wireframe|prototype|ui\/ux|ux\/ui|system\s*design|layered)\b|thiết kế|kiến trúc|cơ sở dữ liệu|csdl|mô hình dữ liệu|khởi tạo kiến trúc/i.test(
      txt
    );
  const isFeatureDevTitle = (txt) =>
    /\b(api|crud|sso|oauth|rbac|cms|frontend|backend|react|spring|component|endpoint|screen|page|form|dashboard)\b|tích hợp|xây dựng|phát triển|khởi tạo khung|lập trình|chức năng|giao diện đăng nhập|phân quyền/i.test(
      txt
    );

  // 1. Khớp trực tiếp theo Tiêu đề Task (độ tin cậy cao nhất)
  if (isBugFix(title)) return 'BUG_FIX';
  if (isTesting(title)) return 'TESTING_QA';
  if (isDeployment(title)) return 'DEPLOYMENT';
  if (isCodeReview(title)) return 'CODE_REVIEW';
  if (isMeeting(title)) return 'MEETING';
  if (isArchitecture(title)) return 'ARCHITECTURE';

  // 2. Khớp theo Vai trò chuyên môn của Task
  if (role === 'QA_TESTER') return 'TESTING_QA';
  if (role === 'DEVOPS') return 'DEPLOYMENT';
  if (role === 'UI_UX_DESIGNER') return 'ARCHITECTURE';

  // 3. Nếu tiêu đề đã rõ là lập trình/tích hợp tính năng -> DEVELOPMENT (không bị nhiễu bởi từ khóa phụ trong mô tả)
  if (isFeatureDevTitle(title)) return 'DEVELOPMENT';

  // 4. Suy luận bổ sung từ mô tả Task khi tiêu đề còn chung chung
  if (isBugFix(desc)) return 'BUG_FIX';
  if (isTesting(desc)) return 'TESTING_QA';
  if (isDeployment(desc)) return 'DEPLOYMENT';
  if (isCodeReview(desc)) return 'CODE_REVIEW';
  if (isMeeting(desc)) return 'MEETING';
  if (isArchitecture(desc)) return 'ARCHITECTURE';

  return 'DEVELOPMENT';
};

/**
 * Kiểm tra đường link http:// hoặc https:// hợp lệ (tùy chọn: cho phép để trống).
 * Chỉ chấp nhận đường link có giao thức http(s):// và tên miền hợp lệ (VD: github.com, figma.com, jira.company.vn), localhost hoặc IPv4.
 */
export const isValidHttpUrl = (val) => {
  const clean = String(val || '').trim();
  if (!clean) return true;
  if (!/^https?:\/\/\S+$/i.test(clean)) return false;
  try {
    const parsed = new URL(clean);
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') return false;
    const host = (parsed.hostname || '').toLowerCase();
    if (!host) return false;
    if (host === 'localhost') return true;
    if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host)) {
      return host.split('.').every((oct) => Number(oct) >= 0 && Number(oct) <= 255);
    }
    return /^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,}$/i.test(host);
  } catch {
    return false;
  }
};

export const WORKLOG_STATUS_CONFIG = {
  PENDING: {
    label: 'Chờ thẩm định',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  APPROVED: {
    label: 'Đã phê duyệt',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  REJECTED: {
    label: 'Từ chối',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
};

export const formatHours = (hours) => {
  const num = Number(hours || 0);
  return Number.isInteger(num) ? `${num}h` : `${Number(num.toFixed(2))}h`;
};

export const formatCurrencyVND = (amount) => {
  if (amount === null || amount === undefined || amount === '') return 'Chưa cấu hình';
  const num = Number(amount);
  if (Number.isNaN(num)) return 'Chưa cấu hình';
  return `${new Intl.NumberFormat('vi-VN', {
    maximumFractionDigits: 0,
  }).format(Math.round(num))} VNĐ`;
};

export const formatVndInput = (value) => {
  if (value === null || value === undefined || value === '') return '';
  if (typeof value === 'number') {
    if (Number.isNaN(value)) return '';
    return new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 0 }).format(Math.max(0, Math.round(value)));
  }
  const digits = String(value).replace(/\D/g, '');
  if (!digits) return '';
  const normalized = digits.replace(/^0+(?=\d)/, '');
  return normalized.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
};

export const parseVndInput = (value) => {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'number') {
    return Number.isNaN(value) ? null : Math.max(0, Math.round(value));
  }
  const digits = String(value).replace(/\D/g, '');
  if (!digits) return null;
  const num = Number(digits);
  return Number.isNaN(num) ? null : num;
};

export const getCurrentMonthStr = () => {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
};

export const formatMonthShortVN = (monthStr) => {
  if (!monthStr || !/^\d{4}-\d{2}$/.test(String(monthStr))) {
    const now = new Date();
    return `${now.getMonth() + 1} - ${now.getFullYear()}`;
  }
  const [year, month] = String(monthStr).split('-');
  return `${Number(month)} - ${year}`;
};

export const formatMonthVN = (monthStr) => {
  if (!monthStr) return '';
  const match = String(monthStr).trim().match(/^(\d{4})-(\d{2})$/);
  if (!match) return String(monthStr);
  return `Tháng ${match[2]}-${match[1]}`;
};

export const scrollElementIntoViewCleanly = (element, block = 'center') => {
  if (!element || typeof window === 'undefined') return;
  let parent = element.parentElement;
  while (parent && parent !== document.body && parent !== document.documentElement) {
    const style = window.getComputedStyle(parent);
    const overflowY = style.overflowY;
    const isScrollableY =
      (overflowY === 'auto' || overflowY === 'scroll') &&
      parent.scrollHeight > parent.clientHeight + 24;
    if (isScrollableY) {
      const parentRect = parent.getBoundingClientRect();
      const elemRect = element.getBoundingClientRect();
      const offsetWithinParent =
        block === 'center'
          ? elemRect.top - parentRect.top - Math.max(24, (parent.clientHeight - elemRect.height) / 2)
          : elemRect.top - parentRect.top - 24;
      const targetTop = Math.max(0, parent.scrollTop + offsetWithinParent);
      parent.scrollTo({ top: targetTop, behavior: 'smooth' });
      return;
    }
    parent = parent.parentElement;
  }
  element.scrollIntoView({ behavior: 'smooth', block, inline: 'nearest' });
};

export const matchWorklogFromFocusRequest = (list = [], focusRequest = null, roleMode = 'manager') => {
  if (!Array.isArray(list) || list.length === 0 || !focusRequest) return null;

  if (focusRequest.worklogId) {
    return list.find((w) => String(w.id) === String(focusRequest.worklogId)) || null;
  }

  if (focusRequest.notificationContent) {
    const content = String(focusRequest.notificationContent);
    const codeMatch = content.match(/\[([A-Z0-9_-]+)\]/i);
    const dateMatch = content.match(/\b(\d{4}-\d{2}-\d{2})\b/);
    const hoursMatch = content.match(/(\d+(?:\.\d+)?)h\b/i);

    if (codeMatch || dateMatch) {
      const codeUpper = codeMatch ? codeMatch[1].toUpperCase() : null;
      const dateStr = dateMatch ? dateMatch[1] : null;
      const targetHours = hoursMatch ? Number(hoursMatch[1]) : null;

      const exactHint = list.find((w) => {
        if (roleMode === 'manager' && w.approvalStatus !== 'PENDING') return false;
        if (codeUpper && String(w.projectCode || '').toUpperCase() !== codeUpper) return false;
        if (dateStr && String(w.workDate || '') !== dateStr) return false;
        if (targetHours !== null && Math.abs(Number(w.hoursSpent || 0) - targetHours) > 0.05) return false;
        return true;
      });
      if (exactHint) return exactHint;

      const looseHint = list.find((w) => {
        if (codeUpper && String(w.projectCode || '').toUpperCase() !== codeUpper) return false;
        if (dateStr && String(w.workDate || '') !== dateStr) return false;
        return true;
      });
      if (looseHint) return looseHint;
    }
  }

  if (roleMode === 'engineer') {
    return (
      list.find((w) => w.approvalStatus === 'APPROVED' || w.approvalStatus === 'REJECTED') ||
      list[0] ||
      null
    );
  }
  return list.find((w) => w.approvalStatus === 'PENDING') || list[0] || null;
};

// ── Feature #8: Performance Review, Certifications & Career Progression ──────────

export const REVIEW_TYPE_CONFIG = {
  MONTHLY: {
    label: 'Đánh giá Tháng',
    shortLabel: 'Theo tháng',
    badgeClass: 'bg-sky-50 text-sky-700 border-sky-200',
  },
  QUARTERLY: {
    label: 'Đánh giá Quý (Quarterly)',
    shortLabel: 'Theo quý',
    badgeClass: 'bg-blue-50 text-[#1E3A8A] border-blue-200',
  },
  ANNUAL: {
    label: 'Đánh giá Năm (Annual)',
    shortLabel: 'Theo năm',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  PROBATION: {
    label: 'Đánh giá Thử việc (Probation)',
    shortLabel: 'Thử việc',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
};

export const REVIEW_TYPE_OPTIONS = Object.entries(REVIEW_TYPE_CONFIG).map(([value, cfg]) => ({
  value,
  label: cfg.label,
  shortLabel: cfg.shortLabel,
}));

export const REVIEW_STATUS_CONFIG = {
  SELF_REVIEW_PENDING: {
    label: 'Chờ Tự đánh giá',
    shortLabel: 'Chờ NV tự đánh giá',
    badgeClass: 'bg-slate-100 text-slate-700 border-slate-200',
  },
  MANAGER_REVIEW_PENDING: {
    label: 'Chờ Quản lý chấm',
    shortLabel: 'Chờ Quản lý chấm',
    badgeClass: 'bg-blue-50 text-blue-700 border-blue-200',
  },
  DIRECTOR_APPROVAL_PENDING: {
    label: 'Chờ GĐ / CEO duyệt',
    shortLabel: 'Chờ GĐ / CEO duyệt',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  APPROVED: {
    label: 'Đã chốt hoàn tất',
    shortLabel: 'Đã hoàn tất',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  REJECTED_FOR_REVISION: {
    label: 'Trả lại hiệu chỉnh',
    shortLabel: 'Cần hiệu chỉnh',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
};

export const RATING_GRADE_CONFIG = {
  S: {
    grade: 'S',
    label: 'Hạng S (Xuất sắc)',
    shortLabel: 'S - Xuất sắc',
    badgeClass: 'bg-[#0F2557] text-white border-[#0F2557] font-extrabold',
    barColor: '#0F2557',
  },
  A: {
    grade: 'A',
    label: 'Hạng A (Vượt kỳ vọng)',
    shortLabel: 'A - Vượt kỳ vọng',
    badgeClass: 'bg-emerald-600 text-white border-emerald-600 font-extrabold',
    barColor: '#059669',
  },
  B: {
    grade: 'B',
    label: 'Hạng B (Đạt chuẩn)',
    shortLabel: 'B - Đạt chuẩn',
    badgeClass: 'bg-blue-600 text-white border-blue-600 font-bold',
    barColor: '#2563EB',
  },
  C: {
    grade: 'C',
    label: 'Hạng C (Cần cải thiện)',
    shortLabel: 'C - Cải thiện',
    badgeClass: 'bg-orange-500 text-white border-orange-500 font-bold',
    barColor: '#EA580C',
  },
  D: {
    grade: 'D',
    label: 'Hạng D (Chưa đạt)',
    shortLabel: 'D - Chưa đạt',
    badgeClass: 'bg-rose-600 text-white border-rose-600 font-bold',
    barColor: '#E11D48',
  },
};

export const computeProjectedGrade = (score) => {
  const num = Number(score || 0);
  if (num >= 90) return 'S';
  if (num >= 80) return 'A';
  if (num >= 65) return 'B';
  if (num >= 50) return 'C';
  return 'D';
};

export const COMPENSATION_STATUS_CONFIG = {
  NONE: {
    label: 'Không có đề xuất lương',
    badgeClass: 'bg-slate-100 text-slate-600 border-slate-200',
  },
  PENDING_CEO: {
    label: 'Chờ CEO duyệt Thăng chức / Lương',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  APPROVED: {
    label: 'CEO đã duyệt Đãi ngộ',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  REJECTED: {
    label: 'Không duyệt Đãi ngộ',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
};

export const PROMOTION_ITEM_STATUS_CONFIG = {
  PENDING: {
    label: 'Chờ thẩm định',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  APPROVED: {
    label: 'Đã duyệt nâng bậc',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  REJECTED: {
    label: 'Chưa đạt bậc mục tiêu',
    badgeClass: 'bg-rose-50 text-rose-700 border-rose-200',
  },
};

export const CAREER_EVENT_CONFIG = {
  REVIEW_COMPLETED: {
    label: 'Hoàn tất Kỳ Đánh giá',
    dotClass: 'bg-[#1E3A8A] text-white',
    badgeClass: 'bg-blue-50 text-[#1E3A8A] border-blue-200',
  },
  SKILL_LEVEL_UP: {
    label: 'Nâng bậc Kỹ năng',
    dotClass: 'bg-emerald-600 text-white',
    badgeClass: 'bg-emerald-50 text-emerald-700 border-emerald-200',
  },
  TITLE_PROMOTED: {
    label: 'Thăng Chức danh',
    dotClass: 'bg-[#0F2557] text-white',
    badgeClass: 'bg-sky-50 text-sky-800 border-sky-200',
  },
  COMPENSATION_ADJUSTED: {
    label: 'Điều chỉnh Đãi ngộ',
    dotClass: 'bg-orange-500 text-white',
    badgeClass: 'bg-orange-50 text-orange-700 border-orange-200',
  },
  MENTORSHIP_COMPLETED: {
    label: 'Tốt nghiệp Chương trình Kèm cặp 1-1',
    dotClass: 'bg-violet-600 text-white',
    badgeClass: 'bg-violet-50 text-violet-700 border-violet-200',
  },
};

export const getCertExpiryInfo = (cert) => {
  if (!cert || !cert.expiryDate) {
    return { status: 'LIFETIME', daysRemaining: null, label: 'Vĩnh viễn' };
  }

  let daysRemaining = cert.daysRemaining;
  if (daysRemaining === null || daysRemaining === undefined) {
    const now = new Date();
    now.setHours(0, 0, 0, 0);
    const exp = new Date(cert.expiryDate);
    exp.setHours(0, 0, 0, 0);
    daysRemaining = Math.ceil((exp.getTime() - now.getTime()) / (1000 * 60 * 60 * 24));
  }

  const rawStatus = cert.expiryStatus;
  if (rawStatus === 'EXPIRED' || daysRemaining < 0 || cert.isExpired) {
    return {
      status: 'EXPIRED',
      daysRemaining,
      label: daysRemaining < 0 ? `Đã hết hạn (${Math.abs(daysRemaining)} ngày)` : 'Đã hết hạn',
    };
  }
  if (rawStatus === 'EXPIRING_SOON' || (daysRemaining >= 0 && daysRemaining <= 30)) {
    return {
      status: 'EXPIRING_SOON',
      daysRemaining,
      label: daysRemaining === 0 ? 'Hết hạn hôm nay' : `Sắp hết hạn (còn ${daysRemaining} ngày)`,
    };
  }
  return {
    status: 'VALID',
    daysRemaining,
    label: 'Còn hiệu lực',
  };
};

/**
 * Kiểm tra người dùng có thuộc Phòng Công nghệ / Kỹ thuật hay không.
 * Dùng đồng bộ cho route guard, sidebar và phân quyền thao tác trên UI.
 */
export const isTechDepartment = (tenPhong) => {
  if (!tenPhong) return false;
  const lower = String(tenPhong).trim().toLowerCase();
  const ascii = lower
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd');
  return (
    lower.includes('công nghệ') ||
    lower.includes('kỹ thuật') ||
    ascii.includes('cong nghe') ||
    ascii.includes('ky thuat') ||
    ascii === 'tech' ||
    ascii === 'it'
  );
};



