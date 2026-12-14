const keys = ['accessToken', 'refreshToken', 'user'];
const activeStorage = () => sessionStorage.getItem('accessToken') ? sessionStorage
  : localStorage.getItem('accessToken') ? localStorage
    : localStorage.getItem('rememberSession') === 'false' ? sessionStorage : localStorage;

export const rememberLogin = () => localStorage.getItem('rememberSession') !== 'false';
export function setRememberLogin(remember) {
  localStorage.setItem('rememberSession', String(remember));
  keys.forEach(key => { localStorage.removeItem(key); sessionStorage.removeItem(key); });
}

export default {
  getItem: key => activeStorage().getItem(key),
  setItem: (key, value) => activeStorage().setItem(key, value),
  removeItem: key => { localStorage.removeItem(key); sessionStorage.removeItem(key); },
};
