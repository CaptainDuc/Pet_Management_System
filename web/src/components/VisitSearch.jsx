import React from 'react';
import { Search } from 'lucide-react';

export default function VisitSearch({ value, onChange, disabled }) {
  return <label className="pc-visit-search">
    <Search size={18} aria-hidden="true" />
    <input type="search" aria-label="Tìm theo thú cưng, chủ nuôi, dịch vụ hoặc mã hẹn"
      placeholder="Tìm tên, dịch vụ, mã hẹn" value={value}
      disabled={disabled} onChange={e => onChange(e.target.value)} />
  </label>;
}
