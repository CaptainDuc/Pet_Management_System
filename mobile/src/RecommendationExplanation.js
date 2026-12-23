import { useEffect, useState } from 'react';
import { ActivityIndicator, Modal, Pressable, ScrollView, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Ionicons } from '@expo/vector-icons';
import { criteria, matchesOffer } from '../../web/src/components/recommendation';
import api from './api/client';
import { C, S, money } from './theme';
import { Button } from './ui';

const number = new Intl.NumberFormat('vi-VN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const signed = n => (n > 0 ? '+' : '') + number.format(n);
const labels = [['needs', 'Đáp ứng nhu cầu'], ...criteria];

function Difference({ pair, high, low }) {
  const { priceDelta, minutesDelta } = pair;
  const price = priceDelta === 0 ? 'cùng giá' : (priceDelta < 0 ? 'rẻ hơn ' : 'đắt hơn ') + money(Math.abs(priceDelta));
  const time = minutesDelta === 0 ? 'cùng thời lượng' : (minutesDelta < 0 ? 'nhanh hơn ' : 'lâu hơn ') + Math.abs(minutesDelta) + ' phút';
  const [open, setOpen] = useState(false);
  return <View style={{ backgroundColor: C.selected, padding: 15, borderRadius: 14, gap: 6 }}>
    <Text style={S.label}>{high.name} {time} {priceDelta * minutesDelta < 0 ? 'nhưng' : 'và'} {price} so với {low.name}.</Text>
    {!!pair.reason && <Text style={S.body}>{pair.reason}</Text>}
    <Pressable accessibilityRole="button" accessibilityState={{ expanded: open }}
      style={{ minHeight: 44, justifyContent: 'center' }} onPress={() => setOpen(!open)}>
      <Text style={S.label}>{open ? 'Ẩn chênh lệch điểm' : 'Xem chênh lệch điểm'}</Text>
    </Pressable>
    {open && <>
      {criteria.map(([key, label]) => Number.isFinite(pair[key + 'Points']) &&
        <Text key={key} style={S.body}>{label}  {signed(pair[key + 'Points'])}</Text>)}
      <Text style={S.label}>Tổng điểm hiển thị  {signed(pair.scoreDelta)}</Text>
    </>}
  </View>;
}

function Breakdown({ plan, weights }) {
  const [open, setOpen] = useState(false);
  if (!labels.every(([key]) => Number.isFinite(plan.contributions?.[key]))) return null;
  return <View style={{ gap: 8 }}>
    <Pressable accessibilityRole="button" accessibilityLabel="Xem cách PetCare đánh giá" accessibilityState={{ expanded: open }}
      style={[S.row, { minHeight: 44 }]} onPress={() => setOpen(!open)}>
      <Text style={[S.label, { flex: 1 }]}>Xem cách PetCare đánh giá</Text>
      <Ionicons name={open ? 'chevron-up' : 'chevron-down'} size={18} color={C.navy} />
    </Pressable>
    {open && <>
      {labels.map(([key, label]) => <View key={key} style={{ gap: 4 }}>
        <View style={S.row}>
          <Text style={[S.body, { flex: 1 }]}>{label}</Text>
          <Text style={S.label}>{number.format(plan.contributions[key])}</Text>
        </View>
        <View style={{ height: 6, borderRadius: 4, backgroundColor: C.selected }}>
          <View style={{ height: 6, borderRadius: 4, backgroundColor: C.navy,
            width: Math.max(0, Math.min(100, plan.contributions[key])) + '%' }} />
        </View>
      </View>)}
      {weights && criteria.every(([key]) => weights[key] != null && Number.isFinite(Number(weights[key]))) &&
        <Text style={S.body}>Mức ảnh hưởng của từng tiêu chí gồm {criteria.map(([key, label]) =>
          label.toLowerCase() + ' ' + number.format(Number(weights[key]) * 100) + '%').join(', ')}.</Text>}
      <Text style={S.body}>Điểm dùng để xếp hạng gợi ý. Từng giá trị được làm tròn riêng.</Text>
    </>}
  </View>;
}

function Report({ data, optionId, choices, onChoose }) {
  const [index, setIndex] = useState(0);
  const byId = id => data.options.find(p => p.optionId === id);
  const pair = optionId ? data.comparisons.find(p => [p.higherId, p.lowerId].includes(optionId)) : data.comparisons[index];
  const high = pair && byId(pair.higherId);
  const low = pair && byId(pair.lowerId);
  const plans = optionId ? [byId(optionId)] : [high, low];
  return <>
    {!optionId && data.comparisons.length > 1 &&
      <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
        {data.comparisons.map((item, i) =>
          <Pressable key={i} accessibilityRole="button" accessibilityState={{ selected: index === i }}
            style={[S.chip, index === i && S.chipSelected]} onPress={() => setIndex(i)}>
            <Text style={S.label}>Hạng {byId(item.higherId).rank} và {byId(item.lowerId).rank}</Text>
          </Pressable>)}
      </View>}
    <Text style={S.body}>{data.basis}</Text>
    {!!data.needs.length && <View>
      <Text style={S.label}>Đáp ứng {data.needs.length}/{data.needs.length} nhu cầu</Text>
      <Text style={S.body}>{data.needs.join(', ')}</Text>
    </View>}
    {pair && <Difference key={index} pair={pair} high={high} low={low} />}
    {plans.map(plan => <View key={plan.optionId} style={S.card}>
      <Text style={S.label}>Hạng {plan.rank} · {number.format(plan.score)} / 100 điểm</Text>
      <Text accessibilityRole="header" style={S.heading}>{plan.name}</Text>
      <Text style={S.label}>{money(plan.totalPrice)} · {plan.durationMinutes} phút</Text>
      <Text style={S.body}>{plan.components.join(', ') || 'Chưa có chi tiết'}</Text>
      {!!plan.extras.length && <Text style={S.body}>Dịch vụ bổ sung gồm {plan.extras.join(', ')}.</Text>}
      {Number.isFinite(plan.budgetLeft) && Number.isFinite(data.budget) &&
        <Text style={S.body}>Còn {money(plan.budgetLeft)} trong ngân sách {money(data.budget)}.</Text>}
      {Number.isFinite(plan.minutesLeft) && Number.isFinite(data.maxDurationMinutes) &&
        <Text style={S.body}>Còn {plan.minutesLeft} phút so với giới hạn {data.maxDurationMinutes} phút.</Text>}
      <Breakdown plan={plan} weights={data.weights} />
      <Button title={'Chọn phương án hạng ' + plan.rank}
        onPress={() => onChoose(choices.find(c => c.optionId === plan.optionId))} />
    </View>)}
  </>;
}

export default function RecommendationExplanation({ inspection, choices, onClose, onChoose }) {
  const { recommendationId, optionId } = inspection;
  const insets = useSafeAreaInsets();
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState(null);
  useEffect(() => {
    const controller = new AbortController();
    api.get('/ai/recommendations/' + recommendationId + '/explanation', { signal: controller.signal, timeout: 12000 })
      .then(data => { if (!controller.signal.aborted) setResult({ data }); })
      .catch(error => { if (!controller.signal.aborted) setResult({ status: error.status }); });
    return () => controller.abort();
  }, [recommendationId, attempt]);
  const data = result?.data;
  const valid = matchesOffer(data, recommendationId, choices) &&
    (optionId ? data.options.some(p => p.optionId === optionId) : data.comparisons.length > 0);
  const unavailable = data || [401, 403, 404, 409].includes(result?.status);
  return <Modal visible animationType="none" onRequestClose={onClose}>
    <View accessibilityViewIsModal style={{ flex: 1, backgroundColor: C.ground, paddingTop: insets.top }}>
      <View style={[S.row, { paddingHorizontal: 18, paddingVertical: 8, backgroundColor: C.white }]}>
        <Text accessibilityRole="header" style={[S.heading, { flex: 1 }]}>{optionId ? 'Vì sao được gợi ý?' : 'So sánh phương án'}</Text>
        <Pressable accessibilityRole="button" accessibilityLabel="Đóng giải thích" onPress={onClose}
          style={{ padding: 12 }}><Ionicons name="close" size={24} color={C.navy} /></Pressable>
      </View>
      <ScrollView style={{ flex: 1 }} contentContainerStyle={{ alignSelf: 'center', width: '100%', maxWidth: 640,
        padding: 16, gap: 14, paddingBottom: 24 + insets.bottom }}>
        {!result ? <ActivityIndicator accessibilityLabel="Đang tải giải thích" color={C.navy} /> : valid
          ? <Report data={data} optionId={optionId} choices={choices} onChoose={onChoose} />
          : <><Text accessibilityRole="alert" style={S.body}>{unavailable
            ? 'Chi tiết không còn phù hợp với lượt này. Đóng và yêu cầu gợi ý lại nhé.'
            : 'Chưa tải được giải thích. Kiểm tra kết nối rồi thử lại.'}</Text>
            {!unavailable && <Button title="Thử lại" onPress={() => { setResult(null); setAttempt(n => n + 1); }} />}</>}
      </ScrollView>
    </View>
  </Modal>;
}
