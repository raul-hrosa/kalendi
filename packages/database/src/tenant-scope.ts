import type { BasePrismaClient } from './client.js';
import type { Prisma } from './generated/prisma/client.js';

/**
 * Modelos que pertencem a uma empresa. Toda operação neles recebe o tenant do
 * contexto automaticamente (spec 3.0, regra 2).
 *
 * Fora da lista, de propósito:
 * - Tenant, User, AuditLog: globais ou da plataforma.
 * - TenantMembership e Invite: usados no login e no aceite de convite, antes de
 *   haver tenant no contexto.
 */
export const TENANT_SCOPED_MODELS: ReadonlySet<Prisma.ModelName> = new Set<Prisma.ModelName>([
  'TenantSettings',
  'TenantPlan',
  'Subscription',
  'ChannelAccount',
  'UsageCounter',
  'Contact',
  'Conversation',
  'Message',
  'Service',
  'Appointment',
  'AppointmentSeries',
  'AutomationFlow',
  'AutomationExecution',
  'AutomationEvent',
  'TenantModule',
  'ConversationOutcome',
  'FaqEntry',
]);

export class MissingTenantError extends Error {
  constructor(model: string, operation: string) {
    super(`Operação ${model}.${operation} sem tenant no contexto`);
    this.name = 'MissingTenantError';
  }
}

export class TenantMismatchError extends Error {
  constructor(model: string, operation: string) {
    super(`Operação ${model}.${operation} com tenantId diferente do contexto`);
    this.name = 'TenantMismatchError';
  }
}

const WHERE_OPERATIONS = new Set([
  'findUnique',
  'findUniqueOrThrow',
  'findFirst',
  'findFirstOrThrow',
  'findMany',
  'count',
  'aggregate',
  'groupBy',
  'update',
  'updateMany',
  'updateManyAndReturn',
  'delete',
  'deleteMany',
]);

type Data = Record<string, unknown>;

function scopeData(data: Data, tenantId: string, model: string, operation: string): Data {
  if ('tenant' in data) {
    // Com chaves compostas, os relacionamentos devem usar os ids escalares.
    throw new Error(`${model}.${operation}: use tenantId (escalar), não o relacionamento "tenant"`);
  }
  if (data['tenantId'] !== undefined && data['tenantId'] !== tenantId) {
    throw new TenantMismatchError(model, operation);
  }
  return { ...data, tenantId };
}

function scopeWhere(
  where: Data | undefined,
  tenantId: string,
  model: string,
  operation: string,
): Data {
  if (where?.['tenantId'] !== undefined && where['tenantId'] !== tenantId) {
    throw new TenantMismatchError(model, operation);
  }
  return { ...where, tenantId };
}

export function scopeArgs(
  model: string,
  operation: string,
  rawArgs: unknown,
  tenantId: string,
): unknown {
  const args = { ...((rawArgs ?? {}) as Data) };

  if (WHERE_OPERATIONS.has(operation)) {
    args['where'] = scopeWhere(args['where'] as Data | undefined, tenantId, model, operation);
  }

  switch (operation) {
    case 'create':
      args['data'] = scopeData(args['data'] as Data, tenantId, model, operation);
      break;
    case 'createMany':
    case 'createManyAndReturn': {
      const data = args['data'] as Data | Data[];
      args['data'] = Array.isArray(data)
        ? data.map((d) => scopeData(d, tenantId, model, operation))
        : scopeData(data, tenantId, model, operation);
      break;
    }
    case 'upsert':
      args['where'] = scopeWhere(args['where'] as Data | undefined, tenantId, model, operation);
      args['create'] = scopeData(args['create'] as Data, tenantId, model, operation);
      break;
  }

  if (['update', 'updateMany', 'updateManyAndReturn', 'upsert'].includes(operation)) {
    const key = operation === 'upsert' ? 'update' : 'data';
    const data = args[key] as Data | undefined;
    if (data?.['tenantId'] !== undefined && data['tenantId'] !== tenantId) {
      throw new TenantMismatchError(model, operation);
    }
  }

  return args;
}

/**
 * Client de empresa: injeta o tenant do contexto em toda leitura e escrita dos
 * modelos de empresa e falha se não houver tenant.
 *
 * Limites conhecidos: escritas aninhadas (nested create/connect) e SQL bruto
 * ($queryRaw) não passam por aqui. As chaves compostas e os triggers do banco
 * cobrem as relações; SQL bruto deve filtrar por tenant_id explicitamente.
 */
export function withTenantScope(client: BasePrismaClient, getTenantId: () => string | undefined) {
  return client.$extends({
    name: 'tenant-scope',
    query: {
      $allModels: {
        async $allOperations({ model, operation, args, query }) {
          if (!TENANT_SCOPED_MODELS.has(model as Prisma.ModelName)) {
            return query(args);
          }
          const tenantId = getTenantId();
          if (!tenantId) {
            throw new MissingTenantError(model, operation);
          }
          return query(scopeArgs(model, operation, args, tenantId) as typeof args);
        },
      },
    },
  });
}

export type TenantScopedClient = ReturnType<typeof withTenantScope>;
