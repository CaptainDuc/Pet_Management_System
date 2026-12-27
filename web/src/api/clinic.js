const API_BASE = import.meta.env.VITE_API_URL || "http://localhost:8000/api/v1";
import { refreshAccessToken } from './session';

async function request(endpoint, { method = "GET", token, body, accept, signal, idempotencyKey } = {}) {
  const headers = {};
  if (idempotencyKey) headers["Idempotency-Key"] = idempotencyKey;
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
  }
  if (token) {
    headers["Authorization"] = `Bearer ${token}`;
  }

  let response;
  try {
    response = await fetch(`${API_BASE}${endpoint}`, {
      method,
      signal,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
    if (response.status === 401 && token) {
      const freshToken = await refreshAccessToken(token);
      response = await fetch(`${API_BASE}${endpoint}`, {
        method,
        signal,
        headers: { ...headers, Authorization: `Bearer ${freshToken}` },
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });
    }
  } catch (error) {
    if (!(error instanceof TypeError)) throw error;
    const networkError = new Error(
      "Không thể kết nối đến máy chủ backend (http://localhost:8000)."
    );
    networkError.status = 0;
    throw networkError;
  }

  let payload = null;
  const contentType = response.headers.get("content-type");
  if (contentType && contentType.includes("application/json")) {
    payload = await response.json();
  }

  if (!response.ok) {
    const error = new Error(
      payload?.message || `Yêu cầu thất bại (HTTP ${response.status})`
    );
    error.status = response.status;
    error.payload = payload;
    throw error;
  }

  if (accept && (!payload?.success || !accept(response.status, payload.data))) {
    throw new Error('Chưa xác nhận được kết quả từ máy chủ.');
  }
  return payload?.data;
}

function query(params) {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== "") {
      search.set(key, value);
    }
  });
  const qs = search.toString();
  return qs ? `?${qs}` : "";
}

async function listAll(endpoint, token) {
  const rows = [];
  let page = 0;
  let result;
  do {
    result = await request(`${endpoint}${query({ page, size: 50 })}`, { token });
    rows.push(...result.content);
    page += 1;
  } while (page < result.totalPages);
  return rows;
}

