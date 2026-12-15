import type { ModuleKey } from './modules.js';
import type { BusinessHours, Vocabulary } from './tenant.js';

export type BusinessType = 'CLINIC' | 'SALON' | 'PSYCHOLOGIST' | 'OTHER';

export interface TemplateService {
  name: string;
  description?: string;
  durationMinutes: number;
  /** Valor em reais; ausente = sem preço cadastrado. */
  price?: number;
}

export interface TemplateFaq {
  title: string;
  answer: string;
  keywords: string[];
}

/** Modelo de ramo, aplicado só na criação da empresa (spec 16.5). */
export interface BusinessTemplate {
  businessType: BusinessType;
  label: string;
  vocabulary: Vocabulary;
  businessHours: BusinessHours;
  modules: ModuleKey[];
  services: TemplateService[];
  faq: TemplateFaq[];
  /** Passo da grade de horários (padrão 30 minutos). */
  slotIntervalMinutes?: number;
}

const closed = [] as BusinessHours['mon'];
const weekdaysWithLunch = [
  { start: '08:00', end: '12:00' },
  { start: '13:00', end: '18:00' },
];

const psychologistDay = [
  { start: '08:00', end: '12:00' },
  { start: '14:00', end: '19:00' },
];

export const BUSINESS_TEMPLATES: Record<BusinessType, BusinessTemplate> = {
  CLINIC: {
    businessType: 'CLINIC',
    label: 'Clínica',
    vocabulary: {
      customer: 'paciente',
      service: 'especialidade',
      services: 'especialidades',
      appointment: 'consulta',
    },
    businessHours: {
      mon: weekdaysWithLunch,
      tue: weekdaysWithLunch,
      wed: weekdaysWithLunch,
      thu: weekdaysWithLunch,
      fri: weekdaysWithLunch,
      sat: closed,
      sun: closed,
    },
    modules: ['scheduling', 'faq'],
    services: [
      { name: 'Clínica geral', description: 'Consulta de rotina', durationMinutes: 30 },
      { name: 'Dermatologia', description: 'Pele, cabelo e unhas', durationMinutes: 40 },
      { name: 'Cardiologia', description: 'Coração e circulação', durationMinutes: 40 },
    ],
    faq: [
      {
        title: 'Endereço',
        answer: 'Estamos na Rua Exemplo, 123, sala 4. Há estacionamento conveniado em frente.',
        keywords: ['endereco', 'onde fica', 'localizacao', 'como chegar'],
      },
      {
        title: 'Formas de pagamento',
        answer: 'Aceitamos Pix, cartões de débito e crédito (até 3x) e dinheiro.',
        keywords: ['pagamento', 'pix', 'cartao', 'parcela'],
      },
      {
        title: 'Convênios',
        answer:
          'Atendemos os convênios Saúde Mais e Vida Plena. Traga a carteirinha e um documento.',
        keywords: ['convenio', 'plano de saude', 'carteirinha'],
      },
    ],
  },
  SALON: {
    businessType: 'SALON',
    label: 'Salão',
    vocabulary: {
      customer: 'cliente',
      service: 'serviço',
      services: 'serviços',
      appointment: 'horário',
    },
    businessHours: {
      mon: closed,
      tue: [{ start: '09:00', end: '19:00' }],
      wed: [{ start: '09:00', end: '19:00' }],
      thu: [{ start: '09:00', end: '19:00' }],
      fri: [{ start: '09:00', end: '19:00' }],
      sat: [{ start: '09:00', end: '19:00' }],
      sun: closed,
    },
    modules: ['scheduling', 'faq'],
    services: [
      { name: 'Corte', durationMinutes: 45 },
      { name: 'Escova', durationMinutes: 40 },
      { name: 'Manicure', durationMinutes: 50 },
    ],
    faq: [
      {
        title: 'Endereço',
        answer: 'Estamos na Avenida Exemplo, 456, loja 2.',
        keywords: ['endereco', 'onde fica', 'localizacao'],
      },
      {
        title: 'Formas de pagamento',
        answer: 'Aceitamos Pix e cartões de débito e crédito.',
        keywords: ['pagamento', 'pix', 'cartao'],
      },
    ],
  },
  PSYCHOLOGIST: {
    businessType: 'PSYCHOLOGIST',
    label: 'Psicólogo',
    vocabulary: {
      customer: 'paciente',
      service: 'sessão',
      services: 'sessões',
      appointment: 'sessão',
    },
    businessHours: {
      mon: psychologistDay,
      tue: psychologistDay,
      wed: psychologistDay,
      thu: psychologistDay,
      fri: psychologistDay,
      sat: closed,
      sun: closed,
    },
    modules: ['scheduling'],
    services: [{ name: 'Sessão', durationMinutes: 50, price: 180 }],
    faq: [],
    slotIntervalMinutes: 60,
  },
  OTHER: {
    businessType: 'OTHER',
    label: 'Outro',
    vocabulary: {
      customer: 'cliente',
      service: 'serviço',
      services: 'serviços',
      appointment: 'atendimento',
    },
    businessHours: {
      mon: [{ start: '09:00', end: '18:00' }],
      tue: [{ start: '09:00', end: '18:00' }],
      wed: [{ start: '09:00', end: '18:00' }],
      thu: [{ start: '09:00', end: '18:00' }],
      fri: [{ start: '09:00', end: '18:00' }],
      sat: closed,
      sun: closed,
    },
    modules: ['faq'],
    services: [],
    faq: [],
  },
};

export interface AutoFaq {
  source: 'AUTO_SERVICES' | 'AUTO_HOURS';
  title: string;
  /** A resposta é gerada na hora (serviços ativos ou horário de funcionamento). */
  answer: string;
  keywords: string[];
}

/** Perguntas com resposta automática do módulo de dúvidas (spec 5.8). */
export function autoFaqEntries(vocabulary: Vocabulary): AutoFaq[] {
  const services = vocabulary.services.charAt(0).toUpperCase() + vocabulary.services.slice(1);
  return [
    {
      source: 'AUTO_SERVICES',
      title: `${services} e valores`.slice(0, 24),
      answer: '(gerada automaticamente a partir dos serviços ativos)',
      keywords: ['valor', 'valores', 'preco', 'precos', 'quanto custa', vocabulary.services],
    },
    {
      source: 'AUTO_HOURS',
      title: 'Horário de funcionamento',
      answer: '(gerada automaticamente a partir do horário de funcionamento)',
      keywords: ['horario', 'que horas', 'funcionamento', 'abre', 'fecha', 'aberto', 'atendem'],
    },
  ];
}
