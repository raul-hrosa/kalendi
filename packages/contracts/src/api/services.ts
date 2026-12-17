import { z } from 'zod';
import { isoDateTimeSchema } from './common.js';

/** Serviço (spec 3.6). */
export const serviceSchema = z.object({
  id: z.uuid(),
  name: z.string(),
  description: z.string().nullable(),
  durationMinutes: z.number().int(),
  /** Valor em reais (ex.: 250.5), ou nulo. */
  price: z.number().nullable(),
  active: z.boolean(),
  sortOrder: z.number().int(),
  createdAt: isoDateTimeSchema,
  updatedAt: isoDateTimeSchema,
});
export type ServiceView = z.infer<typeof serviceSchema>;

/** Todos os serviços, ativos e inativos, na ordem de exibição. */
export const serviceListSchema = z.object({ items: z.array(serviceSchema) });
export type ServiceList = z.infer<typeof serviceListSchema>;

const serviceFields = {
  name: z.string().trim().min(1, 'Informe o nome').max(60),
  description: z
    .string()
    .trim()
    .max(200)
    .transform((v) => (v === '' ? null : v))
    .nullable(),
  durationMinutes: z.number().int().min(5).max(480),
  price: z
    .number()
    .min(0)
    .max(99_999_999)
    .transform((v) => Math.round(v * 100) / 100)
    .nullable(),
  active: z.boolean(),
  sortOrder: z.number().int().min(0).max(10_000),
};

export const createServiceRequestSchema = z.object({
  name: serviceFields.name,
  description: serviceFields.description.optional(),
  durationMinutes: serviceFields.durationMinutes,
  price: serviceFields.price.optional(),
  active: serviceFields.active.default(true),
  /** Omitido: vai para o fim da lista. */
  sortOrder: serviceFields.sortOrder.optional(),
});
export type CreateServiceRequest = z.input<typeof createServiceRequestSchema>;

/** Atualização parcial; `active: false` desativa (o bot deixa de oferecer). */
export const updateServiceRequestSchema = z
  .object(serviceFields)
  .partial()
  .refine((v) => Object.keys(v).length > 0, 'Informe ao menos um campo');
export type UpdateServiceRequest = z.input<typeof updateServiceRequestSchema>;
