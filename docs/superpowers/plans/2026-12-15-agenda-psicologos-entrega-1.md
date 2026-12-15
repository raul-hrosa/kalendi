# Agenda para psicólogos, entrega 1: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Um psicólogo cria a conta sozinho, testa 14 dias, assina e gerencia pacientes, sessões semanais e pagamentos num painel novo, sobre o monorepo atual.

**Architecture:** Cada psicólogo é um `Tenant` do tipo novo `PSYCHOLOGIST`. Paciente é `Contact`, a sessão é `Appointment` (com campos novos) e a série semanal é `AppointmentSeries`, que gera uma linha de `Appointment` por data. O painel ganha um shell e telas novas, escolhidos pelo `businessType`. Cadastro, e-mail e cobrança entram atrás de portas (`Mailer`, `BillingGateway`) com implementação falsa nos testes.

**Tech Stack:** NestJS, Prisma 7 + Postgres 16, Zod (`packages/contracts`), Next.js (App Router), Vitest, pnpm.

**Spec:** `docs/superpowers/specs/2026-12-15-agenda-psicologos-design.md` (entrega 1 da seção 7). Protótipo de referência visual: https://claude.ai/artifact/5jzkWydYWDugpPxK8YFk2x

## Decisões deste plano (desvios e escolhas, para o usuário conferir)

1. **Pedidos pendentes e link público ficam na entrega 2.** Sem o link público não há origem de pedido, e o estado `PENDING` exige recriar a exclusion constraint. A spec listava "pedidos pendentes" na entrega 1; aqui eles entram junto com o link, onde podem ser testados de ponta a ponta.
2. **Inadimplência vira modo somente leitura, não suspensão.** Assinatura vencida ou teste expirado bloqueia escritas com `SUBSCRIPTION_REQUIRED` (HTTP 403), mas o psicólogo ainda entra, vê os dados e chega ao pagamento. `TenantStatus.SUSPENDED` continua só para a operação da plataforma. A spec 5.1 dizia "SUSPENDED"; essa escolha evita travar quem precisa pagar para voltar.
3. **Gateway de pagamento: Asaas** (Pix, boleto e cartão com assinatura recorrente e ambiente sandbox), atrás de `BillingGateway`. Trocar de provedor mexe só em `AsaasGateway`.
4. **E-mail: Resend**, atrás de `Mailer`. Sem `RESEND_API_KEY`, usa `ConsoleMailer` (registra no log).
5. **Valor da sessão** vem de `Service.price` (padrão R$ 180,00 no modelo `PSYCHOLOGIST`, editável), não de constante.

## Global Constraints

- Planos: Básico R$ 19,90/mês (`1990` centavos) e Completo R$ 49,90/mês (`4990`); teste grátis de 14 dias.
- Sessão de 50 minutos; expediente padrão segunda a sexta, 08:00 às 12:00 e 14:00 às 19:00; passo da grade de 60 minutos; antecedência mínima 2 horas; janela de 14 dias.
- Nunca pedir nem guardar motivo da consulta; nenhum campo clínico.
- Todo texto de interface e de e-mail em português do Brasil, neutro (sem nome do profissional nem motivo no assunto).
- Servidor de 1 GB: sem novas dependências pesadas, sem filas nem workers novos.
- Testes nunca acessam a rede: gateway, e-mail e `fetch` externos são simulados.
- Todo modelo novo de empresa entra em `TENANT_SCOPED_MODELS` e usa chave composta `(id, tenant_id)`.
- TypeScript estrito, Zod em `packages/contracts`, mensagens de commit em português, no estilo do histórico.

## Review Focus

1. Série atravessando mudança de horário de verão num fuso configurável: cada sessão mantém o mesmo horário local (Task 5).
2. Duas criações de série simultâneas sobre o mesmo horário: uma passa, a outra pula o conflito, nunca 500 (Task 5).
3. Marcar paga uma sessão que não foi realizada, ou cancelar uma já realizada: 409 `CONFLICT` (Task 3).
4. Remarcar para o passado, para o mesmo horário ou para horário ocupado (Task 4).
5. Cadastro com e-mail repetido em outra caixa (`A@x.com` e `a@x.com`), apelido reservado ou já usado, senha curta (Task 8).
6. Webhook de cobrança repetido, fora de ordem ou com token errado (Task 9).

