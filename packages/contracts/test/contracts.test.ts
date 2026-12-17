import { describe, expect, it } from 'vitest';
import {
  BUSINESS_TEMPLATES,
  businessHoursSchema,
  createContactRequestSchema,
  formatBrPhoneInput,
  catalogItemRequestSchema,
  billingSchema,
  changeSubscriptionRequestSchema,
  checkoutRequestSchema,
  grantCourtesyRequestSchema,
  normalizeBrPhone,
  personNameSchema,
  sanitizeNameInput,
  signupRequestSchema,
  publicBookingRequestSchema,
  changePartnerStatusRequestSchema,
  partnerApplicationListSchema,
} from '../src/index.js';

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

describe('modelo da psicóloga', () => {
  const t = BUSINESS_TEMPLATES.PSYCHOLOGIST;

  it('tem a sessão de 50 minutos a R$ 180 e passo de 60 minutos', () => {
    expect(businessHoursSchema.safeParse(t.businessHours).success).toBe(true);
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
    expect(publicBookingRequestSchema.safeParse({ ...valid, email: 'sem-arroba' }).success).toBe(
      false,
    );
  });

  it('não tem campo de motivo', () => {
    expect(Object.keys(publicBookingRequestSchema.shape)).not.toContain('reason');
    expect(Object.keys(publicBookingRequestSchema.shape)).not.toContain('notes');
  });
});

describe('formatBrPhoneInput (máscara enquanto digita)', () => {
  it.each([
    ['', ''],
    ['1', '(1'],
    ['11', '(11'],
    ['119', '(11) 9'],
    ['11999990001', '(11) 99999-0001'],
    ['1133334444', '(11) 3333-4444'],
    ['+5511999990001', '(11) 99999-0001'],
    ['+', '+'],
    ['+5', '+5'],
    ['+55', '+55'],
    ['+55asdasdasd', '+55'],
    ['+551', '(1'],
    ['+55119', '(11) 9'],
    ['abc11x9', '(11) 9'],
    ['119999900019999', '(11) 99999-0001'],
    ['55999990001', '(55) 99999-0001'],
  ])('%j vira %j', (raw, esperado) => expect(formatBrPhoneInput(raw)).toBe(esperado));

  it('o resultado da máscara volta a ser um telefone válido', () => {
    expect(normalizeBrPhone(formatBrPhoneInput('11999990001'))).toBe('+5511999990001');
  });
});

describe('personNameSchema', () => {
  it.each(['Maria Silva', "Joana D'Ávila", 'José-Carlos Jr.', 'Ana', 'Zoë Müller', 'Li Wei'])(
    'aceita %j',
    (nome) => expect(personNameSchema().safeParse(nome).success).toBe(true),
  );

  it.each([
    'asdasd123',
    '12345',
    'A',
    '   ',
    'Maria 2',
    '<script>',
    'Maria@x',
    '--',
    "''",
    '. .',
    'M@ria',
  ])('recusa %j', (nome) => expect(personNameSchema().safeParse(nome).success).toBe(false));

  it('apara espaços e respeita o tamanho máximo', () => {
    expect(personNameSchema().parse('  Maria Silva  ')).toBe('Maria Silva');
    expect(personNameSchema().safeParse('a'.repeat(81)).success).toBe(false);
    expect(personNameSchema(120).safeParse('a'.repeat(81)).success).toBe(true);
  });

  it('usa a mensagem informada quando está vazio', () => {
    const r = personNameSchema(80, 'Informe seu nome').safeParse('');
    expect(r.success ? '' : r.error.issues[0]?.message).toBe('Informe seu nome');
  });
});

describe('sanitizeNameInput (enquanto digita)', () => {
  it.each([
    ['Maria123', 'Maria'],
    ['Mar@ia #Silva', 'Maria Silva'],
    ["D'Ávila", "D'Ávila"],
    ['  Ana', 'Ana'],
    ['Ana   Lima', 'Ana Lima'],
    ['José-Carlos Jr.', 'José-Carlos Jr.'],
    ['Ana ', 'Ana '],
  ])('%j vira %j', (raw, esperado) => expect(sanitizeNameInput(raw)).toBe(esperado));
});

describe('contratos que recebem nome de pessoa', () => {
  it('cadastro de paciente recusa nome com número e telefone com letras', () => {
    const base = { name: 'Maria Silva', phone: '+5511999990001' };
    expect(createContactRequestSchema.safeParse(base).success).toBe(true);
    expect(createContactRequestSchema.safeParse({ ...base, name: 'Maria123' }).success).toBe(false);
    expect(createContactRequestSchema.safeParse({ ...base, phone: '+55asdasdasd' }).success).toBe(
      false,
    );
  });

  it('cadastro do psicólogo recusa nome com símbolos', () => {
    const base = { name: 'Helena Souza', email: 'h@exemplo.com', password: 'senha-segura-1' };
    expect(signupRequestSchema.safeParse(base).success).toBe(true);
    expect(signupRequestSchema.safeParse({ ...base, name: 'Helena@@' }).success).toBe(false);
  });

  it('pedido pelo link público recusa nome com número', () => {
    const base = {
      serviceId: '11111111-1111-4111-8111-111111111111',
      startsAt: '2030-03-04T13:00:00.000Z',
      modality: 'ONLINE',
      name: 'Maria Silva',
      phone: '+5511999990001',
      email: 'maria@exemplo.com',
    };
    expect(publicBookingRequestSchema.safeParse(base).success).toBe(true);
    expect(publicBookingRequestSchema.safeParse({ ...base, name: 'Maria 2' }).success).toBe(false);
  });
});

