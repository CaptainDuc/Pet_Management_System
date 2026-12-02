import React, { useState, useEffect, useRef } from 'react';
import { Award, CheckCircle2, Sparkles, Send, RefreshCw, Gift } from 'lucide-react';
import { Card, Input, Button } from '../../design-system/components';
import AiMessageText from '../../components/AiMessageText';

const API_BASE = import.meta.env.VITE_API_URL || "http://localhost:8000/api/v1";

export default function CustomerExtras({ user, token, activeTab, onApiLog, onBookingSuggestion }) {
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

  // AI Chat state
  const [aiMessages, setAiMessages] = useState([
    {
      sender: 'ai',
      text: 'Chào bạn! Mình có thể giúp tìm dịch vụ, xem thông tin cơ sở và gợi ý một buổi hẹn chăm sóc phù hợp cho bé.'
    }
  ]);
  const [aiInput, setAiInput] = useState('');
  const [aiLoading, setAiLoading] = useState(false);
  const chatRef = useRef(null);
  const followChat = useRef(true);
  useEffect(() => {
    const pane = chatRef.current;
    if (!pane) return;
    const follow = () => { if (followChat.current) pane.scrollTop = pane.scrollHeight; };
    follow();
    const observer = new ResizeObserver(follow);
    observer.observe(pane);
    return () => observer.disconnect();
  }, [aiMessages, aiLoading, activeTab]);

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
  // Handle AI Chat submission
  const handleSendAi = async (customPrompt) => {
    const q = customPrompt || aiInput;
    if (!q.trim() || aiLoading) return;
    followChat.current = true;

    const userMsg = { sender: 'user', text: q };
    setAiMessages(prev => [...prev, userMsg]);
    if (!customPrompt) setAiInput('');
    setAiLoading(true);

    try {
      const res = await fetch(`${API_BASE}/ai/tips`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...(token ? { 'Authorization': `Bearer ${token}` } : {})
        },
        body: JSON.stringify({ question: q })
      });
      const data = await res.json();
      if (onApiLog) onApiLog({ status: res.status, data });

      if (!res.ok || data?.success === false) throw new Error(data?.message || 'Không kết nối được hệ thống tư vấn. Bạn thử lại sau nhé.');
      const result = data?.data || data;
      setAiMessages(prev => [...prev, {
        sender: 'ai', text: result.answer || result.tip || result.response || 'AI chưa có câu trả lời. Bạn thử lại sau nhé.',
        bookingForm: result.status === 'error' ? null : result.bookingForm,
      }]);
    } catch (err) {
      setAiMessages(prev => [
        ...prev,
        {
          sender: 'ai',
          text: err.message || 'Không kết nối được hệ thống tư vấn. Bạn thử lại sau nhé.'
        }
      ]);
    } finally {
      setAiLoading(false);
    }
  };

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

      {/* TAB 4: TRỢ LÝ AI THÚ Y */}
      {activeTab === 'ai-chat' && (
        <div className="space-y-4">
          <Card variant="outlined" padding="lg" className="flex items-center justify-between">
            <div className="flex items-center space-x-3">
              <div className="w-10 h-10 rounded-xl bg-[var(--gradient-brand-reverse)] text-white flex items-center justify-center font-bold text-base shadow-[var(--shadow-sm)]">
                <Sparkles className="w-5 h-5" />
              </div>
              <div>
                <Card.Title className="text-base font-bold text-slate-900">Trợ lý đặt lịch Pet Service</Card.Title>
                <Card.Description className="text-xs text-slate-500">
                  Tìm dịch vụ, tham khảo giá và gợi ý lịch hẹn
                </Card.Description>
              </div>
            </div>
          </Card>

          <Card variant="outlined" className="flex flex-col h-[520px] overflow-hidden">
            {/* Quick Questions */}
            <div className="p-3 border-b border-slate-100 bg-slate-50/70 flex items-center space-x-2 overflow-x-auto text-xs">
              <span className="text-slate-400 flex-shrink-0 font-medium">Gợi ý câu hỏi:</span>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Tôi muốn đặt Combo cơ bản cho chó, dịch vụ gồm những gì?')}
                className="whitespace-nowrap"
              >
                Combo chăm sóc
              </Button>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Có dịch vụ tắm vệ sinh cho mèo không?')}
                className="whitespace-nowrap"
              >
                Tắm vệ sinh cho mèo
              </Button>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Tôi cần chuẩn bị gì khi đưa thú cưng đến sử dụng dịch vụ?')}
                className="whitespace-nowrap"
              >
                Chuẩn bị cho buổi hẹn
              </Button>
            </div>

            {/* Chat Messages */}
            <div ref={chatRef} onScroll={event => { const node = event.currentTarget; followChat.current = node.scrollHeight - node.scrollTop - node.clientHeight < 80; }} className="flex-1 p-4 overflow-y-auto space-y-3.5 text-xs" aria-live="polite">
              {aiMessages.map((msg, idx) => (
                <div
                  key={idx}
                  className={`flex ${msg.sender === 'user' ? 'justify-end' : 'justify-start'}`}
                >
                  <div
                    className={`max-w-[85%] rounded-[var(--radius-card-lg)] p-3.5 leading-relaxed shadow-[var(--shadow-sm)] ${msg.sender === 'user'
                      ? 'bg-[var(--color-role-customer-main)] text-white'
                      : 'bg-[var(--color-neutral-100)] text-[var(--color-fg-primary)] border border-[var(--color-bd-light)]'
                      }`}
                  >
                    {msg.sender === 'ai' && (
                      <div className="flex items-center space-x-1.5 text-blue-600 font-semibold mb-1">
                        <Sparkles className="w-3.5 h-3.5" />
                        <span>Pet Service</span>
                      </div>
                    )}
                    {msg.sender === 'ai' ? <AiMessageText text={msg.text} /> : <p className="whitespace-pre-wrap">{msg.text}</p>}
                    {msg.bookingForm && onBookingSuggestion && <button className="pc-button pc-button--soft pc-button--small mt-3" onClick={() => onBookingSuggestion(msg.bookingForm)}>Kiểm tra lịch AI đề xuất</button>}
                  </div>
                </div>
              ))}
              {aiLoading && (
                <div className="flex justify-start">
                  <div className="bg-[var(--color-neutral-100)] text-[var(--color-fg-tertiary)] rounded-[var(--radius-card-lg)] p-3 text-xs flex items-center space-x-2">
                    <RefreshCw className="w-3.5 h-3.5 animate-spin text-[var(--color-role-customer-main)]" />
                    <span>Đang tìm thông tin dịch vụ cho bạn...</span>
                  </div>
                </div>
              )}
            </div>

            {/* Chat Input */}
            <div className="p-3 border-t border-slate-200 bg-white">
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  handleSendAi();
                }}
                className="flex items-center space-x-2"
              >
                <Input
                  placeholder="Bạn muốn tìm dịch vụ hoặc đặt lịch nào?"
                  value={aiInput}
                  onChange={e => setAiInput(e.target.value)}
                  className="flex-1"
                  size="sm"
                />
                <Button
                  type="submit"
                  disabled={!aiInput.trim() || aiLoading}
                  size="sm"
                  leftIcon={<Send className="w-3.5 h-3.5" />}
                >
                  Gửi
                </Button>
              </form>
            </div>
          </Card>
        </div>
      )}
    </div>
  );
}