---

### Task 1: Tipo de empresa `PSYCHOLOGIST`

**Files:**
- Modify: `packages/database/prisma/schema.prisma` (enum `BusinessType`), `packages/contracts/src/templates.ts`, `packages/contracts/src/api/auth.ts` (`businessTypeSchema`), `packages/contracts/src/simulator.ts:12`, `packages/database/src/provision.ts`
- Create: `packages/database/prisma/migrations/<timestamp>_business_type_psychologist/migration.sql`
- Test: `packages/contracts/test/contracts.test.ts`, `packages/database/test/provision.int.test.ts`

**Interfaces:**
- Produces: `BusinessType` aceita `'PSYCHOLOGIST'`; `BUSINESS_TEMPLATES.PSYCHOLOGIST` com `modules: ['scheduling']`, um serviço `{ name: 'Sessão', durationMinutes: 50, price: 180 }`, vocabulário `paciente / sessão / sessões / sessão`, `slotIntervalMinutes: 60`; `BusinessTemplate.slotIntervalMinutes?: number` e `TemplateService.price?: number` (opcionais).

- [ ] **Step 1: Escreva os testes que falham.** Contrato: `BUSINESS_TEMPLATES.PSYCHOLOGIST` tem exatamente o serviço, os horários e o passo acima. Banco (`provision.int.test.ts`): `provisionTenant(tx, { businessType: 'PSYCHOLOGIST', ... })` gera `TenantSettings.slotIntervalMinutes === 60`, um `Service` "Sessão" de 50 min com `price` 180, módulo só `scheduling` e **zero** `FaqEntry`.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/contracts test` e `pnpm --filter @rhrosa/database test`. Esperado: FAIL (tipo inexistente).
- [ ] **Step 3: Implemente.** Valor novo no enum e migração `ALTER TYPE ... ADD VALUE`; template novo; `provisionTenant` passa a gravar `slotIntervalMinutes` e `price` do template e a pular as perguntas frequentes quando o modelo não liga o módulo `faq`. Corrija os `Record<BusinessType, ...>` que o typecheck apontar (rótulos do console e do simulador).
- [ ] **Step 4: Rode e confirme.** `pnpm typecheck && pnpm test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Tipo de empresa Psicólogo com modelo de ramo"`

### Task 2: Séries e campos novos da sessão no banco

**Files:**
- Modify: `packages/database/prisma/schema.prisma`, `packages/database/src/tenant-scope.ts`
- Create: `packages/database/prisma/migrations/<timestamp>_sessions_series/migration.sql`
- Test: `packages/database/test/isolation.int.test.ts`

**Interfaces:**
- Produces: enum `AppointmentModality { IN_PERSON ONLINE }`; em `Appointment`: `modality AppointmentModality @default(IN_PERSON)`, `meetUrl String?`, `paid Boolean @default(false)`, `cancelReason String?`, `seriesId String?`; modelo `AppointmentSeries { id, tenantId, contactId, serviceId, weekday Int (1 a 7, ISO), startTime String (HH:MM), modality, startsOn DateTime @db.Date, sessionCount Int, endedAt DateTime?, createdAt }` com `@@unique([id, tenantId])`; `'AppointmentSeries'` em `TENANT_SCOPED_MODELS`.

- [ ] **Step 1: Escreva os testes que falham.** Em `isolation.int.test.ts`: (a) criar `AppointmentSeries` com `contactId` de outra empresa falha por chave composta; (b) `appointment.seriesId` de outra empresa falha; (c) consulta em `appointmentSeries` pelo client escopado sem tenant lança `MissingTenantError`.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/database test`. Esperado: FAIL.
- [ ] **Step 3: Implemente** o schema e a migração SQL, com as chaves compostas escritas à mão no padrão de `20261210221049_init` (a FK opcional `seriesId` segue o padrão de `conversation_id`). Rode `pnpm --filter @rhrosa/database migrate:deploy`.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/database test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Séries semanais e campos de sessão no banco"`

### Task 3: Sessão com modalidade, pagamento e motivo de cancelamento

**Files:**
- Modify: `packages/contracts/src/api/appointments.ts`, `apps/api/src/panel/appointments/appointments.service.ts`, `appointments.controller.ts`, `apps/api/src/panel/views.ts`
- Test: `apps/api/test/panel.int.test.ts` (ou novo `apps/api/test/sessions.int.test.ts`)

