import { Redirect, Tabs } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { Image, Pressable, Text, View, AppState } from 'react-native';
import { useEffect } from 'react';
import { router } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useAuthStore } from '../../src/store/authStore';
import { C, F } from '../../src/theme';
import { Header } from '../../src/ui';
import api from '../../src/api/client';
import { useNotificationStore } from '../../src/store/notificationStore';
import { ShopCartProvider } from '../../src/ShopCart';

const icon = name => ({ color, focused }) => <Ionicons name={focused ? name : `${name}-outline`} size={22} color={color} />;
export default function CustomerLayout() {
  const { isAuthenticated, isReady, user } = useAuthStore();
  const insets = useSafeAreaInsets();
  const { unread, setUnread } = useNotificationStore();
  useEffect(() => {
    let active = true;
    setUnread(0);
    if (!isReady || !isAuthenticated || !user?.id) return;
    const refresh = async () => {
      try { const result = await api.get('/notifications/unread-count'); if (active) setUnread(result.count); }
      catch { /* The next refresh will retry without interrupting the current screen. */ }
    };
    refresh();
    const timer = setInterval(refresh, 30000);
    const listener = AppState.addEventListener('change', state => { if (state === 'active') refresh(); });
    return () => { active = false; clearInterval(timer); listener.remove(); };
  }, [isReady, isAuthenticated, user?.id, setUnread]);
  if (!isReady) return null;
  if (!isAuthenticated) return <Redirect href="/(auth)/login" />;
  return <ShopCartProvider key={user?.id} userId={user?.id}>
  <Tabs initialRouteName="dashboard" backBehavior="history" screenOptions={{ headerShown: true, header: () => <Header><View style={{ flexDirection: 'row', alignItems: 'center', gap: 2 }}>
    <Pressable accessibilityRole="button" accessibilityLabel="Trợ lý PetCare" onPress={() => router.push('/(customer)/chat')} style={({ pressed }) => ({ width: 48, height: 48, borderRadius: 13, backgroundColor: pressed ? C.selected : 'transparent', alignItems: 'center', justifyContent: 'center' })}><Ionicons name="chatbubble-ellipses-outline" size={23} color={C.navy} /></Pressable>
    <Pressable accessibilityRole="button" accessibilityLabel="Thông báo" accessibilityHint={`${unread} thông báo chưa đọc`} onPress={() => router.push('/(customer)/notifications')} style={({ pressed }) => ({ width: 48, height: 48, borderRadius: 13, backgroundColor: pressed ? C.selected : 'transparent', alignItems: 'center', justifyContent: 'center' })}><Ionicons name="notifications-outline" size={23} color={C.navy} />{unread > 0 && <View style={{ position: 'absolute', top: 0, right: 0, minWidth: 20, borderRadius: 100, paddingHorizontal: 4, backgroundColor: C.navy }}><Text style={{ fontFamily: F.bold, fontSize: 12, color: C.white, textAlign: 'center' }}>{unread > 99 ? '99+' : unread}</Text></View>}</Pressable>
    <Pressable accessibilityRole="button" accessibilityLabel="Hồ sơ cá nhân" onPress={() => router.push('/(customer)/profile')} style={{ width: 48, height: 48, alignItems: 'center', justifyContent: 'center' }}><View style={{ width: 36, height: 36, borderRadius: 18, overflow: 'hidden', backgroundColor: '#FFDFBF', alignItems: 'center', justifyContent: 'center' }}>{user?.avatarUrl ? <Image accessibilityLabel="Ảnh đại diện của bạn" source={{ uri: user.avatarUrl }} style={{ width: 36, height: 36 }} /> : <Text style={{ fontFamily: F.bold, color: C.navy }}>{user?.fullName?.trim().split(/\s+/).slice(-1)[0]?.[0]?.toUpperCase() || 'B'}</Text>}</View></Pressable>
  </View></Header>, tabBarActiveTintColor: C.navy, tabBarInactiveTintColor: C.muted,
    tabBarActiveBackgroundColor: C.selected,
    tabBarItemStyle: { borderRadius: 13, marginHorizontal: 2, paddingVertical: 5 },
    tabBarStyle: { backgroundColor: C.white, borderTopColor: C.border, height: 76 + insets.bottom, paddingHorizontal: 4, paddingTop: 7, paddingBottom: Math.max(insets.bottom, 8) },
    tabBarLabelStyle: { fontFamily: F.bold, fontSize: 10, lineHeight: 17 }, tabBarHideOnKeyboard: true }}>
    <Tabs.Screen name="dashboard" options={{ title: 'Tổng quan', tabBarIcon: icon('home') }} />
    <Tabs.Screen name="pets" options={{ title: 'Thú cưng', tabBarIcon: icon('paw') }} />
    <Tabs.Screen name="booking" options={{ title: 'Đặt lịch', tabBarIcon: () => <View style={{ width: 44, height: 30, borderRadius: 11, backgroundColor: C.navy, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="add" size={23} color={C.white} /></View> }} />
    <Tabs.Screen name="appointments" options={{ title: 'Lịch hẹn', tabBarIcon: icon('time') }} />
    <Tabs.Screen name="shop" options={{ title: 'Cửa hàng', tabBarIcon: icon('bag-handle') }} />
    <Tabs.Screen name="profile" options={{ title: 'Hồ sơ', tabBarIcon: icon('person') }} />
    <Tabs.Screen name="invoices" options={{ href: null }} />
    <Tabs.Screen name="chat" options={{ href: null }} />
    <Tabs.Screen name="payment" options={{ href: null }} />
    <Tabs.Screen name="notifications" options={{ href: null }} />
    <Tabs.Screen name="promotions" options={{ href: null }} />
    <Tabs.Screen name="loyalty" options={{ href: null }} />
  </Tabs>
  </ShopCartProvider>;
}
