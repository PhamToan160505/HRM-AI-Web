import React, { useState, useEffect } from 'react';
import { Outlet, NavLink, useNavigate, useLocation } from 'react-router-dom';
import {
  LayoutDashboard,
  Users,
  ClipboardCheck,
  Banknote,
  ChevronDown,
  LogOut,
  Menu,
  X,
  Building2,
  Briefcase,
  UserSquare2,

  Clock,
  Settings,
  MessageSquare,
  FileText,
  UserRoundCheck,
  FolderGit2,
  Wallet,
  Calculator,
  KeyRound,
  Landmark,
} from 'lucide-react';
import logoImg from '../../assets/logo.jpg';
import { useAuth } from '../../context/AuthContext';
import NotificationBell from '../common/NotificationBell';
import ChangePasswordModal from '../common/ChangePasswordModal';
import api from '../../services/api';
import ChatWidget from '../chat/ChatWidget';
import { departmentKind, roleBase } from '../../pages/sales/salesUtils';
import { isTechDepartment } from '../../pages/tech/techHelpers';

// Tạm nhận diện phòng Tài chính - Kế toán theo tên (backend cũng làm vậy qua FinanceAccess).
// Backend mới là nơi kiểm tra quyền thật sự; ở đây chỉ để hiện menu.
const FINANCE_DEPARTMENT_NAME = 'tài chính - kế toán';
const isFinanceDepartment = (tenPhong) =>
  !!tenPhong && tenPhong.trim().replace(/\s+/g, ' ').toLowerCase() === FINANCE_DEPARTMENT_NAME;

const roleLabels = {
  ceo: 'Tổng Giám Đốc',
  giam_doc_phong_ban: 'Giám Đốc Phòng Ban',
  admin: 'Quản Trị Hệ Thống',
  truong_phong: 'Trưởng Phòng',
  nhan_vien: 'Nhân Viên',
};

function NavItem({ to, icon: Icon, label, end = false, hasUnread = false }) {
  return (
    <NavLink
      to={to}
      end={end}
      className={({ isActive }) =>
        [
          'flex items-center gap-3 px-4 py-3 rounded-full text-sm font-semibold',
          'transition-smooth select-none group relative overflow-hidden',
          isActive
            ? 'bg-white/15 text-white shadow-[inset_0_1px_1px_rgba(255,255,255,0.1)]'
            : 'text-blue-100/70 hover:bg-white/10 hover:text-white',
        ].join(' ')
      }
    >
      {({ isActive }) => (
        <>
          <Icon
            size={16}
            className={`shrink-0 transition-transform duration-200 ${isActive ? '' : 'group-hover:scale-110'}`}
          />
          <span className="leading-snug">{label}</span>
          {hasUnread && (
            <span className="absolute right-3 top-1/2 -translate-y-1/2 w-2 h-2 bg-red-500 rounded-full shadow-sm" />
          )}
        </>
      )}
    </NavLink>
  );
}

