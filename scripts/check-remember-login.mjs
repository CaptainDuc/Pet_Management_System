import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';

function storage() {
  const values = new Map();
  return { getItem: key => values.get(key) ?? null, setItem: (key, value) => { values.set(key, String(value)); }, removeItem: key => { values.delete(key); }, clear: () => values.clear() };
}
Object.defineProperty(globalThis, 'localStorage', { value: storage(), configurable: true });
Object.defineProperty(globalThis, 'sessionStorage', { value: storage(), configurable: true });
const { default: browser, clearSession, rememberLogin, setRememberLogin } = await import('../web/src/api/authStorage.js');
assert.equal(rememberLogin(), true);
browser.setItem('accessToken', 'remembered-access');
browser.setItem('refreshToken', 'remembered-refresh');
assert.equal(localStorage.getItem('accessToken'), 'remembered-access');
setRememberLogin(false);
assert.equal(localStorage.getItem('accessToken'), null);
browser.setItem('accessToken', 'temporary-access');
browser.setItem('refreshToken', 'rotated-refresh');
browser.setItem('user', JSON.stringify({ role: 'CUSTOMER' }));
assert.equal(sessionStorage.getItem('refreshToken'), 'rotated-refresh');
assert.equal(localStorage.getItem('refreshToken'), null);
assert.equal(browser.getItem('accessToken'), 'temporary-access');
sessionStorage.clear();
assert.equal(browser.getItem('accessToken'), null, 'temporary browser session ends with its storage');
setRememberLogin(true);
browser.setItem('accessToken', 'next-access');
browser.setItem('refreshToken', 'next-refresh');
for (const key of ['accessToken', 'refreshToken', 'user']) browser.removeItem(key);
assert.equal(localStorage.getItem('accessToken'), null);
assert.equal(sessionStorage.getItem('accessToken'), null);

const mobileSource = await readFile(new URL('../mobile/src/tokenStorage.js', import.meta.url), 'utf8');
let sequence = 0;
async function mobileStore(platform, persistent) {
  globalThis.rememberTest = { Platform: { OS: platform }, persistent };
  const source = mobileSource
    .replace("import { Platform } from 'react-native';", 'const Platform = globalThis.rememberTest.Platform;')
    .replace("import AsyncStorage from '@react-native-async-storage/async-storage';", "const AsyncStorage = Platform.OS === 'web' ? globalThis.rememberTest.persistent : {};")
    .replace("import * as SecureStore from 'expo-secure-store';", "const store = globalThis.rememberTest.persistent; const SecureStore = Platform.OS === 'web' ? {} : { getItemAsync: store.getItem, setItemAsync: store.setItem, deleteItemAsync: store.removeItem };");
  return (await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}#${++sequence}`)).default;
}
for (const platform of ['android', 'ios', 'web']) {
  const persistent = storage();
  sessionStorage.clear();
  let mobile = await mobileStore(platform, persistent);
  await mobile.setRemember(true);
  await mobile.setItem('accessToken', 'saved');
  mobile = await mobileStore(platform, persistent);
  assert.equal(await mobile.getItem('accessToken'), 'saved', platform + ' restores remembered token');
  await mobile.setRemember(false);
  await mobile.setItem('accessToken', 'temporary');
  await mobile.setItem('refreshToken', 'temporary-refresh');
  assert.equal(persistent.getItem('accessToken'), null);
  assert.equal(await mobile.getItem('accessToken'), 'temporary');
  mobile = await mobileStore(platform, persistent);
  assert.equal(await mobile.getItem('accessToken'), platform === 'web' ? 'temporary' : null);
  sessionStorage.clear();
  assert.equal(await mobile.getItem('accessToken'), null);
  await mobile.setRemember(true);
  await mobile.setItem('accessToken', 'saved-again');
  await mobile.removeItem('accessToken');
  assert.equal(persistent.getItem('accessToken'), null);
}

