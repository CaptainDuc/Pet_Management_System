import { useState } from 'react';
import { Pressable, Text, View } from 'react-native';
import api from './api/client';
import { Button, Choice, Field } from './ui';
import { S } from './theme';

export default function BookingReview({ bookingId }) {
  const [open, setOpen] = useState(false);
  const [saved, setSaved] = useState(null);
  const [rating, setRating] = useState(0);
  const [comment, setComment] = useState('');
  const [published, setPublished] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const path = `/reviews/${bookingId}`;

  async function readReview() {
    setBusy(true); setError('');
    try {
      const result = await api.get(path);
      setSaved(result?.rating ? result : null); setOpen(true);
    } catch (err) { setOpen(false); setError(err.message); }
    finally { setBusy(false); }
  }

  async function submit() {
    if (busy || !rating) return;
    setBusy(true); setError('');
    try {
      setSaved(await api.post(path, { rating, comment: comment.trim(), published }));
    } catch (err) {
      if (err.status === 409) await readReview();
      else setError(err.message);
    } finally { setBusy(false); }
  }

  return <View style={{ gap: 10 }}>
    {!open ? <Button title={busy ? 'Đang tải đánh giá…' : 'Đánh giá buổi hẹn'} secondary disabled={busy} onPress={readReview} />
      : saved ? <>
        <Text style={S.label}>Đánh giá của bạn · {saved.rating}/5 sao</Text>
        {saved.comment ? <Text style={S.body}>{saved.comment}</Text> : null}
        <Text style={S.body}>{saved.published ? 'Đã chia sẻ ẩn danh trên trang chủ' : 'Chỉ gửi cho cơ sở chăm sóc'}</Text>
      </> : <>
        <Text style={S.heading}>Đánh giá buổi hẹn</Text>
        <View accessibilityRole="radiogroup" accessibilityLabel="Số sao" style={{ flexDirection: 'row', gap: 8, flexWrap: 'wrap' }}>
          {[1, 2, 3, 4, 5].map(value => <Pressable key={value} accessibilityRole="radio" accessibilityLabel={`${value} sao`} aria-checked={rating === value}
            disabled={busy} style={[S.chip, value === rating && S.chipSelected]} onPress={() => setRating(value)}><Text style={S.label}>{value} sao</Text></Pressable>)}
        </View>
        <Field label="Nhận xét (không bắt buộc)" multiline maxLength={1000} editable={!busy} value={comment} onChangeText={setComment} />
        <Choice role="checkbox" title="Chia sẻ đánh giá ẩn danh trên trang chủ" selected={published} disabled={busy} onPress={() => setPublished(value => !value)} />
        <Button title={busy ? 'Đang gửi…' : 'Gửi đánh giá'} disabled={busy || !rating} onPress={submit} />
        <Button title="Để sau" secondary disabled={busy} onPress={() => { setOpen(false); setError(''); }} />
      </>}
    {error ? <Text accessibilityRole="alert" style={S.error}>{error}</Text> : null}
  </View>;
}
