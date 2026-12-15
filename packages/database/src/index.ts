export { createPrismaClient, type BasePrismaClient } from './client.js';
export { ensureAutoFaq, provisionTenant, type ProvisionTenantInput } from './provision.js';
export { clearTenantActivity, resetDemoData } from './demo.js';
export {
  MissingTenantError,
  TENANT_SCOPED_MODELS,
  TenantMismatchError,
  scopeArgs,
  withTenantScope,
  type TenantScopedClient,
} from './tenant-scope.js';
export * from './generated/prisma/client.js';

/** Status que não ocupam a agenda: o horário volta a ficar livre. */
export const INACTIVE_APPOINTMENT_STATUSES = ['CANCELLED', 'DECLINED', 'EXPIRED'] as const;
