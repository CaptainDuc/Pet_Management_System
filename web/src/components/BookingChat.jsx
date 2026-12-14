import { cartWithRecommendation, readCart, saveCart } from '../utils/shop';
import ChatSources from './ChatSources';
import React, { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { CalendarDays, Send, SquarePen } from 'lucide-react';
import { clinicApi } from '../api/clinic';
import { Modal } from '../design-system/components';
import { formatMoney } from './BookingWizard';
import VietQrPaymentModal from './VietQrPaymentModal';
import { canPayBooking } from '../pages/dashboard/bookingPayment';
import { speciesLabel } from '../utils/petSpecies';

const date = value => new Date(value).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short' });
const requestId = () => globalThis.crypto?.randomUUID?.() || `${Date.now()}-${Math.random().toString(36).slice(2)}`;

export default function BookingChat({ onCart, onPetsLoaded, user, token }) {
  const [reply, setReply] = useState(null);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [sending, setSending] = useState('');
  const [failure, setFailure] = useState(null);
  const [notice, setNotice] = useState('');
  const [resetOpen, setResetOpen] = useState(false);
  const [paying, setPaying] = useState(false);
  const current = useRef(null);
  const pending = useRef(false);
  const alive = useRef(true);
  const pane = useRef(null);
  const composer = useRef(null);
  const [adding, setAdding] = useState(false);
  const [added, setAdded] = useState(false);
  async function addProducts(choice) {
    if (adding) return;
    setAdding(true); setAdded(false); setNotice('');
    try {
      const catalog = await clinicApi.shopCatalog(token);
      const next = cartWithRecommendation(readCart(user.id), catalog, choice.variantIds, choice.productTotal);
      saveCart(user.id, next);
      setAdded(true);
      setNotice('Đã thêm sản phẩm vào giỏ hàng.');
    } catch (error) {
      setNotice(error.message);
    } finally { setAdding(false); }
  }
  const key = `petcare.bookingChat.${user.id}`;
  const apply = value => {
    current.current = value; setReply(value);
    if (['PROFILE_SAVED', 'PROFILE_STALE', 'PROFILE_VIEW'].includes(value.stage)) {
      clinicApi.listAllPets(token).then(onPetsLoaded).catch(() => {
        if (alive.current) setNotice('Hãy tải lại trang để cập nhật danh sách thú cưng.');
      });
    }
    sessionStorage.setItem(key, value.conversationId);
  };
  async function send(action = 'MESSAGE', text = input, choiceId, draftId, retry) {
    if (adding || pending.current || (action === 'MESSAGE' && !text?.trim() && !retry)) return;
    const previous = current.current;
    const body = retry || { conversationId: previous?.conversationId, revision: previous?.revision,
      requestId: requestId(), action, message: text?.trim() || undefined, choiceId, draftId };
    pending.current = true; setBusy(true); setFailure(null); setNotice(''); setAdded(false);
    setSending(body.action === 'MESSAGE' ? body.message : '');
    if (!retry && action === 'MESSAGE' && !choiceId) setInput('');
    try {
      const value = await clinicApi.bookingChat(token, body);
      if (alive.current) apply(value);
    } catch (err) {
      if (!alive.current) return;
      if (err.status === 409 && body.conversationId && !err.message.includes('CHAT_EXPIRED')) {
        try { const value = await clinicApi.getBookingChat(body.conversationId, token); if (alive.current) { apply(value); setNotice('Đã cập nhật hội thoại. Bạn kiểm tra bản nháp mới nhất trước khi xác nhận nhé.'); } return; }
        catch { /* Keep the request identifier when the latest response is unavailable. */ }
      }
      if (alive.current) setFailure({ body, text: err.message.includes('CHAT_EXPIRED')
        ? 'Cuộc trò chuyện đã hết hạn. Bạn chọn Trò chuyện mới để tiếp tục nhé.'
        : body.action === 'MESSAGE' ? 'Chưa nhận được phản hồi. Bạn thử gửi lại tin nhắn nhé.'
        : 'Chưa nhận được kết quả. Nếu vừa xác nhận, gửi lại yêu cầu sẽ kiểm tra cùng một lịch, tránh tạo trùng.' });
    } finally { pending.current = false; if (alive.current) { setSending(''); setBusy(false); } }
  }
  async function restore() {
    const id = sessionStorage.getItem(key);
    if (!id) return send('START', '');
    setBusy(true); setFailure(null);
    try { const value = await clinicApi.getBookingChat(id, token); if (alive.current) apply(value); }
    catch (err) {
      if (!alive.current) return;
      if (err.status === 404) { sessionStorage.removeItem(key); await send('START', ''); }
      else setFailure({ body: null, text: 'Chưa tải được cuộc trò chuyện. Bạn thử lại để kiểm tra lịch và bản nháp đang có nhé.' });
    } finally { if (alive.current) setBusy(false); }
  }
  useEffect(() => { alive.current = true; restore(); return () => { alive.current = false; }; }, [user.id]);
  useLayoutEffect(() => {
    const container = pane.current;
    if (!container) return;
    container.scrollTop = container.scrollHeight;
    if (reply || failure || notice) {
      composer.current?.scrollIntoView({ block: 'nearest', behavior: 'instant' });
    }
  }, [reply, busy, failure, notice]);
  function handleKeyDown(event) {
    if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing || event.keyCode === 229) return;
    event.preventDefault();
    if (!busy && !event.repeat) send();
  }
  const draft = failure ? null : reply?.draft, booking = reply?.booking;
  const messages = reply?.messages || [];
  const pendingText = sending || (failure?.body?.action === 'MESSAGE' && failure.body.message);
  return <section className="pc-panel pc-chat space-y-4" aria-label="Trợ lý PetCare">
    <div className="flex flex-wrap items-center justify-between gap-3">
      <h2 className="pc-section-title">Trợ lý PetCare</h2>
      <button type="button" className="pc-button pc-button--line pc-chat-reset" disabled={busy} onClick={() => setResetOpen(true)}>
        <SquarePen aria-hidden="true" /><span>Trò chuyện mới</span>
      </button>
    </div>
    <div ref={pane} role="log" aria-label="Tin nhắn" className="space-y-4 overflow-y-auto rounded-xl bg-[var(--color-bg-secondary)] p-4"
      aria-busy={busy}>
      {(pendingText ? [...messages, { role: 'user', text: pendingText }] : messages).map((message, index) => {
        const mine = message.role === 'user';
        const author = mine ? 'Bạn' : message.kind === 'care_history' ? 'Hồ sơ chăm sóc tại studio'
          : message.kind === 'care' ? 'Hướng dẫn tham khảo' : 'Trợ lý PetCare';
        return <div key={index} data-chat-kind={message.kind} className={'flex ' + (mine ? 'justify-end' : 'justify-start')}>
          <div className={'max-w-[94%] rounded-2xl p-4 text-sm leading-relaxed whitespace-pre-wrap break-words ' +
            (mine ? 'bg-[var(--color-brand-primary)] text-white' : 'bg-white border border-slate-200')}>
            <p className="font-semibold mb-1">{author}</p>
            <p>{message.text}</p>
            <ChatSources sources={message.sources} />
          </div>
        </div>;
      })}
      {!busy && reply?.choices?.length > 0 && <div className="flex flex-col gap-2" aria-label="Lựa chọn tiếp theo">{reply.choices.map(choice => {
        if (['PRODUCT', 'PLAN'].includes(choice.action)) return <article key={choice.id}
          className="rounded-xl bg-white border border-slate-200 p-4 space-y-3 break-words">
          <h3 className="font-semibold">{choice.label}</h3>
          <p className="whitespace-pre-line text-sm leading-relaxed">{choice.detail}</p>
          <div className="flex flex-wrap gap-2">
            {!!choice.variantIds?.length && <button type="button" className="pc-button pc-button--soft pc-button--small"
              disabled={adding} onClick={() => addProducts(choice)}>Thêm vào giỏ</button>}
            {choice.action === 'PLAN' && <button type="button" className="pc-button pc-button--small"
              disabled={adding} onClick={() => send('PLAN', 'Chọn dịch vụ trong ' + choice.label, choice.id)}>Đặt lịch</button>}
          </div>
        </article>;
        const service = choice.action === 'SERVICE';
        return <button key={choice.id} type="button" aria-pressed={service ? !!choice.selected : undefined} disabled={choice.included}
          style={{ whiteSpace: 'normal' }} className={'pc-button text-left justify-start min-h-12 ' + (choice.action === 'PROFILE_SAVE' ? '' : choice.selected ? 'pc-button--soft' : 'pc-button--line')}
          onClick={() => send(service ? 'TOGGLE_SERVICE' : choice.action, choice.selected ? 'Bỏ ' + choice.label : choice.label, choice.id)}>
          <span><strong className="block">{choice.selected && '✓ '}{choice.label}</strong>{choice.detail && <span className="block text-sm font-normal">{choice.included ? 'Đã gồm trong combo' : choice.action === 'PET' ? speciesLabel(choice.detail) : choice.detail.replace(/^(\d+(?:\.\d+)?) đ/, (_, amount) => formatMoney(amount))}</span>}</span>
        </button>;
      })}{reply.choices.some(choice => choice.selected) && <button type="button" className="pc-button" onClick={() => send('DONE_SERVICES', 'Tiếp tục với các dịch vụ đã chọn')}>Tiếp tục</button>}</div>}
      {!busy && ['DATE','TIME','SLOT','CONFIRM','CLARIFY'].includes(reply?.stage) && <button type="button" className="pc-text-button" onClick={() => send('EDIT_SERVICES', 'Chỉnh dịch vụ')}>Chỉnh dịch vụ</button>}
      {!busy && reply?.slots?.length > 0 && <div className="flex flex-col gap-2" aria-label="Giờ còn trống">{reply.slots.map((slot, index) => <button key={slot.id} type="button" className="pc-button pc-button--line text-left justify-start min-h-12" onClick={() => send('SLOT', `Chọn giờ ${date(slot.startTime)} · ${slot.staffName}`, slot.id)}><span><strong className="block">{index + 1}. {date(slot.startTime)} – {date(slot.endTime)}</strong><span className="block text-sm font-normal">{slot.staffName}</span></span></button>)}</div>}
      {draft && <section className="space-y-3 border-y border-slate-200 py-4" aria-label="Bản nháp lịch hẹn"><h3 className="font-bold text-lg">Kiểm tra bản nháp</h3><p><strong>{draft.petName}</strong> · {draft.durationMinutes} phút</p>
        {draft.items?.length ? <ul className="space-y-1">{draft.items.map(item => <li key={item.serviceId} className="flex justify-between gap-3"><span>{item.name} · {item.minutes} phút</span><span>{formatMoney(item.price)}</span></li>)}</ul> : <p>{draft.serviceName}</p>}<p>{date(draft.slot.startTime)} – {date(draft.slot.endTime)}</p><p>Nhân viên ưu tiên: {draft.slot.staffName}</p><dl className="space-y-2">{[['Tiền dịch vụ', draft.subtotal], ['Ưu đãi thành viên', -Number(draft.discount)], ['Tổng thanh toán', draft.total]].map(([label, value]) => <div key={label} className="flex justify-between gap-4"><dt>{label}</dt><dd className="font-semibold tabular-nums">{formatMoney(value)}</dd></div>)}</dl>{draft.careNotes && <p>Lưu ý cho nhân viên: {draft.careNotes}</p>}<p className="pc-muted text-sm">Chưa giữ chỗ. Bản nháp có hiệu lực đến {date(draft.expiresAt)}. Giờ trống và giá sẽ được kiểm tra lại khi xác nhận.</p><button type="button" className="pc-button" disabled={busy} onClick={() => send('CONFIRM', '', undefined, draft.id)}>{busy ? 'Đang kiểm tra…' : 'Xác nhận đặt lịch'}</button><p className="pc-muted text-sm">Bạn có thể nhắn thay đổi, ví dụ "đổi sang ngày mai buổi chiều".</p></section>}
      {booking && <div className="space-y-3" aria-label="Lịch đã tạo"><h3 className="font-bold text-lg">Đã đặt lịch cho {booking.petName}</h3><p>BK-{booking.id.slice(0, 8).toUpperCase()} · {formatMoney(booking.totalAmount)}</p><div className="flex flex-wrap gap-3"><a className="pc-button" href={`/dashboard?tab=bookings&appointmentId=${booking.id}`}><CalendarDays size={18} />Xem lịch vừa đặt</a>{canPayBooking(booking.paymentStatus, booking.status) && !booking.payment?.reviewRequired && <button type="button" className="pc-button pc-button--soft" onClick={() => setPaying(true)}>Thanh toán VietQR</button>}</div></div>}
      {reply?.stage === 'CARE_HISTORY' && <button type="button" className="pc-button pc-button--soft" disabled={busy} onClick={() => send('START', 'Tiếp tục đặt lịch')}>Tiếp tục đặt lịch</button>}
      {busy && <p role="status" className="pc-muted">Mình đang kiểm tra thông tin…</p>}
      {notice && <p role="status">{notice} {added && <button type="button" className="pc-text-button" onClick={onCart}>Xem giỏ hàng</button>}</p>}
      {failure && <div role="alert" className="space-y-3"><p className="pc-notice">{failure.text}</p><button type="button" className="pc-button pc-button--soft" disabled={busy} onClick={() => failure.body ? send(undefined, undefined, undefined, undefined, failure.body) : restore()}>Gửi lại yêu cầu</button></div>}
    </div>
    <form ref={composer} className="flex items-end gap-2" onSubmit={event => { event.preventDefault(); if (!busy) send(); }}><label className="pc-field min-w-0 flex-1">Tin nhắn cho trợ lý<textarea onFocus={event => event.currentTarget.form.scrollIntoView({block: "nearest"})} onKeyDown={handleKeyDown} value={input} onChange={event => setInput(event.target.value)} maxLength={1000} rows={2} placeholder="Nhắn cho PetCare…" title="Enter để gửi, Shift + Enter để xuống dòng" /></label><button type="submit" className="pc-button min-h-12" disabled={busy || !input.trim()}><Send size={18} /><span>Gửi</span></button></form>
    <Modal open={resetOpen} title="Bắt đầu cuộc trò chuyện mới?" onClose={() => setResetOpen(false)} className="pc-light pc-work pc-work-dialog"><p>Bản nháp chưa xác nhận sẽ được bỏ khỏi màn hình. Lịch đã tạo vẫn được giữ trong Lịch hẹn.</p><div className="pc-form-actions"><button className="pc-button pc-button--line" onClick={() => setResetOpen(false)}>Giữ lại</button><button className="pc-button" onClick={() => { current.current = null; setReply(null); sessionStorage.removeItem(key); setResetOpen(false); send('START', ''); }}>Trò chuyện mới</button></div></Modal>
    <VietQrPaymentModal open={paying} booking={booking && { ...booking, code: `BK-${booking.id.slice(0, 8).toUpperCase()}` }} onClose={() => setPaying(false)} onPaid={async () => { setPaying(false); setNotice('Đã nhận thanh toán. Bạn xem trạng thái mới nhất trong Lịch hẹn nhé.'); try { const value = await clinicApi.getBookingChat(current.current.conversationId, token); if (alive.current) apply(value); } catch { /* The booking page also reads its current payment status. */ } }} />
  </section>;
}
