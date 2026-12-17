// Abas do detalhe da empresa. Fora do módulo 'use client' para a página (servidor)
// validar o `?aba=` da URL.

export const TENANT_TABS = [
  { key: 'resumo', label: 'Visão geral' },
  { key: 'usuarios', label: 'Usuários' },
  { key: 'plano', label: 'Plano' },
  { key: 'acoes', label: 'Ações' },
  { key: 'auditoria', label: 'Auditoria' },
] as const;
export type TenantTab = (typeof TENANT_TABS)[number]['key'];

export const isTenantTab = (value: unknown): value is TenantTab =>
  TENANT_TABS.some((t) => t.key === value);
