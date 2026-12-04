import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Alert, FlatList, KeyboardAvoidingView, Platform, Pressable, Text, TextInput, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import api from '../../src/api/client';
import { C, F, S } from '../../src/theme';
import { Button } from '../../src/ui';

const welcome = { id: 'welcome', role: 'assistant', text: 'Chào bạn! Mình là trợ lý AI của Pet Service. Bạn muốn tìm dịch vụ, chuẩn bị cho buổi hẹn hay hỏi cách chăm sóc bé?' };
const prompts = ['Tôi muốn đặt lịch tắm cho bé', 'Cần chuẩn bị gì trước khi đưa bé đi spa?', 'Bao lâu nên cắt tỉa lông cho chó?'];

function MessageText({ text, mine }) {
  return <Text selectable style={[S.body, { color: mine ? C.white : C.text }]}>{text.split(/(\*\*[^*]+\*\*)/g).map((part, index) =>
    <Text key={index} style={part.startsWith('**') && part.endsWith('**') ? { fontFamily: F.bold } : undefined}>{part.startsWith('**') && part.endsWith('**') ? part.slice(2, -2) : part}</Text>)}</Text>;
}

export default function Chat() {
  const [messages, setMessages] = useState([welcome]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);
  const [focused, setFocused] = useState(false);
  const list = useRef(null);
  const pending = useRef(null);
  const follow = useRef(true);
  const alive = useRef(true);
  const sequence = useRef(0);
  const insets = useSafeAreaInsets();
  useEffect(() => { alive.current = true; return () => { alive.current = false; pending.current?.abort(); }; }, []);

  async function send(value = input, retry = false) {
    const question = value.trim();
    if (!question || question.length > 1000 || pending.current) return;
    const controller = new AbortController();
    pending.current = controller;
    follow.current = true;
    setBusy(true); setFailure(null);
    if (!retry) setInput('');
    if (!retry) setMessages(current => [...current, { id: `user-${++sequence.current}`, role: 'user', text: question }]);
    try {
      const result = await api.post('/ai/tips', { question }, { timeout: 125000, signal: controller.signal });
      if (!alive.current) return;
      if (result.status === 'error') throw new Error('Trợ lý AI đang bận. Bạn thử lại sau một chút nhé.');
      const answer = result.answer || result.tip || result.response;
      if (typeof answer !== 'string' || !answer.trim()) throw new Error('AI chưa trả lời được câu hỏi này. Bạn thử lại nhé.');
      setMessages(current => [...current, { id: `ai-${++sequence.current}`, role: 'assistant', text: answer, booking: result.bookingForm }]);
    } catch (err) {
      if (alive.current && !controller.signal.aborted) setFailure({ question, text: err.status === 429
        ? 'Bạn gửi hơi nhanh. Chờ một chút rồi thử lại nhé.'
        : 'Chưa nhận được câu trả lời. Kiểm tra kết nối hoặc thử lại sau ít phút.' });
    } finally {
      pending.current = null;
      if (alive.current) setBusy(false);
    }
  }

  const reset = () => Alert.alert('Bắt đầu cuộc trò chuyện mới?', 'Các tin nhắn đang hiển thị sẽ được xóa khỏi màn hình này.', [
    { text: 'Giữ lại', style: 'cancel' },
    { text: 'Trò chuyện mới', onPress: () => { setMessages([welcome]); setFailure(null); setInput(''); follow.current = true; } },
  ]);
  const scrollToEnd = () => { if (follow.current) list.current?.scrollToEnd({ animated: false }); };

  return <KeyboardAvoidingView style={S.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined} keyboardVerticalOffset={64 + insets.top}>
    <View style={{ paddingHorizontal: 16, paddingVertical: 12, gap: 10, borderBottomWidth: 1, borderBottomColor: C.border, backgroundColor: C.white }}>
      <View style={S.row}>
        <Pressable accessibilityRole="button" accessibilityLabel="Về tổng quan" onPress={() => router.navigate('/(customer)/dashboard')} style={({ pressed }) => ({ minWidth: 48, minHeight: 48, borderRadius: 13, alignItems: 'center', justifyContent: 'center', backgroundColor: pressed ? C.selected : C.ground })}><Ionicons name="arrow-back" size={22} color={C.navy} /></Pressable>
        <View style={{ flex: 1 }}><Text accessibilityRole="header" style={S.heading}>Trợ lý AI</Text><Text style={S.body}>Cùng bạn chăm bé mỗi ngày</Text></View>
        <Pressable accessibilityRole="button" accessibilityLabel="Trò chuyện mới" accessibilityState={{ disabled: busy || messages.length === 1 }} disabled={busy || messages.length === 1} onPress={reset} style={({ pressed }) => ({ width: 48, height: 48, borderRadius: 13, justifyContent: 'center', alignItems: 'center', backgroundColor: pressed ? C.selected : 'transparent', opacity: busy || messages.length === 1 ? .4 : 1 })}><Ionicons name="create-outline" size={23} color={C.navy} /></Pressable>
      </View>
      <Text style={[S.body, { fontSize: 12, lineHeight: 18 }]}>AI có thể nhầm. Bạn kiểm tra thông tin và giá trước khi xác nhận đặt lịch.</Text>
    </View>
    <FlatList ref={list} data={messages} keyExtractor={item => item.id} style={{ flex: 1 }} contentContainerStyle={{ padding: 16, gap: 16, width: '100%', maxWidth: 760, alignSelf: 'center' }}
      keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag" onContentSizeChange={scrollToEnd} onLayout={scrollToEnd}
      onScroll={({ nativeEvent: e }) => { follow.current = e.contentSize.height - e.layoutMeasurement.height - e.contentOffset.y < 100; }} scrollEventThrottle={100}
      renderItem={({ item }) => {
        const mine = item.role === 'user';
        return <View style={{ alignSelf: mine ? 'flex-end' : 'flex-start', maxWidth: '94%', gap: 6 }}>
          <Text style={[S.label, { paddingHorizontal: 4, fontSize: 12 }]}>{mine ? 'Bạn' : 'Pet Service · AI'}</Text>
          <View style={{ backgroundColor: mine ? C.navy : C.white, borderRadius: 22, borderTopRightRadius: mine ? 6 : 22, borderTopLeftRadius: mine ? 22 : 6, padding: 16, gap: 14, borderWidth: mine ? 0 : 1, borderColor: C.border }}>
            <MessageText text={item.text} mine={mine} />
            {item.booking?.petId && item.booking?.serviceId && <Button title="Kiểm tra lịch được gợi ý" secondary icon="calendar-outline" onPress={() => router.push({ pathname: '/(customer)/booking', params: { petId: String(item.booking.petId), serviceId: String(item.booking.serviceId), suggestedDate: item.booking.date || '', start: '1' } })} />}
          </View>
        </View>;
      }}
      ListFooterComponent={<View style={{ gap: 12 }}>
        {messages.length === 1 && !busy && !failure && <View style={{ gap: 8 }}><Text style={S.label}>Bạn có thể hỏi</Text>{prompts.map(prompt => <Pressable key={prompt} accessibilityRole="button" onPress={() => send(prompt)} style={({ pressed }) => ({ minHeight: 48, paddingVertical: 12, paddingHorizontal: 16, borderRadius: 13, borderWidth: 1, borderColor: C.border, backgroundColor: pressed ? C.selected : C.white })}><Text style={S.body}>{prompt}</Text></Pressable>)}</View>}
        {busy && <View accessibilityLiveRegion="polite" style={{ flexDirection: 'row', gap: 10, alignItems: 'center', minHeight: 48 }}><ActivityIndicator color={C.navy} /><Text style={S.body}>AI đang trả lời…</Text></View>}
        {failure && <View accessibilityRole="alert" style={{ gap: 10 }}><Text style={S.error}>{failure.text}</Text><Button title="Gửi lại câu hỏi" secondary onPress={() => send(failure.question, true)} /></View>}
      </View>} />
    <View style={{ padding: 12, borderTopWidth: 1, borderTopColor: C.border, backgroundColor: C.white }}>
      <View style={{ flexDirection: 'row', gap: 8, alignItems: 'flex-end', width: '100%', maxWidth: 760, alignSelf: 'center' }}>
        <TextInput accessibilityLabel="Tin nhắn cho trợ lý AI" placeholder="Bạn muốn hỏi gì cho bé?" placeholderTextColor={C.mutedLight} selectionColor={C.sky} value={input} onChangeText={setInput} onFocus={() => setFocused(true)} onBlur={() => setFocused(false)} multiline maxLength={1000} style={[S.input, { flex: 1, minHeight: 50, maxHeight: 120, paddingTop: 13, borderColor: focused ? C.sky : C.border }]} />
        <Pressable accessibilityRole="button" accessibilityLabel="Gửi tin nhắn" accessibilityState={{ disabled: busy || !input.trim() }} disabled={busy || !input.trim()} onPress={() => send()} style={({ pressed }) => ({ width: 50, height: 50, borderRadius: 25, justifyContent: 'center', alignItems: 'center', backgroundColor: pressed ? C.navyPressed : C.navy, opacity: busy || !input.trim() ? .4 : 1 })}><Ionicons name="arrow-up" color={C.white} size={24} /></Pressable>
      </View>
    </View>
  </KeyboardAvoidingView>;
}
