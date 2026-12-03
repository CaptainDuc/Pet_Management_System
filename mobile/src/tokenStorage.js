import { Platform } from 'react-native';
import AsyncStorage from '@react-native-async-storage/async-storage';
import * as SecureStore from 'expo-secure-store';

const persistent = Platform.OS === 'web' ? AsyncStorage : {
  getItem: SecureStore.getItemAsync,
  setItem: SecureStore.setItemAsync,
  removeItem: SecureStore.deleteItemAsync,
};
// Native temporary sessions last for this process; web sessions last for this tab.
const memory = new Map();
const temporary = Platform.OS === 'web' ? {
  getItem: async key => sessionStorage.getItem(key),
  setItem: async (key, value) => sessionStorage.setItem(key, value),
  removeItem: async key => sessionStorage.removeItem(key),
} : {
  getItem: async key => memory.get(key) ?? null,
  setItem: async (key, value) => { memory.set(key, value); },
  removeItem: async key => { memory.delete(key); },
};
let remember;
let sessionVersion = 0;
let writes = Promise.resolve();
const mutate = operation => {
  const task = writes.then(operation);
  writes = task.catch(() => {});
  return task;
};
const readRemember = async () => {
  if (remember === undefined) remember = (await persistent.getItem('rememberSession')) !== 'false';
  return remember;
};
const clearValues = async () => {
  for (const key of ['accessToken', 'refreshToken', 'user']) {
    await persistent.removeItem(key);
    await temporary.removeItem(key);
  }
};
const staleSession = () => Object.assign(new Error('Phiên đăng nhập đã thay đổi.'), { status: 0 });

export default {
  getRemember: async () => { await writes; return readRemember(); },
  getSessionVersion: () => sessionVersion,
  setRemember: value => {
    const version = ++sessionVersion;
    return mutate(async () => {
      if (version !== sessionVersion) throw staleSession();
      remember = value;
      await persistent.setItem('rememberSession', String(value));
      await clearValues();
      return version;
    });
  },
  clearSession: (expectedVersion = sessionVersion) => {
    if (expectedVersion !== sessionVersion) return Promise.resolve();
    const version = ++sessionVersion;
    return mutate(async () => {
      if (version !== sessionVersion) return;
      await clearValues();
      return version;
    });
  },
  getItem: async key => {
    await writes;
    return (await readRemember() ? persistent : temporary).getItem(key);
  },
  setItem: (key, value, expectedVersion = sessionVersion) => mutate(async () => {
    if (expectedVersion !== sessionVersion) throw staleSession();
    await (await readRemember() ? persistent : temporary).setItem(key, value);
  }),
  removeItem: key => {
    sessionVersion++;
    return mutate(async () => { await persistent.removeItem(key); await temporary.removeItem(key); });
  },
};
