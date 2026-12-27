import { forwardRef, useCallback, useContext, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Image, Keyboard, KeyboardAvoidingView, Platform, Pressable, ScrollView, Text, TextInput, useWindowDimensions, View } from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect } from 'expo-router';
import { HeaderHeightContext } from 'expo-router/react-navigation';
import { BottomTabBarHeightContext } from 'expo-router/js-tabs';
import { C, F, S, localDate } from './theme';
import { speciesLabel } from './petSpecies';
import { petAge, petGender, vaccinationSummary } from './petPresentation';
import api, { rows } from './api/client';

export function Brand() {
  return <View style={{ flexDirection: 'row', alignItems: 'center', gap: 11, flexShrink: 1 }}>
    <View style={{ width: 40, height: 40, borderRadius: 13, backgroundColor: C.navy, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="paw-outline" size={25} color={C.white} /></View>
    <View style={{ flexShrink: 1 }}><Text numberOfLines={1} adjustsFontSizeToFit minimumFontScale={.8} style={{ fontFamily: F.heading, fontSize: 17, color: C.navy }}>PETCARE STUDIO</Text><Text numberOfLines={1} style={{ fontFamily: F.body, color: C.muted, fontSize: 11, marginTop: 2 }}>Trao gửi yêu thương</Text></View>
  </View>;
}

export function Header({ children }) {
  return <SafeAreaView edges={['top', 'left', 'right']} style={{ backgroundColor: C.white }}>
    <View style={{ minHeight: 64, paddingHorizontal: 16, paddingVertical: 8, borderBottomWidth: 1, borderBottomColor: '#EDF2F8', flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}><Brand />{children}</View>
  </SafeAreaView>;
}

export function AuthPage({ title, subtitle, children, back = true, submitRef }) {
  const wide = useWindowDimensions().width >= 800;
  const { bottom, ...keyboard } = usePageInsets();
  const scroll = useRef(null);
  const scrollY = useRef(0);
  useEffect(() => {
    if (!submitRef) return;
    // Resizing keeps the input visible, but the sign-in button can still be below the keyboard.
    const listener = Keyboard.addListener('keyboardDidShow', ({ endCoordinates }) => {
      submitRef.current?.measureInWindow((x, y, width, height) => {
        const overlap = y + height + 12 - endCoordinates.screenY;
        if (overlap > 0) scroll.current?.scrollTo({ y: scrollY.current + overlap, animated: true });
      });
    });
    return () => listener.remove();
  }, [submitRef]);
  return <KeyboardAvoidingView style={{ flex: 1, backgroundColor: C.white }} {...keyboard}>
    <Header>{back && <Pressable accessibilityRole="button" accessibilityLabel="Quay lại đăng nhập" onPress={() => router.replace('/(auth)/login')} style={{ width: 48, height: 48, justifyContent: 'center', alignItems: 'center' }}><Ionicons name="arrow-back" size={21} color={C.navy} /></Pressable>}</Header>
    <ScrollView ref={scroll} keyboardShouldPersistTaps="handled"
      onScroll={submitRef ? event => { scrollY.current = event.nativeEvent.contentOffset.y; } : undefined}
      contentContainerStyle={{ flexGrow: 1, flexDirection: wide ? 'row' : 'column' }}>
      {wide && <View style={{ flex: 1, backgroundColor: '#EEF7FF', padding: 48, justifyContent: 'space-between', minHeight: 640 }}>
        <View style={{ gap: 18 }}><Text style={[S.title, { fontSize: 44, lineHeight: 53, maxWidth: 440 }]}>Một nơi dành riêng{'\n'}cho bé yêu của bạn.</Text><Text style={[S.body, { maxWidth: 360, fontSize: 16, lineHeight: 28 }]}>Từ hồ sơ nhỏ đến những buổi hẹn chăm sóc. Mọi điều bạn cần để đồng hành cùng bé, ở ngay đây.</Text></View>
        <Image source={require('../assets/images/hero.webp')} resizeMode="contain" style={{ width: '100%', height: 320 }} />
        <Text style={[S.label, { alignSelf: 'center', padding: 16, backgroundColor: '#FFDFBF', borderRadius: 15 }]}>Chăm bé bằng cả yêu thương.</Text>
      </View>}
      <View style={{ flexGrow: 1, flexBasis: wide ? 0 : 'auto', paddingHorizontal: wide ? 40 : 26, paddingTop: wide ? 60 : 46, paddingBottom: Math.max(bottom, 32), justifyContent: wide ? 'center' : 'flex-start' }}>
        <View style={{ width: '100%', maxWidth: 390, alignSelf: 'center' }}>
          <Text accessibilityRole="header" style={[S.title, { fontSize: wide ? 31 : 28, lineHeight: wide ? 39 : 36 }]}>{title}</Text>
          <Text style={[S.subtitle, { marginTop: 12, marginBottom: 30 }]}>{subtitle}</Text>
          {children}
          <View style={{ alignItems: 'center', gap: 5, marginTop: 28 }}><Text style={[S.body, { fontSize: 12 }]}>PetCare Studio · Trao gửi yêu thương</Text><Text style={[S.body, { fontSize: 12 }]}>© {new Date().getFullYear()} PetCare Studio</Text></View>
        </View>
      </View>
    </ScrollView>
  </KeyboardAvoidingView>;
}

export function usePageInsets() {
  const insets = useSafeAreaInsets();
  const headerHeight = useContext(HeaderHeightContext) ?? 0;
  // The non-floating tab bar already includes the bottom system inset.
  const tabHeight = useContext(BottomTabBarHeightContext) ?? 0;
  return {
    keyboardVerticalOffset: headerHeight,
    behavior: Platform.OS === 'ios' ? 'padding' : Platform.OS === 'android' ? 'height' : undefined,
    bottom: Math.max(0, insets.bottom - tabHeight),
  };
}

export function Page({ title, subtitle, children, refreshControl, footer, scrollKey }) {
  const { bottom, ...keyboard } = usePageInsets();
  const scroll = useRef(null);
  useEffect(() => { scroll.current?.scrollTo({ y: 0, animated: false }); }, [scrollKey]);
  return <KeyboardAvoidingView style={S.screen} {...keyboard}><ScrollView ref={scroll} style={S.screen} contentContainerStyle={S.content} keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag" refreshControl={refreshControl}>
    {title ? <View style={{ gap: 7, marginBottom: 4 }}><Text accessibilityRole="header" style={S.title}>{title}</Text>{subtitle ? <Text style={S.subtitle}>{subtitle}</Text> : null}</View> : null}
    {children}
  </ScrollView>{footer ? <View style={{ backgroundColor: C.white, borderTopWidth: 1, borderTopColor: C.border, paddingHorizontal: 20, paddingTop: 12, paddingBottom: 12 + bottom }}>{footer}</View> : null}</KeyboardAvoidingView>;
}
export function Button({ title, onPress, secondary = false, disabled = false, icon }) {
  return <Pressable accessibilityRole="button" aria-disabled={disabled} onPress={onPress} disabled={disabled} style={({ pressed, hovered }) => [secondary ? S.secondary : S.button, { flexDirection: 'row', gap: 9 }, (pressed || hovered) && !disabled && (secondary ? { backgroundColor: '#DCEFFE' } : S.pressed), disabled && { opacity: .5 }]}>
    {icon && <Ionicons name={icon} size={19} color={secondary ? C.navy : C.white} />}
    <Text style={secondary ? S.secondaryText : S.buttonText}>{title}</Text>
  </Pressable>;
}
export function Badge({ title, icon, tone = 'blue' }) {
  const colors = tone === 'warm' ? { backgroundColor: C.peachLight, color: '#79502E' } : tone === 'muted' ? { backgroundColor: C.ground, color: C.muted } : { backgroundColor: C.selected, color: C.navy };
  return <View style={{ alignSelf: 'flex-start', flexDirection: 'row', alignItems: 'center', gap: 5, maxWidth: '100%', borderRadius: 100, paddingHorizontal: 10, paddingVertical: 6, backgroundColor: colors.backgroundColor }}>
    {icon && <Ionicons name={icon} size={14} color={colors.color} />}<Text style={{ fontFamily: F.bold, fontSize: 12, lineHeight: 18, color: colors.color, flexShrink: 1 }}>{title}</Text>
  </View>;
}
export function LinkRow({ title, detail, icon, onPress }) {
  return <Pressable accessibilityRole="button" onPress={onPress} style={({ pressed }) => ({ flexDirection: 'row', alignItems: 'center', gap: 12, paddingHorizontal: 16, paddingVertical: 12, minHeight: 56, borderRadius: 13, backgroundColor: pressed ? C.selected : 'transparent' })}>
    <Ionicons name={icon} size={22} color={C.navy} /><View style={{ flex: 1, gap: 2 }}><Text style={S.label}>{title}</Text>{detail ? <Text style={[S.body, { fontSize: 12 }]}>{detail}</Text> : null}</View><Ionicons name="chevron-forward" size={17} color={C.muted} />
  </Pressable>;
}
export function EmptyState({ title, detail, icon = 'paw-outline', actionTitle, onAction }) {
  return <View style={S.empty}><View style={{ width: 48, height: 48, borderRadius: 16, backgroundColor: C.selected, alignItems: 'center', justifyContent: 'center' }}><Ionicons name={icon} size={25} color={C.navy} /></View><Text style={[S.heading, { textAlign: 'center', fontSize: 18 }]}>{title}</Text>{detail ? <Text style={[S.body, { textAlign: 'center' }]}>{detail}</Text> : null}{actionTitle && onAction ? <Button title={actionTitle} onPress={onAction} /> : null}</View>;
}
export function PetCard({ pet, onPress, selected = false, warm = false }) {
  const [vaccinations, setVaccinations] = useState();
  const [imageFailed, setImageFailed] = useState(false);
  useEffect(() => { setImageFailed(false); }, [pet.photoUrl]);
  useFocusEffect(useCallback(() => {
    let active = true;
    setVaccinations(undefined);
    // ponytail: one vaccination read per pet; batch this if customer lists grow.
    api.get(`/medical/vaccinations/pet/${pet.id}`).then(value => { if (active) setVaccinations(rows(value)); }).catch(() => { if (active) setVaccinations(null); });
    return () => { active = false; };
  }, [pet.id]));
  const gender = petGender(pet.gender);
  const vaccination = vaccinationSummary(vaccinations, localDate());
  return <View style={[S.card, { borderColor: selected ? C.sky : C.border, padding: 16, gap: 14 }]}>
    <View style={{ flexDirection: 'row', gap: 14, alignItems: 'flex-start' }}>
    <View style={{ width: 88, height: 88, borderRadius: 16, overflow: 'hidden', backgroundColor: warm ? C.peachLight : C.selected, alignItems: 'center', justifyContent: 'center' }}>
      {pet.photoUrl && !imageFailed ? <Image accessibilityLabel={`Ảnh của ${pet.name}`} source={{ uri: pet.photoUrl }} onError={() => setImageFailed(true)} resizeMode="contain" style={{ width: '100%', height: '100%' }} /> : <Ionicons name="paw-outline" size={38} color={C.navy} />}
    </View>
    <View style={{ flex: 1, minWidth: 0, gap: 5 }}><View style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}><Text accessibilityRole="header" style={[S.heading, { flexShrink: 1 }]}>{pet.name}</Text>{gender && <Ionicons accessibilityLabel={`Giới tính ${gender.label}`} name={gender.icon} size={17} color={C.navy} />}</View>
      <Text style={S.body}>{speciesLabel(pet.species)}{pet.breedName ? ` · ${pet.breedName}` : ' · Chưa cập nhật giống'}</Text>
      <Text style={[S.body, { fontSize: 12 }]}>{petAge(pet.dateOfBirth)} · {pet.weight ? `${pet.weight} kg` : 'Chưa có cân nặng'}</Text>
    </View>
    </View>
    <Badge {...vaccination} />
    <View style={{ borderTopWidth: 1, borderTopColor: C.border, paddingTop: 10 }}><Button title={selected ? 'Đang xem hồ sơ' : 'Xem hồ sơ của bé'} secondary icon="paw-outline" onPress={onPress} /></View>
  </View>;
}
export const Field = forwardRef(function Field({ label, secureTextEntry, error, style, ...props }, ref) {
  const [visible, setVisible] = useState(false);
  const [focused, setFocused] = useState(false);
  return <View style={{ gap: 7 }}>
    {label ? <Text style={S.label}>{label}</Text> : null}
    <View style={{ position: 'relative' }}>
      <TextInput ref={ref} accessibilityLabel={label || props.accessibilityLabel} style={[S.input, { paddingRight: secureTextEntry ? 52 : 14, borderColor: error ? C.danger : focused ? C.sky : C.border }, style]} placeholderTextColor={C.mutedLight} autoCorrect={false} {...props} secureTextEntry={secureTextEntry && !visible} onFocus={() => setFocused(true)} onBlur={() => setFocused(false)} />
      {secureTextEntry && <Pressable accessibilityRole="button" accessibilityLabel={visible ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'} onPress={() => setVisible(value => !value)} style={{ position: 'absolute', right: 2, top: 1, bottom: 1, width: 48, justifyContent: 'center', alignItems: 'center' }}><Ionicons name={visible ? 'eye-off-outline' : 'eye-outline'} size={20} color={C.muted} /></Pressable>}
    </View>
    {error ? <Text accessibilityRole="alert" style={S.error}>{error}</Text> : null}
  </View>;
});
export function Choice({ title, detail, selected, onPress, disabled = false, style, role = "radio" }) {
  return <Pressable accessibilityRole={role} aria-checked={selected} aria-disabled={disabled} disabled={disabled} onPress={onPress} style={({ pressed }) => [S.card, { borderRadius: 13, minHeight: 60, padding: selected ? 19 : 20, borderWidth: selected ? 2 : 1 }, selected && { borderColor: C.sky, backgroundColor: C.selected }, pressed && { backgroundColor: C.selected }, disabled && { opacity: .5 }, style]}>
    <View style={S.row}><Text style={[S.label, { flex: 1 }]}>{title}</Text><View style={{ width: 22 }}>{selected && <Ionicons name="checkmark-circle" size={22} color={C.navy} />}</View></View>{detail ? <Text style={S.body}>{detail}</Text> : null}
  </Pressable>;
}
export function Message({ loading, error, empty, retry, emptyTitle = 'Chưa có thông tin', icon, actionTitle, onAction }) {
  if (loading) return <View style={{ padding: 20 }}><ActivityIndicator color={C.navy} /><Text style={[S.body, { textAlign: 'center', marginTop: 8 }]}>Đang tải dữ liệu...</Text></View>;
  if (!error && !empty) return null;
  if (!error) return <EmptyState title={emptyTitle} detail={empty} icon={icon} actionTitle={actionTitle} onAction={onAction} />;
  return <View accessibilityRole="alert" style={[S.card, { paddingVertical: 24, alignItems: 'center', gap: 14, borderColor: '#F2C9C5' }]}><Ionicons name="alert-circle-outline" size={30} color={C.danger} /><Text style={S.heading}>Chưa tải được thông tin</Text><Text style={[S.error, { textAlign: 'center' }]}>{error}</Text>{retry ? <Button title="Thử lại" secondary onPress={retry} /> : null}</View>;
}
