import React, { useEffect, useState } from 'react';
import { studioPhone, studioPhoneUrl } from './utils/studioContact';
import { clinicApi } from './api/clinic';
import { componentLabel, groupServices } from './components/bookingSelection';
import { formatMoney } from './utils/money';
import { AuthProvider, useAuth } from './context/AuthContext';
import { getLoginPath } from './utils/roles';
import {
  ArrowRight,
  CalendarCheck,
  ChevronRight,
  Clock,
  Facebook,
  Instagram,
  Mail,
  MapPin,
  Menu,
  PawPrint,
  Phone,
  Sparkles,
  Star,
  Users,
  X,
} from 'lucide-react';


const AdminConsole = React.lazy(() => import('./AdminConsole'));
const StaffPortal = React.lazy(() => import('./StaffPortal'));

const ADDRESS = '73 Đường Số 49, P. Tân Thuận, TP.HCM';

const navLinks = [
  { label: 'Dịch vụ cơ bản', href: '#bang-gia' },
  { label: 'Combo', href: '#combo' },
  { label: 'Đánh giá', href: '#danh-gia' },
];

const bookingHref = id => '/dashboard?tab=bookings&book=1' + (id ? '&serviceId=' + encodeURIComponent(id) : '');

export function LandingPage() {
  const [catalog, setCatalog] = useState(null);
  const [hours, setHours] = useState('');
  const [feed, setFeed] = useState(null);
  const [catalogError, setCatalogError] = useState(false);
  const [reviewError, setReviewError] = useState(false);
  useEffect(() => {
    if (catalog || catalogError) {
      document.getElementById(window.location.hash.slice(1))?.scrollIntoView();
    }
  }, [catalog, catalogError]);
  useEffect(() => {
    let active = true;
    clinicApi.serviceHours().then(value => {
      if (active) setHours(value + ' hằng ngày');
    }).catch(() => { if (active) setHours('Vui lòng liên hệ studio để xác nhận giờ chăm sóc.'); });
    Promise.all([clinicApi.listAllServices(), clinicApi.serviceCategories()]).then(([services, categories]) => {
      if (active) setCatalog(groupServices(services, categories));
    }).catch(() => { if (active) setCatalogError(true); });
    clinicApi.publicReviews().then(data => {
      if (active) setFeed(data);
    }).catch(() => { if (active) setReviewError(true); });
    return () => { active = false; };
  }, []);
  const [menuOpen, setMenuOpen] = useState(false);
  const { user, isAuthenticated } = useAuth();

  return (
    <div className="min-h-screen bg-white font-sans text-slate-700">
      <div className="hidden bg-brand-navy text-white/80 md:block">
        <div className="mx-auto flex max-w-7xl items-center justify-between px-4 py-2.5 text-xs">
          <div className="flex items-center gap-6">
            <a href={studioPhoneUrl} className="flex items-center gap-2 transition hover:text-brand-peach">
              <Phone className="h-3.5 w-3.5" />
              {studioPhone}
            </a>
            <span className="flex items-center gap-2">
              <MapPin className="h-3.5 w-3.5" />
              {ADDRESS}
            </span>
          </div>
          <div className="flex items-center gap-5">
            <span className="flex items-center gap-2 text-white/60">
              <Clock className="h-3.5 w-3.5" />
              {hours}
            </span>
            <a href={isAuthenticated ? '/dashboard' : '/login'} className="flex items-center gap-1.5 rounded-full border border-white/15 px-3 py-1 font-semibold text-white/80 transition hover:border-brand-peach hover:text-brand-peach">
              <Users className="h-3.5 w-3.5" />
              {isAuthenticated ? user?.fullName || 'Tài khoản của tôi' : 'Đăng nhập'}
            </a>
            <a href="https://facebook.com/petservicehcm/" aria-label="Facebook" className="transition hover:text-brand-peach">
              <Facebook className="h-4 w-4" />
            </a>
            <a href="https://www.instagram.com/hi.pet.service/" aria-label="Instagram" className="transition hover:text-brand-peach">
              <Instagram className="h-4 w-4" />
            </a>
          </div>
        </div>
      </div>

      <header className="sticky top-0 z-50 border-b border-slate-100 bg-white/90 backdrop-blur-xl">
        <div className="mx-auto flex h-20 max-w-7xl items-center justify-between px-4">
          <a href="#trang-chu" className="flex items-center gap-3">
            <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-brand-navy to-brand-blue text-white shadow-lg shadow-brand-blue/20">
              <PawPrint className="h-6 w-6" />
            </span>
            <span className="leading-none">
              <span className="block font-display text-xl font-extrabold tracking-tight text-brand-navy">PETCARE STUDIO</span>
              <span className="mt-1 block text-[10px] font-semibold uppercase tracking-[0.28em] text-brand-blue">
                Dịch vụ thú cưng
              </span>
            </span>
          </a>

          <nav className="hidden items-center gap-8 lg:flex">
            {navLinks.map((link) => (
              <a
                key={link.href}
                href={link.href}
                className="text-sm font-semibold text-slate-600 transition hover:text-brand-blue"
              >
                {link.label}
              </a>
            ))}
          </nav>

          <div className="flex items-center gap-3">
            <a
              href={isAuthenticated ? '/dashboard?tab=ai-chat' : '/login?next=ai-chat'}
              aria-label="Mở trợ lý PetCare"
              className="hidden items-center gap-2 rounded-full border border-brand-blue/20 bg-white px-4 py-2.5 text-sm font-bold text-brand-blue shadow-sm transition hover:-translate-y-0.5 hover:border-brand-blue hover:bg-sky-50 sm:inline-flex"
            >
              <Sparkles className="h-4 w-4" />
              Hỏi PetCare
            </a>
            <a
              href={bookingHref()}
              className="hidden items-center gap-2 rounded-full bg-brand-navy px-5 py-2.5 text-sm font-bold text-white shadow-lg shadow-brand-navy/20 transition hover:-translate-y-0.5 hover:bg-brand-blue sm:inline-flex"
            >
              <CalendarCheck className="h-4 w-4" />
              Đặt lịch
            </a>
            <button
              type="button"
              onClick={() => setMenuOpen((open) => !open)}
              aria-label="Mở menu"
              aria-expanded={menuOpen}
              className="inline-flex h-11 w-11 items-center justify-center rounded-full border border-slate-200 text-brand-navy lg:hidden"
            >
              {menuOpen ? <X className="h-5 w-5" /> : <Menu className="h-5 w-5" />}
            </button>
          </div>
        </div>

        {menuOpen && (
          <div className="border-t border-slate-100 bg-white px-4 py-4 lg:hidden">
            <div className="mx-auto flex max-w-7xl flex-col gap-1">
              {navLinks.map((link) => (
                <a
                  key={link.href}
                  href={link.href}
                  onClick={() => setMenuOpen(false)}
                  className="flex items-center justify-between rounded-xl px-4 py-3 text-sm font-semibold text-slate-600 transition hover:bg-slate-50 hover:text-brand-blue"
                >
                  {link.label}
                  <ChevronRight className="h-4 w-4" />
                </a>
              ))}
              <a
                href={studioPhoneUrl}
                className="mt-2 flex items-center justify-center gap-2 rounded-xl bg-brand-navy px-4 py-3 text-sm font-bold text-white"
              >
                <Phone className="h-4 w-4" />
                Gọi {studioPhone}
              </a>
              <a
                href={isAuthenticated ? '/dashboard' : '/login'}
                className="flex items-center justify-center gap-2 rounded-xl border border-slate-200 px-4 py-3 text-sm font-bold text-brand-navy"
              >
                <Users className="h-4 w-4" />
                {isAuthenticated ? 'Bảng điều khiển' : 'Đăng nhập'}
              </a>
              <a
                href={isAuthenticated ? '/dashboard?tab=ai-chat' : '/login?next=ai-chat'}
                className="flex items-center justify-center gap-2 rounded-xl border border-brand-blue/20 bg-sky-50 px-4 py-3 text-sm font-bold text-brand-blue"
              >
                <Sparkles className="h-4 w-4" />
                Hỏi về chăm sóc & đặt lịch
              </a>
            </div>
          </div>
        )}
      </header>

      <main>
        <section id="trang-chu" className="relative scroll-mt-24 overflow-hidden bg-gradient-to-br from-sky-50 via-white to-orange-50">
          <div className="pointer-events-none absolute -left-24 top-24 h-72 w-72 rounded-full bg-brand-blue/10 blur-3xl" />
          <div className="pointer-events-none absolute -right-20 bottom-10 h-80 w-80 rounded-full bg-brand-peach/20 blur-3xl" />

          <div className="mx-auto grid max-w-7xl items-center gap-12 px-4 pb-16 pt-12 sm:pt-16 lg:grid-cols-2 lg:gap-8 lg:pb-24">
            <div className="relative z-10">
              <h1 className="mt-6 font-display text-5xl font-extrabold leading-[1.05] tracking-tight text-brand-navy sm:text-6xl lg:text-7xl">
                DỊCH VỤ
                <span className="mt-1 block bg-gradient-to-r from-brand-blue to-brand-navy bg-clip-text text-transparent">
                  THÚ CƯNG
                </span>
              </h1>

              <p className="mt-4 font-script text-3xl font-bold text-brand-blue sm:text-4xl">
                Trao gửi yêu thương
              </p>

              <p className="mt-5 max-w-xl text-base leading-7 text-slate-500 sm:text-lg">
                Xem giá, chọn dịch vụ chăm sóc cho bé và đặt khung giờ phù hợp tại studio.
              </p>

              <div className="mt-8 flex flex-col gap-3 sm:flex-row">
                <a
                  href="#dich-vu"
                  className="inline-flex items-center justify-center gap-2 rounded-full bg-brand-navy px-7 py-3.5 text-sm font-bold text-white shadow-xl shadow-brand-navy/20 transition hover:-translate-y-0.5 hover:bg-brand-blue"
                >
                  Xem dịch vụ
                  <ArrowRight className="h-4 w-4" />
                </a>
                <a
                  href={studioPhoneUrl}
                  className="inline-flex items-center justify-center gap-2 rounded-full border-2 border-brand-navy/10 bg-white px-7 py-3.5 text-sm font-bold text-brand-navy shadow-sm transition hover:border-brand-blue hover:text-brand-blue"
                >
                  <Phone className="h-4 w-4" />
                  {studioPhone}
                </a>
              </div>

            </div>

            <div className="relative mx-auto w-full max-w-xl lg:max-w-none">
              <div className="absolute inset-x-8 bottom-4 top-10 rounded-[3rem] bg-gradient-to-br from-brand-blue/25 via-sky-100 to-brand-peach/40" />
              <img
                src="/images/hero.webp"
                alt="Chú chó Beagle được chăm sóc tại PetCare Studio"
                className="relative z-10 mx-auto w-full max-w-lg drop-shadow-2xl"
              />

            </div>
          </div>
        </section>

        <section id="dich-vu" className="scroll-mt-24 bg-slate-50 py-16">
          <div className="mx-auto max-w-7xl px-4">
            <h2 className="font-display text-4xl font-extrabold text-brand-navy">Dịch vụ và bảng giá</h2>
            {catalog === null && <p role="status" className="mt-4">{catalogError ? 'Chưa tải được bảng giá. Vui lòng tải lại trang.' : 'Đang tải bảng giá…'}</p>}
            {(catalog ?? groupServices([])).map(group => (
              <section key={group.id} id={group.id} aria-labelledby={group.id + '-title'} className="mt-10 scroll-mt-24">
                <h3 id={group.id + '-title'} className="font-display text-2xl font-bold text-brand-navy">{group.title}</h3>
                {catalog && !group.items.length && <p className="mt-3">Chưa có dịch vụ trong mục này.</p>}
                <div className="mt-4 grid gap-x-8 md:grid-cols-2">
                  {group.items.map(item => (
                    <article key={item.id} className="flex items-start justify-between gap-4 border-t border-slate-200 py-5">
                      <div className="min-w-0">
                        <h4 className="font-bold text-brand-navy">{item.name}</h4>
                        <p className="mt-1 text-sm text-slate-600">{item.durationMinutes} phút · {formatMoney(item.basePrice)}</p>
                        {item.description && <p className="mt-2 text-sm leading-6 text-slate-600">{item.description}</p>}
                        {item.includedServiceIds?.length > 0 && <p className="mt-2 text-sm leading-6 text-slate-600">{componentLabel(item, catalog[0].items)}</p>}
                      </div>
                      <a href={bookingHref(item.id)} aria-label={'Đặt lịch ' + item.name} className="shrink-0 rounded-full border border-slate-300 px-4 py-2 text-sm font-bold text-brand-navy hover:border-brand-blue">Đặt lịch</a>
                    </article>
                  ))}
                </div>
              </section>
            ))}
          </div>
        </section>

        <section id="danh-gia" className="mx-auto max-w-7xl scroll-mt-24 px-4 py-16">
          <h2 className="font-display text-3xl font-extrabold text-brand-navy">Đánh giá của khách hàng</h2>
          {feed?.summary.count > 0 ? <>
            <p className="mt-3 flex items-center gap-2 font-semibold text-brand-navy">
              <Star aria-hidden="true" size={18} />{feed.summary.average.toLocaleString('vi-VN')}/5 · {feed.summary.count} đánh giá
            </p>
            <div className="mt-5 grid gap-5 sm:grid-cols-3">
              {feed.recent.map((review, index) => <figure key={index} className="border-t border-slate-200 py-4">
                <figcaption className="font-bold text-brand-navy">{review.rating}/5 sao</figcaption>
                {review.comment && <blockquote className="mt-2 break-words text-slate-600">{review.comment}</blockquote>}
              </figure>)}
            </div>
          </> : <p role="status" className="mt-3 text-slate-600">{reviewError ? 'Chưa tải được đánh giá. Vui lòng tải lại trang.' : feed ? 'Chưa có đánh giá công khai.' : 'Đang tải đánh giá…'}</p>}
        </section>

        <section id="dat-lich" className="scroll-mt-24 bg-gradient-to-br from-brand-navy via-[#1f2760] to-brand-navy py-20 sm:py-24">
          <div className="mx-auto grid max-w-7xl items-center gap-12 px-4 lg:grid-cols-2">
            <div className="text-white">
              <span className="text-xs font-bold uppercase tracking-[0.3em] text-brand-peach">Liên hệ & đặt lịch</span>
              <h2 className="mt-3 font-display text-4xl font-extrabold tracking-tight sm:text-5xl">
                Sẵn sàng chăm sóc
                <span className="block text-brand-blue">bé yêu của bạn</span>
              </h2>
              <p className="mt-5 max-w-lg text-base leading-7 text-white/70">
                Liên hệ ngay để được tư vấn và báo giá các dịch vụ phù hợp. Để đặt lịch trực tuyến, quý khách vui lòng
                đăng nhập tài khoản khách hàng.
              </p>

              <div className="mt-8 space-y-4">
                <p id="gio-cham-soc" className="scroll-mt-24 flex items-center gap-3 font-semibold">
                  <Clock aria-hidden="true" className="h-5 w-5" /> Giờ chăm sóc: {hours || 'Đang tải…'}
                </p>
                <a href={studioPhoneUrl} className="flex items-center gap-4 rounded-2xl border border-white/10 bg-white/5 p-4 transition hover:bg-white/10">
                  <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-brand-blue/20 text-brand-blue">
                    <Phone className="h-5 w-5" />
                  </span>
                  <div>
                    <p className="text-xs font-semibold uppercase tracking-wider text-white/50">Hotline 24/7</p>
                    <p className="font-display text-lg font-bold">{studioPhone}</p>
                  </div>
                </a>
                <div className="flex items-center gap-4 rounded-2xl border border-white/10 bg-white/5 p-4">
                  <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-brand-peach/20 text-brand-peach">
                    <MapPin className="h-5 w-5" />
                  </span>
                  <div>
                    <p className="text-xs font-semibold uppercase tracking-wider text-white/50">Địa chỉ</p>
                    <p className="text-sm font-bold">{ADDRESS}</p>
                  </div>
                </div>
                <a href="mailto:hi.petservicehcm@gmail.com" className="flex items-center gap-4 rounded-2xl border border-white/10 bg-white/5 p-4 transition hover:bg-white/10">
                  <span className="flex h-11 w-11 items-center justify-center rounded-xl bg-emerald-400/20 text-emerald-300">
                    <Mail className="h-5 w-5" />
                  </span>
                  <div>
                    <p className="text-xs font-semibold uppercase tracking-wider text-white/50">Email</p>
                    <p className="text-sm font-bold">hi.petservicehcm@gmail.com</p>
                  </div>
                </a>
              </div>
            </div>

            <div className="flex min-h-[380px] flex-col items-center justify-center rounded-3xl bg-white p-8 text-center shadow-2xl">
              <span className="flex h-16 w-16 items-center justify-center rounded-full bg-brand-soft text-brand-blue">
                <Users className="h-8 w-8" />
              </span>
              <h3 className="mt-5 font-display text-2xl font-bold text-brand-navy">{isAuthenticated ? 'Chọn một buổi hẹn cho bé' : 'Đăng nhập để đặt lịch'}</h3>
              <p className="mt-3 max-w-sm text-sm leading-6 text-slate-500">
                Quý khách cần đăng nhập tài khoản khách hàng để đặt lịch, theo dõi lịch hẹn và quản lý thú cưng của mình.
              </p>
              <a
                href={bookingHref()}
                className="mt-6 inline-flex items-center justify-center gap-2 rounded-full bg-brand-navy px-7 py-3.5 text-sm font-bold text-white shadow-lg shadow-brand-navy/20 transition hover:-translate-y-0.5 hover:bg-brand-blue"
              >
                <CalendarCheck className="h-4 w-4" />
                {isAuthenticated ? 'Đặt lịch trực tuyến' : 'Đăng nhập để đặt lịch'}
              </a>
              <a
                href={studioPhoneUrl}
                className="mt-4 inline-flex items-center gap-2 text-xs font-semibold text-slate-400 transition hover:text-brand-blue"
              >
                <Phone className="h-3.5 w-3.5" />
                Hoặc gọi {studioPhone} để được tư vấn
              </a>
            </div>
          </div>
        </section>
      </main>

      <footer className="bg-[#171d3f] text-white/70">
        <div className="mx-auto max-w-7xl px-4 py-14">
          <div className="grid gap-10 md:grid-cols-2 lg:grid-cols-4">
            <div>
              <a href="#trang-chu" className="flex items-center gap-3">
                <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-brand-blue to-brand-navy text-white">
                  <PawPrint className="h-6 w-6" />
                </span>
                <span>
                  <span className="block font-display text-lg font-extrabold text-white">PETCARE STUDIO</span>
                  <span className="block text-[10px] font-semibold uppercase tracking-[0.28em] text-brand-blue">
                    Dịch vụ thú cưng
                  </span>
                </span>
              </a>
              <p className="mt-4 text-sm leading-6">
                PetCare Studio ra đời với mong muốn mang đến sự chuyên nghiệp, uy tín và trải nghiệm tốt nhất cho thú cưng
                của bạn.
              </p>
              <div className="mt-5 flex items-center gap-3">
                <a href="https://facebook.com/petservicehcm/" aria-label="Facebook" className="flex h-9 w-9 items-center justify-center rounded-full bg-white/10 transition hover:bg-brand-blue hover:text-white">
                  <Facebook className="h-4 w-4" />
                </a>
                <a href="https://www.instagram.com/hi.pet.service/" aria-label="Instagram" className="flex h-9 w-9 items-center justify-center rounded-full bg-white/10 transition hover:bg-brand-blue hover:text-white">
                  <Instagram className="h-4 w-4" />
                </a>
                <a href={studioPhoneUrl} aria-label="Gọi điện" className="flex h-9 w-9 items-center justify-center rounded-full bg-white/10 transition hover:bg-brand-blue hover:text-white">
                  <Phone className="h-4 w-4" />
                </a>
              </div>
            </div>

            <div>
              <h3 className="font-display text-sm font-bold uppercase tracking-wider text-white">Dịch vụ</h3>
              <ul className="mt-4 space-y-2.5 text-sm">
                {navLinks.slice(0, 2).map(link => <li key={link.href}>
                  <a href={link.href} className="transition hover:text-brand-peach">{link.label}</a>
                </li>)}
              </ul>
            </div>

            <div>
              <h3 className="font-display text-sm font-bold uppercase tracking-wider text-white">Truy cập</h3>
              <ul className="mt-4 space-y-2.5 text-sm">
                {[
                  { label: 'Trang chủ', href: '#trang-chu' },
                  { label: 'Bảng giá', href: '#bang-gia' },
                  { label: 'Combo dịch vụ', href: '#combo' },
                  { label: 'Đánh giá khách hàng', href: '#danh-gia' },
                  { label: 'Đặt lịch trực tuyến', href: bookingHref() },
                  { label: isAuthenticated ? 'Tài khoản của tôi' : 'Đăng nhập', href: isAuthenticated ? '/dashboard' : '/login' },
                ].map((item) => (
                  <li key={item.label}>
                    <a href={item.href} className="transition hover:text-brand-peach">
                      {item.label}
                    </a>
                  </li>
                ))}
              </ul>
            </div>

            <div>
              <h3 className="font-display text-sm font-bold uppercase tracking-wider text-white">Liên hệ</h3>
              <ul className="mt-4 space-y-3 text-sm">
                <li className="flex gap-3">
                  <MapPin className="mt-0.5 h-4 w-4 shrink-0 text-brand-blue" />
                  <span>{ADDRESS}</span>
                </li>
                <li className="flex gap-3">
                  <Phone className="mt-0.5 h-4 w-4 shrink-0 text-brand-blue" />
                  <a href={studioPhoneUrl} className="transition hover:text-brand-peach">
                    Hotline {studioPhone}
                  </a>
                </li>
                <li className="flex gap-3">
                  <Mail className="mt-0.5 h-4 w-4 shrink-0 text-brand-blue" />
                  <a href="mailto:hi.petservicehcm@gmail.com" className="break-all transition hover:text-brand-peach">
                    hi.petservicehcm@gmail.com
                  </a>
                </li>
              </ul>
            </div>
          </div>

          <div className="mt-12 flex flex-col items-center justify-between gap-3 border-t border-white/10 pt-6 text-xs text-white/40 sm:flex-row">
            <p>© 2019 PetCare Studio. All rights reserved.</p>
            <p>Made with ♥ for pets in Hồ Chí Minh.</p>
          </div>
        </div>
      </footer>

      <a
        href={studioPhoneUrl}
        className="fixed bottom-[calc(1.25rem+env(safe-area-inset-bottom,0px))] right-[calc(1.25rem+env(safe-area-inset-right,0px))] z-40 flex h-14 w-14 items-center justify-center rounded-full bg-brand-green text-white shadow-2xl shadow-brand-green/30 transition hover:scale-105 sm:hidden"
        aria-label="Gọi PetCare Studio"
      >
        <Phone className="h-6 w-6" />
      </a>

    </div>
  );
}

