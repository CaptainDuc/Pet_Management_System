import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Alert, AppState, Keyboard, KeyboardAvoidingView, Linking, Platform, Pressable, ScrollView, Text, TextInput, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { router, useFocusEffect } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import api from '../../src/api/client';
import { C, S, dateLabel, money } from '../../src/theme';
import { Button, Choice } from '../../src/ui';
import { bookingStatusLabel } from '../../src/petPresentation';
import { useShopCart } from '../../src/ShopCart';
import { cartWithRecommendation } from '../../../web/src/utils/shop';
import { speciesLabel } from '../../src/petSpecies';
import { canRefine, explainablePlans, optionKey, planAvailability, planTracking, priorities, serviceScopes } from '../../../web/src/components/recommendation';
import RecommendationExplanation from '../../src/RecommendationExplanation';
import { RecommendationFeedback, useFeedback } from '../../src/RecommendationFeedback';
import { chatRequest, createExposureTracker } from '../../src/recommendationTracking';

const requestId = () => `${Date.now()}-${Math.random().toString(36).slice(2)}`;

function Plan({ choice, tracking, tracker, children }) {
  const key = tracking?.optionId && optionKey(tracking);
  useEffect(() => () => { if (key) tracker.layout(tracking, null); }, [key, tracker]);
  const preview = key && planAvailability(choice.availability);
  const reason = key && choice.modelVersion === 'adaptive-v2' && choice.personalizationReason?.trim();
  return <View style={S.card} onLayout={event => { if (key) tracker.layout(tracking, event.nativeEvent.layout); }}>
    <Text accessibilityRole="header" style={S.heading}>{choice.label}</Text>
    {!!choice.detail && <Text style={S.body}>{choice.detail}</Text>}
    {!!preview && <View style={{ flexDirection: 'row', gap: 8 }}>
      <Ionicons name="calendar-outline" size={18} color={C.navy} />
      <View style={{ flex: 1 }}>
        <Text style={S.label}>{preview.title}</Text>
        <Text style={S.body}>{preview.detail}</Text>
      </View>
    </View>}
    {!!reason && <View style={{ backgroundColor: C.selected, borderRadius: 12, padding: 12, gap: 4 }}>
      <Text style={S.label}>Vì sao gợi ý cho bé?</Text>
      <Text style={S.body}>{reason}</Text>
    </View>}
    {children}
  </View>;
}