**Interfaces:**
- Produces: `AppointmentView` ganha `modality: 'IN_PERSON' | 'ONLINE'`, `meetUrl: string | null`, `paid: boolean`, `cancelReason: string | null`, `seriesId: string | null`. `updateAppointmentRequestSchema` aceita `paid: boolean`, `modality`, `meetUrl: string | null`. `listAppointmentsQuerySchema` aceita `paid: 'true' | 'false'`. `createAppointmentRequestSchema` aceita `modality` (padrão `IN_PERSON`).

- [ ] **Step 1: Escreva os testes que falham** (empresa `PSYCHOLOGIST`, usuário logado): `PATCH` com `{ paid: true }` em sessão `COMPLETED` retorna `paid: true`; o mesmo em sessão `CONFIRMED` retorna 409 `CONFLICT`; `POST .../cancel` com `{ reason: 'Feriado' }` grava `cancelReason: 'Feriado'`; cancelar sessão `COMPLETED` retorna 409; `GET ?status=COMPLETED&paid=false` lista só as não pagas; `meetUrl` rejeita texto que não seja URL `https`.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api test -- sessions`. Esperado: FAIL.
- [ ] **Step 3: Implemente** contratos, serviço e `toAppointment`. A regra "pagamento só em `COMPLETED`; cancelamento só em `CONFIRMED`" fica em um único método privado do serviço.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS (incluindo os testes antigos de agendamento).
- [ ] **Step 5: Commit.** `git commit -m "Sessão com modalidade, pagamento e motivo de cancelamento"`

### Task 4: Remarcar uma sessão

**Files:**
- Modify: `packages/contracts/src/api/appointments.ts`, `appointments.service.ts`, `appointments.controller.ts`
- Test: `apps/api/test/sessions.int.test.ts`

**Interfaces:**
- Consumes: `adminRules`, `loadBusy`, `slotsForDay` já usados em `AppointmentsService.create`.
- Produces: `POST /appointments/:id/reschedule` com corpo `{ startsAt: isoDateTime }` (`rescheduleAppointmentRequestSchema`), resposta `AppointmentView`; só a própria sessão muda, nenhuma outra da série.

- [ ] **Step 1: Escreva os testes que falham:** remarcar para horário livre da grade atualiza `scheduledAt`/`endsAt` e mantém `seriesId`; horário ocupado → 409 `SLOT_UNAVAILABLE`; mesmo horário atual → 409 `SLOT_UNAVAILABLE`; instante no passado → 409 `SLOT_UNAVAILABLE`; horário fora da grade → 409 `SLOT_UNAVAILABLE`; sessão `CANCELLED` ou `COMPLETED` → 409 `CONFLICT`; irmãs da série não mudam.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL (rota inexistente).
- [ ] **Step 3: Implemente** `reschedule(tenantId, id, body)` reaproveitando a validação de grade e a captura do erro `23P01` já usada na criação, dentro de transação.
- [ ] **Step 4: Rode e confirme.** Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Remarcar uma sessão sem mexer na série"`

### Task 5: Séries semanais

**Files:**
- Create: `apps/api/src/panel/series/series.service.ts`, `series.controller.ts`, `packages/contracts/src/api/series.ts`
- Modify: `apps/api/src/panel/panel.module.ts`, `packages/contracts/src/api/index.ts`
- Test: `apps/api/test/series.int.test.ts`

**Interfaces:**
- Consumes: validação de grade e `loadBusy` (Task 4), `AppointmentModality` (Task 2).
- Produces: `createSeriesRequestSchema { contactId: uuid, serviceId: uuid, weekday: 1..7, startTime: 'HH:MM', modality, count: 1..52, startsOn?: localDate }` e `seriesResultSchema { seriesId, created: AppointmentView[], skipped: { date: localDate, reason: 'BUSY' | 'OUTSIDE_HOURS' | 'PAST' }[] }`. Rotas `POST /appointment-series` e `POST /appointment-series/:id/end`. `SeriesService.create(tenantId, body): Promise<SeriesResult>` e `end(tenantId, id): Promise<{ cancelled: number }>`.