describe('grantCourtesyRequestSchema', () => {
  const ok = { months: 3, reason: 'Cliente piloto' };

  it('aceita de 1 a 12 meses com motivo', () => {
    expect(grantCourtesyRequestSchema.safeParse(ok).success).toBe(true);
    expect(grantCourtesyRequestSchema.safeParse({ ...ok, months: 12 }).success).toBe(true);
  });

  it('recusa meses fora do limite, fracionados ou em texto', () => {
    for (const months of [0, 13, 1.5, '2']) {
      expect(grantCourtesyRequestSchema.safeParse({ ...ok, months }).success).toBe(false);
    }
  });

  it('exige motivo e não aceita campo extra', () => {
    expect(grantCourtesyRequestSchema.safeParse({ months: 1 }).success).toBe(false);
    expect(grantCourtesyRequestSchema.safeParse({ ...ok, reason: 'ok' }).success).toBe(false);
    expect(grantCourtesyRequestSchema.safeParse({ ...ok, extra: true }).success).toBe(false);
  });
});

describe('catalogItemRequestSchema', () => {
  const base = { key: 'PRO', name: 'Profissional', monthlyPriceCents: 3990 };

  it('aceita plano com complemento e recursos', () => {
    const r = catalogItemRequestSchema.safeParse({
      ...base,
      addonKeys: ['VIDEO'],
      features: [{ key: 'WHATSAPP_MESSAGES', quota: 150 }, { key: 'VIDEO_ROOM' }],
    });
    expect(r.success).toBe(true);
  });

  it('recusa chave fora do formato, preço negativo e nome vazio', () => {
    expect(catalogItemRequestSchema.safeParse({ ...base, key: 'pro' }).success).toBe(false);
    expect(catalogItemRequestSchema.safeParse({ ...base, monthlyPriceCents: -1 }).success).toBe(
      false,
    );
    expect(catalogItemRequestSchema.safeParse({ ...base, name: ' ' }).success).toBe(false);
  });

  it('exige cota nos recursos com quantidade e recusa nos que só ligam', () => {
    expect(
      catalogItemRequestSchema.safeParse({ ...base, features: [{ key: 'WHATSAPP_MESSAGES' }] })
        .success,
    ).toBe(false);
    expect(
      catalogItemRequestSchema.safeParse({ ...base, features: [{ key: 'VIDEO_ROOM', quota: 2 }] })
        .success,
    ).toBe(false);
  });
});

describe('checkoutRequestSchema', () => {
  it('aceita a chave de qualquer plano do catálogo, não só dois', () => {
    expect(checkoutRequestSchema.safeParse({ planKey: 'PRO' }).success).toBe(true);
    expect(checkoutRequestSchema.safeParse({ planKey: '' }).success).toBe(false);
  });

  it('os complementos são opcionais e, sem eles, viram uma lista vazia', () => {
    expect(checkoutRequestSchema.parse({ planKey: 'PRO' }).addonKeys).toEqual([]);
    expect(checkoutRequestSchema.parse({ planKey: 'PRO', addonKeys: ['VIDEO'] }).addonKeys).toEqual(
      ['VIDEO'],
    );
    expect(checkoutRequestSchema.safeParse({ planKey: 'PRO', addonKeys: [''] }).success).toBe(
      false,
    );
  });

  it('a troca de plano usa o mesmo formato do checkout', () => {
    expect(
      changeSubscriptionRequestSchema.safeParse({ planKey: 'PRO', addonKeys: ['VIDEO'] }).success,
    ).toBe(true);
  });
});

describe('billingSchema', () => {
  it('traz os itens contratados, o total e os recursos liberados', () => {
    const view = {
      status: 'ACTIVE',
      planKey: 'BASIC',
      trialEndsAt: '2030-01-01T00:00:00.000Z',
      daysLeft: 0,
      currentPeriodEnd: '2030-02-01T00:00:00.000Z',
      courtesyUntil: null,
      readOnly: false,
      items: [
        {
          kind: 'PLAN',
          key: 'BASIC',
          name: 'Básico',
          priceCents: 1990,
          startsAt: '2030-01-01T00:00:00.000Z',
          endsAt: null,
        },
      ],
      monthlyTotalCents: 1990,
      features: [
        { key: 'WHATSAPP_MESSAGES', quota: 300 },
        { key: 'VIDEO_ROOM', quota: null },
      ],
    };
    expect(billingSchema.safeParse(view).success).toBe(true);
    expect(billingSchema.safeParse({ ...view, items: undefined }).success).toBe(false);
  });
});

describe('pedidos de parceria', () => {
  const item = {
    id: '3f2b7c1e-8a4d-4e6f-9b1a-2c5d7e8f9a0b',
    name: 'Ana Souza',
    email: 'ana@exemplo.com',
    phone: '11999990001',
    crp: '06/123456',
    experience: '2-a-5',
    format: 'online',
    challenge: null,
    source: 'landing',
    status: 'NEW',
    createdAt: '2026-12-17T20:00:00.000Z',
  };

  it('a lista traz os pedidos e a contagem por situação', () => {
    const list = { items: [item], counts: { NEW: 1, CONTACTED: 0, APPROVED: 0, REJECTED: 0 } };
    expect(partnerApplicationListSchema.safeParse(list).success).toBe(true);
    expect(
      partnerApplicationListSchema.safeParse({ ...list, items: [{ ...item, status: 'X' }] })
        .success,
    ).toBe(false);
  });

  it('a mudança de situação aceita só as quatro situações e nenhum campo a mais', () => {
    expect(changePartnerStatusRequestSchema.safeParse({ status: 'CONTACTED' }).success).toBe(true);
    expect(changePartnerStatusRequestSchema.safeParse({ status: 'OUTRA' }).success).toBe(false);
    expect(changePartnerStatusRequestSchema.safeParse({ status: 'NEW', extra: 1 }).success).toBe(
      false,
    );
  });
});
