import { useEffect, useRef, useState } from 'react';
import { AppState, Pressable, Text, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { feedbackFailure, feedbackReceived, mergePrompts } from '../../web/src/components/recommendation';
import api from './api/client';
import { C, S, dateLabel } from './theme';
import { Button } from './ui';

const reasons = [
  ['LOW_PRICE', 'Giá phù hợp'],
  ['SHORT_DURATION', 'Thời gian thực hiện ngắn'],
  ['FAMILIAR_SERVICE', 'Dịch vụ quen thuộc'],
];

// Mounted inside the customer-keyed navigator. Only the server restores pending choices.
export function useFeedback() {
  const [queue, setQueue] = useState([]);
  const [expanded, setExpanded] = useState(false);
  const [notice, setNotice] = useState('');
  const dismissed = useRef({});
  const pending = useRef(new Map());
  const active = queue[0];

  function receive(reply, snapshot) {
    const now = Date.now();
    const hidden = dismissed.current;
    setQueue(old => mergePrompts(old, reply, hidden, snapshot, now));
    if (reply.feedbackPrompt) {
      setExpanded(true);
      setNotice('');
    } else if (snapshot) setExpanded(false);
  }

  useEffect(() => () => pending.current.forEach(controller => controller.abort()), []);
  useEffect(() => {
    const deadline = Math.min(...queue.filter(item => !item.sending).map(item => item.deadline));
    if (!Number.isFinite(deadline)) return;
    let timer;
    const expire = () => {
      clearTimeout(timer);
      const now = Date.now();
      if (deadline > now) {
        timer = setTimeout(expire, Math.min(2147483647, deadline - now));
        return;
      }
      if (!active.sending && active.deadline <= now) {
        setNotice('Thời hạn phản hồi đã kết thúc.');
        setExpanded(false);
      }
      setQueue(old => old.filter(item => item.sending || item.deadline > now));
    };
    expire();
    const listener = AppState.addEventListener('change', state => { if (state === 'active') expire(); });
    return () => { clearTimeout(timer); listener.remove(); };
  }, [queue]);

  function finish(message = '') {
    if (pending.current.has(active.key)) return;
    dismissed.current = { ...dismissed.current, [active.key]: active.deadline };
    setQueue(old => old.filter(item => item.key !== active.key));
    setExpanded(false);
    setNotice(message);
  }

  function update(change) {
    setQueue(old => old.map(item => item.key === active.key ? { ...item, ...change(item) } : item));
  }

  function toggle(reason) {
    if (active.retry || active.sending) return;
    update(({ reasons }) => ({ error: '', reasons: reasons.includes(reason)
      ? reasons.filter(value => value !== reason) : [...reasons, reason] }));
  }

  async function submit() {
    if (!active?.reasons.length || pending.current.has(active.key)) return;
    if (active.deadline <= Date.now()) return finish('Thời hạn phản hồi đã kết thúc.');
    const controller = new AbortController();
    pending.current.set(active.key, controller);
    update(() => ({ sending: true, error: '' }));
    let result;
    try {
      const response = await api.post('/ai/recommendations/' + active.recommendationId + '/feedback',
        { optionId: active.optionId, reasons: active.reasons }, { signal: controller.signal });
      result = feedbackReceived(response, active)
        ? { notice: 'Đã ghi nhận phản hồi của bạn.' } : feedbackFailure({});
    } catch (error) {
      result = feedbackFailure(error);
    } finally {
      pending.current.delete(active.key);
    }
    if (controller.signal.aborted) return;
    if (result.clear) {
      setQueue([]);
      setExpanded(false);
      setNotice(result.notice);
    } else if (result.notice) finish(result.notice);
    else update(() => ({ sending: false, retry: false, ...result }));
  }

  function next() {
    setQueue(old => old.length > 1 ? [...old.slice(1), old[0]] : old);
    setNotice('');
  }
  return { receive, active, expanded, setExpanded, notice, count: queue.length, toggle, submit, skip: () => finish(), next };
}

export function RecommendationFeedback({ feedback }) {
  const { active, expanded, setExpanded, count, notice, toggle, skip, next, submit } = feedback;
  if (!active && !notice) return null;
  return <View style={{ gap: 10 }}>
    {!!notice && <Text accessibilityLiveRegion="polite" style={S.body}>{notice}</Text>}
    {active && (!expanded
      ? <Button title={`Phản hồi về gợi ý (${count})`} secondary onPress={() => setExpanded(true)} />
      : <View style={S.card}>
        <Text accessibilityRole="header" style={S.heading}>Vì sao bạn chọn phương án này?</Text>
        <Text style={S.body}>Bạn có thể chọn nhiều lý do hoặc bỏ qua. Hạn gửi {dateLabel(active.feedbackDeadline)}.</Text>
        {reasons.map(([value, label]) => {
          const checked = active.reasons.includes(value);
          return <Pressable key={value} accessibilityRole="checkbox" accessibilityLabel={label}
            accessibilityState={{ checked, disabled: active.sending || active.retry }}
            disabled={active.sending || active.retry} onPress={() => toggle(value)}
            style={[S.chip, checked && S.chipSelected, { flexDirection: 'row', alignItems: 'center', gap: 10 }]}>
            <View style={{ width: 18, height: 18, borderRadius: 5, borderWidth: 2, borderColor: C.muted,
              backgroundColor: checked ? C.navy : C.white, alignItems: 'center', justifyContent: 'center' }}>
              {checked && <Ionicons name="checkmark" size={14} color={C.white} />}
            </View>
            <Text style={[S.body, { flex: 1, color: C.navy }]}>{label}</Text>
          </Pressable>;
        })}
        {!!active.error && <Text accessibilityRole="alert" style={S.error}>{active.error}</Text>}
        <Button title={active.sending ? 'Đang gửi…' : active.retry ? 'Thử lại' : 'Gửi phản hồi'}
          disabled={active.sending || !active.reasons.length} onPress={submit} />
        <View style={[S.row, { flexWrap: 'wrap' }]}>
          <Button title="Bỏ qua" secondary disabled={active.sending} onPress={skip} />
          <Button title="Thu gọn" secondary onPress={() => setExpanded(false)} />
        </View>
        {count > 1 && <Button secondary title={`Phản hồi tiếp theo (còn ${count - 1})`} disabled={active.sending} onPress={next} />}
      </View>)}
  </View>;
}