- [ ] **Step 1: Escreva os testes que falham:** 8 sessões semanais no mesmo horário local, todas `CONFIRMED`, com o mesmo `seriesId`; data ocupada vira `skipped` com `BUSY` e as demais são criadas; datas fora do expediente (dia sem atendimento) viram `OUTSIDE_HOURS`; **fuso com horário de verão** (`America/New_York`, série atravessando a troca de março): `scheduledAt` local permanece o mesmo horário em todas; **duas criações simultâneas** (`Promise.all`) no mesmo horário: nenhuma resposta 500, e o total de sessões nesse horário é 1 por data; `end` cancela só as futuras `CONFIRMED` com `cancelReason: 'Série encerrada'`, preserva `COMPLETED` e grava `endedAt`; cancelar uma sessão avulsa da série não altera as outras.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api test -- series`. Esperado: FAIL.
- [ ] **Step 3: Implemente.** Uma transação por criação; as datas saem de `addDays` do engine a partir do primeiro dia com o `weekday` pedido; cada data usa `zonedTimeToUtc(date, startTime, timezone)` e é inserida individualmente, tratando a violação `23P01` como `BUSY` (savepoint por sessão, para uma colisão não abortar a transação inteira).
- [ ] **Step 4: Rode e confirme.** Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Séries semanais com sessões independentes"`

### Task 6: Visão geral (indicadores, gráfico semanal e financeiro do mês)

**Files:**
- Create: `apps/api/src/panel/overview/overview.service.ts`, `overview.controller.ts`, `packages/contracts/src/api/overview.ts`
- Modify: `apps/api/src/panel/panel.module.ts`
- Test: `apps/api/test/overview.int.test.ts`

**Interfaces:**
- Produces: `GET /overview` → `overviewSchema { kpis: { sessionsToday, sessionsThisWeek, sessionsPrevWeek, attendance30d: { percent, noShows, total }, receivable: { cents, count } }, weekly: { weekStart: localDate, completed, scheduled }[] (8 itens, de 5 semanas atrás a 2 à frente), today: AppointmentView[], next: AppointmentView[] (até 4, depois de hoje), finance: { month: 'YYYY-MM', receivedCents, receivableCents, forecastCents } }`. Valores em centavos, a partir de `Service.price`; preço nulo conta 0.

- [ ] **Step 1: Escreva os testes que falham** com sessões montadas por fixture (datas relativas ao dia do teste): `weekly` tem 8 baldes começando na segunda-feira; sessão `CANCELLED` não conta em nenhum indicador; `attendance30d.percent` = realizadas ÷ (realizadas + faltas) arredondado, e **100** quando não há histórico; `receivable` soma só `COMPLETED` com `paid: false`; `finance.forecastCents` soma só `CONFIRMED` futuras do mês; empresa sem sessões devolve zeros e listas vazias; sessão de outra empresa nunca aparece.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL.
- [ ] **Step 3: Implemente** com consultas agregadas (sem carregar todas as sessões), usando o fuso da empresa para delimitar dia, semana e mês.
- [ ] **Step 4: Rode e confirme.** Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Endpoint de visão geral para o painel do psicólogo"`

### Task 7: Porta de e-mail

**Files:**
- Create: `apps/api/src/mail/mailer.ts`, `console-mailer.ts`, `resend-mailer.ts`, `mail.module.ts`
- Modify: `apps/api/src/config/env.ts`, `apps/api/src/app.module.ts`, `.env.example`
- Test: `apps/api/test/mail.unit.test.ts`

**Interfaces:**
- Produces: `interface Mailer { send(message: { to: string; subject: string; text: string }): Promise<void> }`; token de injeção `MAILER`; variáveis `RESEND_API_KEY?`, `MAIL_FROM` (padrão `Agenda Psi <nao-responda@localhost>`). Módulo escolhe `ResendMailer` quando há chave, senão `ConsoleMailer`.

- [ ] **Step 1: Escreva os testes que falham:** `ResendMailer.send` faz `POST https://api.resend.com/emails` com `Authorization: Bearer <chave>` e corpo `{ from, to: [to], subject, text }` (via `fetch` simulado) e lança erro quando a resposta não é 2xx; o módulo sem chave entrega `ConsoleMailer`; `ConsoleMailer` não lança.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL.
- [ ] **Step 3: Implemente.** Nada de SDK novo: `fetch` nativo. `.env.example` ganha as duas variáveis, vazias.
- [ ] **Step 4: Rode e confirme.** Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Porta de e-mail com Resend e saída em log"`

