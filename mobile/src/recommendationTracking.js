import { displayed, optionKey } from '../../web/src/components/recommendation.js';

// The chat uses a ScrollView. Card coordinates are relative to its content, including the message history.
export function createExposureTracker(post) {
  let active = false;
  let covered = false;
  let top = 0;
  let height = 0;
  const cards = new Map();
  const attempts = new Map();
  const pending = new Map();
  const timers = new Map();

  function visible(key) {
    const box = cards.get(key)?.layout;
    if (!active || covered || !box || !height || !box.height || !box.width) return false;
    const pixels = Math.min(top + height, box.y + box.height) - Math.max(top, box.y);
    return pixels >= Math.min(height, box.height) / 2;
  }

  function check(key) {
    if (!visible(key)) {
      clearTimeout(timers.get(key));
      timers.delete(key);
      return;
    }
    const count = attempts.get(key) || 0;
    if (count >= 3 || pending.has(key) || timers.has(key)) return;
    timers.set(key, setTimeout(async () => {
      timers.delete(key);
      if (!visible(key)) return;
      const { option } = cards.get(key);
      const controller = new AbortController();
      pending.set(key, controller);
      attempts.set(key, count + 1);
      try {
        const response = await post('/ai/recommendations/' + option.recommendationId + '/events',
          { eventType: 'DISPLAYED', optionId: option.optionId }, { signal: controller.signal });
        if (displayed(response, option)) attempts.set(key, 3);
      } catch (error) {
        if (error.status >= 400 && error.status < 500) attempts.set(key, 3);
      } finally {
        pending.delete(key);
        check(key);
      }
    }, count ? 800 * count : 350));
  }

  return {
    viewport(y, size) {
      top = y;
      height = size;
      cards.forEach((_, key) => check(key));
    },
    layout(option, layout) {
      const key = optionKey(option);
      if (layout) cards.set(key, { option, layout });
      else cards.delete(key);
      check(key);
    },
    cover(value) {
      covered = value;
      cards.forEach((_, key) => check(key));
    },
    enable(value) {
      active = value;
      cards.forEach((_, key) => check(key));
    },
    stop() {
      active = false;
      timers.forEach(clearTimeout);
      timers.clear();
      pending.forEach(controller => controller.abort());
      cards.clear();
    },
  };
}

export function chatRequest(reply, requestId, action, text, choiceId, draftId, tracking) {
  return { conversationId: reply?.conversationId, revision: reply?.revision, requestId, action,
    message: text?.trim() || undefined, choiceId, draftId, ...(action === 'PLAN' ? tracking : {}) };
}
