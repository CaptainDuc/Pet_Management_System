import React, { useEffect, useRef, useState } from 'react';
import { PawPrint, LayoutGrid, CalendarDays, Gift, MessageCircle, UserRound, Home, LogOut, ArrowUpRight, HeartPulse, Receipt, Menu, Search, X, Scissors, ShoppingBag } from 'lucide-react';
import { studioPhoneUrl } from '../utils/studioContact';
import NotificationBell from './NotificationBell';
import { Avatar, Modal } from '../design-system/components';
import '../customer.css';
import '../customer-workspace.css';

const tabs = [
  ['overview', 'Tổng quan', LayoutGrid], ['pets', 'Thú cưng của tôi', PawPrint],
  ['bookings', 'Lịch hẹn', CalendarDays], ['services', 'Dịch vụ chăm sóc', Scissors],
  ['shop', 'Cửa hàng', ShoppingBag], ['invoices', 'Hóa đơn', Receipt], ['loyalty', 'Điểm thưởng', Gift],
  ['promotions', 'Ưu đãi của tôi', Gift], ['health', 'Lịch sử chăm sóc', HeartPulse],
  ['ai-chat', 'Trợ lý PetCare', MessageCircle], ['profile', 'Hồ sơ cá nhân', UserRound],
];
const searchText = value => String(value || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D').toLowerCase();

export function CustomerBrand({ href = '/' }) {
  return <a href={href} className="pc-brand" aria-label={href === '/' ? 'PetCare Studio — Trang chủ' : 'PetCare Studio — Bảng điều khiển'}><span><PawPrint size={25} /></span><div><strong>PETCARE STUDIO</strong><small>Trao gửi yêu thương</small></div></a>;
}

export default function CustomerPortal({ user, token, activeTab, setActiveTab, onLogout, data, onSearchSelect, children }) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [searchOpen, setSearchOpen] = useState(false);
  const searchRef = useRef(null);
  useEffect(() => {
    function outside(event) { if (!searchRef.current?.contains(event.target)) setSearchOpen(false); }
    document.addEventListener('pointerdown', outside);
    return () => document.removeEventListener('pointerdown', outside);
  }, []);
  const navigate = id => { setActiveTab(id); setMenuOpen(false); setSearchOpen(false); };
  const pets = data?.pets || [];
  const term = searchText(query.trim());
  const results = term ? [
    ...pets.filter(pet => searchText(`${pet.name} ${pet.species} ${pet.breedName || ''}`).includes(term)).map(pet => ({ key: pet.id, tab: 'health', petId: pet.id, label: pet.name, detail: 'Lịch sử chăm sóc', Icon: PawPrint })),
    ...(data?.bookings || []).filter(booking => searchText(`${booking.id} ${pets.find(pet => pet.id === booking.petId)?.name || booking.petName || ''} ${booking.items?.map(item => `${item.serviceName} ${item.staffName || ''}`).join(' ')}`).includes(term)).map(booking => ({ key: booking.id, tab: 'bookings', bookingId: booking.id, label: booking.items?.map(item => item.serviceName).join(', ') || 'Lịch hẹn', detail: pets.find(pet => pet.id === booking.petId)?.name || booking.petName || 'Chi tiết lịch hẹn', Icon: CalendarDays })),
  ].slice(0, 6) : [];
  const nav = <nav className="pc-nav" aria-label="Menu chính">{tabs.map(([id, label, Icon]) => <button key={id} type="button" aria-current={activeTab === id ? 'page' : undefined} onClick={() => navigate(id)}><Icon size={18} /><span>{label}</span>{id === 'pets' && data && <small className="pc-nav-count">{pets.length}</small>}</button>)}</nav>;
  const userCard = <div className="pc-user-card"><button type="button" className="pc-user" onClick={() => navigate('profile')}><Avatar className="pc-avatar" src={user?.avatarUrl} name={user?.fullName} /><span><strong>{user?.fullName || 'Khách hàng'}</strong><small>Khách hàng PetCare Studio</small></span></button><button type="button" className="pc-icon-button" onClick={onLogout} aria-label="Đăng xuất"><LogOut size={18} /></button></div>;
  return <div className="pc-light pc-app pc-workspace-app">
    <a className="pc-skip" href="#customer-main">Đến nội dung chính</a>
    <aside className="pc-sidebar" aria-label="Điều hướng khách hàng">
      <CustomerBrand />{nav}
      <div className="pc-sidebar-bottom"><button type="button" className="pc-text-button" onClick={() => navigate('services')}>Khám phá dịch vụ<ArrowUpRight size={15} /></button>{userCard}</div>
    </aside>
    <div className="pc-workarea">
      <header className="pc-topbar">
        <button type="button" className="pc-icon-button pc-menu-toggle" aria-label="Mở menu điều hướng" aria-expanded={menuOpen} onClick={() => setMenuOpen(true)}><Menu size={21} /></button>
        <div className="pc-search" ref={searchRef} onKeyDown={event => { if (event.key === 'Escape') setSearchOpen(false); }}>
          <Search size={18} aria-hidden="true" /><input type="search" value={query} aria-label="Tìm thú cưng hoặc lịch hẹn" aria-controls={searchOpen && term ? 'customer-search-results' : undefined} placeholder="Tìm thú cưng, lịch hẹn..." onChange={event => { setQuery(event.target.value); setSearchOpen(true); }} onFocus={() => setSearchOpen(true)} />
          {query && <button type="button" className="pc-icon-button" aria-label="Xóa tìm kiếm" onClick={() => { setQuery(''); searchRef.current?.querySelector('input')?.focus(); }}><X size={16} /></button>}
          {searchOpen && term && <div className="pc-search-results" id="customer-search-results" aria-label="Kết quả tìm kiếm"><p role="status">{!data ? 'Đang tải hồ sơ...' : results.length ? `${results.length} kết quả phù hợp` : 'Không tìm thấy kết quả. Thử tên bé hoặc dịch vụ khác nhé.'}</p>{results.map(({ Icon, ...result }) => <button type="button" key={`${result.tab}-${result.key}`} onClick={() => { onSearchSelect(result); setSearchOpen(false); setQuery(''); }}><Icon size={18} /><span><strong>{result.label}</strong><small>{result.detail}</small></span><ArrowUpRight size={15} /></button>)}</div>}
        </div>
        <div className="pc-topbar-right"><a className="pc-home-link" href="/"><Home size={17} /><span>Về trang chủ</span></a><NotificationBell key={user.id} token={token} onOpenAppointment={bookingId => onSearchSelect({ tab: 'bookings', bookingId })} /><Avatar className="pc-avatar" src={user?.avatarUrl} name={user?.fullName} aria-label="Mở hồ sơ cá nhân" onClick={() => navigate('profile')} /></div>
      </header>
      <main id="customer-main" tabIndex={-1} className="pc-main"><div className="pc-content">{children}</div></main>
      <footer className="pc-workspace-footer"><span>© {new Date().getFullYear()} PetCare Studio. Trao gửi yêu thương.</span><div><a href="/">Trang chủ</a><a href={studioPhoneUrl}>Liên hệ hỗ trợ</a></div></footer>
    </div>
    <nav className="pc-mobile-nav" aria-label="Điều hướng trên điện thoại">{tabs.filter(([id]) => ['overview', 'pets', 'bookings', 'services', 'shop', 'profile'].includes(id)).map(([id, label, Icon]) => <button key={id} type="button" aria-current={activeTab === id ? 'page' : undefined} onClick={() => navigate(id)}><Icon size={20} />{id === 'pets' ? 'Thú cưng' : id === 'profile' ? 'Hồ sơ' : id === 'services' ? 'Dịch vụ' : label}</button>)}</nav>
    <Modal isOpen={menuOpen} onClose={() => setMenuOpen(false)} title="PetCare Studio" className="pc-light pc-workspace-dialog pc-menu-dialog">{nav}{userCard}</Modal>
  </div>;
}
