const keys = ['accessToken', 'refreshToken', 'user'];
const privatePrefixes = ['petcare.bookingChat.', 'shop.cart.', 'petcare.chatDisplayed.', 'petcare.chatFeedback.'];

export function clearPrivateData() {
  for (const key of Object.keys(sessionStorage)) {
    if (privatePrefixes.some(prefix => key.startsWith(prefix))) sessionStorage.removeItem(key);
  }
}

export function clearSession() {
  keys.forEach(key => { localStorage.removeItem(key); sessionStorage.removeItem(key); });
  clearPrivateData();
}
const activeStorage = () => sessionStorage.getItem('accessToken') ? sessionStorage
  : localStorage.getItem('accessToken') ? localStorage
    : localStorage.getItem('rememberSession') === 'false' ? sessionStorage : localStorage;

export const rememberLogin = () => localStorage.getItem('rememberSession') !== 'false';
export function setRememberLogin(remember) {
  localStorage.setItem('rememberSession', String(remember));
  clearSession();
}

export default {
  getItem: key => activeStorage().getItem(key),
  setItem: (key, value) => activeStorage().setItem(key, value),
  removeItem: key => { localStorage.removeItem(key); sessionStorage.removeItem(key); },
};
