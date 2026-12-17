import type { BusinessHours } from './tenant.js';

export type BusinessType = 'PSYCHOLOGIST';

export interface TemplateService {
  name: string;
  description?: string;
  durationMinutes: number;
  /** Valor em reais; ausente = sem preço cadastrado. */
  price?: number;
}

/** Modelo aplicado só na criação da empresa. */
export interface BusinessTemplate {
  businessType: BusinessType;
  label: string;
  businessHours: BusinessHours;
  services: TemplateService[];
  /** Passo da grade de horários. */
  slotIntervalMinutes: number;
}

const psychologistDay = [
  { start: '08:00', end: '12:00' },
  { start: '14:00', end: '19:00' },
];

export const BUSINESS_TEMPLATES: Record<BusinessType, BusinessTemplate> = {
  PSYCHOLOGIST: {
    businessType: 'PSYCHOLOGIST',
    label: 'Psicólogo',
    businessHours: {
      mon: psychologistDay,
      tue: psychologistDay,
      wed: psychologistDay,
      thu: psychologistDay,
      fri: psychologistDay,
      sat: [],
      sun: [],
    },
    services: [{ name: 'Sessão', durationMinutes: 50, price: 180 }],
    slotIntervalMinutes: 60,
  },
};
