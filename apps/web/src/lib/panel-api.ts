import type {
  AppointmentList,
  AppointmentStatus,
  AppointmentView,
  Availability,
  AvailableDates,
  Billing,
  CheckoutResponse,
  ForgotPasswordRequest,
  GoogleConnectResponse,
  GoogleStatus,
  PlanKey,
  SignupRequest,
  ContactDetail,
  ContactPage,
  ContactView,
  EraseContactResult,
  ConversationDetail,
  ConversationMode,
  ConversationPage,
  ConversationState,
  ConversationStatus,
  ConversationSummary,
  CreateAppointmentRequest,
  CreateContactRequest,
  CreateFaqRequest,
  CreateSeriesRequest,
  CreateServiceRequest,
  DashboardPeriod,
  DashboardWidgets,
  EndSeriesResult,
  FaqEntryView,
  FaqList,
  LoginRequest,
  MessageList,
  ModuleList,
  Overview,
  ApproveAppointmentRequest,
  RescheduleAppointmentRequest,
  SendMessageResponse,
  SeriesResult,
  ServiceList,
  ServiceView,
  Session,
  SettingsView,
  UpdateAppointmentRequest,
  UpdateContactRequest,
  UpdateFaqRequest,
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
    verifyEmail: (token: string) =>
      request<{ ok: true }>('/auth/verify-email', { method: 'POST', body: { token } }),
    switchTenant: (tenantId: string) =>
      request<Session>('/auth/switch-tenant', { method: 'POST', body: { tenantId } }),
    endSupport: () => request<Session>('/auth/support-session/end', { method: 'POST' }),
  },

  google: {
    status: () => request<GoogleStatus>('/integrations/google/status'),
    connect: () => request<GoogleConnectResponse>('/integrations/google/connect', { method: 'POST', body: {} }),
    disconnect: () => request<{ ok: true }>('/integrations/google', { method: 'DELETE' }),
  },

  billing: {
    get: () => request<Billing>('/billing'),
    checkout: (planKey: PlanKey) =>
      request<CheckoutResponse>('/billing/checkout', { method: 'POST', body: { planKey } }),
  },

  conversations: {
    list: (q: {
      status?: ConversationStatus;
      mode?: ConversationMode;
      cursor?: string;
      limit?: number;
    }) => request<ConversationPage>('/conversations', { query: q }),
    summary: () => request<ConversationSummary>('/conversations/summary'),
    detail: (conversationId: string) =>
      request<ConversationDetail>(`/conversations/${id(conversationId)}`),
    messages: (conversationId: string, after?: string) =>
      request<MessageList>(`/conversations/${id(conversationId)}/messages`, {
        query: { after },
      }),
    send: (conversationId: string, text: string) =>
      request<SendMessageResponse>(`/conversations/${id(conversationId)}/messages`, {
        method: 'POST',
        body: { text },
      }),
    setMode: (conversationId: string, mode: ConversationMode) =>
      request<ConversationState>(`/conversations/${id(conversationId)}/mode`, {
        method: 'PATCH',
        body: { mode },
      }),
    close: (conversationId: string) =>
      request<ConversationState>(`/conversations/${id(conversationId)}/close`, {
        method: 'PATCH',
      }),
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
    generateMeet: (appointmentId: string) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/meet`, { method: 'POST', body: {} }),
    approve: (appointmentId: string, body: ApproveAppointmentRequest = {}) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/approve`, { method: 'POST', body }),
    decline: (appointmentId: string) =>
      request<AppointmentView>(`/appointments/${id(appointmentId)}/decline`, { method: 'POST', body: {} }),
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

  faq: {
    list: () => request<FaqList>('/faq'),
    create: (body: CreateFaqRequest) => request<FaqEntryView>('/faq', { method: 'POST', body }),
    update: (faqId: string, body: UpdateFaqRequest) =>
      request<FaqEntryView>(`/faq/${id(faqId)}`, { method: 'PATCH', body }),
    remove: (faqId: string) => request<{ ok: true }>(`/faq/${id(faqId)}`, { method: 'DELETE' }),
  },

  modules: () => request<ModuleList>('/modules'),

  dashboard: {
    widgets: (period: DashboardPeriod) =>
      request<DashboardWidgets>('/dashboard/widgets', { query: { period } }),
  },

  demo: {
    reset: () => request<unknown>('/demo/reset', { method: 'POST' }),
  },
};