// Exercise the actual customer store with an in-memory Zustand/API boundary.
const storeSource = await readFile(new URL('../mobile/src/store/authStore.js', import.meta.url), 'utf8');
const disk = storage();
const tokens = await mobileStore('android', disk);
const customer = { id: 'customer-id', role: 'CUSTOMER', fullName: 'Customer', email: 'customer@example.invalid', avatarUrl: 'data:image/large-avatar' };
let failure, logoutCalls = 0;
const api = { get: async () => { if (failure) throw failure; return customer; }, post: async path => { if (path === '/auth/logout') logoutCalls++; } };
async function customerStore() {
  globalThis.rememberStoreTest = { tokens, api };
  const source = storeSource.replace("import { create } from 'zustand';", `const create = init => { let state; const update = value => { state = { ...state, ...value }; }; state = init(update); return { getState: () => state, setState: update }; };`)
    .replace("import tokenStorage from '../tokenStorage';", 'const tokenStorage = globalThis.rememberStoreTest.tokens;')
    .replace("import api from '../api/client';", 'const api = globalThis.rememberStoreTest.api;');
  return (await import(`data:text/javascript;base64,${Buffer.from(source).toString('base64')}#${++sequence}`)).useAuthStore;
}
let auth = await customerStore();
await auth.getState().acceptSession({ user: customer, accessToken: 'access', refreshToken: 'refresh' }, true);
assert.equal(JSON.parse(disk.getItem('user')).avatarUrl, undefined, 'large avatars must not fill SecureStore');
failure = Object.assign(new Error('offline'), { status: 0 });
auth = await customerStore();
await auth.getState().restoreSession();
assert.equal(auth.getState().isAuthenticated, true, 'offline restore retains cached customer');
assert.equal(await tokens.getItem('refreshToken'), 'refresh');
failure = Object.assign(new Error('expired'), { status: 401 });
await auth.getState().restoreSession();
assert.equal(auth.getState().isAuthenticated, false);
assert.equal(await tokens.getItem('accessToken'), null);
await assert.rejects(auth.getState().acceptSession({ user: { role: 'STAFF' }, accessToken: 'staff-access', refreshToken: 'staff-refresh' }, true), /chỉ dành cho khách hàng/);
assert.equal(logoutCalls, 1, 'rejected staff login revokes its new session');
assert.equal(await tokens.getItem('accessToken'), null);
console.log('PASS: browser/native remembered and temporary sessions, token rotation destination, logout cleanup, offline customer restore, expired-session cleanup and staff rejection.');

// Separate modules model two tabs; a serialized lock models the browser Web Locks API.
let queue = Promise.resolve();
Object.defineProperty(globalThis, 'navigator', { configurable: true, value: { locks: { request: (_name, run) => {
  const next = queue.then(run); queue = next.catch(() => {}); return next;
} } } });
globalThis.window = { dispatchEvent() {} };
let rotations = 0, release;
const refreshApi = { refreshToken: async () => {
  rotations++;
  if (release) await new Promise(resolve => { release.resolve = resolve; });
  return { accessToken: 'rotated-access', refreshToken: 'rotated-refresh', user: customer };
} };
globalThis.refreshTest = { storage: browser, clearSession, api: refreshApi };
const refreshSource = (await readFile(new URL('../web/src/api/session.js', import.meta.url), 'utf8'))
  .replace("import authStorage, { clearSession } from './authStorage';", 'const { storage: authStorage, clearSession } = globalThis.refreshTest;')
  .replace("import { authApi } from './auth';", 'const authApi = globalThis.refreshTest.api;');
async function refresher() { return import(`data:text/javascript;base64,${Buffer.from(refreshSource).toString('base64')}#${++sequence}`); }
setRememberLogin(true);
browser.setItem('accessToken', 'expired'); browser.setItem('refreshToken', 'old-refresh');
const tabA = await refresher(), tabB = await refresher();
assert.deepEqual(await Promise.all([tabA.refreshAccessToken('expired'), tabB.refreshAccessToken('expired')]), ['rotated-access', 'rotated-access']);
assert.equal(rotations, 1, 'two tabs must rotate a shared token only once');
browser.setItem('accessToken', 'expired-again'); browser.setItem('refreshToken', 'old-refresh-again');
release = {};
const pendingRotation = tabA.refreshAccessToken('expired-again');
await new Promise(resolve => setTimeout(resolve, 0));
for (const key of ['accessToken', 'refreshToken', 'user']) browser.removeItem(key);
release.resolve();
await assert.rejects(pendingRotation, /kết thúc/);
assert.equal(browser.getItem('accessToken'), null, 'a late refresh must not resurrect a logged-out session');
console.log('PASS: concurrent-tab rotation and logout during pending refresh.');

// Run the mobile response interceptor against delayed HTTP responses.
const handlers = {};
let resolveRefresh, refreshStarted, retries = 0, mobileRotations = 0;
const axiosMock = {
  create: () => Object.assign(async config => { retries++; return config; }, { interceptors: {
    request: { use: run => { handlers.request = run; } },
    response: { use: (ok, fail) => { handlers.ok = ok; handlers.fail = fail; } },
  } }),
  post: () => { mobileRotations++; refreshStarted = true; return new Promise(resolve => { resolveRefresh = resolve; }); },
};
globalThis.nativeRefreshTest = { tokens, axios: axiosMock };
const clientSource = (await readFile(new URL('../mobile/src/api/client.js', import.meta.url), 'utf8'))
  .replace("import Constants from 'expo-constants';", "const Constants = { expoConfig: {} }; const __DEV__ = false;")
  .replace("import axios from 'axios';", 'const axios = globalThis.nativeRefreshTest.axios;')
  .replace("import { Platform } from 'react-native';", "const Platform = { OS: 'android' };")
  .replace("import tokenStorage from '../tokenStorage';", 'const tokenStorage = globalThis.nativeRefreshTest.tokens;')
  .replace("await import('../store/authStore')", '({ useAuthStore: { setState() {} } })');