### Task 8: Cadastro self-service e verificação de e-mail

**Files:**
- Modify: `packages/database/prisma/schema.prisma` (`User.emailVerifiedAt`, modelo `EmailVerification`), `apps/api/src/auth/auth.controller.ts`, `auth.service.ts`, `packages/contracts/src/api/auth.ts`
- Create: `packages/database/prisma/migrations/<timestamp>_signup/migration.sql`
- Test: `apps/api/test/signup.int.test.ts`

**Interfaces:**
- Consumes: `provisionTenant` (Task 1), `MAILER` (Task 7), limitador de `apps/api/src/simulator/rate-limiter.ts`.
- Produces: `POST /auth/signup` (`@Public`) com `signupRequestSchema { name: string 2..80, email, password: string 8..72, slug?: string }` → `Session` e cookie de sessão; `POST /auth/verify-email` com `{ token }` → `{ ok: true }`. `EmailVerification { id, userId, tokenHash, expiresAt (24h), usedAt }`. Slug: minúsculas, números e hífen, 3 a 40 caracteres, fora de uma lista de reservados (`admin`, `api`, `app`, `platform`, `painel`, `login`, `agenda`, `suporte`); sem `slug`, deriva do nome e acrescenta sufixo numérico até ser único.

- [ ] **Step 1: Escreva os testes que falham:** cadastro válido cria usuário, empresa `PSYCHOLOGIST`, vínculo `ADMIN`, devolve cookie e envia um e-mail com link (capturado por um `Mailer` de teste); e-mail repetido em outra caixa (`A@x.com` após `a@x.com`) → 409 `CONFLICT`; senha de 7 caracteres → 400; slug reservado ou já usado → 409; sem `slug` dois cadastros com o mesmo nome geram slugs distintos; token de verificação válido preenche `emailVerifiedAt`, o mesmo token de novo → 410 `INVITE_USED`, token vencido → 410 `INVITE_EXPIRED`; 6ª tentativa de cadastro do mesmo IP em 1 hora → 429 `RATE_LIMITED`; o token é guardado só como hash.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL.
- [ ] **Step 3: Implemente.** E-mail normalizado em minúsculas antes de gravar e comparar; hash de senha com o mesmo argon2 do login; usuário, empresa e vínculo na mesma transação.
- [ ] **Step 4: Rode e confirme.** Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Cadastro self-service com verificação de e-mail"`

### Task 9: Assinatura e cobrança

**Files:**
- Modify: `packages/database/prisma/schema.prisma` (modelo `Subscription`), `packages/contracts/src/errors.ts` (`SUBSCRIPTION_REQUIRED`), `apps/api/src/config/env.ts`, `apps/api/src/app.module.ts`, `apps/api/src/auth/auth.service.ts` (cria a assinatura em teste no cadastro)
- Create: `apps/api/src/billing/billing.module.ts`, `billing.service.ts`, `billing.controller.ts`, `billing-gateway.ts`, `asaas-gateway.ts`, `subscription.guard.ts`, `packages/contracts/src/api/billing.ts`, `packages/database/prisma/migrations/<timestamp>_subscription/migration.sql`
- Test: `apps/api/test/billing.int.test.ts`

**Interfaces:**
- Consumes: `Session`/`AuthInfo` do `AuthGuard`, `TenantPlan`.
- Produces: `Subscription { tenantId (PK, escopado), status: 'TRIAL' | 'ACTIVE' | 'PAST_DUE' | 'CANCELLED', planKey: 'BASIC' | 'COMPLETE', trialEndsAt, gatewayCustomerId?, gatewaySubscriptionId?, currentPeriodEnd? }`. `interface BillingGateway { createSubscription(input: { name, email, planKey, tenantId }): Promise<{ customerId, subscriptionId, checkoutUrl }>; cancel(subscriptionId: string): Promise<void> }`. Rotas: `GET /billing` → `{ status, planKey, trialEndsAt, daysLeft }`; `POST /billing/checkout` `{ planKey }` → `{ checkoutUrl }`; `POST /billing/webhook` (`@Public`, cabeçalho `asaas-access-token` comparado em tempo constante com `ASAAS_WEBHOOK_TOKEN`) tratando `PAYMENT_CONFIRMED`/`PAYMENT_RECEIVED` → `ACTIVE`, `PAYMENT_OVERDUE` → `PAST_DUE`, `SUBSCRIPTION_DELETED` → `CANCELLED`. `SubscriptionGuard` (`APP_GUARD`, depois do `AuthGuard`) responde 403 `SUBSCRIPTION_REQUIRED` a `POST`/`PATCH`/`PUT`/`DELETE` de rotas de empresa quando o status não é `ACTIVE` nem `TRIAL` válido; `/billing/*` e `/auth/*` ficam livres. Cadastro (Task 8) cria `Subscription` em `TRIAL` com `trialEndsAt = agora + 14 dias`.

