import type {
  AcceptInviteRequest,
  AcceptInviteResponse,
  ApiError,
  AuditPage,
  AuditQuery,
  Catalog,
  CatalogAddon,
  CatalogPlan,
  CreateInviteRequest,
  CreateTenantRequest,
  CreateTenantResponse,
  GrantCourtesyRequest,
  PartnerApplication,
  PartnerApplicationList,
  PartnerStatus,
  SubscriptionEventView,
  InviteLink,
  LoginRequest,
  PlatformOverview,
  PublicInvite,
  Session,
  SupportSessionResponse,
  TenantDetail,
  TenantList,
  TenantListQuery,
  TenantMembers,
  TenantPlanView,
  TenantSubscriptionView,
  UpdatePlanRequest,
  UpdateTenantRequest,
} from '@rhrosa/contracts';
import { API_URL } from '@/lib/api';

/** Erro da API no formato `{ error: { code, message, details } }` (spec 7). */
export class PlatformApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly details?: unknown,
  ) {
    super(message);
    this.name = 'PlatformApiError';
  }

  /** Mensagem de um campo, quando a API devolve `details: [{ path, message }]`. */
  fieldError(path: string): string | undefined {
    if (!Array.isArray(this.details)) return undefined;
    const found = (this.details as { path?: string; message?: string }[]).find(
      (d) => d.path === path,
    );
    return found?.message;
  }
}

async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, {
      ...init,
      credentials: 'include',
      cache: 'no-store',
      headers: {
        ...(init.body ? { 'Content-Type': 'application/json' } : {}),
        ...init.headers,
      },
    });
  } catch {
    throw new PlatformApiError(0, 'NETWORK', 'Sem conexão com o servidor. Tente de novo.');
  }
  const body: unknown = res.status === 204 ? null : await res.json().catch(() => null);
  if (!res.ok) {
    const error = (body as ApiError | null)?.error;
    throw new PlatformApiError(
      res.status,
      error?.code ?? 'INTERNAL',
      error?.message ?? 'Algo deu errado. Tente de novo.',
      error?.details,
    );
  }
  return body as T;
}

const json = (method: string, body?: unknown): RequestInit => ({
  method,
  body: body === undefined ? undefined : JSON.stringify(body),
});

function query(params: Record<string, string | number | undefined | null>) {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== '') search.set(key, String(value));
  }
  const text = search.toString();
  return text ? `?${text}` : '';
}

type CatalogBody = Record<string, unknown>;

const tenantPath = (id: string, rest = '') => `/platform/tenants/${encodeURIComponent(id)}${rest}`;

/** Rotas do console de operação (spec 7.9). Cookie httpOnly enviado com credentials. */
export const platformApi = {
  login: (body: LoginRequest) => call<Session>('/auth/login', json('POST', body)),
  me: () => call<Session>('/auth/me'),
  logout: () => call<{ ok: true }>('/auth/logout', json('POST')),

  overview: () => call<PlatformOverview>('/platform/overview'),

  tenants: (q: TenantListQuery = {}) =>
    call<TenantList>(`/platform/tenants${query({ search: q.search, status: q.status })}`),
  createTenant: (body: CreateTenantRequest) =>
    call<CreateTenantResponse>('/platform/tenants', json('POST', body)),
  tenant: (id: string) => call<TenantDetail>(tenantPath(id)),
  updateTenant: (id: string, body: UpdateTenantRequest) =>
    call<TenantDetail>(tenantPath(id), json('PATCH', body)),

  members: (id: string) => call<TenantMembers>(tenantPath(id, '/members')),
  invite: (id: string, body: CreateInviteRequest) =>
    call<InviteLink>(tenantPath(id, '/invites'), json('POST', body)),
  revokeInvite: (id: string, inviteId: string) =>
    call<{ ok: true }>(tenantPath(id, `/invites/${inviteId}`), json('DELETE')),
  removeMember: (id: string, userId: string) =>
    call<{ ok: true }>(tenantPath(id, `/members/${userId}`), json('DELETE')),
  passwordReset: (id: string, userId: string) =>
    call<InviteLink>(tenantPath(id, `/members/${userId}/password-reset`), json('POST')),

  updatePlan: (id: string, body: UpdatePlanRequest) =>
    call<TenantPlanView>(tenantPath(id, '/plan'), json('PATCH', body)),
  subscriptionHistory: (id: string) =>
    call<SubscriptionEventView[]>(tenantPath(id, '/subscription-history')),
  partners: (status?: PartnerStatus) =>
    call<PartnerApplicationList>(`/platform/partner-applications${query({ status })}`),
  setPartnerStatus: (id: string, status: PartnerStatus) =>
    call<PartnerApplication>(
      `/platform/partner-applications/${encodeURIComponent(id)}`,
      json('PATCH', { status }),
    ),
  grantCourtesy: (id: string, body: GrantCourtesyRequest) =>
    call<TenantSubscriptionView>(tenantPath(id, '/courtesy'), json('POST', body)),

  catalog: () => call<Catalog>('/platform/catalog'),
  catalogCreatePlan: (body: CatalogBody) =>
    call<CatalogPlan>('/platform/catalog/plans', json('POST', body)),
  catalogUpdatePlan: (key: string, body: CatalogBody) =>
    call<CatalogPlan>(`/platform/catalog/plans/${encodeURIComponent(key)}`, json('PATCH', body)),
  catalogCreateAddon: (body: CatalogBody) =>
    call<CatalogAddon>('/platform/catalog/addons', json('POST', body)),
  catalogUpdateAddon: (key: string, body: CatalogBody) =>
    call<CatalogAddon>(`/platform/catalog/addons/${encodeURIComponent(key)}`, json('PATCH', body)),

  supportSession: (id: string, reason: string) =>
    call<SupportSessionResponse>(tenantPath(id, '/support-session'), json('POST', { reason })),

  audit: (q: AuditQuery = {}) =>
    call<AuditPage>(
      `/platform/audit${query({
        tenantId: q.tenantId,
        actor: q.actor,
        action: q.action,
        from: q.from,
        to: q.to,
        cursor: q.cursor,
        limit: q.limit as number | undefined,
      })}`,
    ),
};

/** Rotas públicas do convite (spec 7.1). */
export const invitesApi = {
  get: (token: string) => call<PublicInvite>(`/auth/invites/${encodeURIComponent(token)}`),
  accept: (token: string, body: AcceptInviteRequest) =>
    call<AcceptInviteResponse>(`/auth/invites/${encodeURIComponent(token)}/accept`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),
};