export const clinicApi = {
  shopCatalog: token => request('/shop/catalog', { token }),
  shopOrders: (token, mine = false) => request('/shop/orders' + (mine ? '?mine=true' : ''), { token }),
  shopAddons: token => request('/shop/addons', { token }),
  createShopOrder: (body, token) => request('/shop/orders', { method: 'POST', body, token }),
  changeShopOrder: (id, action, token) => request(`/shop/orders/${id}/${action}`, { method: 'POST', token }),
  saveShopItem: (type, body, token) => request(`/shop/${type}${body.id ? '/' + body.id : ''}`,
    { method: body.id ? 'PUT' : 'POST', body, token }),
  aiOperations: (token, days, signal) => request('/ai/operations' + query({ days }), { token, signal }),
  studyStatus: (token, signal) => request('/ai/recommendations/study', { token, signal }),
  submitStudy: (token, body, signal) => request('/ai/recommendations/study', { token, method: 'POST', body, signal }),
  withdrawStudy: (token, signal) => request('/ai/recommendations/study', { token, method: 'DELETE', signal }),
  studySummary: (token, signal) => request('/ai/recommendations/study/summary', { token, signal }),
  petPreferences: (token, petId, before, signal) =>
    request('/ai/recommendations/preferences/' + petId + query({ before }), { token, signal }),
  updatePetPreferences: (token, petId, body, signal) =>
    request('/ai/recommendations/preferences/' + petId, { token, method: 'POST', body, signal }),
  recommendProducts: (body, token) => request('/ai/recommendations/products', { method: 'POST', body, token }),
  recommendationOptions: token => request('/ai/recommendations/options', { token }),
  recommendServices: (token, body) => request('/ai/recommendations', { token, method: 'POST', body }),
  recommendationExplanation: (token, recommendationId, signal) =>
    request(`/ai/recommendations/${recommendationId}/explanation`, { token, signal }),
  displayRecommendation: (token, { recommendationId, optionId }) =>
    request(`/ai/recommendations/${recommendationId}/events`, {
      token, method: 'POST', body: { optionId, eventType: 'DISPLAYED' }, accept: status => status === 200,
    }),
  submitRecommendationFeedback: (token, { recommendationId, optionId, reasons }) =>
    request(`/ai/recommendations/${recommendationId}/feedback`, {
      token, method: 'POST', body: { optionId, reasons }, signal: AbortSignal.timeout?.(15000),
      accept: (status, data) => status === (data?.duplicate ? 200 : 201),
    }),
  auditPage: (page, dateTo, token) => request('/audit' + query({ page, size: 30, dateTo }), { token }),
  bookingChat: (token, body) => request('/ai/booking-chat', { token, method: 'POST', body }),
  getBookingChat: (id, token) => request(`/ai/booking-chat/${id}`, { token }),
  paymentReviews: token => request('/bookings/payment-reviews', { token }),
  recordRefund: (id, token, body) => request(`/bookings/${id}/record-refund`, { token, method: 'POST', body }),
  publicReviews: () => request('/reviews/public'),
  serviceHours: () => request('/services/hours'),
  myReview: (id, token) => request('/reviews/' + id, { token }),
  submitReview: (id, token, body) => request('/reviews/' + id, { token, method: 'POST', body }),
  myAttendance(token) {
    return request('/schedules/attendance/me', { token });
  },
  clockShift(token, body) {
    return request('/schedules/attendance/me', { method: 'PUT', token, body });
  },
  staffRoster: token => request('/staff/roster', { token }),
  staffSkills: (id, token) => request('/staff/' + id + '/skills', { token }),
  addStaffSkill: (id, serviceId, token) => request('/staff/' + id + '/skills', { method: 'POST', token, body: { serviceIds: [serviceId] } }),
  removeStaffSkill: (id, skillId, token) => request('/staff/' + id + '/skills/' + skillId, { method: 'DELETE', token }),

  createStaffProfile(body, token) {
    return request('/staff', { method: 'POST', body, token });
  },

  getBooking(id, token) {
    return request(`/bookings/${encodeURIComponent(id)}`, { token });
  },

  pendingAssignments(token) {
    return request('/bookings/queue/pending', { token });
  },

  receptionInbox: (unreadOnly, token) => request('/bookings/queue/messages' + query({ unreadOnly }), { token }),
  receptionMessages: (id, token) => request(`/bookings/queue/${id}/messages`, { token }),
  markMessagesRead: (id, throughId, token) => request(`/bookings/queue/${id}/messages/${throughId}/read`, { method: 'POST', token }),

  assignmentOptions(visit, token) {
    return request(`/bookings/queue/${visit.bookingId}/${visit.itemId}/candidates`, { token });
  },

  assignVisit(visit, targetSlotId, customerAgreed, token) {
    return request(`/bookings/queue/${visit.bookingId}/${visit.itemId}/assign`, {
      method: 'POST', token, body: {
        expectedSlotId: visit.slotId, targetSlotId, customerAgreed,
        expectedSlotIds: visit.assignmentItems?.map(item => item.slotId),
      },
    });
  },

  visitQueue(date, mine, token) {
    return request(`/bookings/queue${mine ? '/mine' : ''}${query({ date })}`, { token });
  },

  myCareHistory(token, signal) {
    return request('/bookings/queue/mine/history', { token, signal });
  },

  previousCare(bookingId, itemId, token) {
    return request(`/bookings/queue/${bookingId}/${itemId}/previous-care`, { token });
  },

  findClientPets(contact, token) {
    return request('/bookings/queue/client-pets', { method: 'POST', body: { contact }, token });
  },

  clients(search, token) {
    return request(`/bookings/queue/clients${query({ search })}`, { token });
  },

  walkIn(customerId, body, token) {
    return request(`/bookings/queue/walk-in/${customerId}`, { method: 'POST', body, token });
  },

  visitAction(visit, action, token, body) {
    return request(`/bookings/queue/${visit.bookingId}/${visit.itemId}/${action}`, {
      method: 'POST', body: action === 'check-in' ? { slotId: visit.slotId } : body, token,
    });
  },

  markNoShow(bookingId, token) {
    return request(`/bookings/queue/${bookingId}/no-show`, { method: 'POST', token });
  },

  ownerReport(token) {
    return request('/analytics/dashboard', { token });
  },

  careHistory(petId, token) {
    return request(`/pets/${petId}/care-history`, { token });
  },

  listPets(token) {
    return request(`/pets${query({ page: 0, size: 50 })}`, { token });
  },

  listAllPets(token) {
    return listAll('/pets', token);
  },

  getPet(id, token) {
    return request(`/pets/${id}`, { token });
  },

  createPet(payload, token) {
    return request("/pets", { method: "POST", token, body: payload });
  },

  updatePet(id, payload, token) {
    return request(`/pets/${id}`, { method: "PUT", token, body: payload });
  },

  deletePet(id, token) {
    return request(`/pets/${id}`, { method: "DELETE", token });
  },

  listAllServices(token) {
    return listAll('/services', token);
  },

  serviceCategories(token) {
    return request('/services/categories', { token });
  },

  listBookings(token, params = {}) {
    return request(`/bookings${query({ page: 0, size: 50, ...params })}`, {
      token,
    });
  },

  listAllBookings(token) {
    return listAll('/bookings', token);
  },

  memberDiscount(token, customerId) {
    return request(customerId ? `/loyalty/customer/${customerId}/discount` : '/loyalty/discount', { token });
  },

  createBooking(payload, token) {
    return request("/bookings", { method: "POST", token, body: payload });
  },

  availableSlots(params, token) {
    return request(`/schedules/slots/available${query(params)}`, { token });
  },

  availableDoctors(params, token) {
    return request(`/schedules/doctors/available${query(params)}`, { token });
  },

  moveOptions(bookingId, itemId, date, token) {
    return request(`/bookings/${bookingId}/items/${itemId}/slots${query({ date })}`, { token });
  },

  reschedule(bookingId, itemId, expectedSlotId, timeSlotId, token) {
    return request(`/bookings/${bookingId}/items/${itemId}/reschedule`, {
      method: 'POST', token, body: { expectedSlotId, timeSlotId },
    });
  },

  shiftStaff(token) {
    return request('/schedules/staff', { token });
  },

  staffProfiles(token) {
    return listAll('/staff', token);
  },

  shifts(dateFrom, dateTo, token) {
    return request(`/schedules${query({ dateFrom, dateTo })}`, { token });
  },

  createShift(body, token) {
    return request('/schedules', { method: 'POST', body, token });
  },

  updateShift(id, body, token) {
    return request(`/schedules/${id}`, { method: 'PUT', body, token });
  },

  setShiftAvailability(id, available, token) {
    return request(`/schedules/${id}/availability`, { method: 'PATCH', body: { available }, token });
  },

  shiftBookings(id, token) {
    return request(`/bookings/by-shift/${id}`, { token });
  },

  deleteShift(id, token) {
    return request(`/schedules/${id}`, { method: 'DELETE', token });
  },

  validatePromotion(code, bookingTotal, token, customerId) {
    return request("/promotions/validate", {
      method: "POST",
      token,
      body: { code, bookingTotal, ...(customerId && { customerId }) },
    });
  },

  checkCounterPayment(id, token) {
    return request(`/bookings/${id}/check-cash`, { method: "POST", token });
  },

  markBookingPaid(id, token) {
    return request(`/bookings/${id}/mark-paid`, { method: "POST", token });
  },

  reportBookingIssue(id, message, token) {
    return request(`/bookings/${id}/report`, {
      method: "POST",
      token,
      body: { message },
    });
  },

  cancelBooking(id, reason, token) {
    return request(`/bookings/${id}/cancel`, {
      method: 'POST',
      token,
      body: { reason: reason || 'Khách hàng hủy lịch hẹn' },
    });
  },
};