- [ ] **Step 1: Escreva os testes que falham:** `GET /billing` de conta nova → `TRIAL`, `daysLeft: 14`; com `trialEndsAt` no passado, `POST /appointments` → 403 `SUBSCRIPTION_REQUIRED` e `GET /appointments` → 200; `POST /billing/checkout` com gateway falso devolve a URL e grava os ids; webhook com token errado → 401 sem alterar nada; `PAYMENT_CONFIRMED` leva a `ACTIVE` e libera escrita; o **mesmo evento duas vezes** deixa o estado igual; `PAYMENT_OVERDUE` depois de `CANCELLED` não ressuscita a assinatura; evento de assinatura desconhecida → 200 sem efeito; `planKey: 'COMPLETE'` grava `TenantPlan` com `monthlyPriceCents: 4990` e `BASIC` com `1990`.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL.
- [ ] **Step 3: Implemente.** `AsaasGateway` usa `fetch` (`ASAAS_API_KEY`, `ASAAS_BASE_URL` padrão sandbox); os testes injetam um `FakeBillingGateway`. Eventos aplicados em transação com `SELECT ... FOR UPDATE` da assinatura, para a repetição ser inofensiva.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Assinatura com teste grátis, cobrança Asaas e modo somente leitura"`

### Task 10: Shell do painel do psicólogo

**Files:**
- Modify: `apps/web/src/components/panel/panel-shell.tsx` (`useNavItems`), `apps/web/src/app/painel/page.tsx`, `apps/web/src/app/globals.css`, `apps/web/src/lib/panel-api.ts`
- Create: `apps/web/src/components/panel/psy/nav.ts`

**Interfaces:**
- Produces: para `businessType === 'PSYCHOLOGIST'` o menu lateral é, nesta ordem, `Visão geral` (`/painel`), `Agenda` (`/painel/agenda`), `Pacientes` (`/painel/contacts`), `Financeiro` (`/painel/financeiro`), `Configurações` (`/painel/settings`); sem `Conversas`. `panelApi.overview(): Promise<Overview>`, `panelApi.rescheduleAppointment`, `panelApi.createSeries`, `panelApi.endSeries`. Tokens de cor e fonte do protótipo (azul `#1B64BE`, base `#0F1B2D`, Plus Jakarta Sans) como variáveis CSS.

- [ ] **Step 1: Implemente** a navegação por tipo de empresa e os métodos do cliente de API (tipos vindos de `@rhrosa/contracts`).
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm --filter @rhrosa/web lint`. Esperado: sem erros.
- [ ] **Step 3: Commit.** `git commit -m "Menu e cliente de API do painel do psicólogo"`

### Task 11: Tela Visão geral

**Files:**
- Create: `apps/web/src/components/psy/overview-view.tsx`, `kpi-tile.tsx`, `weekly-chart.tsx`, `finance-bar.tsx`
- Modify: `apps/web/src/app/painel/page.tsx`

**Interfaces:**
- Consumes: `panelApi.overview()` (Task 10).
- Produces: `<WeeklyChart weeks={Overview['weekly']} />` com colunas de 2 passos do mesmo azul (`#257de0` realizadas, `#84b9f3` agendadas), dica ao passar o mouse e alternância "Ver como tabela"; `<FinanceBar finance={Overview['finance']} />` com três passos (`#1757ac`, `#338ced`, `#84b9f3`) e legenda com valores.

