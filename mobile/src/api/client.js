import axios from 'axios';
import Constants from 'expo-constants';
import { Platform } from 'react-native';
import tokenStorage from '../tokenStorage';

// In Expo Go, Metro and the local API gateway run on the same computer.
const metroHost = __DEV__ ? Constants.expoConfig?.hostUri?.split(':')[0] : undefined;
const isLanAddress = /^(?:10\.\d{1,3}|192\.168|172\.(?:1[6-9]|2\d|3[01]))(?:\.\d{1,3}){2}$/.test(metroHost);
const host = isLanAddress ? metroHost : (Platform.OS === 'android' ? '10.0.2.2' : 'localhost');
export const API_URL = process.env.EXPO_PUBLIC_API_URL || `http://${host}:8000/api/v1`;
const api = axios.create({ baseURL: API_URL, timeout: 12000 });
let refreshing;
const changedSession = () => Object.assign(new Error('Phiên đăng nhập đã thay đổi. Vui lòng thử lại.'), { status: 0 });
const sessionChanged = config => config?._sessionVersion !== undefined && config._sessionVersion !== tokenStorage.getSessionVersion();

api.interceptors.request.use(async config => {
  if (config.url?.startsWith('/auth/') && config.url !== '/auth/logout') return config;
  if (sessionChanged(config)) return Promise.reject(changedSession());
  config._sessionVersion = tokenStorage.getSessionVersion();
  const token = await tokenStorage.getItem('accessToken');
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

api.interceptors.response.use(
  response => sessionChanged(response.config) ? Promise.reject(changedSession()) : response.data?.data !== undefined ? response.data.data : response.data,
  async error => {
    if (sessionChanged(error.config)) return Promise.reject(changedSession());
    if (error.response?.status === 401 && !error.config?._retried && !error.config?.url?.startsWith('/auth/')) {
      const refreshToken = await tokenStorage.getItem('refreshToken');
      if (refreshToken) {
        try {
          refreshing ||= (async () => {
            const response = await axios.post(`${API_URL}/auth/refresh`, { refreshToken });
            const session = response.data.data;
            const currentRefresh = await tokenStorage.getItem('refreshToken');
            if (sessionChanged(error.config) || (currentRefresh !== refreshToken && currentRefresh !== session.refreshToken)) throw changedSession();
            if (session?.user?.role !== 'CUSTOMER' && !session?.user?.roles?.includes('CUSTOMER')) throw Object.assign(new Error('Vai trò này không dùng được ứng dụng.'), { status: 403 });
            await tokenStorage.setItem('accessToken', session.accessToken, error.config._sessionVersion);
            await tokenStorage.setItem('refreshToken', session.refreshToken, error.config._sessionVersion);
            return session;
          })().finally(() => { refreshing = null; });
          const session = await refreshing;
          if (sessionChanged(error.config)) throw changedSession();
          error.config._retried = true;
          error.config.headers.Authorization = `Bearer ${session.accessToken}`;
          return api(error.config);
        } catch (refreshError) {
          const status = refreshError.response?.status || refreshError.status;
          if (![400, 401, 403, 422, 423].includes(status)) {
            return Promise.reject(Object.assign(new Error('Chưa thể khôi phục phiên. Kiểm tra kết nối và thử lại.'), { status }));
          }
        }
      }
    }
    if (error.response?.status === 401 && !error.config?.url?.startsWith('/auth/')) {
      if (sessionChanged(error.config)) return Promise.reject(changedSession());
      const ended = await tokenStorage.clearSession(error.config?._sessionVersion);
      const { useAuthStore } = await import('../store/authStore');
      if (ended === tokenStorage.getSessionVersion()) useAuthStore.setState({ user: null, isAuthenticated: false });
    }
    const message = error.response?.data?.message || (error.response ? `Yêu cầu thất bại (HTTP ${error.response.status})` : 'Không kết nối được máy chủ. Kiểm tra mạng và địa chỉ API.');
    return Promise.reject(Object.assign(new Error(message), { status: error.response?.status }));
  },
);

export const rows = value => Array.isArray(value) ? value : value?.content || [];
export default api;
