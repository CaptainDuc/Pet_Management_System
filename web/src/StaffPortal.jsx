import React, { useEffect, useState } from 'react';
import { LogOut } from 'lucide-react';
import { AuthProvider, useAuth } from './context/AuthContext';
import { getAssignedRoles, getLoginPath } from './utils/roles';
import CustomerPortal from './components/CustomerPortal';

const LoginPage = React.lazy(() => import('./pages/auth/LoginPage'));
const RegisterPage = React.lazy(() => import('./pages/auth/RegisterPage'));
const ForgotPasswordPage = React.lazy(() => import('./pages/auth/ForgotPasswordPage'));
const CustomerDashboard = React.lazy(() => import('./pages/dashboard/CustomerDashboard'));
const AdminDashboard = React.lazy(() => import('./pages/dashboard/AdminDashboard'));
const CareDashboard = React.lazy(() => import('./pages/dashboard/CareDashboard'));
const StaffDashboard = React.lazy(() => import('./pages/dashboard/StaffDashboard'));
const OwnerDashboard = React.lazy(() => import('./pages/dashboard/OwnerDashboard'));
const ProfileTab = React.lazy(() => import('./pages/dashboard/ProfileTab'));
const Shop = React.lazy(() => import('./components/shop/Shop'));
const WorkPortal = React.lazy(() => import('./components/WorkPortal'));

const AiOperations = React.lazy(() => import('./pages/dashboard/AiOperations'));

const ROLE_CONFIGS = {
  CUSTOMER: {
    name: 'Khách hàng',
    title: 'PetCare Customer Portal',
    subtitle: 'Chăm sóc & Lịch hẹn thú cưng',
    badgeVariant: 'info',
    accentToken: 'var(--color-brand-primary)',
    defaultTab: 'overview',
    tabs: [
      { id: 'overview', label: 'Tổng quan' },
      { id: 'pets', label: 'Thú cưng của tôi' },
      { id: 'bookings', label: 'Đặt lịch hẹn' },
      { id: 'shop', label: 'Cửa hàng' },
      { id: 'loyalty', label: 'Điểm thưởng & Hạng thẻ' },
      { id: 'ai-chat', label: 'Trợ lý chăm sóc thú cưng' },
      { id: 'profile', label: 'Hồ sơ cá nhân' }
    ]
  },
  VETERINARIAN: {
    name: 'Nhân viên chăm sóc',
    title: 'PetCare Studio',
    subtitle: 'Theo dõi lịch được giao và kết quả chăm sóc.',
    badgeVariant: 'success',
    accentToken: 'var(--color-brand-secondary)',
    defaultTab: 'schedule',
    tabs: [
      { id: 'schedule', label: 'Lịch được giao' },
      { id: 'history', label: 'Lịch sử khám' },
      { id: 'profile', label: 'Hồ sơ cá nhân' }
    ]
  },
  STAFF: {
    name: 'Lễ tân & Thu ngân',
    title: 'PetCare Reception Desk',
    subtitle: 'Tiếp đón, Check-in & Hóa đơn',
    badgeVariant: 'info',
    accentToken: 'var(--color-brand-accent)',
    defaultTab: 'reception',
    tabs: [
      { id: 'shop', label: 'Đơn hàng tại quầy' },
      { id: 'reception', label: 'Tiếp đón' },
      { id: 'assigned', label: 'Lịch được giao' },
      { id: 'bookings', label: 'Lịch hẹn' },
      { id: 'invoices', label: 'Hóa đơn' },
      { id: 'customers', label: 'Khách hàng' },
      { id: 'my-shifts', label: 'Ca của tôi' },
      { id: 'profile', label: 'Hồ sơ Nhân viên' }
    ]
  },
  OWNER: {
    name: 'Chủ studio',
    title: 'PetCare Executive Suite',
    subtitle: 'Doanh thu, Nhân sự & KPI',
    badgeVariant: 'primary',
    accentToken: 'var(--color-brand-primary)',
    defaultTab: 'analytics',
    tabs: [
      { id: 'shop', label: 'Cửa hàng & nhận hàng' },
      { id: 'analytics', label: 'Tổng quan kinh doanh' },
      { id: 'payment-reviews', label: 'Đối soát & hoàn tiền' },
      { id: 'promotions', label: 'Khuyến mãi' },
      { id: 'staff-mgmt', label: 'Nhân sự' },
      { id: 'services', label: 'Dịch vụ & bảng giá' },
      { id: 'ai-operations', label: 'Gợi ý & hệ thống' },
      { id: 'audit', label: 'Nhật ký giám sát' },
      { id: 'profile', label: 'Hồ sơ Chủ studio' }
    ]
  },
  ADMIN: {
    name: 'Quản trị viên',
    title: 'PetCare System Admin',
    subtitle: 'Người dùng, RBAC & Hệ thống',
    badgeVariant: 'warning',
    accentToken: 'var(--color-brand-warning)',
    defaultTab: 'users',
    tabs: [
      { id: 'users', label: 'Tài khoản' },
      { id: 'staff-mgmt', label: 'Nhân sự' },
      { id: 'services', label: 'Dịch vụ & bảng giá' },
      { id: 'promotions', label: 'Khuyến mãi' },
      { id: 'rbac', label: 'Vai trò & quyền' },
      { id: 'ai-operations', label: 'Gợi ý & hệ thống' },
      { id: 'audit', label: 'Nhật ký kiểm toán' },
      { id: 'profile', label: 'Hồ sơ Quản trị' }
    ]
  }
};