function SidebarContent({ role, tenPhong, onClose, hasUnreadChat }) {
  const adminNav = [
    { to: '/admin/dashboard', icon: LayoutDashboard, label: 'Tổng quan hệ thống', end: true },
    { to: '/admin/departments', icon: Building2, label: 'Quản lý phòng ban' },
    { to: '/admin/users', icon: Users, label: 'Quản lý tài khoản' },
    { to: '/admin/settings', icon: Settings, label: 'Cấu hình hệ thống' },
    { to: '/admin/chat', icon: MessageSquare, label: 'Thảo luận', hasUnread: hasUnreadChat },
  ];
  const ceoNav = [
    { to: '/ceo/dashboard', icon: LayoutDashboard, label: 'Tổng quan', end: true },
    { to: '/ceo/employees', icon: Users, label: 'Nhân sự' },
    { to: '/ceo/tech-projects', icon: FolderGit2, label: 'Dự án công nghệ' },
    { to: '/ceo/lifecycle', icon: UserRoundCheck, label: 'Nhân viên mới' },
    { to: '/ceo/recruitment', icon: Briefcase, label: 'Tuyển dụng' },
    { to: '/ceo/attendance', icon: ClipboardCheck, label: 'Quản lý chấm công' },
    { to: '/ceo/requests', icon: FileText, label: 'Quản lý đơn từ' },
    { to: '/ceo/payroll', icon: Banknote, label: 'Quản lý bảng lương' },
    { to: '/ceo/finance-tech', icon: Landmark, label: 'Tài chính ↔ Công nghệ' },
    { to: '/ceo/chat', icon: MessageSquare, label: 'Thảo luận', hasUnread: hasUnreadChat },
  ];
  const directorNav = [
    { to: '/director/dashboard', icon: LayoutDashboard, label: 'Tổng quan', end: true },
    { to: '/director/employees', icon: Users, label: 'Nhân sự' },
    { to: '/director/recruitment', icon: Briefcase, label: 'Tuyển dụng' },
    { to: '/director/attendance', icon: ClipboardCheck, label: 'Quản lý chấm công' },
    { to: '/director/my-attendance', icon: Clock, label: 'Chấm công cá nhân' },
    { to: '/director/requests', icon: FileText, label: 'Quản lý đơn từ' },
    { to: '/director/my-requests', icon: FileText, label: 'Đơn từ của tôi' },
    { to: '/director/payroll', icon: Banknote, label: 'Quản lý bảng lương' },
    { to: '/director/chat', icon: MessageSquare, label: 'Thảo luận', hasUnread: hasUnreadChat },
  ];
  const isTechDept = tenPhong === 'Kỹ thuật' || tenPhong === 'Công nghệ' ||
    tenPhong?.toLowerCase().includes('kỹ thuật') || tenPhong?.toLowerCase().includes('công nghệ');
  if (isTechDept) directorNav.splice(2, 0,
    { to: '/director/tech-projects', icon: FolderGit2, label: 'Dự án công nghệ' });
  directorNav.splice(directorNav.findIndex(i => i.to === '/director/payroll') + 1, 0,
    { to: '/director/my-payroll', icon: Wallet, label: 'Phiếu lương của tôi' });
  if (tenPhong === 'Nhân sự') directorNav.splice(2, 0,
    { to: '/director/lifecycle', icon: UserRoundCheck, label: 'Nhân viên mới' });
  if (isFinanceDepartment(tenPhong)) {
    directorNav.splice(directorNav.findIndex(i => i.to === '/director/payroll') + 2, 0,
      { to: '/director/finance-tech', icon: Landmark, label: 'Tài chính ↔ Công nghệ' });
  }
  const managerNav = [
    { to: '/manager/dashboard', icon: LayoutDashboard, label: 'Tổng quan', end: true },
    { to: '/manager/employees', icon: Users, label: 'Nhân sự' },
    { to: '/manager/recruitment', icon: Briefcase, label: 'Tuyển dụng' },
    { to: '/manager/attendance', icon: ClipboardCheck, label: 'Quản lý chấm công' },
    { to: '/manager/my-attendance', icon: Clock, label: 'Chấm công cá nhân' },
    { to: '/manager/requests', icon: FileText, label: 'Quản lý đơn từ' },
    { to: '/manager/my-requests', icon: FileText, label: 'Đơn từ của tôi' },
    { to: '/manager/payroll', icon: Banknote, label: 'Lương' },
    { to: '/manager/chat', icon: MessageSquare, label: 'Thảo luận', hasUnread: hasUnreadChat },
  ];
  if (isTechDept) managerNav.splice(2, 0,
    { to: '/manager/tech-projects', icon: FolderGit2, label: 'Dự án công nghệ' });
  managerNav.splice(managerNav.findIndex(i => i.to === '/manager/payroll') + 1, 0,
    { to: '/manager/my-payroll', icon: Wallet, label: 'Phiếu lương của tôi' });
  if (isFinanceDepartment(tenPhong)) {
    managerNav.find(i => i.to === '/manager/payroll').label = 'Kế toán lương';
    managerNav.splice(managerNav.findIndex(i => i.to === '/manager/payroll') + 2, 0,
      { to: '/manager/finance-tech', icon: Landmark, label: 'Tài chính ↔ Công nghệ' });
  }
  if (tenPhong === 'Nhân sự') managerNav.splice(2, 0,
    { to: '/manager/lifecycle', icon: UserRoundCheck, label: 'Nhân viên mới' });
  const employeeNav = [
    { to: '/employee/dashboard', icon: LayoutDashboard, label: 'Tổng quan', end: true },
    { to: '/employee/attendance', icon: ClipboardCheck, label: 'Chấm công' },
    { to: '/employee/requests', icon: FileText, label: 'Đơn từ' },
    { to: '/employee/payroll', icon: Banknote, label: 'Phiếu lương' },
    { to: '/employee/chat', icon: MessageSquare, label: 'Thảo luận', hasUnread: hasUnreadChat },
  ];
  if (isTechDept) employeeNav.splice(1, 0,
    { to: '/employee/my-projects', icon: FolderGit2, label: 'Dự án của tôi' });
  if (isFinanceDepartment(tenPhong)) {
    employeeNav.splice(3, 0,
      { to: '/employee/finance-payroll', icon: Calculator, label: 'Kế toán lương' },
      { to: '/employee/finance-tech', icon: Landmark, label: 'Tài chính ↔ Công nghệ' });
  }

  const navItems =
    role === 'admin' ? adminNav
      : role === 'ceo' ? ceoNav
        : role === 'giam_doc_phong_ban' ? directorNav
          : role === 'truong_phong' ? managerNav
            : employeeNav;

  const salesDepartment = departmentKind(tenPhong);
  const isTechForSales = isTechDepartment(tenPhong);
  const canAccessSalesMenu =
    role === 'ceo' ||
    (role !== 'admin' && (
      salesDepartment === 'SALES' ||
      (salesDepartment === 'RECEIVER' && (!isTechForSales || role === 'truong_phong' || role === 'giam_doc_phong_ban'))
    ));
  if (canAccessSalesMenu) {
    navItems.splice(1, 0, {
      to: `${roleBase(role)}/sales`, icon: Briefcase,
      label: role === 'ceo' || salesDepartment === 'SALES' ? 'Kinh doanh' : 'Bàn giao Kinh doanh',
    });
  }

  return (
    <div className="flex flex-col h-full bg-gradient-to-b from-[#1E3A8A] to-[#102A67]">
      {/* Logo */}
      <div className="flex items-center justify-between px-6 py-8">
        <div className="flex items-center gap-3.5">
          <div className="w-10 h-10 bg-white rounded-2xl overflow-hidden flex items-center justify-center shadow-lg border border-white/20 shrink-0">
            <img src={logoImg} alt="HRM AI Logo" className="w-full h-full object-cover" />
          </div>
          <div>
            <p className="text-white font-bold text-[15px] leading-tight tracking-tight">HRM AI</p>
            <p className="text-blue-200/80 text-[10px] mt-0.5 tracking-[0.15em] uppercase font-medium">Quản trị nhân sự</p>
          </div>
        </div>
        {onClose && (
          <button
            onClick={onClose}
            className="text-blue-200/80 hover:text-white transition-smooth lg:hidden p-1.5 rounded-full hover:bg-white/10"
          >
            <X size={20} />
          </button>
        )}
      </div>

      {/* Navigation */}
      <nav className="flex-1 px-4 py-2 space-y-1 overflow-y-auto custom-scrollbar">
        {navItems.map((item, idx) => (
          <NavItem key={idx} {...item} />
        ))}

        <div className="my-6" />

        <NavItem
          to="profile"
          icon={UserSquare2}
          label="Hồ sơ cá nhân"
        />
      </nav>

      {/* Role badge */}
      <div className="px-6 py-5 flex items-center gap-2 mt-auto">
        <div className="w-2 h-2 rounded-full bg-emerald-400 shadow-[0_0_10px_rgba(52,211,153,0.5)] animate-pulse" />
        <span className="text-[11px] font-bold text-blue-200/80 uppercase tracking-[0.1em]">
          {roleLabels[role] || 'Người dùng'}
        </span>
      </div>
    </div>
  );
}