export default function Chat() {
  const feedback = useFeedback();
  const [inspection, setInspection] = useState(null);
  const [tracker] = useState(() => createExposureTracker((...args) => api.post(...args)));
  useEffect(() => tracker.cover(!!inspection), [tracker, inspection]);
  const offset = useRef(0);
  const anchor = useRef(null);
  const [reply, setReply] = useState(null);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [sending, setSending] = useState('');
  const [failure, setFailure] = useState(null);
  const [notice, setNotice] = useState('');
  const { cart, setCart, storageError } = useShopCart();
  const [adding, setAdding] = useState(false);
  const [added, setAdded] = useState(false);
  async function addProducts(choice) {
    if (adding || !cart) return;
    setAdding(true); setAdded(false); setNotice('');
    try {
      const catalog = await api.get('/shop/catalog');
      const next = cartWithRecommendation(cart, catalog, choice.variantIds, choice.productTotal);
      if (alive.current) { setCart(next); setAdded(true); setNotice('Đã thêm sản phẩm vào giỏ hàng.'); }
    } catch (err) {
      if (alive.current) setNotice(err.message);
    } finally { if (alive.current) setAdding(false); }
  }
  const [focused, setFocused] = useState(false);
  const current = useRef(null);
  const pending = useRef(null);
  const alive = useRef(true);
  const follow = useRef(true);
  const list = useRef(null);
  const insets = useSafeAreaInsets();
  const apply = (value, snapshot = false) => {
    follow.current = true;
    if (value?.revision !== current.current?.revision || value?.conversationId !== current.current?.conversationId) {
      setInspection(null);
      anchor.current = null;
    }
    current.current = value;
    if (value) feedback.receive(value, snapshot);
    setReply(value);
  };

  const reload = useCallback(async signal => {
    const previous = current.current;
    if (!previous || pending.current) return;
    try {
      const latest = await api.get(`/ai/booking-chat/${previous.conversationId}`, { signal });
      if (alive.current && !signal.aborted && previous === current.current && !pending.current) apply(latest, true);
    } catch (error) {
      if (alive.current && !signal.aborted && previous === current.current) setNotice(error.message);
    }
  }, []);

  async function submit(action = 'MESSAGE', text = input, choiceId, draftId, retry, tracking) {
    if (pending.current || (action === 'MESSAGE' && !text?.trim() && !retry)) return;
    const previous = current.current;
    const body = retry || chatRequest(previous, requestId(), action, text, choiceId, draftId, tracking);
    if (body.action === 'MESSAGE') Keyboard.dismiss();
    const controller = new AbortController(); pending.current = controller;
    setBusy(true); setFailure(null); setNotice(''); setAdded(false); follow.current = true;
    setSending(body.action === 'MESSAGE' ? body.message : '');
    if (!retry && action === 'MESSAGE' && text === input) setInput('');
    try {
      const result = await api.post('/ai/booking-chat', body, { signal: controller.signal, timeout: 60000 });
      if (alive.current && !controller.signal.aborted) apply(result, body.action === 'START');
    } catch (err) {
      if (!alive.current || controller.signal.aborted) return;
      if (err.status === 409 && body.conversationId && !err.message.includes('CHAT_EXPIRED')) {
        try {
          const latest = await api.get(`/ai/booking-chat/${body.conversationId}`, { signal: controller.signal });
          if (alive.current && !controller.signal.aborted) { apply(latest, true); setNotice('Đã cập nhật hội thoại mới nhất. Bạn kiểm tra lại thẻ thông tin trước khi xác nhận nhé.'); }
          return;
        } catch { /* Keep the exact request for a safe retry if refreshing failed too. */ }
      }
      if (alive.current) setFailure({ body, text: err.message.includes('CHAT_EXPIRED')
        ? 'Cuộc trò chuyện đã hết hạn. Bạn bấm Trò chuyện mới để bắt đầu lại nhé.'
        : body.action === 'MESSAGE' ? 'Chưa nhận được phản hồi. Bạn thử gửi lại tin nhắn nhé.'
        : 'Chưa nhận được kết quả. Nếu vừa xác nhận, bạn gửi lại yêu cầu để kiểm tra. Hệ thống sẽ tránh tạo lịch trùng.' });
    } finally { if (pending.current === controller) { pending.current = null; if (alive.current) { setSending(''); setBusy(false); } } }
  }
  useEffect(() => {
    alive.current = true; submit('START', '');
    return () => { alive.current = false; pending.current?.abort(); pending.current = null; tracker.stop(); };
  }, []);
  useFocusEffect(useCallback(() => {
    const controller = new AbortController();
    const activate = state => {
      tracker.enable(state === 'active');
      if (state === 'active') reload(controller.signal);
    };
    activate(AppState.currentState);
    const listener = AppState.addEventListener('change', activate);
    return () => { controller.abort(); listener.remove(); tracker.enable(false); };
  }, [tracker, reload]));
  const reset = () => Alert.alert('Bắt đầu cuộc trò chuyện mới?', 'Bản nháp chưa xác nhận sẽ được bỏ khỏi màn hình. Lịch đã tạo vẫn được giữ trong Lịch hẹn.', [
    { text: 'Giữ lại', style: 'cancel' },
    { text: 'Trò chuyện mới', onPress: () => { feedback.dismiss(); apply(null); setInput(''); setFailure(null); submit('START', ''); } },
  ]);
  const messages = reply?.messages || [];
  const pendingText = sending || (failure?.body?.action === 'MESSAGE' && failure.body.message);
  const draft = failure ? null : reply?.draft;
  const booking = reply?.booking;
  const hasPlans = !busy && !failure && reply?.choices?.some(choice => choice.action === 'PLAN');
  const eligible = hasPlans ? explainablePlans(reply) : [];
  function choosePlan(choice) {
    const tracking = planTracking(choice, reply.choices);
    if (!tracking || current.current !== reply || pending.current || adding) return;
    setInspection(null);
    submit('PLAN', 'Chọn dịch vụ trong ' + choice.label, choice.id, undefined, undefined, tracking);
  }
  // Android can report the header layout before ScrollView has committed its new
  // content bounds. Re-apply once on the next frame, unless a user started scrolling.
  useEffect(() => {
    if (!hasPlans) return;
    const frame = requestAnimationFrame(() => {
      if (follow.current && anchor.current != null) list.current?.scrollTo({ y: anchor.current, animated: false });
    });
    return () => cancelAnimationFrame(frame);
  }, [hasPlans, reply?.revision, reply?.conversationId]);
  const scrollToEnd = () => {
    if (!follow.current) return;
    // Wait for the plan header layout. Jumping to the end first can expose the last card.
    if (hasPlans) {
      if (anchor.current != null) list.current?.scrollTo({ y: anchor.current, animated: false });
      return;
    }
    list.current?.scrollToEnd({ animated: false });
  };
  const followAfterGesture = ({ nativeEvent: e }) => { follow.current = !hasPlans && e.contentSize.height - e.layoutMeasurement.height - e.contentOffset.y < 100; };
  return <KeyboardAvoidingView style={S.screen} behavior={Platform.OS === 'ios' ? 'padding' : undefined} keyboardVerticalOffset={64 + insets.top}>
    {!!inspection && hasPlans && <RecommendationExplanation inspection={inspection}
      choices={eligible.filter(c => c.recommendationId === inspection.recommendationId)}
      onClose={() => setInspection(null)} onChoose={choosePlan} />}
    <View style={{ paddingHorizontal: 16, paddingVertical: 12, gap: 10, borderBottomWidth: 1, borderBottomColor: C.border, backgroundColor: C.white }}>
      <View style={S.row}>
        <Pressable accessibilityRole="button" accessibilityLabel="Về tổng quan" onPress={() => router.navigate('/(customer)/dashboard')} style={({ pressed }) => ({ minWidth: 48, minHeight: 48, borderRadius: 13, alignItems: 'center', justifyContent: 'center', backgroundColor: pressed ? C.selected : C.ground })}><Ionicons name="arrow-back" size={22} color={C.navy} /></Pressable>
        <View style={{ flex: 1 }}><Text accessibilityRole="header" style={S.heading}>Trợ lý PetCare</Text></View>
        <Pressable accessibilityRole="button" accessibilityLabel="Trò chuyện mới" accessibilityState={{ disabled: busy }} disabled={busy} onPress={reset} style={({ pressed }) => ({ width: 48, height: 48, borderRadius: 13, justifyContent: 'center', alignItems: 'center', backgroundColor: pressed ? C.selected : 'transparent', opacity: busy ? .4 : 1 })}><Ionicons name="create-outline" size={23} color={C.navy} /></Pressable>
      </View>
    </View>
    <ScrollView ref={list} style={{ flex: 1 }} contentContainerStyle={{ padding: 16, gap: 16, width: '100%', maxWidth: 760, alignSelf: 'center' }}
      keyboardShouldPersistTaps="handled" keyboardDismissMode="on-drag" onContentSizeChange={scrollToEnd}
      onLayout={e => { tracker.viewport(offset.current, e.nativeEvent.layout.height); scrollToEnd(); }}
      onScroll={e => { offset.current = e.nativeEvent.contentOffset.y; tracker.viewport(offset.current, e.nativeEvent.layoutMeasurement.height); }}
      scrollEventThrottle={32} onScrollBeginDrag={() => { follow.current = false; }}
      onScrollEndDrag={followAfterGesture} onMomentumScrollEnd={hasPlans ? undefined : followAfterGesture}>
      {(pendingText ? [...messages, { role: 'user', text: pendingText }] : messages).map((item, index) => {
        const mine = item.role === 'user';
        return <View key={`${index}-${item.role}`} style={{ alignSelf: mine ? 'flex-end' : 'flex-start', maxWidth: '94%', gap: 6 }}>
          <Text style={[S.label, { paddingHorizontal: 4, fontSize: 12 }]}>{mine ? 'Bạn' : 'PetCare Studio · Trợ lý'}</Text>
          <View style={{ backgroundColor: mine ? C.navy : C.white, borderRadius: 22, borderTopRightRadius: mine ? 6 : 22, borderTopLeftRadius: mine ? 22 : 6, padding: 16, borderWidth: mine ? 0 : 1, borderColor: C.border }}><Text selectable style={[S.body, { color: mine ? C.white : C.text }]}>{item.text}</Text></View>
          {!mine && (item.sources || []).filter(source => /^https?:\/\//i.test(source.url)).map(source =>
            <Pressable key={source.url} accessibilityRole="link" accessibilityLabel={`Mở nguồn: ${source.label || source.url}`}
              style={{ minHeight: 48, paddingVertical: 12, paddingHorizontal: 4, justifyContent: 'center' }}
              onPress={() => Linking.openURL(source.url).catch(() => Alert.alert('Chưa mở được nguồn', 'Bạn kiểm tra kết nối và thử lại nhé.'))}>
              <Text style={[S.body, { color: C.navy, textDecorationLine: 'underline' }]}>Nguồn: {source.label || source.url}</Text>
            </Pressable>)}
        </View>;
      })}
      {!!hasPlans && <View key={reply.revision} onLayout={e => { anchor.current = e.nativeEvent.layout.y - 12; scrollToEnd(); }}>
        {canRefine(reply) && <View style={{ gap: 8 }}>
          <Text style={S.label}>Gợi ý lại theo ưu tiên</Text>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
            {[...priorities, ...serviceScopes].map(([label, message]) => <Pressable key={label} accessibilityRole="button"
              style={({ pressed }) => [S.chip, pressed && S.chipSelected]} onPress={() => submit('MESSAGE', message)}>
              <Text style={S.label}>{label}</Text>
            </Pressable>)}
          </View>
        </View>}
      </View>}
      {!busy && !failure && (reply?.choices || []).map(choice => {
        if (['PRODUCT','PLAN'].includes(choice.action)) {
          const tracking = planTracking(choice, reply.choices);
          return <Plan key={tracking?.optionId || choice.id} choice={choice} tracking={tracking} tracker={tracker}>
            {eligible.includes(choice) && <View style={{ flexDirection: 'row', flexWrap: 'wrap', columnGap: 16 }}>
              <Pressable accessibilityRole="button" onPress={() => setInspection(tracking)}
                style={{ minHeight: 44, justifyContent: 'center' }}>
                <Text style={S.label}>Vì sao được gợi ý?</Text>
              </Pressable>
              {choice.rank === 1 && eligible.some(other => other.recommendationId === tracking.recommendationId && other.rank === 2) &&
                <Pressable accessibilityRole="button" onPress={() => setInspection({ recommendationId: tracking.recommendationId })}
                  style={{ minHeight: 44, justifyContent: 'center' }}>
                  <Text style={S.label}>So sánh phương án</Text>
                </Pressable>}
            </View>}
            {!!choice.variantIds?.length && <Button title="Thêm vào giỏ" secondary disabled={!cart || adding} onPress={() => addProducts(choice)} />}
            {choice.action === 'PLAN' && (tracking
              ? <Button title="Chọn phương án" disabled={adding} onPress={() => choosePlan(choice)} />
              : <Button secondary title="Tải lại gợi ý" onPress={() => reload(new AbortController().signal)} />)}
          </Plan>;
        }
        return choice.action.startsWith('PROFILE_') && choice.action !== 'PROFILE_PICK' ?
          <Button key={choice.id} title={choice.label} secondary={choice.action !== 'PROFILE_SAVE'}
            onPress={() => submit(choice.action, choice.label, choice.id)} /> :
          <Choice key={choice.id} title={choice.label}
          role={choice.action === 'SERVICE' ? 'checkbox' : 'radio'} selected={choice.selected} disabled={choice.included}
          detail={choice.included ? 'Đã gồm trong combo' : choice.action === 'PET' ? speciesLabel(choice.detail) : choice.detail?.replace(/^(\d+(?:\.\d+)?) đ/, (_, amount) => money(amount))}
          onPress={() => submit(choice.action === 'SERVICE' ? 'TOGGLE_SERVICE' : choice.action, choice.selected ? 'Bỏ ' + choice.label : choice.label, choice.id)} />;
      })}
      <View style={{ gap: 12 }}>
        <RecommendationFeedback feedback={feedback} />
        {!busy && !failure && <>
          {reply?.stage === 'CARE_HISTORY' && <Button secondary title="Tiếp tục đặt lịch" onPress={() => submit('START', 'Tiếp tục đặt lịch')} />}
          {reply?.choices?.some(choice => choice.selected) && <Button title="Tiếp tục" onPress={() => submit('DONE_SERVICES', 'Tiếp tục với các dịch vụ đã chọn')} />}
          {['DATE','TIME','SLOT','CONFIRM','CLARIFY'].includes(reply?.stage) && <Button secondary title="Chỉnh dịch vụ" onPress={() => submit('EDIT_SERVICES', 'Chỉnh dịch vụ')} />}
          {(reply?.slots || []).map((slot, index) => <Choice key={slot.id} title={`${index + 1}. ${dateLabel(slot.startTime)}`} detail={`Đến ${dateLabel(slot.endTime)} · ${slot.staffName}`} onPress={() => submit('SLOT', `Chọn giờ ${dateLabel(slot.startTime)} · ${slot.staffName}`, slot.id)} />)}
        </>}
        {draft && <View style={[S.card, { gap: 12 }]}>
          <Text accessibilityRole="header" style={S.heading}>Kiểm tra bản nháp</Text>
          <Text style={S.label}>{draft.petName} · {draft.durationMinutes} phút</Text>
          {draft.items?.length ? draft.items.map(item => <Text key={item.serviceId} style={S.body}>{item.name} · {item.minutes} phút · {money(item.price)}</Text>) : <Text style={S.body}>{draft.serviceName}</Text>}
          <Text style={S.body}>{dateLabel(draft.slot.startTime)} – {dateLabel(draft.slot.endTime)}</Text>
          <Text style={S.body}>Nhân viên ưu tiên: {draft.slot.staffName}</Text>
          {[['Tiền dịch vụ', draft.subtotal], ['Ưu đãi thành viên', -Number(draft.discount)], ['Tổng thanh toán', draft.total]].map(([label, amount]) => <View key={label} style={S.row}><Text style={[S.body, { flex: 1 }]}>{label}</Text><Text style={S.label}>{money(amount)}</Text></View>)}
          {draft.careNotes ? <Text style={S.body}>Lưu ý cho nhân viên: {draft.careNotes}</Text> : null}
          <Text style={S.body}>Chưa giữ chỗ. Bản nháp có hiệu lực đến {dateLabel(draft.expiresAt)}; hệ thống sẽ kiểm tra lại giờ và giá khi xác nhận.</Text>
          <Button title={busy ? 'Đang kiểm tra…' : 'Xác nhận đặt lịch'} disabled={busy} onPress={() => submit('CONFIRM', '', undefined, draft.id)} />
          <Text style={S.body}>Muốn đổi thông tin? Bạn nhắn bên dưới, ví dụ “đổi sang ngày mai buổi chiều”.</Text>
        </View>}
        {booking && <View style={[S.card, { gap: 12 }]}><Text style={S.heading}>Lịch hẹn của {booking.petName}</Text><Text style={S.label}>BK-{booking.id.slice(0, 8).toUpperCase()} · {money(booking.totalAmount)}</Text><Text style={S.body}>{bookingStatusLabel(booking.status)}</Text><Button title="Xem lịch vừa đặt" onPress={() => router.push({ pathname: '/(customer)/appointments', params: { appointmentId: booking.id, createdBookingId: booking.id } })} />{['UNPAID', 'PARTIALLY_PAID'].includes(booking.paymentStatus) && !booking.payment?.reviewRequired && !['CANCELLED', 'NO_SHOW'].includes(booking.status) && <Button title="Thanh toán VietQR" secondary onPress={() => router.push({ pathname: '/(customer)/payment', params: { bookingId: booking.id } })} />}</View>}
        {busy && <View accessibilityLiveRegion="polite" style={{ flexDirection: 'row', gap: 10, alignItems: 'center', minHeight: 48 }}><ActivityIndicator color={C.navy} /><Text style={S.body}>Mình đang kiểm tra thông tin…</Text></View>}
        {notice ? <Text accessibilityLiveRegion="polite" style={S.body}>{notice}</Text> : null}
        {added && <Button title="Xem giỏ hàng" secondary onPress={() => router.navigate({ pathname:'/(customer)/shop', params:{view:'cart'} })} />}
        {!!storageError && <Text style={S.error}>{storageError}</Text>}
        {failure && <View accessibilityRole="alert" style={{ gap: 10 }}><Text style={S.error}>{failure.text}</Text><Button title="Gửi lại yêu cầu" disabled={busy} secondary onPress={() => submit(undefined, undefined, undefined, undefined, failure.body)} /></View>}
      </View>
    </ScrollView>
    <View style={{ padding: 12, borderTopWidth: 1, borderTopColor: C.border, backgroundColor: C.white }}>
      <View style={{ flexDirection: 'row', gap: 8, alignItems: 'flex-end', width: '100%', maxWidth: 760, alignSelf: 'center' }}>
        <TextInput accessibilityLabel="Tin nhắn cho trợ lý PetCare" placeholder="Nhắn cho PetCare…" placeholderTextColor={C.mutedLight} selectionColor={C.sky} value={input} onChangeText={setInput} onFocus={() => setFocused(true)} onBlur={() => setFocused(false)} multiline returnKeyType="send" submitBehavior="submit" onSubmitEditing={() => { if (!busy) submit(); }} maxLength={1000} style={[S.input, { flex: 1, minHeight: 50, maxHeight: 120, paddingTop: 13, borderColor: focused ? C.sky : C.border }]} />
        <Pressable accessibilityRole="button" accessibilityLabel="Gửi tin nhắn" accessibilityState={{ disabled: busy || !input.trim() }} disabled={busy || !input.trim()} onPress={() => submit()} style={({ pressed }) => ({ width: 50, height: 50, borderRadius: 25, justifyContent: 'center', alignItems: 'center', backgroundColor: pressed ? C.navyPressed : C.navy, opacity: busy || !input.trim() ? .4 : 1 })}><Ionicons name="arrow-up" color={C.white} size={24} /></Pressable>
      </View>
    </View>
  </KeyboardAvoidingView>;
}
