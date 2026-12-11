import React, { useEffect, useState } from 'react';
import { MessageCircle, Sparkles, X } from 'lucide-react';
import { useAuth } from '../context/AuthContext';

const LOGIN_FOR_CHAT = '/login?next=' + encodeURIComponent('/dashboard?tab=ai-chat');

export default function PublicAiChat() {
  const { isAuthenticated } = useAuth();
  const [open, setOpen] = useState(false);

  useEffect(() => {
    const openChat = () => {
      if (isAuthenticated) window.location.assign('/dashboard?tab=ai-chat');
      else setOpen(true);
    };
    window.addEventListener('open-public-ai-chat', openChat);
    return () => window.removeEventListener('open-public-ai-chat', openChat);
  }, [isAuthenticated]);

  const handleOpen = () => {
    if (isAuthenticated) window.location.assign('/dashboard?tab=ai-chat');
    else setOpen(value => !value);
  };

  return <div className="fixed bottom-5 left-5 z-40">
    {open && !isAuthenticated && <div className="mb-3 w-[calc(100vw-2.5rem)] rounded-2xl border border-slate-200 bg-white p-5 shadow-2xl sm:w-80">
      <div className="mb-3 flex items-center justify-between gap-3">
        <div className="flex items-center gap-2 font-semibold text-slate-900"><Sparkles size={17} />Trợ lý PetCare</div>
        <button type="button" onClick={() => setOpen(false)} aria-label="Đóng" className="text-slate-500"><X size={18} /></button>
      </div>
      <p className="text-sm text-slate-600">Đăng nhập để hỏi Trợ lý PetCare về dịch vụ, xem ghi nhận chăm sóc hoặc đặt lịch cho bé.</p>
      <a href={LOGIN_FOR_CHAT} className="mt-4 inline-flex rounded-lg bg-blue-600 px-4 py-2 text-sm font-semibold text-white">Đăng nhập để tiếp tục</a>
    </div>}
    <button type="button" onClick={handleOpen} aria-label="Mở trợ lý PetCare"
      className="flex h-14 w-14 items-center justify-center rounded-full bg-gradient-to-tr from-sky-500 to-blue-600 text-white shadow-2xl shadow-blue-500/30 transition hover:scale-105">
      <MessageCircle className="h-6 w-6" />
    </button>
  </div>;
}
