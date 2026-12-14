import { Stack } from 'expo-router';
import { useEffect } from 'react';
import { ActivityIndicator, View } from 'react-native';
import { useFonts } from 'expo-font';
import { StatusBar } from 'expo-status-bar';
import { useAuthStore } from '../src/store/authStore';

export default function RootLayout() {
  const [fontsLoaded, fontError] = useFonts({
    NunitoSans: require('../assets/fonts/NunitoSans-Regular.ttf'),
    NunitoSansBold: require('../assets/fonts/NunitoSans-Bold.ttf'),
    FiraSansBold: require('../assets/fonts/FiraSans-Bold.ttf'),
    FiraSansExtraBold: require('../assets/fonts/FiraSans-ExtraBold.ttf'),
  });
  const restoreSession = useAuthStore(state => state.restoreSession);
  useEffect(() => { restoreSession(); }, [restoreSession]);
  if (!fontsLoaded && !fontError) return <View style={{ flex: 1, justifyContent: 'center', backgroundColor: '#FFFFFF' }}><ActivityIndicator color="#273172" /></View>;
  return <><StatusBar style="dark" /><Stack screenOptions={{ headerShown: false }}><Stack.Screen name="(auth)" /><Stack.Screen name="(customer)" /></Stack></>;
}
