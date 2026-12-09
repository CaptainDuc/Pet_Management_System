import React from 'react';
import ClinicVisitQueue from '../../components/ClinicVisitQueue';
import ShiftAttendance from '../../components/ShiftAttendance';

export default function CareDashboard({ activeTab, token }) {
  return activeTab === 'attendance' ? <ShiftAttendance token={token} /> : <ClinicVisitQueue token={token} />;
}