const dashboards = { ADMIN: AdminDashboard, OWNER: OwnerDashboard, STAFF: StaffDashboard, VETERINARIAN: CareDashboard, CUSTOMER: CustomerDashboard };

function AppContent({ initialScreen = 'login' }) {
  const { user, token, isAuthenticated, isInitializing, logout } = useAuth();
  const userRoles = getAssignedRoles(user);
  const roleKey = userRoles.join(',');
  const [screen, setScreen] = useState(initialScreen);
  const [shopFilter, setShopFilter] = useState(null);
  const [activeRole, setActiveRole] = useState(userRoles[0]);
  const [customerData, setCustomerData] = useState(null);
  const [customerTarget, setCustomerTarget] = useState(null);
  useEffect(() => { setCustomerData(null); setCustomerTarget(null); }, [user?.id]);
  const [activeTab, setActiveTab] = useState(ROLE_CONFIGS[userRoles[0]].defaultTab);
  const role = userRoles.includes(activeRole) ? activeRole : userRoles[0];
  const config = ROLE_CONFIGS[role];
  useEffect(() => { if (activeTab !== 'shop') setShopFilter(null); }, [activeTab]);

  function navigate(target) {
    const next = new URLSearchParams(window.location.search).get('next');
    const suffix = next && (next === '/dashboard' || next.startsWith('/dashboard?')) && target !== 'dashboard' ? '?next=' + encodeURIComponent(next) : '';
    setScreen(target);
    window.history.replaceState(null, '', target === 'dashboard' ? '/dashboard' : `/${target}${suffix}`);
  }

  useEffect(() => {
    if (isInitializing) return;
    if (isAuthenticated && user) {
      const params = new URLSearchParams(window.location.search);
      const next = params.get('next');
      if (role === 'CUSTOMER' && (next === '/dashboard' || next?.startsWith('/dashboard?'))) {
        window.location.replace(next);
        return;
      }
      if (getLoginPath(user) === '/' && ['/login', '/register'].includes(window.location.pathname)) {
        window.location.replace('/');
        return;
      }
      setScreen('dashboard');
      if (window.location.pathname !== '/dashboard') window.history.replaceState(null, '', '/dashboard');
      setActiveRole(userRoles[0]);
      const tab = params.get('tab') || (next === 'ai-chat' ? 'ai-chat' : null);
      const initialRole = userRoles[0];
      const canOpen = initialRole === 'CUSTOMER'
        ? ['bookings', 'services', 'pets', 'ai-chat', 'shop'].includes(tab)
        : (initialRole === 'VETERINARIAN' && tab === 'history')
          || (tab === 'ai-operations' && ROLE_CONFIGS[initialRole].tabs.some(t => t.id === tab));
      setActiveTab(canOpen ? tab : ROLE_CONFIGS[initialRole].defaultTab);
      const appointmentId = params.get('appointmentId');
      if (role === 'CUSTOMER' && appointmentId) {
        setCustomerTarget({ tab: 'bookings', bookingId: appointmentId }); setActiveTab('bookings');
      }
    } else if (window.location.pathname === '/dashboard') {
      if (window.location.search) {
        window.location.replace('/login?next=' + encodeURIComponent('/dashboard' + window.location.search));
        return;
      }
      navigate('login');
    }
  }, [isAuthenticated, user?.id, isInitializing, roleKey]);

  const loading = <div className="pc-light min-h-screen flex items-center justify-center" role="status">Đang khôi phục phiên đăng nhập...</div>;
  if (isInitializing) return loading;
  if (!isAuthenticated) {
    if (screen === 'register') return <RegisterPage onNavigate={navigate} />;
    if (screen === 'forgot-password') return <ForgotPasswordPage onNavigate={navigate} />;
    return <LoginPage onNavigate={navigate} />;
  }
  if (screen !== 'dashboard') return loading;

  const Dashboard = role === 'ADMIN' && ['services', 'staff-mgmt'].includes(activeTab) ? OwnerDashboard : dashboards[role];
  const panel = activeTab === 'ai-operations' && ['ADMIN', 'OWNER'].includes(role)
    ? <AiOperations key={user.id} token={token} /> : activeTab === 'shop'  && ['STAFF','OWNER'].includes(role)
    ? <Shop key={role} token={token} staff owner={role==='OWNER'} bookingFilter={shopFilter} /> : activeTab === 'profile' ? <ProfileTab user={user} token={token} /> : <Dashboard onShop={id => { setShopFilter(id); setActiveTab('shop'); }} user={user} token={token} activeTab={activeTab} setActiveTab={setActiveTab} onDataChange={role === 'CUSTOMER' ? setCustomerData : undefined} target={customerTarget} />;
  const content = <React.Suspense fallback={<p role="status" className="p-4">Đang tải nội dung…</p>}>
    {panel}
  </React.Suspense>;
  if (role === 'CUSTOMER' && userRoles.length === 1) return <CustomerPortal user={user} token={token} activeTab={activeTab} setActiveTab={setActiveTab} data={customerData} onSearchSelect={target => { setCustomerTarget(target); setActiveTab(target.tab); }} onLogout={async () => { await logout(); window.location.replace('/'); }}>
    {activeTab === 'profile' ? <><div className="pc-heading"><div><h1>Hồ sơ cá nhân</h1><p>Thông tin của bạn, luôn được cập nhật.</p></div></div>{content}</> : content}
  </CustomerPortal>;

  return <WorkPortal user={user} token={token} role={role} config={config} activeTab={activeTab}
    roleOptions={userRoles.map(id => ({ id, label: ROLE_CONFIGS[id].name }))}
    onTabChange={setActiveTab}
    onRoleChange={nextRole => { if (userRoles.includes(nextRole)) { setActiveRole(nextRole); setActiveTab(ROLE_CONFIGS[nextRole].defaultTab); } }}
    onLogout={async () => { await logout(); window.location.replace('/login'); }}>
    {content}
  </WorkPortal>;
}

export default function StaffPortal({ initialScreen = 'login' }) {
  return <AuthProvider><AppContent initialScreen={initialScreen} /></AuthProvider>;
}
