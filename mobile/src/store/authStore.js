import { create } from 'zustand';
import tokenStorage from '../tokenStorage';
import api from '../api/client';

const isCustomer = user => user?.role === 'CUSTOMER' || user?.roles?.includes('CUSTOMER');
const roleError = 'Ứng dụng chỉ dành cho khách hàng. Vui lòng dùng web cho vai trò nhân viên.';

export const useAuthStore = create((set) => ({
  user: null,
  isAuthenticated: false,
  isLoading: false,
  isReady: false,
  acceptSession: async (session, remember) => {
    if (!isCustomer(session?.user)) {
      if (session?.refreshToken) await api.post('/auth/logout', { refreshToken: session.refreshToken }).catch(() => {});
      throw new Error(roleError);
    }
    const version = await tokenStorage.setRemember(typeof remember === 'boolean' ? remember : await tokenStorage.getRemember());
    await tokenStorage.setItem('accessToken', session.accessToken, version);
    await tokenStorage.setItem('refreshToken', session.refreshToken, version);
    const { id, fullName, email, role, roles } = session.user;
    await tokenStorage.setItem('user', JSON.stringify({ id, fullName, email, role, roles }), version);
    if (version !== tokenStorage.getSessionVersion()) return;
    set({ user: session.user, isAuthenticated: true, isReady: true });
  },
  login: async (email, password, remember = true) => {
    set({ isLoading: true });
    try {
      const session = await api.post('/auth/login', { email: email.trim(), password });
      await useAuthStore.getState().acceptSession(session, remember);
    } finally { set({ isLoading: false }); }
  },
  logout: async () => {
    const version = tokenStorage.getSessionVersion();
    const refreshToken = await tokenStorage.getItem('refreshToken');
    const accessToken = await tokenStorage.getItem('accessToken');
    const ended = await tokenStorage.clearSession(version);
    if (ended === tokenStorage.getSessionVersion()) set({ user: null, isAuthenticated: false, isReady: true });
    if (refreshToken) await api.post('/auth/logout', { refreshToken }, { headers: { Authorization: `Bearer ${accessToken}` } }).catch(() => {});
  },
  restoreSession: async () => {
    const sessionVersion = tokenStorage.getSessionVersion();
    try {
      const token = await tokenStorage.getItem('accessToken');
      if (!token) return;
      const user = await api.get('/users/me');
      if (sessionVersion !== tokenStorage.getSessionVersion()) return;
      if (!isCustomer(user)) throw Object.assign(new Error(roleError), { status: 403 });
      const { id, fullName, email, role, roles } = user;
      await tokenStorage.setItem('user', JSON.stringify({ id, fullName, email, role, roles }), sessionVersion);
      if (sessionVersion !== tokenStorage.getSessionVersion()) return;
      set({ user, isAuthenticated: true });
    } catch (error) {
      if (sessionVersion !== tokenStorage.getSessionVersion()) return;
      if ([400, 401, 403, 422, 423].includes(error.status)) {
        const ended = await tokenStorage.clearSession(sessionVersion);
        if (ended === tokenStorage.getSessionVersion()) set({ user: null, isAuthenticated: false });
      } else {
        // Keep a remembered customer session during a temporary network/server failure.
        try {
          const user = JSON.parse(await tokenStorage.getItem('user'));
          if (isCustomer(user)) set({ user, isAuthenticated: true });
        } catch { /* No cached profile; the next restore can retry the retained tokens. */ }
      }
    } finally { set({ isReady: true }); }
  },
}));