export function AppLayout() {
  const { logout, hoTen, role, tenPhong, mustChangePassword, userId } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [desktopSidebarOpen, setDesktopSidebarOpen] = useState(true);
  const [userMenuOpen, setUserMenuOpen] = useState(false);
  const [hasUnreadChat, setHasUnreadChat] = useState(false);
  const [changePasswordOpen, setChangePasswordOpen] = useState(false);
  const [firstLoginDismissed, setFirstLoginDismissed] = useState(false);

  useEffect(() => {
    setFirstLoginDismissed(false);
  }, [userId]);

  useEffect(() => {
    const fetchUnreadChat = async () => {
      try {
        const res = await api.get('/api/chat/groups');
        if (res.data?.data) {
          const hasUnread = res.data.data.some(g => g.latestMessageId > 0 && (g.lastReadMessageId == null || g.lastReadMessageId < g.latestMessageId));
          setHasUnreadChat(hasUnread);
        }
      } catch { /* Chat vẫn có thể tải lại ở chu kỳ kế tiếp. */ }
    };
    fetchUnreadChat();
    const interval = setInterval(fetchUnreadChat, 30000);

    window.addEventListener('chatRead', fetchUnreadChat);
    window.addEventListener('hrm:tech-sync', fetchUnreadChat);
    return () => {
      clearInterval(interval);
      window.removeEventListener('chatRead', fetchUnreadChat);
      window.removeEventListener('hrm:tech-sync', fetchUnreadChat);
    };
  }, []);

  // Close sidebar on route change (mobile)
  useEffect(() => {
    setSidebarOpen(false);
    setUserMenuOpen(false);
  }, [location.pathname]);

  const handleLogout = () => {
    logout();
    navigate('/login', { replace: true });
  };

  return (
    <div className="flex h-screen overflow-hidden bg-[#F4F7FC]">
      {/* Desktop sidebar */}
      {desktopSidebarOpen && (
        <aside id="desktop-app-sidebar" className="hidden lg:flex flex-col w-64 shrink-0 shadow-2xl overflow-hidden relative z-20">
          <SidebarContent role={role} tenPhong={tenPhong} hasUnreadChat={hasUnreadChat} />
        </aside>
      )}

      {/* Mobile sidebar overlay */}
      {sidebarOpen && (
        <>
          <div
            className="fixed inset-0 bg-slate-900/40 z-40 lg:hidden backdrop-blur-sm animate-fade-in"
            onClick={() => setSidebarOpen(false)}
          />
          <aside id="mobile-app-sidebar" className="fixed left-0 top-0 bottom-0 w-64 shadow-2xl overflow-hidden z-50 flex flex-col lg:hidden animate-slide-in-right bg-gradient-to-b from-[#1E3A8A] to-[#102A67]">
            <SidebarContent role={role} tenPhong={tenPhong} onClose={() => setSidebarOpen(false)} hasUnreadChat={hasUnreadChat} />
          </aside>
        </>
      )}

      {/* Main area */}
      <div className="flex flex-col flex-1 min-w-0">
        <header className="relative h-16 bg-white/80 backdrop-blur-xl border-b border-slate-200/60 shadow-[0_2px_10px_rgba(0,0,0,0.02)] flex items-center px-6 gap-4 shrink-0 z-30">
          <button
            type="button"
            onClick={() => setSidebarOpen((open) => !open)}
            className="lg:hidden text-slate-500 hover:text-slate-800 p-2 rounded-full hover:bg-slate-100 transition-smooth"
            aria-label={sidebarOpen ? 'Thu gọn menu' : 'Mở menu'}
            aria-expanded={sidebarOpen}
            aria-controls="mobile-app-sidebar"
          >
            <Menu size={18} />
          </button>
          <button
            type="button"
            onClick={() => setDesktopSidebarOpen((open) => !open)}
            className="hidden lg:inline-flex items-center justify-center rounded-lg border border-slate-200 p-2 text-slate-600 transition-colors hover:bg-slate-100 hover:text-slate-900 focus-visible:outline-2 focus-visible:outline-blue-600"
            aria-label={desktopSidebarOpen ? 'Thu gọn menu' : 'Mở menu'}
            title={desktopSidebarOpen ? 'Thu gọn menu' : 'Mở menu'}
            aria-expanded={desktopSidebarOpen}
            aria-controls="desktop-app-sidebar"
          >
            <Menu size={20} />
          </button>

          <div className="flex-1" />

          <NotificationBell />

          {/* User menu */}
          <div className="relative">
            <button
              id="user-menu-btn"
              onClick={() => setUserMenuOpen((v) => !v)}
              className="flex items-center gap-2 px-2.5 py-1.5 rounded-lg hover:bg-slate-100 transition-colors"
              aria-expanded={userMenuOpen}
              aria-haspopup="true"
            >
              {/* Avatar */}
              <div className="w-7 h-7 bg-gradient-to-br from-blue-500 to-blue-700 rounded-full flex items-center justify-center shrink-0 shadow-sm">
                <span className="text-white text-[11px] font-bold">
                  {hoTen?.charAt(0)?.toUpperCase() || 'U'}
                </span>
              </div>
              <span className="text-xs font-medium text-slate-700 max-w-[120px] truncate hidden sm:block">
                {hoTen}
              </span>
              <ChevronDown
                size={12}
                className={`text-slate-400 transition-transform duration-200 ${userMenuOpen ? 'rotate-180' : ''}`}
              />
            </button>

            {/* Dropdown */}
            {userMenuOpen && (
              <>
                <div className="fixed inset-0 z-40" onClick={() => setUserMenuOpen(false)} />
                <div className="absolute right-0 top-full mt-2 w-48 bg-white border border-slate-100 rounded-xl shadow-[0_8px_30px_rgb(0,0,0,0.12)] z-50 py-1 animate-fade-in-down overflow-hidden">
                  <div className="px-4 py-3 border-b border-slate-100 bg-slate-50">
                    <p className="text-sm font-semibold text-slate-800 truncate">{hoTen}</p>
                    <p className="text-xs text-slate-500 mt-0.5">{roleLabels[role]}</p>
                  </div>
                  <button
                    onClick={() => {
                      setUserMenuOpen(false);
                      navigate('profile');
                    }}
                    className="w-full flex items-center gap-2.5 px-4 py-2.5 text-sm text-slate-600 hover:bg-slate-50 transition-colors text-left border-b border-slate-100 cursor-pointer"
                  >
                    <UserSquare2 size={14} />
                    Hồ sơ cá nhân
                  </button>
                  <button
                    onClick={() => {
                      setUserMenuOpen(false);
                      setChangePasswordOpen(true);
                    }}
                    className="w-full flex items-center gap-2.5 px-4 py-2.5 text-sm text-slate-600 hover:bg-slate-50 transition-colors text-left border-b border-slate-100 cursor-pointer"
                  >
                    <KeyRound size={14} />
                    Đổi mật khẩu
                  </button>
                  <button
                    id="logout-btn"
                    onClick={handleLogout}
                    className="w-full flex items-center gap-2.5 px-4 py-2.5 text-sm text-rose-600 hover:bg-rose-50 transition-colors text-left cursor-pointer"
                  >
                    <LogOut size={14} />
                    Đăng xuất
                  </button>
                </div>
              </>
            )}
          </div>
        </header>

        <main className="flex-1 overflow-y-auto p-6 md:p-8 lg:p-12 animate-fade-in-up">
          <Outlet />
        </main>
      </div>
      <ChatWidget />
      <ChangePasswordModal
        isOpen={changePasswordOpen || (mustChangePassword && !firstLoginDismissed)}
        isFirstLogin={!changePasswordOpen && mustChangePassword}
        onClose={() => {
          setChangePasswordOpen(false);
          if (mustChangePassword) setFirstLoginDismissed(true);
        }}
      />
    </div>
  );
}

export default AppLayout;
