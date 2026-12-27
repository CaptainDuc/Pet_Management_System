import { useRef, useState } from 'react';
import { Text, View } from 'react-native';
import api from './api/client';
import { S } from './theme';
import { Button } from './ui';
import { criteria } from '../../web/src/components/recommendation';
import { mergeProfile, percent, preferenceChange, profileError, profileSummary, resetNotice } from '../../web/src/components/preferenceView';

export default function PetPreferences({ petId }) {
  const [profile, setProfile] = useState(null);
  const [confirm, setConfirm] = useState(false);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const pending = useRef(false);
  const url = '/ai/recommendations/preferences/' + petId;

  async function load(action, more = false) {
    if (pending.current) return;
    pending.current = true;
    setConfirm(false);
    setBusy(true);
    setError('');
    try {
      const result = action
        ? await api.post(url, { action, version: profile.version, feedbackCount: profile.feedbackCount })
        : await api.get(url, { params: more ? { before: profile.nextBefore } : {} });
      setProfile(mergeProfile(petId, result, more ? profile : null));
    } catch (err) {
      setError(profileError(err));
      setProfile(null);
    } finally { setBusy(false); pending.current = false; }
  }

  if (!profile) return <View style={{ gap: 8 }}>
    {!!error && <Text accessibilityRole="alert" style={S.error}>{error}</Text>}
    <Button secondary title={busy ? 'Đang tải…' : error ? 'Tải lại sở thích' : 'Sở thích gợi ý'}
      icon="options-outline" disabled={busy} onPress={() => load()} />
  </View>;
  return <View style={S.card}>
    <Text style={S.heading}>Sở thích gợi ý</Text>
    <Text accessibilityLiveRegion="polite" style={S.body}>{profileSummary(profile)}</Text>
    {criteria.map(([key, label]) => <Text style={S.label} key={key}>{label} · {percent(profile.weights[key])}</Text>)}
    {confirm ? <>
      <Text style={S.body}>{resetNotice}</Text>
      <Button title="Giữ sở thích" secondary onPress={() => setConfirm(false)} />
      <Button title="Xác nhận đặt lại" onPress={() => load('RESET')} />
    </> : <>
      <Button disabled={busy || !profile.available} title={profile.paused ? 'Tiếp tục cá nhân hóa' : 'Tạm dừng cá nhân hóa'}
        onPress={() => load(profile.paused ? 'RESUME' : 'PAUSE')} />
      {profile.feedbackCount > profile.resetRevision && <Button secondary disabled={busy}
        title="Đặt lại sở thích" onPress={() => load('RESET')} />}
    </>}
    <Text style={S.label}>Lịch sử phản hồi</Text>
    {!profile.history.length && <Text style={S.body}>Chưa có phản hồi nào cho bé.</Text>}
    {profile.history.map(entry => {
      const { date, reasons, changes } = preferenceChange(entry);
      return <View key={entry.revision} style={{ gap: 4 }}>
        {profile.resetRevision === entry.revision && <Text style={S.body}>Các phản hồi bên dưới có trước lần đặt lại gần nhất.</Text>}
        <Text style={S.label}>{date} · {reasons}</Text>
        {changes.map(line => <Text key={line} style={S.body}>{line}</Text>)}
      </View>;
    })}
    {!!profile.nextBefore && <Button secondary disabled={busy} title="Xem thêm phản hồi" onPress={() => load(null, true)} />}
    <Button secondary disabled={busy} title="Thu gọn" onPress={() => setProfile(null)} />
  </View>;
}
