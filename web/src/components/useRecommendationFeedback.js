import { useEffect, useRef, useState } from 'react';
import { clinicApi } from '../api/clinic';
import { feedbackFailure, feedbackReceived, learningResult, mergePrompts } from './recommendation';

function dismissedPrompts(storageKey) {
  try {
    const stored = JSON.parse(sessionStorage.getItem(storageKey) || '{}');
    return Object.fromEntries(Object.entries(stored).filter(([, deadline]) => deadline > Date.now()));
  } catch { return {}; }
}

// BookingChat is keyed by user ID. Only dismissed option keys and their deadlines survive a reload.
export default function useRecommendationFeedback(userId, token) {
  const storageKey = `petcare.chatFeedback.${userId}`;
  const dismissed = useRef(null);
  if (!dismissed.current) dismissed.current = dismissedPrompts(storageKey);
  const [queue, setQueue] = useState([]);
  const [expanded, setExpanded] = useState(false);
  const [notice, setNotice] = useState('');
  const [learning, setLearning] = useState(null);
  const inFlight = useRef(new Set());
  const active = queue[0];

  function saveDismissals() {
    try {
      const stored = dismissed.current;
      for (const key of Object.keys(stored)) if (stored[key] <= Date.now()) delete stored[key];
      if (Object.keys(stored).length) sessionStorage.setItem(storageKey, JSON.stringify(stored));
      else sessionStorage.removeItem(storageKey);
    } catch { /* In-memory dismissals still work when storage is unavailable. */ }
  }
  useEffect(saveDismissals, [storageKey]);

  function receive(reply, snapshot) {
    const now = Date.now();
    const closed = dismissed.current;
    setQueue(old => mergePrompts(old, reply, closed, snapshot, now));
    if (snapshot || reply.feedbackPrompt || reply.stage !== 'DATE') {
      setExpanded(!!reply.feedbackPrompt);
      setNotice('');
      setLearning(null);
    }
  }

  useEffect(() => {
    const next = Math.min(...queue.filter(item => !item.sending).map(item => item.deadline));
    if (!Number.isFinite(next)) return;
    const expire = () => {
      const now = Date.now();
      if (next > now) return;
      if (!active.sending && active.deadline <= now) {
        setNotice('Thời hạn phản hồi đã kết thúc.');
        setExpanded(false);
      }
      setQueue(old => old.filter(item => item.sending || item.deadline > now));
    };
    const timer = setTimeout(expire, Math.max(0, Math.min(2147483647, next - Date.now())));
    document.addEventListener('visibilitychange', expire);
    return () => {
      clearTimeout(timer);
      document.removeEventListener('visibilitychange', expire);
    };
  }, [queue]);

  function update(changes) {
    setQueue(old => old.map(item => item.key === active.key ? { ...item, ...changes } : item));
  }

  function finish(message = '') {
    if (inFlight.current.has(active.recommendationId)) return;
    dismissed.current = { ...dismissed.current, [active.key]: active.deadline };
    saveDismissals();
    setQueue(old => old.filter(item => item.key !== active.key));
    setExpanded(false);
    setNotice(message);
  }

  function toggle(reason) {
    if (active.retry || active.sending) return;
    const { reasons } = active;
    update({ error: '', reasons: reasons.includes(reason) ? reasons.filter(value => value !== reason) : [...reasons, reason] });
  }

  async function submit() {
    if (!active?.reasons.length || active.sending || inFlight.current.has(active.recommendationId)) return;
    if (active.deadline <= Date.now()) return finish('Thời hạn phản hồi đã kết thúc.');
    inFlight.current.add(active.recommendationId);
    update({ sending: true, error: '' });
    let result;
    try {
      const response = await clinicApi.submitRecommendationFeedback(token, active);
      result = feedbackReceived(response, active)
        ? { notice: 'Đã ghi nhận phản hồi của bạn.', learning: learningResult(response) } : feedbackFailure({});
    } catch (error) {
      result = feedbackFailure(error);
    } finally {
      inFlight.current.delete(active.recommendationId);
    }
    // A disabled feature or lost permission affects every prompt. Recheck on the next GET/START.
    if (result.clear) {
      setQueue([]);
      setExpanded(false);
      setNotice(result.notice);
    } else if (result.notice) {
      finish(result.learning ? '' : result.notice);
      setLearning(result.learning || null);
    } else update({ sending: false, retry: false, ...result });
  }

  function next() {
    setQueue(old => old.length > 1 ? [...old.slice(1), old[0]] : old);
    setNotice('');
  }

  return { receive, active, count: queue.length, expanded, setExpanded, notice, toggle, submit, next, skip: () => finish(),
    learning, closeLearning: () => setLearning(null) };
}
