import React, { useEffect, useState } from 'react';
import { CalendarDays, ClipboardList, Syringe, Shield, PawPrint, Plus, AlertCircle, Receipt } from 'lucide-react';
import { invoiceApi, medicalApi } from '../api/clinic';
import { Avatar, Modal } from '../design-system/components';
import { formatMoney, localDate } from './BookingWizard';
import { speciesLabel } from '../utils/petSpecies';
import PaymentSummary from './PaymentSummary';

const date = value => value ? new Date(value.length === 10 ? `${value}T00:00:00` : value).toLocaleDateString('vi-VN') : 'Chưa cập nhật';
const invoiceStatus = { PAID: 'Đã thanh toán', ISSUED: 'Chờ thanh toán', PENDING_PAYMENT: 'Chờ thanh toán', PARTIALLY_PAID: 'Thanh toán một phần', CANCELLED: 'Đã hủy', REFUNDED: 'Đã hoàn tiền' };

export default function CustomerRecords({ tab, pets, token, requestedPetId, requestedBookingId, petsLoading, petsError, onRetryPets, onBook, onAddPet }) {
  const [petId, setPetId] = useState('');
  const [records, setRecords] = useState([]);
  const [vaccinations, setVaccinations] = useState([]);
  const [invoices, setInvoices] = useState([]);
  const [selectedInvoice, setSelectedInvoice] = useState(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [loadedPetId, setLoadedPetId] = useState('');
  const selectedPet = pets.find(pet => pet.id === petId);
  useEffect(() => {
    if (tab !== 'invoices' || !requestedBookingId) return;
    let active = true;
    invoiceApi.getByBooking(requestedBookingId, token).then(value => { if (active) setSelectedInvoice(value); })
      .catch(err => { if (active) setError(err.status === 404 ? 'Cơ sở chưa phát hành hóa đơn cho lịch này. Bạn có thể xem lại sau khi dịch vụ hoàn tất.' : err.message); });
    return () => { active = false; };
  }, [tab, requestedBookingId, token]);
  useEffect(() => {
    if (requestedPetId && pets.some(pet => pet.id === requestedPetId)) setPetId(requestedPetId);
  }, [requestedPetId, pets]);
  useEffect(() => {
    if (!pets.length) { setPetId(''); return; }
    if (!pets.some(pet => pet.id === petId)) setPetId(pets[0].id);
  }, [pets, petId]);
  useEffect(() => {
    let active = true;
    setError('');
    if (tab === 'health' && !petId) { setLoading(false); return; }
    setLoading(true);
    const request = tab === 'health'
      ? Promise.all([medicalApi.listRecordsByPet(petId, token), medicalApi.listVaccinationsByPet(petId, token)])
      : invoiceApi.listInvoices(token, { page: 0, size: 50 }).then(async first => {
        const rest = await Promise.all(Array.from({ length: Math.max(0, first.totalPages - 1) }, (_, page) => invoiceApi.listInvoices(token, { page: page + 1, size: 50 })));
        return [first, ...rest].flatMap(page => page.content || []);
      });
    request.then(result => {
      if (!active) return;
      if (tab === 'health') { setRecords(result[0] || []); setVaccinations(result[1] || []); setLoadedPetId(petId); }
      else setInvoices(result);
    }).catch(err => { if (active) setError(err.message || 'Không tải được dữ liệu.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [tab, petId, token, retry]);

  async function showInvoice(id) {
    setError('');
    try { setSelectedInvoice(await invoiceApi.getInvoice(id, token)); }
    catch (err) { setError(err.message || 'Không mở được hóa đơn.'); }
  }
  const pending = loading || (tab === 'health' && (petsLoading || (selectedPet && loadedPetId !== petId && !error)));
  return <>
    <div className="pc-heading pc-health-heading"><div><h1>{tab === 'health' ? 'Lịch sử khám & tiêm' : 'Hóa đơn dịch vụ'}</h1><p>{tab === 'health' ? 'Xem kết luận ngắn và thông tin tiêm chủng do cơ sở ghi nhận.' : 'Xem lịch sử chi phí và chi tiết các dịch vụ đã sử dụng.'}</p></div>
      {tab === 'health' && pets.length > 0 && <label className="pc-field">Chọn thú cưng<select value={petId} onChange={event => setPetId(event.target.value)}>{pets.map(pet => <option key={pet.id} value={pet.id}>{pet.name} · {speciesLabel(pet.species)}</option>)}</select></label>}
    </div>
    {pending && <div className="pc-empty" role="status"><ClipboardList /><p>Đang tải hồ sơ của bé…</p></div>}
    {(error || (tab === 'health' && petsError)) && <div className="pc-notice" role="alert"><AlertCircle size={18} /><span>{error || petsError}</span><button type="button" className="pc-text-button" onClick={() => { setRetry(value => value + 1); if (petsError) onRetryPets(); }}>Thử lại</button></div>}
    {!pending && !error && tab === 'health' && !petsError && (!selectedPet ? <div className="pc-empty"><PawPrint /><h3>Thêm hồ sơ cho người bạn nhỏ</h3><p>Kết quả khám và lịch tiêm phòng của bé sẽ được lưu ở đây.</p><button type="button" className="pc-button" onClick={onAddPet}><Plus />Thêm thú cưng</button></div> : <>
      <section className="pc-health-pet" aria-label={`Thông tin của ${selectedPet.name}`}><Avatar className="pc-pet-visual" shape="rounded" src={selectedPet.photoUrl} name={selectedPet.name} fallbackIcon={<PawPrint size={28} />} /><div><h2>{selectedPet.name}</h2><p>{speciesLabel(selectedPet.species)}{selectedPet.breedName ? ` · ${selectedPet.breedName}` : ''}</p></div><dl><div><dt>Ngày sinh</dt><dd>{date(selectedPet.dateOfBirth)}</dd></div><div><dt>Cân nặng</dt><dd>{selectedPet.weight != null ? `${Number(selectedPet.weight)} kg` : 'Chưa cập nhật'}</dd></div></dl></section>
      <div className="pc-health-grid">
        <section className="pc-panel"><div className="pc-record-heading"><ClipboardList /><div><h2>Lần khám · {selectedPet.name}</h2><p>Lịch sử khám và điều trị</p></div><span>{records.length} bản ghi</span></div>
          {records.length ? <div className="pc-record-list">{records.map(record => <article key={record.id} className="pc-medical-record"><p className="pc-record-date"><CalendarDays size={15} />{date(record.visitDate)}</p><h3>{record.diagnosis || 'Lần khám tại phòng khám'}</h3><dl>{record.vetName && <div><dt>Bác sĩ phụ trách</dt><dd>{record.vetName}</dd></div>}{record.notes && <div><dt>Ghi chú của bác sĩ</dt><dd>{record.notes}</dd></div>}</dl></article>)}</div> : <div className="pc-empty"><ClipboardList /><h3>Chưa có lần khám được ghi nhận</h3><p>Kết luận ngắn sau buổi hẹn sẽ hiển thị tại đây khi cơ sở ghi nhận.</p><button type="button" className="pc-button pc-button--soft" onClick={() => onBook(petId)}><CalendarDays />Đặt lịch dịch vụ</button></div>}
        </section>
        <section className="pc-panel"><div className="pc-record-heading"><Syringe /><div><h2>Tiêm phòng · {selectedPet.name}</h2><p>Lịch sử vắc-xin và nhắc hẹn</p></div><span>{vaccinations.length} bản ghi</span></div>
          {vaccinations.length ? <><div className="pc-record-list">{vaccinations.map(vaccine => <article key={vaccine.id} className="pc-medical-record pc-vaccine"><h3>{vaccine.vaccineName}</h3><dl><div><dt>Ngày tiêm ghi nhận</dt><dd>{date(vaccine.administeredDate)}</dd></div><div><dt>Nhắc lại dự kiến</dt><dd>{date(vaccine.nextDueDate)}</dd></div></dl>{vaccine.vetName && <p className="pc-vaccine-doctor">Bác sĩ {vaccine.vetName}</p>}{vaccine.nextDueDate && vaccine.nextDueDate <= localDate() && <p className="pc-vaccine-warning"><CalendarDays size={14} />Đã đến lịch nhắc tiêm, liên hệ phòng khám để được tư vấn.</p>}</article>)}</div><button type="button" className="pc-text-button" onClick={() => onBook(petId)}><Plus size={16} />Đặt lịch tiêm nhắc lại</button></> : <div className="pc-empty"><Shield /><h3>Chưa có thông tin tiêm phòng</h3><p>Các mũi tiêm được phòng khám ghi nhận sẽ xuất hiện tại đây.</p><button type="button" className="pc-button pc-button--soft" onClick={() => onBook(petId)}><CalendarDays />Đặt lịch tiêm phòng</button></div>}
        </section>
      </div>
    </>)}
    {!pending && tab === 'invoices' && (invoices.length ? <div className="pc-table-scroll"><table className="pc-invoices-table"><caption className="sr-only">Danh sách hóa đơn dịch vụ</caption><thead><tr><th scope="col">Mã hóa đơn</th><th scope="col">Ngày phát hành</th><th scope="col">Tổng tiền</th><th scope="col">Trạng thái</th><th scope="col"><span className="sr-only">Thao tác</span></th></tr></thead><tbody>{invoices.map(invoice => <tr key={invoice.id}><td>{invoice.invoiceNumber}</td><td>{date(invoice.issuedAt)}</td><td>{formatMoney(invoice.totalAmount)}</td><td><span className={`pc-status ${invoice.status === 'PAID' ? 'pc-status--ok' : ''}`}>{invoiceStatus[invoice.status] || invoice.status}</span></td><td><button type="button" className="pc-text-button" aria-label={`Xem hóa đơn ${invoice.invoiceNumber}`} onClick={() => showInvoice(invoice.id)}>Chi tiết</button></td></tr>)}</tbody></table></div> : !error && <div className="pc-empty"><Receipt /><h3>Chưa có hóa đơn dịch vụ</h3><p>Hóa đơn do phòng khám phát hành sẽ xuất hiện tại đây.</p></div>)}
    <Modal isOpen={Boolean(selectedInvoice)} onClose={() => setSelectedInvoice(null)} title="Chi tiết hóa đơn" className="pc-light pc-dialog pc-workspace-dialog">
      {selectedInvoice && <div className="pc-invoice-print space-y-4"><h2>Pet Service · {selectedInvoice.invoiceNumber}</h2><p>Ngày phát hành: {date(selectedInvoice.issuedAt)}</p><div className="space-y-2">{(selectedInvoice.items || []).map((item, index) => <div key={index} className="flex justify-between gap-4"><span>{item.description} × {item.quantity}</span><strong>{formatMoney(item.subtotal)}</strong></div>)}</div><div className="border-t pt-3 flex justify-between"><strong>Tổng cộng</strong><strong>{formatMoney(selectedInvoice.totalAmount)}</strong></div><p>{invoiceStatus[selectedInvoice.status] || selectedInvoice.status}</p><PaymentSummary source={selectedInvoice} /><button type="button" className="pc-button pc-invoice-print-action" onClick={() => window.print()}>In hoặc lưu PDF</button></div>}
    </Modal>
  </>;
}
