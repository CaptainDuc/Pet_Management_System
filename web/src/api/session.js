import authStorage from './authStorage';
import { authApi } from './auth';

let pendingRefresh;

function clearExpiredSession() {
  authStorage.removeItem('accessToken');
  authStorage.removeItem('refreshToken');
  authStorage.removeItem('user');
  window.dispatchEvent(new Event('petcare-auth-updated'));
}

export function refreshAccessToken(failedAccess = authStorage.getItem('accessToken')) {
  if (pendingRefresh) return pendingRefresh;
  const rotate = async () => {
  const latestAccess = authStorage.getItem('accessToken');
  if (latestAccess && latestAccess !== failedAccess) return latestAccess;
  const refreshToken = authStorage.getItem('refreshToken');
  if (!refreshToken) {
    clearExpiredSession();
    return Promise.reject(new Error('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'));
  }
  return authApi.refreshToken(refreshToken).then(session => {
    if (authStorage.getItem('refreshToken') !== refreshToken) {
      const current = authStorage.getItem('accessToken');
      if (current) return current;
      throw new Error('Phiên đăng nhập đã kết thúc. Vui lòng đăng nhập lại.');
    }
    if (!session?.accessToken) throw new Error('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.');
    authStorage.setItem('accessToken', session.accessToken);
    if (session.refreshToken) authStorage.setItem('refreshToken', session.refreshToken);
    if (session.user) authStorage.setItem('user', JSON.stringify(session.user));
    window.dispatchEvent(new Event('petcare-auth-updated'));
    return session.accessToken;
  }).catch(error => {
    if ([400, 401, 403, 422, 423].includes(error.status) && authStorage.getItem('refreshToken') === refreshToken) {
      clearExpiredSession();
    }
    throw error;
  });
  };
  // Coordinate rotating refresh tokens across tabs as well as within this page.
  pendingRefresh = (typeof navigator !== 'undefined' && navigator.locks
    ? navigator.locks.request('petcare-session-refresh', rotate) : rotate())
    .finally(() => { pendingRefresh = null; });
  return pendingRefresh;
}
