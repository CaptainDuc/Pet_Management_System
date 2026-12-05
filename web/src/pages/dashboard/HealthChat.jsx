import React, { useState, useEffect, useRef } from 'react';
import { Sparkles, Send, RefreshCw } from 'lucide-react';
import { Card, Input, Button } from '../../design-system/components';
import AiMessageText from '../../components/AiMessageText';

const API_BASE = import.meta.env.VITE_API_URL || 'http://localhost:8000/api/v1';

export default function HealthChat({ token, pets = [], onApiLog, onBookingSuggestion, onSwitchToBooking }) {
  // AI Chat state
  const [aiMessages, setAiMessages] = useState([
    {
      sender: 'ai',
      text: 'Xin chào! Mình là trợ lý AI PetCare, có thể hướng dẫn sơ bộ và trả lời câu hỏi về phòng khám. Bạn đang quan sát thấy triệu chứng gì ở thú cưng?'
    }
  ]);
  const [aiInput, setAiInput] = useState('');
  const [aiLoading, setAiLoading] = useState(false);
  const [selectedPetId, setSelectedPetId] = useState('');
  const aiConversationId = useRef(null);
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
  }, [aiMessages, aiLoading]);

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
        body: JSON.stringify({ question: q, conversationId: aiConversationId.current, petId: selectedPetId || null })
      });
      const data = await res.json();
      if (onApiLog) onApiLog({ status: res.status, data });

      if (res.status === 401) {
        window.location.assign('/login');
        return;
      }
      if (!res.ok || data?.success === false) throw new Error(data?.message || 'Không kết nối được hệ thống tư vấn. Bạn thử lại sau nhé.');
      const result = data?.data || data;
      aiConversationId.current = result.mode === 'triage' && result.urgency == null
        ? result.conversationId || null : null;
      setAiMessages(prev => [...prev, {
        sender: 'ai', text: result.answer || result.tip || result.response || 'AI chưa có câu trả lời. Bạn thử lại sau nhé.',
        bookingForm: result.status === 'error' ? null : result.bookingForm,
        mode: result.mode,
        urgency: result.urgency,
        sources: result.sources || [],
        disclaimer: result.disclaimer,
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

  return (
        <div className="space-y-4">
          <Card variant="outlined" padding="lg" className="flex items-center justify-between">
            <div className="flex items-center space-x-3">
              <div className="w-10 h-10 rounded-xl bg-[var(--gradient-brand-reverse)] text-white flex items-center justify-center font-bold text-base shadow-[var(--shadow-sm)]">
                <Sparkles className="w-5 h-5" />
              </div>
              <div>
                <Card.Title className="text-base font-bold text-slate-900">Trợ lý AI PetCare (demo)</Card.Title>
                <Card.Description className="text-xs text-slate-500">
                  Phân loại sơ bộ triệu chứng và giải đáp thông tin phòng khám
                </Card.Description>
              </div>
            </div>
          </Card>

          <p className="rounded-lg border border-amber-200 bg-amber-50 px-4 py-2 text-xs text-amber-900">
            Bản mô phỏng cho báo cáo môn học; nội dung chưa được bác sĩ thú y xác nhận.
          </p>

          <Card variant="outlined" className="flex flex-col h-[520px] overflow-hidden">
            {/* Quick Questions */}
            <div className="p-3 border-b border-slate-100 bg-slate-50/70 flex items-center space-x-2 overflow-x-auto text-xs">
              <span className="text-slate-400 flex-shrink-0 font-medium">Gợi ý câu hỏi:</span>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Chó con 2 tháng tuổi nên tiêm phòng mũi gì trước?')}
                className="whitespace-nowrap"
              >
                💉 Lịch tiêm phòng chó 2 tháng?
              </Button>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Mèo bị nôn bọt trắng và bỏ ăn thì phải làm sao?')}
                className="whitespace-nowrap"
              >
                🐱 Mèo nôn bọt trắng & bỏ ăn?
              </Button>
              <Button
                variant="ghost"
                size="xs"
                onClick={() => handleSendAi('Khi đưa mèo đi khám tổng quát, mình cần chuẩn bị gì?')}
                className="whitespace-nowrap"
              >
                ✨ Chuẩn bị cho buổi khám?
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
                        <span>PetCare AI</span>
                      </div>
                    )}
                    {msg.sender === 'ai' ? <AiMessageText text={msg.text} /> : <p className="whitespace-pre-wrap">{msg.text}</p>}
                    {msg.urgency && <p className={`mt-2 font-semibold ${msg.urgency === 'emergency' ? 'text-red-700' : 'text-blue-700'}`}>
                      {msg.urgency === 'emergency' ? 'Khẩn cấp' : msg.urgency === 'same_day' ? 'Nên khám trong ngày' : 'Theo dõi tại nhà'}
                    </p>}
                    {msg.sources?.length > 0 && <p className="mt-2 text-[11px] text-slate-500">Nguồn: {msg.sources.map((source, index) => {
                      const url = source.sourceUrl?.startsWith('https://') ? source.sourceUrl
                        : source.sourceFile?.startsWith('https://') ? source.sourceFile : null;
                      const label = source.header || source.sourceFile;
                      return <React.Fragment key={`${source.sourceFile}-${index}`}>
                        {index > 0 && ', '}
                        {url ? <a href={url} target="_blank" rel="noopener noreferrer" className="underline">{label}</a> : label}
                      </React.Fragment>;
                    })}</p>}
                    {msg.urgency === 'emergency' && <a className="pc-button pc-button--soft pc-button--small mt-3" href="tel:0898520760">Gọi PetCare ngay</a>}
                    {msg.bookingForm && onBookingSuggestion && <button className="pc-button pc-button--soft pc-button--small mt-3" onClick={() => onBookingSuggestion(msg.bookingForm)}>Xem lịch khám còn trống</button>}
                    {msg.mode === 'booking' && onSwitchToBooking && <button className="pc-button pc-button--soft pc-button--small mt-3" onClick={onSwitchToBooking}>Đặt lịch qua chat</button>}
                  </div>
                </div>
              ))}
              {aiLoading && (
                <div className="flex justify-start">
                  <div className="bg-[var(--color-neutral-100)] text-[var(--color-fg-tertiary)] rounded-[var(--radius-card-lg)] p-3 text-xs flex items-center space-x-2">
                    <RefreshCw className="w-3.5 h-3.5 animate-spin text-[var(--color-role-customer-main)]" />
                    <span>AI đang phân tích triệu chứng và soạn câu trả lời...</span>
                  </div>
                </div>
              )}
            </div>

            {/* Chat Input */}
            <div className="p-3 border-t border-slate-200 bg-white">
              {pets.length > 1 && <label className="mb-2 block text-xs text-slate-600">Thú cưng cần tư vấn
                <select className="ml-2 rounded border border-slate-300 p-1" value={selectedPetId} onChange={event => { setSelectedPetId(event.target.value); aiConversationId.current = null; }}>
                  <option value="">Chưa chọn</option>
                  {pets.map(pet => <option key={pet.id} value={pet.id}>{pet.name}</option>)}
                </select>
              </label>}
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  handleSendAi();
                }}
                className="flex items-center space-x-2"
              >
                <Input
                  placeholder="Hỏi AI về sức khỏe, triệu chứng của thú cưng..."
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
              <p className="mt-2 text-[11px] text-slate-500">Bản demo môn học; thông tin chỉ để tham khảo, không thay thế thăm khám và chẩn đoán của bác sĩ thú y.</p>
            </div>
          </Card>
        </div>
  );
}
