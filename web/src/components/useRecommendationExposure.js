import { useEffect, useRef } from 'react';
import { clinicApi } from '../api/clinic';
import { displayed, optionKey, planTracking } from './recommendation';

// A tall card needs to fill at least half of the available scroll window.
function visible(card, root) {
  if (!card.isConnected || document.visibilityState !== 'visible') return false;
  const box = card.getBoundingClientRect();
  const pane = root.getBoundingClientRect();
  const top = Math.max(box.top, pane.top, 0);
  const bottom = Math.min(box.bottom, pane.bottom, window.innerHeight);
  const left = Math.max(box.left, pane.left, 0);
  const right = Math.min(box.right, pane.right, window.innerWidth);
  const height = Math.min(box.height, root.clientHeight, window.innerHeight);
  return height > 0 && right > left && bottom > top &&
    (bottom - top) * (right - left) >= height * box.width / 2 &&
    card.contains(document.elementFromPoint((left + right) / 2, (top + bottom) / 2));
}

export default function useRecommendationExposure(pane, choices, active, token, userId) {
  const storageKey = `petcare.chatDisplayed.${userId}`;
  const acknowledged = useRef(null);
  if (!acknowledged.current) {
    try { acknowledged.current = new Set(JSON.parse(sessionStorage.getItem(storageKey) || '[]')); }
    catch { acknowledged.current = new Set(); }
  }
  const inFlight = useRef(new Set());
  const attempts = useRef(new Map());
  useEffect(() => {
    const root = pane.current;
    if (!active || !root || !choices?.some(c => c.action === 'PLAN') || !window.IntersectionObserver) return;
    const sent = acknowledged.current;
    const cards = new Map();
    const intersecting = new Set();
    const timers = new Map();
    let stopped = false;

    async function record(card) {
      const option = cards.get(card);
      if (!option || stopped || !intersecting.has(card)) return;
      const key = optionKey(option);
      const count = attempts.current.get(key) || 0;
      if (sent.has(key) || inFlight.current.has(key) || timers.has(key) || count >= 3 || !visible(card, root)) return;
      inFlight.current.add(key);
      attempts.current.set(key, count + 1);
      try {
        const response = await clinicApi.displayRecommendation(token, option);
        if (!stopped && displayed(response, option)) {
          sent.add(key);
          // Only recent acknowledgements are needed to restore the last chat response.
          try { sessionStorage.setItem(storageKey, JSON.stringify([...sent].slice(-12))); }
          catch { /* Keep deduplicating this session in memory. */ }
        }
      } catch (error) {
        if (error.status >= 400 && error.status < 500) attempts.current.set(key, 3);
      } finally {
        inFlight.current.delete(key);
      }
      if (!stopped && attempts.current.get(key) < 3 && !sent.has(key)) {
        timers.set(key, setTimeout(() => {
          timers.delete(key);
          record(card);
        }, 800 * (count + 1)));
      }
    }

    const observer = new IntersectionObserver(entries => {
      for (const entry of entries) {
        if (entry.isIntersecting) {
          intersecting.add(entry.target);
          record(entry.target);
        } else intersecting.delete(entry.target);
      }
    }, { root, threshold: [0, 0.5] });
    root.querySelectorAll('[data-plan-index]').forEach(card => {
      const option = planTracking(choices[card.dataset.planIndex], choices);
      if (!option?.optionId) return;
      cards.set(card, option);
      observer.observe(card);
    });

    // The explicit root alone cannot detect window clipping or a scroll inside an oversized card.
    const check = () => intersecting.forEach(record);
    document.addEventListener('visibilitychange', check);
    window.addEventListener('scroll', check, true);
    window.addEventListener('resize', check);
    return () => {
      stopped = true;
      observer.disconnect();
      timers.forEach(clearTimeout);
      document.removeEventListener('visibilitychange', check);
      window.removeEventListener('scroll', check, true);
      window.removeEventListener('resize', check);
    };
  }, [pane, choices, active, token, storageKey]);
}
