import React from 'react';
import ClinicVisitQueue from '../../components/ClinicVisitQueue';
import CareHistory from '../../components/CareHistory';

export default function CareDashboard({ activeTab, token }) {
  return activeTab === 'history' ? <CareHistory token={token} /> : <ClinicVisitQueue token={token} />;
}
