import { Platform, StyleSheet } from 'react-native';

export const C = {
  navy: '#273172', sky: '#49B3F4', peach: '#FFBC7D',
  ground: '#F3F8FE', white: '#FFFFFF', text: '#273172', muted: '#51617D',
  border: '#DCE5F0', selected: '#EAF5FE', danger: '#B42318',
  peachLight: '#FFF1E4', mutedLight: '#62718B',
  navyPressed: '#354490',
};
export const F = { body: 'NunitoSans', bold: 'NunitoSansBold', heading: 'FiraSansBold', display: 'FiraSansExtraBold' };
export const S = StyleSheet.create({
  screen: { flex: 1, backgroundColor: C.ground },
  content: { padding: 20, paddingTop: 26, paddingBottom: 36, gap: 20, width: '100%', maxWidth: 1120, alignSelf: 'center' },
  title: { color: C.navy, fontFamily: F.display, fontSize: 26, lineHeight: 34, letterSpacing: -.5 },
  subtitle: { color: C.mutedLight, fontFamily: F.body, fontSize: 14, lineHeight: 23 },
  heading: { color: C.navy, fontFamily: F.heading, fontSize: 20, lineHeight: 27 },
  card: { backgroundColor: C.white, borderRadius: 22, padding: 20, borderWidth: 1, borderColor: C.border, gap: 12,
    ...Platform.select({ web: { boxShadow: '0 5px 20px -18px rgba(39,49,114,0.3)' }, default: { shadowColor: C.navy, shadowOffset: { width: 0, height: 3 }, shadowOpacity: .04, shadowRadius: 10, elevation: 1 } }) },
  row: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 12 },
  label: { color: C.navy, fontFamily: F.bold, fontSize: 13, lineHeight: 20 },
  body: { color: C.muted, fontFamily: F.body, fontSize: 14, lineHeight: 23 },
  input: { borderWidth: 1, borderColor: C.border, backgroundColor: C.white, color: C.text, borderRadius: 11, minHeight: 50, paddingHorizontal: 14, paddingVertical: 12, fontFamily: F.body, fontSize: 16 },
  button: { backgroundColor: C.navy, borderRadius: 100, minHeight: 50, justifyContent: 'center', alignItems: 'center', paddingHorizontal: 20, paddingVertical: 12 },
  buttonText: { color: C.white, fontFamily: F.bold, fontSize: 15, textAlign: 'center', flexShrink: 1 },
  secondary: { backgroundColor: C.selected, borderRadius: 100, minHeight: 48, justifyContent: 'center', alignItems: 'center', paddingHorizontal: 18, paddingVertical: 11 },
  secondaryText: { color: C.navy, fontFamily: F.bold, fontSize: 14, textAlign: 'center', flexShrink: 1 },
  error: { color: C.danger, fontFamily: F.body, fontSize: 14, lineHeight: 22 },
  chip: { paddingHorizontal: 15, paddingVertical: 12, minHeight: 48, justifyContent: 'center', borderWidth: 1, borderColor: C.border, borderRadius: 13, backgroundColor: C.white },
  chipSelected: { borderColor: C.sky, backgroundColor: C.selected },
  empty: { backgroundColor: C.white, borderRadius: 22, borderWidth: 1.5, borderStyle: 'dashed', borderColor: C.border, padding: 24, gap: 14, alignItems: 'center' },
  pressed: { backgroundColor: C.navyPressed, ...Platform.select({ web: { boxShadow: '0 6px 18px -10px rgba(39,49,114,0.5)' }, default: { shadowColor: C.navy, shadowOffset: { width: 0, height: 3 }, shadowOpacity: .15, shadowRadius: 8, elevation: 2 } }) },
});

export const money = value => `${Number(value || 0).toLocaleString('vi-VN')} đ`;
export const dateLabel = value => value ? new Date(value).toLocaleString('vi-VN', { dateStyle: 'medium', timeStyle: 'short' }) : 'Chưa có giờ';
export const localDate = (date = new Date()) => `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
