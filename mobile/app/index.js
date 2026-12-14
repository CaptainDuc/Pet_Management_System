import { Redirect } from 'expo-router';
import { ActivityIndicator, View } from 'react-native';
import { useAuthStore } from '../src/store/authStore';
import { C } from '../src/theme';

export default function Index() {
  const { isAuthenticated, isReady } = useAuthStore();
  if (!isReady) return <View style={{ flex: 1, justifyContent: 'center', backgroundColor: C.ground }}><ActivityIndicator color={C.navy} /></View>;
  return <Redirect href={isAuthenticated ? '/(customer)/dashboard' : '/(auth)/login'} />;
}