const STAFF_ROUTES = ['/staff', '/vet', '/thuy', '/reception', '/letan', '/dashboard'];
const AUTH_ROUTES = ['/login', '/register', '/forgot-password'];

function matchesRoute(pathname, routes) {
  return routes.some((route) => pathname === route || pathname.startsWith(`${route}/`));
}

function authScreenFor(pathname) {
  if (matchesRoute(pathname, ['/register'])) return 'register';
  if (matchesRoute(pathname, ['/forgot-password'])) return 'forgot-password';
  return 'login';
}

function HomeRoute() {
  const { user, isAuthenticated, isInitializing } = useAuth();
  const workSession = isAuthenticated && getLoginPath(user) === '/dashboard';
  useEffect(() => {
    if (!isInitializing && workSession) window.location.replace('/dashboard');
  }, [isInitializing, workSession]);
  if (isInitializing || workSession) return <div className="pc-light min-h-screen flex items-center justify-center" role="status">Đang khôi phục phiên đăng nhập...</div>;
  return <LandingPage />;
}

export default function App() {
  const { pathname } = window.location;

  if (matchesRoute(pathname, AUTH_ROUTES)) {
    return <StaffPortal initialScreen={authScreenFor(pathname)} />;
  }

  if (matchesRoute(pathname, STAFF_ROUTES)) {
    return <StaffPortal />;
  }

  if (matchesRoute(pathname, ['/admin'])) {
    return <AdminConsole />;
  }

  return <AuthProvider><HomeRoute /></AuthProvider>;
}