- [ ] **Step 1: Implemente** a tela como no protótipo: quatro indicadores, gráfico semanal, "Hoje" e "Próximas sessões", financeiro do mês. Estados de carregando, vazio e erro com os componentes de `ui/states.tsx`. Dinheiro formatado com `Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })`.
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm --filter @rhrosa/web lint && pnpm --filter @rhrosa/web build`. Esperado: sem erros. Abra com a skill `run` e confira: conta nova mostra zeros e "Dia livre"; conta com dados mostra o gráfico; a tabela alternativa mostra os mesmos números.
- [ ] **Step 3: Commit.** `git commit -m "Tela de visão geral do psicólogo"`

### Task 12: Agenda semanal e ações da sessão

**Files:**
- Create: `apps/web/src/app/painel/agenda/page.tsx`, `apps/web/src/components/psy/week-calendar.tsx`, `session-panel.tsx`, `series-dialog.tsx`, `reschedule-picker.tsx`, `cancel-reasons.tsx`

**Interfaces:**
- Consumes: `panelApi.listAppointments`, `updateAppointment`, `cancelAppointment`, `rescheduleAppointment`, `createSeries`, `availability` (Tasks 3 a 5, 10).
- Produces: `<WeekCalendar appointments weekStart onSelect selectedId />` em grade de segunda a sexta, 08:00 às 19:00, 56 px por hora, faixa de intervalo 12:00 às 14:00 e linha do horário atual no dia de hoje; `<SessionPanel appointment />` com marcar realizada, faltou, remarcar (horários livres vindos da API), "Não acontecerá" com motivos `Feriado`, `Paciente avisou`, `Imprevisto meu`, pagar e desfazer pagamento, link do Meet; `<SeriesDialog />` com paciente, dia, horário, modalidade e número de sessões, exibindo no resultado quantos horários foram pulados.

- [ ] **Step 1: Implemente** a página conforme o protótipo, com navegação de semana (anterior, "Hoje", próxima). Ações que falham mostram o erro da API em um toast.
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm --filter @rhrosa/web lint && pnpm --filter @rhrosa/web build`. Esperado: sem erros. Abra com a skill `run` e percorra: criar série de 8 sessões; marcar uma como "Não acontecerá" (feriado) e ver as demais intactas; remarcar uma; marcar realizada e depois paga.
- [ ] **Step 3: Commit.** `git commit -m "Agenda semanal com remarcação, séries e exceções"`

### Task 13: Pacientes e Financeiro

**Files:**
- Modify: `packages/contracts/src/api/contacts.ts`, `apps/api/src/panel/contacts/contacts.controller.ts`
- Create: `apps/web/src/components/psy/patients-table.tsx`, `apps/web/src/app/painel/financeiro/page.tsx`, `apps/web/src/components/psy/finance-view.tsx`
- Modify: `apps/web/src/app/painel/contacts/page.tsx`
- Test: `apps/api/test/panel.int.test.ts`

**Interfaces:**
- Produces: item da lista de contatos ganha `nextSessionAt: isoDateTime | null`, `completedCount: number`, `receivable: { cents: number, count: number }` e `seriesLabel: string | null` (ex.: "Segundas, 09:00 · presencial", da série ativa mais recente). A tela Financeiro usa `GET /appointments?status=COMPLETED&paid=...` e `overview.finance`.

- [ ] **Step 1: Escreva os testes que falham** (API de contatos): paciente com série e uma sessão realizada não paga devolve `nextSessionAt` da próxima `CONFIRMED`, `completedCount: 1`, `receivable.count: 1` e o `seriesLabel` esperado; paciente sem sessões devolve `null`/zeros; os campos nunca misturam sessões de outra empresa.
- [ ] **Step 2: Rode e confirme a falha.** Esperado: FAIL.
- [ ] **Step 3: Implemente** os campos na API e as duas telas (tabela de pacientes com botão "Nova série"; Financeiro com filtros Todas / A receber / Pagas e botão de marcar paga).
- [ ] **Step 4: Verifique.** `pnpm --filter @rhrosa/api test && pnpm --filter @rhrosa/web typecheck && pnpm --filter @rhrosa/web lint && pnpm --filter @rhrosa/web build`. Esperado: PASS e sem erros.
- [ ] **Step 5: Commit.** `git commit -m "Pacientes com situação de pagamento e tela Financeiro"`

### Task 14: Cadastro, verificação, planos e modo somente leitura na web

