import { Redirect, Tabs } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { Image, Pressable, Text, View } from 'react-native';
import { router } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { useAuthStore } from '../../src/store/authStore';
import { C, F } from '../../src/theme';
import { Header } from '../../src/ui';

const icon = name => ({ color, focused }) => <Ionicons name={focused ? name : `${name}-outline`} size={22} color={color} />;
export default function CustomerLayout() {
  const { isAuthenticated, isReady, user } = useAuthStore();
  const insets = useSafeAreaInsets();
  if (!isReady) return null;
  if (!isAuthenticated) return <Redirect href="/(auth)/login" />;
  return <Tabs initialRouteName="dashboard" backBehavior="history" screenOptions={{ headerShown: true, header: () => <Header><View style={{ flexDirection: 'row', alignItems: 'center', gap: 2 }}>
    <Pressable accessibilityRole="button" accessibilityLabel="Thông báo" onPress={() => router.push('/(customer)/notifications')} style={({ pressed }) => ({ width: 48, height: 48, borderRadius: 13, backgroundColor: pressed ? C.selected : 'transparent', alignItems: 'center', justifyContent: 'center' })}><Ionicons name="notifications-outline" size={23} color={C.navy} /></Pressable>
    <Pressable accessibilityRole="button" accessibilityLabel="Hồ sơ cá nhân" onPress={() => router.push('/(customer)/profile')} style={{ width: 48, height: 48, alignItems: 'center', justifyContent: 'center' }}><View style={{ width: 36, height: 36, borderRadius: 18, overflow: 'hidden', backgroundColor: '#FFDFBF', alignItems: 'center', justifyContent: 'center' }}>{user?.avatarUrl ? <Image accessibilityLabel="Ảnh đại diện của bạn" source={{ uri: user.avatarUrl }} style={{ width: 36, height: 36 }} /> : <Text style={{ fontFamily: F.bold, color: C.navy }}>{user?.fullName?.trim().split(/\s+/).slice(-1)[0]?.[0]?.toUpperCase() || 'B'}</Text>}</View></Pressable>
  </View></Header>, tabBarActiveTintColor: C.navy, tabBarInactiveTintColor: C.muted,
    tabBarActiveBackgroundColor: C.selected,
    tabBarItemStyle: { borderRadius: 13, marginHorizontal: 2, paddingVertical: 5 },
    tabBarStyle: { backgroundColor: C.white, borderTopColor: C.border, height: 76 + insets.bottom, paddingHorizontal: 4, paddingTop: 7, paddingBottom: Math.max(insets.bottom, 8) },
    tabBarLabelStyle: { fontFamily: F.bold, fontSize: 12, lineHeight: 17 }, tabBarHideOnKeyboard: true }}>
    <Tabs.Screen name="dashboard" options={{ title: 'Tổng quan', tabBarIcon: icon('home') }} />
    <Tabs.Screen name="pets" options={{ title: 'Thú cưng', tabBarIcon: icon('paw') }} />
    <Tabs.Screen name="booking" options={{ title: 'Đặt lịch', tabBarIcon: () => <View style={{ width: 44, height: 30, borderRadius: 11, backgroundColor: C.navy, alignItems: 'center', justifyContent: 'center' }}><Ionicons name="add" size={23} color={C.white} /></View> }} />
    <Tabs.Screen name="appointments" options={{ title: 'Lịch hẹn', tabBarIcon: icon('time') }} />
    <Tabs.Screen name="profile" options={{ title: 'Hồ sơ', tabBarIcon: icon('person') }} />
    <Tabs.Screen name="invoices" options={{ href: null }} />
    <Tabs.Screen name="payment" options={{ href: null }} />
    <Tabs.Screen name="notifications" options={{ href: null }} />
    <Tabs.Screen name="promotions" options={{ href: null }} />
    <Tabs.Screen name="loyalty" options={{ href: null }} />
  </Tabs>;
}
