import React, { useState } from 'react';
import { CalendarDays, Activity, BarChart2, ClipboardList, FileClock, FileText, Gift, History, LayoutDashboard, LogOut, Menu, MessageCircle, PawPrint, Scissors, ShieldCheck, UserRound, Users, ShoppingBag, X } from 'lucide-react';
import { CustomerBrand } from './CustomerPortal';
import NotificationBell from './NotificationBell';
import { Avatar, Modal } from '../design-system/components';
import '../workspace.css';

const icons = { shop: ShoppingBag, overview: LayoutDashboard, pets: PawPrint, bookings: CalendarDays, loyalty: Gift, 'ai-chat': MessageCircle, profile: UserRound, users: Users, roles: ShieldCheck, rbac: ShieldCheck, audit: FileClock, promotions: Gift, analytics: BarChart2, 'staff-mgmt': Users, services: Scissors, reception: ClipboardList, assigned: CalendarDays, invoices: FileText, 'payment-reviews': FileText, customers: Users, schedule: CalendarDays, history: History, 'ai-operations': Activity };

export default function WorkPortal({ user, token, role, config, roleOptions, activeTab, onTabChange, onRoleChange, onLogout, children }) {
  const [menuOpen, setMenuOpen] = useState(false);
  const current = config.tabs.find(tab => tab.id === activeTab);
  return <div className="pc-light pc-app pc-work pc-workspace-app pc-work-reference">
    <header className="pc-topbar">
      <div className="pc-work-brand"><button className="pc-work-menu pc-icon-button" type="button" aria-label="Mở menu làm việc" aria-expanded={menuOpen} onClick={() => setMenuOpen(true)}><Menu /></button><span className="pc-work-header-label">{config.name}</span></div>
      <div className="pc-topbar-right"><span className="pc-work-role">{config.name}</span><NotificationBell key={user.id} token={token} /><Avatar className="pc-avatar" src={user?.avatarUrl} name={user?.fullName} aria-label="Mở hồ sơ cá nhân" onClick={() => onTabChange('profile')} /></div>
    </header>
    <div className="pc-frame">
      <aside id="work-navigation" className="pc-sidebar pc-work-sidebar" aria-label="Điều hướng làm việc">
        <CustomerBrand href="/dashboard" />
        {roleOptions.length > 1 && <label className="pc-field pc-work-role-select">Vai trò làm việc<select value={role} onChange={event => { onRoleChange(event.target.value); setMenuOpen(false); }}>{roleOptions.map(option => <option key={option.id} value={option.id}>{option.label}</option>)}</select></label>}
        <nav className="pc-nav">{config.tabs.map(tab => { const Icon = icons[tab.id] || LayoutDashboard; return <button key={tab.id} type="button" aria-current={activeTab === tab.id ? 'page' : undefined} onClick={() => { onTabChange(tab.id); setMenuOpen(false); }}><Icon size={19} />{tab.label}</button>; })}</nav>
        <div className="pc-sidebar-bottom"><div className="pc-user"><Avatar className="pc-avatar" src={user?.avatarUrl} name={user?.fullName} /><div><strong>{user?.fullName}</strong><small>{user?.email}</small></div></div><button className="pc-text-button" onClick={onLogout}><LogOut size={16} />Đăng xuất</button></div>
      </aside>
      <main className="pc-main"><div className="pc-content"><div className="pc-heading pc-work-heading"><div><h1>{current?.label || 'Bảng điều khiển'}</h1><p>{activeTab === 'ai-operations' ? 'Theo dõi gợi ý dịch vụ và hoạt động của máy chủ.' : activeTab === 'shop' ? (role === 'OWNER' ? 'Quản lý sản phẩm và đơn nhận tại phòng khám.' : 'Kiểm tra sản phẩm và đối chiếu mã nhận của khách.') : config.subtitle}</p></div><span className="pc-work-session"><span />Đang làm việc</span></div><div className="pc-work-content">{children}</div></div></main>
    </div>
    <Modal isOpen={menuOpen} onClose={() => setMenuOpen(false)} title={config.name} className="pc-light pc-workspace-dialog pc-menu-dialog">
      {roleOptions.length > 1 && <label className="pc-field">Vai trò làm việc<select value={role} onChange={event => { onRoleChange(event.target.value); setMenuOpen(false); }}>{roleOptions.map(option => <option key={option.id} value={option.id}>{option.label}</option>)}</select></label>}
      <nav className="pc-nav">{config.tabs.map(tab => { const Icon = icons[tab.id] || LayoutDashboard; return <button key={tab.id} type="button" aria-current={activeTab === tab.id ? 'page' : undefined} onClick={() => { onTabChange(tab.id); setMenuOpen(false); }}><Icon size={18} />{tab.label}</button>; })}</nav>
      <button type="button" className="pc-text-button" onClick={onLogout}><LogOut size={16} />Đăng xuất</button>
    </Modal>
  </div>;
}
