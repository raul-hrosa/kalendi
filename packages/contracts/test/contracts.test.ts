import { describe, expect, it } from 'vitest';
import {
  BUSINESS_TEMPLATES,
  DEFAULT_BOT_MESSAGES,
  WHATSAPP_LIMITS,
  botMessagesSchema,
  businessHoursSchema,
  fillTemplate,
  normalizeBrPhone,
  publicBookingRequestSchema,
  inboundInputSchema,
  outboundContentSchema,
  outboundToPlainText,
  vocabularySchema,
} from '../src/index.js';

describe('outboundContentSchema (limites do WhatsApp)', () => {
  const button = (n: number) => ({ id: `b${n}`, title: `Opção ${n}` });

  it('aceita até 3 botões', () => {
    const ok = { type: 'buttons', text: 'Escolha', buttons: [button(1), button(2), button(3)] };
    expect(outboundContentSchema.safeParse(ok).success).toBe(true);
  });

  it('recusa 4 botões', () => {
    const bad = { type: 'buttons', text: 'Escolha', buttons: [1, 2, 3, 4].map(button) };
    expect(outboundContentSchema.safeParse(bad).success).toBe(false);
  });

  it('recusa título de botão acima de 20 caracteres', () => {
    const bad = { type: 'buttons', text: 'Escolha', buttons: [{ id: 'x', title: 'a'.repeat(21) }] };
    expect(outboundContentSchema.safeParse(bad).success).toBe(false);
  });

  it('aceita lista com 10 itens e recusa com 11', () => {
    const items = (n: number) =>
      Array.from({ length: n }, (_, i) => ({ id: `i${i}`, title: `Item ${i}` }));
    const base = { type: 'list', text: 'Escolha', buttonLabel: 'Ver opções' };
    expect(outboundContentSchema.safeParse({ ...base, items: items(10) }).success).toBe(true);
    expect(outboundContentSchema.safeParse({ ...base, items: items(11) }).success).toBe(false);
  });

  it('recusa IDs repetidos', () => {
    const bad = { type: 'buttons', text: 'Escolha', buttons: [button(1), button(1)] };
    expect(outboundContentSchema.safeParse(bad).success).toBe(false);
  });

  it('recusa corpo acima de 1.024 caracteres', () => {
    const bad = { type: 'text', text: 'a'.repeat(WHATSAPP_LIMITS.bodyMaxLength + 1) };
    expect(outboundContentSchema.safeParse(bad).success).toBe(false);
  });

  it('gera texto legível para o histórico', () => {
    const text = outboundToPlainText({
      type: 'list',
      text: 'Qual especialidade?',
      buttonLabel: 'Ver',
      items: [
        { id: 'a', title: 'Clínica geral' },
        { id: 'b', title: 'Dermatologia' },
      ],
    });
    expect(text).toBe('Qual especialidade?\n1. Clínica geral\n2. Dermatologia');
  });
});

describe('inboundInputSchema', () => {
  it('aceita texto e opção', () => {
    expect(inboundInputSchema.safeParse({ kind: 'text', text: 'Oi' }).success).toBe(true);
    expect(
      inboundInputSchema.safeParse({ kind: 'option', optionId: 'b1', title: 'Agendar' }).success,
    ).toBe(true);
  });

  it('recusa texto vazio', () => {
    expect(inboundInputSchema.safeParse({ kind: 'text', text: '   ' }).success).toBe(false);
  });
});

describe('businessHoursSchema', () => {
  const week = (mon: unknown) => ({ mon, tue: [], wed: [], thu: [], fri: [], sat: [], sun: [] });

  it('aceita expediente com pausa de almoço', () => {
    const ok = week([
      { start: '08:00', end: '12:00' },
      { start: '13:00', end: '18:00' },
    ]);
    expect(businessHoursSchema.safeParse(ok).success).toBe(true);
  });

  it('recusa blocos sobrepostos', () => {
    const bad = week([
      { start: '08:00', end: '12:30' },
      { start: '12:00', end: '18:00' },
    ]);
    expect(businessHoursSchema.safeParse(bad).success).toBe(false);
  });

  it('recusa início depois do fim e horário inválido', () => {
    expect(businessHoursSchema.safeParse(week([{ start: '18:00', end: '08:00' }])).success).toBe(
      false,
    );
    expect(businessHoursSchema.safeParse(week([{ start: '8:00', end: '12:00' }])).success).toBe(
      false,
    );
  });
});