export const invoiceApi = {
  getByBooking: (id, token) => request(`/invoices/by-booking/${id}`, { token }),
  listInvoices(token, params = {}) {
    return request(`/invoices${query({ page: 0, size: 50, ...params })}`, {
      token,
    });
  },

  issueInvoice(bookingId, token) {
    return request("/invoices", { method: "POST", token, body: { bookingId }, idempotencyKey: `invoice-${bookingId}` });
  },

  getByBooking(bookingId, token) {
    return request(`/invoices/by-booking/${bookingId}`, { token });
  },

  getInvoice(id, token) {
    return request(`/invoices/${id}`, { token });
  },
};

export const promotionApi = {
  mine(token) {
    return request('/promotions/mine', { token });
  },
  list(token) {
    return request('/promotions', { token });
  },

  get(id, token) {
    return request(`/promotions/${id}`, { token });
  },

  create(payload, token) {
    return request('/promotions', { method: 'POST', token, body: payload });
  },

  update(id, payload, token) {
    return request(`/promotions/${id}`, { method: 'PUT', token, body: payload });
  },

  toggle(id, token) {
    return request(`/promotions/${id}/toggle`, { method: 'PATCH', token });
  },

  delete(id, token) {
    return request(`/promotions/${id}`, { method: 'DELETE', token });
  },

  validate(code, bookingTotal, token) {
    return request('/promotions/validate', {
      method: 'POST',
      token,
      body: { code, bookingTotal },
    });
  },
};

export const medicalApi = {
  listRecordsByPet(petId, token) {
    return request(`/medical/records/pet/${petId}`, { token });
  },

  getRecord(id, token) {
    return request(`/medical/records/${id}`, { token });
  },

  createRecord(body, token) {
    return request('/medical/records', { method: 'POST', body, token });
  },

  updateRecord(id, body, token) {
    return request(`/medical/records/${id}`, { method: 'PUT', body, token });
  },

  listVaccinationsByPet(petId, token) {
    return request(`/medical/vaccinations/pet/${petId}`, { token });
  },

  listDueVaccinations(days = 30, token) {
    return request(`/medical/vaccinations/due${query({ days })}`, { token });
  },

  createVaccination(body, token) {
    return request('/medical/vaccinations', { method: 'POST', body, token });
  },

  updateVaccination(id, body, token) {
    return request(`/medical/vaccinations/${id}`, { method: 'PUT', body, token });
  },
};
