import type {
  Availability,
  AvailableDates,
  PatientExchangeResult,
  PatientSessions,
  PublicBookingRequest,
  PublicProfile,
} from '@rhrosa/contracts';
import { request } from './http';

const base = (slug: string) => `/public/psychologists/${encodeURIComponent(slug)}`;

/** Rotas públicas do paciente: sem login de painel. A área do paciente usa o cookie próprio dele. */
export const publicApi = {
  profile: (slug: string) => request<PublicProfile>(base(slug)),
  availableDates: (slug: string, serviceId: string) =>
    request<AvailableDates>(`${base(slug)}/available-dates`, { query: { serviceId } }),
  availability: (slug: string, serviceId: string, date: string) =>
    request<Availability>(`${base(slug)}/availability`, { query: { serviceId, date } }),
  request: (slug: string, body: PublicBookingRequest) =>
    request<{ ok: true }>(`${base(slug)}/requests`, { method: 'POST', body }),
  requestAccess: (slug: string, email: string) =>
    request<{ ok: true }>(`${base(slug)}/access`, { method: 'POST', body: { email } }),
  exchange: (token: string) =>
    request<PatientExchangeResult>('/public/patient/session', { method: 'POST', body: { token } }),
  sessions: () => request<PatientSessions>('/public/patient/sessions'),
  logout: () => request<{ ok: true }>('/public/patient/logout', { method: 'POST' }),
};