**Files:**
- Create: `apps/web/src/app/cadastro/page.tsx`, `apps/web/src/app/verificar-email/page.tsx`, `apps/web/src/app/painel/assinatura/page.tsx`, `apps/web/src/components/psy/signup-form.tsx`, `plans.tsx`, `subscription-banner.tsx`
- Modify: `apps/web/src/lib/http.ts` (tratar `SUBSCRIPTION_REQUIRED`), `apps/web/src/components/auth/login-form.tsx` (link "Criar conta"), `apps/web/src/components/panel/panel-shell.tsx` (faixa de assinatura)

**Interfaces:**
- Consumes: `POST /auth/signup`, `POST /auth/verify-email`, `GET /billing`, `POST /billing/checkout` (Tasks 8 e 9).
- Produces: `/cadastro` (nome, e-mail, senha, endereço do link com pré-visualização `agendapsi.app/agenda/<slug>`); `/verificar-email?token=` ; `/painel/assinatura` com os dois planos e o botão que abre o `checkoutUrl`; faixa no painel com "Faltam N dias de teste" ou "Assinatura pendente"; erros `SUBSCRIPTION_REQUIRED` mostram um aviso com link para `/painel/assinatura` em vez de mensagem genérica.

- [ ] **Step 1: Implemente** as páginas e a faixa, com validação no cliente espelhando os limites do contrato (senha mínima de 8, slug de 3 a 40 caracteres).
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm --filter @rhrosa/web lint && pnpm --filter @rhrosa/web build`. Esperado: sem erros. Abra com a skill `run`: criar conta → cair no painel vazio → ver a faixa de teste → abrir a página de planos; com o teste expirado (ajuste direto no banco), tentar criar uma série e ver o aviso de assinatura.
- [ ] **Step 3: Commit.** `git commit -m "Cadastro, planos e faixa de assinatura no painel"`

### Task 15: Dados de demonstração e documentação

**Files:**
- Modify: `packages/database/prisma/seed.ts`, `packages/database/src/demo.ts`, `README.md`, `.env.example`
- Test: `packages/database/test/demo.int.test.ts`

**Interfaces:**
- Produces: o seed cria a empresa `helena-souza` (`PSYCHOLOGIST`, usuário `helena@demo.local`, assinatura `ACTIVE` plano `BASIC`) com 6 pacientes, 5 séries semanais e histórico das últimas 5 semanas (uma falta e dois pagamentos pendentes), datas relativas ao dia atual; `pnpm demo:reset` inclui essa empresa.

- [ ] **Step 1: Escreva o teste que falha:** após o seed de demonstração, a empresa tem 6 contatos, ao menos 5 séries, `overview.kpis.attendance30d.total > 0`, `receivable.count >= 2`, e rodar o reset duas vezes dá o mesmo resultado.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/database test`. Esperado: FAIL.
- [ ] **Step 3: Implemente** o seed e atualize o README (nova seção "Agenda para psicólogos": como entrar, variáveis `RESEND_API_KEY`, `ASAAS_API_KEY`, `ASAAS_WEBHOOK_TOKEN`, e o aviso de que o simulador e o console continuam existindo, mas não fazem parte deste produto).
- [ ] **Step 4: Rode a suíte completa.** `pnpm typecheck && pnpm lint && pnpm test`. Esperado: tudo verde.
- [ ] **Step 5: Commit.** `git commit -m "Dados de demonstração e documentação do produto para psicólogos"`

---

## Self-review

- **Cobertura da spec (entrega 1):** cadastro e assinatura (Tasks 8, 9, 14), pacientes (13), agenda (12), séries e exceções (4, 5, 12), controle de pagamento (3, 13), visão geral (6, 11). **Fora, por decisão:** pedidos pendentes e link público (entrega 2), área do paciente (entrega 2), Meet automático (entrega 3, o campo `meetUrl` manual existe desde a Task 3), WhatsApp (entrega 4).
- **Tipos:** `AppointmentModality`, `AppointmentView` e `Overview` têm nomes e campos iguais nas Tasks 2, 3, 5, 6, 10 e 12; `SeriesResult.skipped[].reason` usa os mesmos três valores no contrato e nos testes.
- **Proporção:** o plano traz assinaturas, contratos e testes, sem corpos de função.
- **Lacuna conhecida:** as telas da web não têm testes automatizados (o repositório não tem runner de interface); cada uma termina com typecheck, lint, build e um roteiro manual. Os indicadores e a regra de negócio ficam na API, onde há testes.