await import(`data:text/javascript;base64,${Buffer.from(clientSource).toString('base64')}#${++sequence}`);
await tokens.setRemember(true);
await tokens.setItem('accessToken', 'stale-access');
assert.equal((await handlers.request({ url: '/auth/login', headers: {} })).headers.Authorization, undefined, 'login must not send a stale bearer token');
assert.equal((await handlers.request({ url: '/auth/logout', headers: {} })).headers.Authorization, 'Bearer stale-access', 'logout remains authenticated');
const oldSession = { accessToken: 'old-access', refreshToken: 'old-refresh' };
const rotatedSession = { user: customer, accessToken: 'late-access', refreshToken: 'late-refresh' };
async function delayed401() {
  refreshStarted = false;
  await tokens.setRemember(true);
  for (const [key, value] of Object.entries(oldSession)) await tokens.setItem(key, value);
  const config = await handlers.request({ url: '/users/me', headers: {} });
  const response = handlers.fail({ response: { status: 401 }, config });
  response.catch(() => {});
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.equal(refreshStarted, true);
  return { config, response };
}
let delayed = await delayed401();
for (const key of ['accessToken', 'refreshToken', 'user']) await tokens.removeItem(key);
resolveRefresh({ data: { data: rotatedSession } });
await assert.rejects(delayed.response);
assert.equal(await tokens.getItem('accessToken'), null, 'late native refresh after logout must not save tokens');
delayed = await delayed401();
await tokens.setRemember(false);
await tokens.setItem('accessToken', 'new-login-access');
await tokens.setItem('refreshToken', 'new-login-refresh');
resolveRefresh({ data: { data: rotatedSession } });
await assert.rejects(delayed.response);
assert.equal(await tokens.getItem('accessToken'), 'new-login-access', 'late native refresh must not replace a new login');
await assert.rejects(handlers.fail({ response: { status: 401 }, config: delayed.config }));
assert.equal(await tokens.getItem('refreshToken'), 'new-login-refresh', 'stale 401 must not erase a new session');
await assert.rejects(handlers.ok({ config: delayed.config, data: { data: customer } }));
assert.equal(retries, 0, 'old requests must not retry as the new account');
console.log('PASS: mobile delayed refresh after logout/new login and stale success/401 response guards.');

for (const action of ['logout', 'new-login']) {
  const physical = storage();
  let writing, finishWrite;
  const startedWrite = new Promise(resolve => { writing = resolve; });
  const slowDisk = { ...physical, setItem: async (key, value) => {
    if (key === 'accessToken' && value === rotatedSession.accessToken) {
      await new Promise(resolve => { finishWrite = resolve; writing(); });
    }
    physical.setItem(key, value);
  } };
  const slowTokens = await mobileStore('android', slowDisk);
  globalThis.nativeRefreshTest = { tokens: slowTokens, axios: axiosMock };
  await import(`data:text/javascript;base64,${Buffer.from(clientSource).toString('base64')}#${++sequence}`);
  await slowTokens.setRemember(true);
  await slowTokens.setItem('accessToken', oldSession.accessToken);
  await slowTokens.setItem('refreshToken', oldSession.refreshToken);
  const config = await handlers.request({ url: '/users/me', headers: {} });
  const response = handlers.fail({ response: { status: 401 }, config }); response.catch(() => {});
  await new Promise(resolve => setTimeout(resolve, 0));
  resolveRefresh({ data: { data: rotatedSession } });
  await startedWrite;
  const transition = action === 'logout' ? slowTokens.clearSession() : slowTokens.setRemember(true).then(async version => {
    await slowTokens.setItem('accessToken', 'replacement-access', version);
    await slowTokens.setItem('refreshToken', 'replacement-refresh', version);
  });
  finishWrite();
  await transition;
  await assert.rejects(response);
  assert.equal(await slowTokens.getItem('accessToken'), action === 'logout' ? null : 'replacement-access', action + ' must win over a pending physical SecureStore write');
  assert.equal(await slowTokens.getItem('refreshToken'), action === 'logout' ? null : 'replacement-refresh');
}
console.log('PASS: asynchronous SecureStore write overlapping logout and new login; latest session wins.');

// Concurrent expired requests share rotation until both tokens have been saved.
globalThis.nativeRefreshTest = { tokens, axios: axiosMock };
await import(`data:text/javascript;base64,${Buffer.from(clientSource).toString('base64')}#${++sequence}`);
delayed = await delayed401();
const beforeConcurrent = mobileRotations;
const secondConfig = await handlers.request({ url: '/pets', headers: {} });
const concurrentResponse = handlers.fail({ response: { status: 401 }, config: secondConfig });
await new Promise(resolve => setTimeout(resolve, 0));
assert.equal(mobileRotations, beforeConcurrent, 'concurrent requests must share the refresh');
resolveRefresh({ data: { data: rotatedSession } });
await Promise.all([delayed.response, concurrentResponse]);
assert.equal(await tokens.getItem('accessToken'), rotatedSession.accessToken);
assert.equal(await tokens.getItem('refreshToken'), rotatedSession.refreshToken);
console.log('PASS: concurrent mobile requests share token rotation and persistence.');
