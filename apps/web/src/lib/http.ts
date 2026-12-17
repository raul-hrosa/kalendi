import type { ApiError } from '@rhrosa/contracts';
import { API_URL } from './api';

/** Erro da API no formato padrão `{ error: { code, message, details } }`. */
export class ApiRequestError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly details?: unknown,
  ) {
    super(message);
    this.name = 'ApiRequestError';
  }

  /** Mensagens por campo de um VALIDATION_FAILED (`details: [{ path, message }]`). */
  fieldErrors(): Record<string, string> {
    const out: Record<string, string> = {};
    if (!Array.isArray(this.details)) return out;
    for (const d of this.details as { path?: unknown; message?: unknown }[]) {
      const path = Array.isArray(d.path) ? d.path.join('.') : String(d.path ?? '');
      if (typeof d.message === 'string' && !(path in out)) out[path] = d.message;
    }
    return out;
  }
}

export type Query = Record<string, string | number | boolean | undefined | null>;

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  query?: Query;
  body?: unknown;
  /** Token Bearer (simulador). O painel usa o cookie httpOnly. */
  token?: string;
  signal?: AbortSignal;
}

type UnauthorizedListener = (error: ApiRequestError) => void;
let onUnauthorized: UnauthorizedListener | null = null;

/** O painel registra aqui o que fazer quando a sessão cai (401): voltar ao login. */
export function setUnauthorizedListener(listener: UnauthorizedListener | null) {
  onUnauthorized = listener;
}

function buildUrl(path: string, query?: Query): string {
  const url = `${API_URL}${path}`;
  if (!query) return url;
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query)) {
    if (value !== undefined && value !== null && value !== '') params.set(key, String(value));
  }
  const qs = params.toString();
  return qs ? `${url}?${qs}` : url;
}

/** Chamada à API com cookie (credentials: 'include') e erros no formato padrão. */
export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { method = 'GET', query, body, token, signal } = options;
  let res: Response;
  try {
    res = await fetch(buildUrl(path, query), {
      method,
      signal,
      cache: 'no-store',
      credentials: 'include',
      headers: {
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e;
    throw new ApiRequestError(0, 'NETWORK', 'Sem conexão com o servidor. Tente de novo.');
  }
  if (res.status === 204) return undefined as T;
  const data: unknown = await res.json().catch(() => null);
  if (!res.ok) {
    const error = (data as ApiError | null)?.error;
    const code = error?.code ?? (res.status === 404 ? 'NOT_FOUND' : 'INTERNAL');
    const err = new ApiRequestError(
      res.status,
      code,
      code === 'SUBSCRIPTION_REQUIRED'
        ? 'Sua assinatura precisa de atenção para salvar alterações. Abra “Assinatura” no menu para regularizar.'
        : (error?.message ?? 'Algo deu errado. Tente de novo.'),
      error?.details,
    );
    if (res.status === 401 && !token) onUnauthorized?.(err);
    throw err;
  }
  return data as T;
}

/** Mensagem amigável de qualquer erro. */
export function errorMessage(e: unknown): string {
  if (e instanceof ApiRequestError) return e.message;
  return 'Algo deu errado. Tente de novo.';
}
