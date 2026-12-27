import React, { useEffect, useState } from 'react';
import { ChevronDown } from 'lucide-react';
import { clinicApi } from '../api/clinic';
import VisitSearch from './VisitSearch';
import { groupCompletedVisits, matchesVisit, visitCode, visitDate, visitHour } from './visitLookup';

const pageSize = 12;

function HistoryVisit({ visit }) {
  const first = visit.items[0];
  return <details className="pc-history-visit">
    <summary>
      <span className="pc-history-time">
        <strong>{visitDate(first.stamp)}</strong>
        <small>{visitHour(first.stamp)}</small>
      </span>
      <span className="pc-visit-main">
        <span><strong>{visit.petName}</strong> · {visit.customerName}</span>
        <span>{visit.items.map(item => item.serviceName).join(', ')}</span>
      </span>
      <span className="pc-history-toggle">Kết quả <ChevronDown size={17} aria-hidden="true" /></span>
    </summary>
    <div className="pc-history-results">
      <small>Mã hẹn {visitCode(visit.id)}</small>
      {visit.items.map(item => <div key={item.itemId}>
        <div className="flex flex-wrap items-baseline justify-between gap-x-3">
          <strong>{item.serviceName}</strong>
          {item.completedAt && <small>Hoàn tất lúc {visitHour(item.completedAt)}</small>}
        </div>
        <p className="whitespace-pre-wrap">{item.careResult?.trim() || 'Chưa có ghi chú cho dịch vụ này.'}</p>
      </div>)}
    </div>
  </details>;
}

export default function CareHistory({ token }) {
  const [visits, setVisits] = useState(null);
  const [error, setError] = useState('');
  const [reload, setReload] = useState(0);
  const [search, setSearch] = useState('');
  const [date, setDate] = useState('');
  const [limit, setLimit] = useState(pageSize);

  useEffect(() => {
    const controller = new AbortController();
    setError('');
    setVisits(null);
    clinicApi.myCareHistory(token, controller.signal).then(rows => {
      if (!controller.signal.aborted) setVisits(groupCompletedVisits(rows));
    }).catch(err => {
      if (!controller.signal.aborted) setError(err.message || 'Không tải được lịch sử khám.');
    });
    return () => controller.abort();
  }, [token, reload]);

  const filtered = visits?.filter(visit => (!date || visit.dateKey === date) && matchesVisit(visit, search));
  return <section className="pc-panel pc-care-history" aria-label="Các buổi đã hoàn tất">
    <div className="pc-history-tools">
      <VisitSearch value={search} onChange={value => { setSearch(value); setLimit(pageSize); }} />
      <label>Ngày khám
        <input type="date" value={date} onChange={e => { setDate(e.target.value); setLimit(pageSize); }} />
      </label>
      {(search || date) && <button type="button" className="pc-text-button" onClick={() => {
        setSearch(''); setDate(''); setLimit(pageSize);
      }}>Xóa bộ lọc</button>}
    </div>
    {error ? <p className="pc-notice" role="alert">{error} <button className="pc-text-button"
      onClick={() => setReload(n => n + 1)}>Thử lại</button></p>
      : !visits ? <p role="status" className="pc-visit-caption">Đang tải lịch sử khám…</p>
      : <p className="pc-visit-caption" role="status">{!visits.length ? 'Bạn chưa hoàn tất buổi chăm sóc nào.'
        : filtered.length ? `${filtered.length} buổi đã hoàn tất` : 'Không tìm thấy buổi nào phù hợp với bộ lọc.'}</p>}
    {filtered?.slice(0, limit).map(visit => <HistoryVisit key={visit.key} visit={visit} />)}
    {filtered?.length > limit && <button type="button" className="pc-text-button mt-3"
      onClick={() => setLimit(n => n + pageSize)}>Xem thêm</button>}
  </section>;
}
