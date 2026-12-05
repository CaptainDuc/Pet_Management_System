import { create } from 'zustand';

export const useNotificationStore = create(set => ({
  unread: 0,
  setUnread: unread => set({ unread: Math.max(0, Number(unread) || 0) }),
}));
