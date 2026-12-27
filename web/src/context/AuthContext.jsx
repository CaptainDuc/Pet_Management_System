import authStorage, { clearSession, setRememberLogin } from '../api/authStorage';
import { refreshAccessToken } from '../api/session';
import React, { createContext, useContext, useState, useEffect, useCallback } from 'react';
import { authApi } from '../api/auth';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [token, setToken] = useState(() => authStorage.getItem('accessToken') || '');
  const [refreshToken, setRefreshToken] = useState(() => authStorage.getItem('refreshToken') || '');
  const [user, setUser] = useState(() => {
    try {
      const stored = authStorage.getItem('user');
      return stored ? JSON.parse(stored) : null;
    } catch {
      return null;
    }
  });
  const [isInitializing, setIsInitializing] = useState(true);

  // Sync token state changes to localStorage
  const saveAuthSession = useCallback((authData) => {
    if (!authData) return;
    const { accessToken, refreshToken: newRefresh, user: userProfile } = authData;

    setToken(accessToken);
    authStorage.setItem('accessToken', accessToken);

    if (newRefresh) {
      setRefreshToken(newRefresh);
      authStorage.setItem('refreshToken', newRefresh);
    }

    if (userProfile) {
      setUser(userProfile);
      authStorage.setItem('user', JSON.stringify(userProfile));
    }
  }, []);

  const clearAuthSession = useCallback(() => {
    setToken('');
    setRefreshToken('');
    setUser(null);
    clearSession();
  }, []);

  useEffect(() => {
    const syncSession = event => {
      if (event.type === 'storage' && event.key && !['accessToken', 'refreshToken', 'user', 'rememberSession'].includes(event.key)) return;
      setToken(authStorage.getItem('accessToken') || '');
      setRefreshToken(authStorage.getItem('refreshToken') || '');
      try { setUser(JSON.parse(authStorage.getItem('user') || 'null')); }
      catch { setUser(null); }
    };
    window.addEventListener('storage', syncSession);
    window.addEventListener('petcare-auth-updated', syncSession);
    return () => {
      window.removeEventListener('storage', syncSession);
      window.removeEventListener('petcare-auth-updated', syncSession);
    };
  }, []);

  // Validate or fetch fresh profile on mount
  useEffect(() => {
    let isMounted = true;

    async function initAuth() {
      if (token) {
        try {
          const profile = await authApi.getProfile(token);
          if (isMounted && profile && authStorage.getItem('accessToken') === token) {
            setUser(profile);
            authStorage.setItem('user', JSON.stringify(profile));
          }
        } catch (err) {
          // An offline/backend failure must not silently sign the user out.
          if (err.status === 401 || err.status === 403) {
          if (refreshToken) {
            try {
              await refreshAccessToken(token);
            } catch (refreshError) {
              if (isMounted && [400, 401, 403, 422, 423].includes(refreshError.status) && authStorage.getItem('refreshToken') === refreshToken) clearAuthSession();
            }
          } else {
            if (isMounted && authStorage.getItem('accessToken') === token) clearAuthSession();
          }
          }
        }
      }
      if (isMounted) setIsInitializing(false);
    }

    initAuth();

    return () => {
      isMounted = false;
    };
  }, [token, refreshToken, saveAuthSession, clearAuthSession]);

  const login = async (credentials, remember = true) => {
    const authData = await authApi.login(credentials);
    setRememberLogin(remember);
    saveAuthSession(authData);
    return authData;
  };

  const register = async (payload) => {
    return authApi.register(payload);
  };

  const verifyRegistration = async (payload) => {
    const authData = await authApi.verifyRegistration(payload);
    saveAuthSession(authData);
    return authData;
  };

  const updateProfile = async (payload) => {
    const profile = await authApi.updateProfile(payload, token);
    if (authStorage.getItem('accessToken') !== token) return profile;
    setUser(profile);
    authStorage.setItem('user', JSON.stringify(profile));
    return profile;
  };

  const changePassword = async (payload) => {
    const session = await authApi.changePassword(payload, token);
    if (authStorage.getItem('accessToken') !== token) return session;
    saveAuthSession(session);
    return session;
  };

  const logout = async (logoutAll = false) => {
    const currentAccess = authStorage.getItem('accessToken');
    const currentRefresh = authStorage.getItem('refreshToken');
    clearAuthSession();
    try {
      await authApi.logout({ refreshToken: currentRefresh, logoutAll }, currentAccess);
    } catch (e) {
      console.warn('Logout request warning:', e);
      window.alert('Đã đăng xuất trên trình duyệt này. Máy chủ chưa xác nhận đóng phiên. Vui lòng kiểm tra kết nối.');
    }
  };

  const value = {
    user,
    token,
    refreshToken,
    isAuthenticated: Boolean(token && user),
    isInitializing,
    login,
    register,
    verifyRegistration,
    updateProfile,
    changePassword,
    logout,
    saveAuthSession,
  };

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
