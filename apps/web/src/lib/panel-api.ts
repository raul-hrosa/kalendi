import type {
  AvailablePlan,
  AppointmentList,
  AppointmentStatus,
  AppointmentView,
  Availability,
  AvailableDates,
  Billing,
  CheckoutResponse,
  ForgotPasswordRequest,
  PlanKey,
  SignupRequest,
  ContactDetail,
  ContactPage,
  ContactView,
  EraseContactResult,
  CreateAppointmentRequest,
  CreateContactRequest,
  CreateSeriesRequest,
  CreateServiceRequest,
  EndSeriesResult,
  LoginRequest,
  Overview,
  ApproveAppointmentRequest,
  RescheduleAppointmentRequest,
  SeriesResult,
  ServiceList,
  ServiceView,
  Session,
  SettingsView,
  UpdateAppointmentRequest,
  UpdateContactRequest,
  UpdateServiceRequest,
  UpdateSettingsRequest,
} from '@rhrosa/contracts';
import { request } from './http';

const id = (value: string) => encodeURIComponent(value);

/** Cliente tipado das rotas de autenticação e do painel (spec 7.1 e 7.3 a 7.8). */
export const panelApi = {
  auth: {
    login: (body: LoginRequest) => request<Session>('/auth/login', { method: 'POST', body }),
    logout: () => request<{ ok: true }>('/auth/logout', { method: 'POST' }),
    forgotPassword: (body: ForgotPasswordRequest) =>
      request<{ ok: true }>('/auth/forgot-password', { method: 'POST', body }),
    me: () => request<Session>('/auth/me'),
    signup: (body: SignupRequest) => request<Session>('/auth/signup', { method: 'POST', body }),
    /** O piloto é por convite: o cadastro aberto pode estar fechado. */
    signupStatus: () => request<{ enabled: boolean }>('/auth/signup-status'),
    verifyEmail: (token: string) =>
      request<{ ok: true }>('/auth/verify-email', { method: 'POST', body: { token } }),
    switchTenant: (tenantId: string) =>
      request<Session>('/auth/switch-tenant', { method: 'POST', body: { tenantId } }),
    endSupport: () => request<Session>('/auth/support-session/end', { method: 'POST' }),
  },

  billing: {
    get: () => request<Billing>('/billing'),
    plans: () => request<AvailablePlan[]>('/billing/plans'),
    checkout: (planKey: PlanKey, addonKeys: string[] = []) =>
      request<CheckoutResponse>('/billing/checkout', {
        method: 'POST',
        body: { planKey, addonKeys },
      }),
    change: (planKey: PlanKey, addonKeys: string[]) =>
      request<Billing>('/billing/subscription', { method: 'PUT', body: { planKey, addonKeys } }),
  },

  contacts: {
    list: (q: { search?: string; cursor?: string; limit?: number }) =>
      request<ContactPage>('/contacts', { query: q }),
    detail: (contactId: string) => request<ContactDetail>(`/contacts/${id(contactId)}`),
    create: (body: CreateContactRequest) =>
      request<ContactView>('/contacts', { method: 'POST', body }),
    update: (contactId: string, body: UpdateContactRequest) =>
      request<ContactView>(`/contacts/${id(contactId)}`, { method: 'PATCH', body }),
    erase: (contactId: string) =>
      request<EraseContactResult>(`/contacts/${id(contactId)}/erase`, {
        method: 'POST',
        body: { confirm: true },
      }),
  },

  services: {
    list: () => request<ServiceList>('/services'),
    create: (body: CreateServiceRequest) =>
      request<ServiceView>('/services', { method: 'POST', body }),
    update: (serviceId: string, body: UpdateServiceRequest) =>
      request<ServiceView>(`/services/${id(serviceId)}`, { method: 'PATCH', body }),
  },

  appointments: {
    list: (q: {
      from?: string;
      to?: string;
      status?: AppointmentStatus[];
      paid?: boolean;
      limit?: number;
    }) =>
      request<AppointmentList>('/appointments', {
        query: { ...q, status: q.status?.length ? q.status.join(',') : undefined },
      }),
    detail: (appointmentId: string) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}`),
    create: (body: CreateAppointmentRequest) =>
      request<AppointmentView>('/appointments', { method: 'POST', body }),
    update: (appointmentId: string, body: UpdateAppointmentRequest) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}`, { method: 'PATCH', body }),
    approve: (appointmentId: string, body: ApproveAppointmentRequest = {}) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/approve`, {
        method: 'POST',
        body,
      }),
    decline: (appointmentId: string) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/decline`, {
        method: 'POST',
        body: {},
      }),
    cancel: (appointmentId: string, reason?: string) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/cancel`, {
        method: 'PATCH',
        body: reason ? { reason } : {},
      }),
    reschedule: (appointmentId: string, body: RescheduleAppointmentRequest) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/reschedule`, {
        method: 'POST',
        body,
      }),
    availableDates: (serviceId: string) =>
      request<AvailableDates>('/appointments/available-dates', { query: { serviceId } }),
    availability: (serviceId: string, date: string) =>
      request<Availability>('/appointments/availability', { query: { serviceId, date } }),
  },

  series: {
    create: (body: CreateSeriesRequest) =>
      request<SeriesResult>('/appointment-series', { method: 'POST', body }),
    end: (seriesId: string) =>
      request<EndSeriesResult>(`/appointment-series/${id(seriesId)}/end`, { method: 'POST' }),
  },

  overview: () => request<Overview>('/overview'),

  settings: {
    get: () => request<SettingsView>('/settings'),
    update: (body: UpdateSettingsRequest) =>
      request<SettingsView>('/settings', { method: 'PATCH', body }),
  },

  demo: {
    reset: () => request<unknown>('/demo/reset', { method: 'POST' }),
  },
};
