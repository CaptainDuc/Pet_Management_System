import { createContext, useContext, useEffect, useState } from 'react';
import AsyncStorage from '@react-native-async-storage/async-storage';

const Cart = createContext(null);
export const useShopCart = () => useContext(Cart);

// Chat and Shop remain mounted when switching tabs. Share one cart per customer.
export function ShopCartProvider({ userId, children }) {
  const storageKey = 'petcare.shop.cart.' + userId;
  const [cart, setCart] = useState(null);
  const [storageError, setStorageError] = useState('');

  useEffect(() => {
    let active = true;
    AsyncStorage.getItem(storageKey).then(raw => {
      if (active) setCart(JSON.parse(raw || '{}') || {});
    }).catch(() => { if (active) setCart({}); });
    return () => { active = false; };
  }, [storageKey]);

  useEffect(() => {
    if (!cart) return;
    AsyncStorage.setItem(storageKey, JSON.stringify(cart))
      .then(() => setStorageError(''))
      .catch(() => setStorageError('Không lưu được giỏ hàng trên thiết bị.'));
  }, [storageKey, cart]);

  return <Cart.Provider value={{ cart, setCart, storageError }}>{children}</Cart.Provider>;
}