describe('modelos de ramo', () => {
  it.each(Object.values(BUSINESS_TEMPLATES))('$label é válido', (template) => {
    expect(businessHoursSchema.safeParse(template.businessHours).success).toBe(true);
    expect(vocabularySchema.safeParse(template.vocabulary).success).toBe(true);
    for (const service of template.services) {
      expect(service.name.length).toBeLessThanOrEqual(WHATSAPP_LIMITS.listItemTitleMaxLength);
      expect((service.description ?? '').length).toBeLessThanOrEqual(
        WHATSAPP_LIMITS.listItemDescriptionMaxLength,
      );
    }
    for (const faq of template.faq) {
      expect(faq.title.length).toBeLessThanOrEqual(WHATSAPP_LIMITS.listItemTitleMaxLength);
      expect(faq.answer.length).toBeLessThanOrEqual(WHATSAPP_LIMITS.bodyMaxLength);
    }
  });
});

describe('textos do bot', () => {
  it('os textos padrão são válidos', () => {
    expect(botMessagesSchema.safeParse(DEFAULT_BOT_MESSAGES).success).toBe(true);
  });

  it('preenche placeholders e mantém os desconhecidos', () => {
    expect(fillTemplate('Olá, {tenantName}! {x}', { tenantName: 'Clínica Saúde' })).toBe(
      'Olá, Clínica Saúde! {x}',
    );
  });
});

describe('modelo de ramo PSYCHOLOGIST', () => {
  const t = BUSINESS_TEMPLATES.PSYCHOLOGIST;

  it('tem a sessão de 50 minutos a R$ 180 e passo de 60 minutos', () => {
    expect(t.services).toEqual([{ name: 'Sessão', durationMinutes: 50, price: 180 }]);
    expect(t.slotIntervalMinutes).toBe(60);
  });

  it('atende de segunda a sexta, 08-12 e 14-19, sem fim de semana', () => {
    const day = [
      { start: '08:00', end: '12:00' },
      { start: '14:00', end: '19:00' },
    ];
    expect(t.businessHours).toMatchObject({ mon: day, tue: day, wed: day, thu: day, fri: day });
    expect(t.businessHours.sat).toEqual([]);
    expect(t.businessHours.sun).toEqual([]);
  });

  it('liga só o agendamento e usa o vocabulário de paciente e sessão', () => {
    expect(t.modules).toEqual(['scheduling']);
    expect(t.vocabulary).toEqual({
      customer: 'paciente',
      service: 'sessão',
      services: 'sessões',
      appointment: 'sessão',
    });
  });
});

describe('normalizeBrPhone', () => {
  it.each(['(11) 99999-0001', '11999990001', '+55 11 99999-0001', '5511999990001'])(
    'normaliza %s',
    (raw) => expect(normalizeBrPhone(raw)).toBe('+5511999990001'),
  );

  it('aceita fixo com 10 dígitos', () => {
    expect(normalizeBrPhone('(11) 3333-4444')).toBe('+551133334444');
  });

  it.each(['999', '', '+1 415 555 0100', 'abc'])('recusa %j', (raw) => {
    expect(normalizeBrPhone(raw)).toBeNull();
  });
});

describe('publicBookingRequestSchema', () => {
  const valid = {
    serviceId: '11111111-1111-4111-8111-111111111111',
    startsAt: '2030-03-04T13:00:00.000Z',
    modality: 'ONLINE',
    name: 'Maria Silva',
    phone: '+5511999990001',
    email: 'Maria@Exemplo.com',
  };

  it('devolve o e-mail em minúsculas e aceita o campo isca ausente', () => {
    const r = publicBookingRequestSchema.safeParse(valid);
    expect(r.success && r.data.email).toBe('maria@exemplo.com');
  });

  it('recusa nome de 1 caractere e e-mail inválido', () => {
    expect(publicBookingRequestSchema.safeParse({ ...valid, name: 'M' }).success).toBe(false);
    expect(publicBookingRequestSchema.safeParse({ ...valid, email: 'sem-arroba' }).success).toBe(false);
  });

  it('não tem campo de motivo', () => {
    expect(Object.keys(publicBookingRequestSchema.shape)).not.toContain('reason');
    expect(Object.keys(publicBookingRequestSchema.shape)).not.toContain('notes');
  });
});
