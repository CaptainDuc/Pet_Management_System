import React, { useState, useEffect } from 'react';
import { Award, CheckCircle2, RefreshCw, Gift } from 'lucide-react';

import BookingChat from '../../components/BookingChat';
import HealthChat from './HealthChat';

const API_BASE = import.meta.env.VITE_API_URL || "http://localhost:8000/api/v1";

export default function CustomerExtras({ user, token, pets = [], activeTab, onApiLog, onBookingSuggestion }) {
  const [chatMode, setChatMode] = useState('booking');
  // Loyalty state
  const [loyaltyData, setLoyaltyData] = useState({
    points: 0,
    tier: 'BRONZE',
    lifetimePoints: 0,
    discountPercent: 0,
    nextTier: null,
    nextTierPoints: 500,
    progressPercent: 0
  });
  const [tierBenefits, setTierBenefits] = useState([]);
  const [loyaltyLoading, setLoyaltyLoading] = useState(false);
  const [loyaltyError, setLoyaltyError] = useState('');
  const [loyaltyLoaded, setLoyaltyLoaded] = useState(false);

  // Fetch Loyalty from backend /api/v1/loyalty/me
  const fetchLoyalty = async () => {
    if (!token) return;
    setLoyaltyLoading(true);
    setLoyaltyError('');
    try {
      const [meRes, discountRes, nextTierRes, tiersRes] = await Promise.all([
        fetch(`${API_BASE}/loyalty/me`, {
          headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${token}` }
        }),
        fetch(`${API_BASE}/loyalty/discount`, {
          headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${token}` }
        }),
        fetch(`${API_BASE}/loyalty/next-tier`, {
          headers: { 'Content-Type': 'application/json', 'Authorization': `Bearer ${token}` }
        }),
        fetch(`${API_BASE}/loyalty/tiers`, {
          headers: { 'Content-Type': 'application/json' }
        })
      ]);

      const [meData, discountData, nextTierData, tiersData] = await Promise.all([
        meRes.json(), discountRes.json(), nextTierRes.json(), tiersRes.json()
      ]);
      if (![meRes, discountRes, nextTierRes, tiersRes].every(response => response.ok)) throw new Error('Chưa tải được điểm thưởng. Vui lòng thử lại.');

      if (onApiLog) {
        onApiLog({ status: meRes.status, data: meData, label: 'loyalty/me' });
        onApiLog({ status: discountRes.status, data: discountData, label: 'loyalty/discount' });
        onApiLog({ status: nextTierRes.status, data: nextTierData, label: 'loyalty/next-tier' });
        onApiLog({ status: tiersRes.status, data: tiersData, label: 'loyalty/tiers' });
      }

      if (meRes.ok && meData?.data) {
        const account = meData.data;
        setLoyaltyData(prev => ({
          ...prev,
          points: account.points || 0,
          tier: account.tier || 'BRONZE',
          lifetimePoints: account.lifetimePoints || 0
        }));
      }

      if (discountRes.ok && discountData?.data) {
        setLoyaltyData(prev => ({
          ...prev,
          discountPercent: discountData.data.discountPercent || 0
        }));
      }

      if (nextTierRes.ok && nextTierData?.data) {
        const next = nextTierData.data;
        if (next.maxTierReached) {
          setLoyaltyData(prev => ({ ...prev, nextTier: null, progressPercent: 100 }));
        } else {
          setLoyaltyData(prev => ({
            ...prev,
            nextTier: next.nextTier,
            nextTierPoints: next.nextTierPoints,
            progressPercent: next.progressPercent || 0
          }));
        }
      }

      if (tiersRes.ok && tiersData?.data) {
        const currentTierConfig = tiersData.data.find(t => t.name === meData.data?.tier);
        setTierBenefits(currentTierConfig?.benefits || []);
      }
      setLoyaltyLoaded(true);
    } catch (err) {
      setLoyaltyError(err.message || 'Chưa tải được điểm thưởng.');
    } finally {
      setLoyaltyLoading(false);
    }
  };

  useEffect(() => { if (activeTab === "loyalty") fetchLoyalty(); }, [activeTab, token]);
  return (<div className="space-y-6">
      {/* TAB 3: TÍCH ĐIỂM & HẠNG THÀNH VIÊN */}
      {activeTab === 'loyalty' && <>
        <div className="pc-heading"><div><h1>Điểm thưởng & Hạng thẻ</h1><p>Theo dõi điểm tích lũy và quyền lợi thành viên của bạn.</p></div><button type="button" className="pc-button pc-button--line" disabled={loyaltyLoading} onClick={fetchLoyalty}><RefreshCw size={16} />Cập nhật điểm</button></div>
        {loyaltyError && <p className="pc-notice" role="alert">{loyaltyError}</p>}
        {loyaltyLoading ? <div className="pc-empty" role="status"><Gift /><p>Đang tải điểm thưởng…</p></div> : loyaltyLoaded && !loyaltyError && <>
          <section className="pc-member-banner"><Award size={42} /><div><h2>Pet Service · {loyaltyData.tier}</h2><p><strong>{loyaltyData.points.toLocaleString('vi-VN')}</strong> điểm khả dụng</p><span>{user?.fullName}</span></div><div className="pc-member-total"><span>Tích lũy trọn đời</span><strong>{loyaltyData.lifetimePoints.toLocaleString('vi-VN')} điểm</strong></div></section>
          <section className="pc-panel pc-member-benefits"><h2>Quyền lợi thành viên</h2>{loyaltyData.discountPercent > 0 && <p className="pc-member-discount"><Gift size={19} />Ưu đãi hạng thẻ: {loyaltyData.discountPercent}% khi đặt lịch.</p>}{tierBenefits.length ? <ul>{tierBenefits.map((benefit, i) => <li key={i}><CheckCircle2 size={17} />{benefit}</li>)}</ul> : <p className="pc-muted">Chưa có quyền lợi riêng cho hạng thẻ này.</p>}{loyaltyData.nextTier ? <div className="pc-tier-progress"><div><span>Tiến độ lên hạng {loyaltyData.nextTier}</span><strong>{Math.round(loyaltyData.progressPercent)}%</strong></div><progress max="100" value={Math.max(0, Math.min(100, loyaltyData.progressPercent))} aria-label={`Tiến độ lên hạng ${loyaltyData.nextTier}`} /><p className="pc-muted">Mốc tiếp theo: {loyaltyData.nextTierPoints.toLocaleString('vi-VN')} điểm.</p></div> : <p className="pc-muted">Bạn đã đạt hạng thành viên cao nhất.</p>}</section>
        </>}
      </>}

      <div hidden={activeTab !== 'ai-chat'} className="space-y-4">
        <div className="pc-panel flex flex-wrap gap-2 p-2" role="tablist" aria-label="Chọn chức năng trợ lý">
          <button type="button" role="tab" aria-selected={chatMode === 'health'}
            className={`pc-button ${chatMode === 'health' ? '' : 'pc-button--line'}`}
            onClick={() => setChatMode('health')}>Tư vấn sức khỏe</button>
          <button type="button" role="tab" aria-selected={chatMode === 'booking'}
            className={`pc-button ${chatMode === 'booking' ? '' : 'pc-button--line'}`}
            onClick={() => setChatMode('booking')}>Đặt lịch qua chat</button>
        </div>
        <div hidden={chatMode !== 'health'}>
          <HealthChat token={token} pets={pets} onApiLog={onApiLog} onBookingSuggestion={onBookingSuggestion} onSwitchToBooking={() => setChatMode('booking')} />
        </div>
        {chatMode === 'booking' && <BookingChat user={user} token={token} />}
      </div>
    </div>
  );
}
