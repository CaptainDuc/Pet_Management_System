import React, { useEffect, useState } from 'react';
import { RefreshCw, Activity, ChevronDown } from 'lucide-react';
import { clinicApi } from '../../api/clinic';
import './ai-operations.css';

const format = n => n.toLocaleString('vi-VN', { maximumFractionDigits: 1 });
const rate = (value, total) => total ? format(100 * value / total) + '%' : '—';
const stamp = instant => new Date(instant).toLocaleString('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit', day: '2-digit', month: '2-digit', year: 'numeric',
});
const fields = ['requests', 'offered', 'displayed', 'selected', 'firstSelected', 'feedback',
  'noCandidates', 'adaptive', 'explicitPriority', 'invalidProfile'];

function Usage({ rows }) {
  const sum = Object.fromEntries(fields.map(key => [key, rows.reduce((n, row) => n + row[key], 0)]));
  if (!sum.requests) return <section className="ops-block">
    <h2>Chưa có lượt gợi ý dịch vụ</h2>
    <p>Thử chọn khoảng thời gian dài hơn. Báo cáo chỉ tính gợi ý dịch vụ không kèm sản phẩm.</p>
  </section>;
  const measures = [
    ['Có phương án gửi khách', sum.offered, sum.requests],
    ['Ghi nhận đã xem', sum.displayed, sum.offered],
    ['Khách chọn phương án', sum.selected, sum.offered],
    ['Chọn phương án hạng 1', sum.firstSelected, sum.selected],
    ['Gửi phản hồi', sum.feedback, sum.selected],
  ];
  return <section className="ops-block">
    <div className="ops-title">
      <h2>Từ gợi ý đến phản hồi</h2>
      <strong>{format(sum.requests)} lượt gợi ý</strong>
    </div>
    <div className="ops-columns">
      <div>
        <div className="ops-measures">{measures.map(([label, n, total]) =>
          <div className="ops-measure" key={label}>
            <span>{label}</span><span>{format(n)} / {format(total)}</span><strong>{rate(n, total)}</strong>
            <div aria-hidden="true"><i style={{width: (total ? Math.min(100, 100 * n / total) : 0) + '%'}} /></div>
          </div>)}</div>
        <p>Đã xem và đã chọn đều tính trên số lượt có phương án gửi khách. Tỷ lệ chọn hạng 1 và phản hồi tính trên số lượt đã chọn.</p>
      </div>
      <div>
        <h3>Kết quả tìm phương án</h3>
        <dl>{[
          ['Không có phương án phù hợp', sum.noCandidates],
          ['Dùng sở thích đã học', sum.adaptive],
          ['Dùng ưu tiên tức thời', sum.explicitPriority],
          ['Hồ sơ sở thích không hợp lệ', sum.invalidProfile],
        ].map(([label, n]) => <div key={label}><dt>{label}</dt><dd>{format(n)}</dd></div>)}</dl>
        <p>Mỗi yêu cầu gợi ý dịch vụ được tính một lần. Không tính gói kèm sản phẩm. Tỷ lệ chọn phản ánh hành vi, chưa đo mức hài lòng.</p>
      </div>
    </div>
    <details>
      <summary><ChevronDown size={16} aria-hidden="true" />Chi tiết theo ngày có gợi ý</summary>
      <p>Ngày tạo gợi ý theo giờ Việt Nam. Các lượt chọn và phản hồi sau đó được tính về ngày tạo.</p>
      <table aria-label="Gợi ý theo ngày">
        <thead><tr><th>Ngày</th><th>Gợi ý</th><th>Đã xem</th><th>Đã chọn</th><th>Phản hồi</th></tr></thead>
        <tbody>{[...rows].reverse().map(row => <tr key={row.date}>
          <th scope="row">{row.date.slice(5).split('-').reverse().join('/')}</th>
          {[row.requests, row.displayed, row.selected, row.feedback].map((n,i) => <td key={i}>{format(n)}</td>)}
        </tr>)}</tbody>
      </table>
    </details>
  </section>;
}

function Traffic({ data }) {
  return <section className="ops-block">
    <div className="ops-title">
      <h2><Activity aria-hidden="true" size={19} /> Hoạt động máy chủ</h2>
      <span>Từ khi khởi động lúc {stamp(data.monitoringSince)}</span>
    </div>
    <div className="ops-traffic">
      {[[data.recommendationEngine, 'Bộ gợi ý dịch vụ', 'Lỗi xử lý'], [data.backendHttp, 'API Backend', 'Lỗi máy chủ (5xx)']]
        .map(([scope, title, error]) => <div key={title}>
          <h3>{title}</h3>
          {scope.calls ? <dl>
            <div><dt>Yêu cầu đã xử lý</dt><dd>{format(scope.calls)}</dd></div>
            <div><dt>Thời gian trung bình</dt><dd>{scope.meanMillis == null ? '—' : format(scope.meanMillis) + ' ms'}</dd></div>
            <div><dt>{error}</dt><dd className={scope.errors ? 'ops-warn' : ''}>{format(scope.errors)} ({rate(scope.errors, scope.calls)})</dd></div>
          </dl> : <p>Chưa ghi nhận yêu cầu.</p>}
        </div>)}
    </div>
    <p>Số liệu của phiên máy chủ hiện tại, độc lập với khoảng ngày đã chọn. Lỗi xử lý gồm các lần gọi bộ gợi ý thất bại hoặc trả kết quả không hợp lệ.</p>
  </section>;
}

export default function AiOperations({ token }) {
  const [days, setDays] = useState(7);
  const [refresh, setRefresh] = useState(0);
  const [report, setReport] = useState(null);
  const [status, setStatus] = useState('loading');
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 12000);
    setStatus('loading');
    clinicApi.aiOperations(token, days, controller.signal).then(data => {
      if (!active) return;
      if (!Array.isArray(data?.daily) || !data.recommendationEngine || !data.backendHttp) throw Error();
      setReport({ days, data });
      setStatus('ready');
    }).catch(error => {
      if (!active) return;
      if ([401,403].includes(error.status)) setReport(null);
      setStatus('error');
    }).finally(() => clearTimeout(timeout));
    return () => { active = false; clearTimeout(timeout); controller.abort(); };
  }, [token, days, refresh]);
  const data = report?.days === days && report.data;
  return <div className="pc-ops" aria-busy={status === 'loading'}>
    <div className="ops-title">
      <div className="ops-controls" role="group" aria-label="Khoảng ngày tạo gợi ý">
        {[7,30].map(value => <button type="button" key={value} aria-pressed={days === value}
          onClick={() => setDays(value)}>{value} ngày</button>)}
      </div>
      <div className="ops-controls">
        {data && <span>Cập nhật {stamp(data.measuredAt)}</span>}
        <button type="button" disabled={status === 'loading'} onClick={() => setRefresh(n => n+1)}>
          <RefreshCw size={16} aria-hidden="true" />{status === 'error' ? 'Thử lại' : 'Làm mới'}
        </button>
      </div>
    </div>
    {status === 'loading' && <p role="status">Đang tải số liệu…</p>}
    {status === 'error' && <p role="alert">Chưa tải được số liệu mới.{data && ' Đang hiển thị lần cập nhật trước.'}</p>}
    {data && <><Usage rows={data.daily} /><Traffic data={data} /></>}
  </div>;
}
