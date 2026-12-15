# Agenda para psicólogos, entrega 2: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** O paciente pede um horário por um link público, o psicólogo aprova ou recusa no painel, ambos recebem e-mail, e o paciente vê as próximas sessões numa área aberta por link enviado ao e-mail.

**Architecture:** `Appointment` ganha os status `PENDING`, `DECLINED` e `EXPIRED` e a origem `PUBLIC_LINK`. `PENDING` bloqueia o horário; os outros dois saem da exclusion constraint, que é recriada. Rotas públicas novas (`/public/...`, `@Public()`) resolvem a empresa pelo `slug` e rodam dentro de `TenantContext.run`, como o simulador. O pedido expira de forma preguiçosa (sem tarefa em segundo plano). A área do paciente usa um token de uso único por e-mail e um cookie JWT próprio (audience `patient`), sem conta nem senha.

**Tech Stack:** NestJS, Prisma 7 + Postgres 16, Zod (`packages/contracts`), Next.js (App Router), Vitest, jose, pnpm. Nenhuma dependência nova.

**Spec:** `docs/superpowers/specs/2026-12-15-agenda-psicologos-design.md` (seções 5.4, 5.5, 8 e entrega 2 da seção 7). Plano anterior: `docs/superpowers/plans/2026-12-15-agenda-psicologos-entrega-1.md`.

## Decisões deste plano (para o usuário conferir)

1. **Novo status `EXPIRED`** (a spec só citava `PENDING` e `DECLINED`): distingue "ninguém respondeu" de "o psicólogo recusou". Expira em 48 h por varredura preguiçosa (`expirePending`), chamada ao listar, abrir a visão geral, consultar a agenda pública e aprovar. Expirar não envia e-mail.
2. **Link público começa desligado.** O psicólogo liga em Configurações (`publicBookingEnabled`). O endereço (`slug`) não é editável nesta entrega.
3. **Assinatura vencida ou teste expirado:** o link público responde 404, igual a um endereço que não existe.
4. **O paciente escolhe presencial ou online** no formulário. O link do Meet é colado pelo psicólogo ao aprovar (opcional) e vai no e-mail de confirmação.
5. **E-mails ao paciente vão para o e-mail do cadastro (`Contact.email`).** O e-mail digitado só preenche um cadastro que ainda não tem e-mail. O nome de um cadastro existente nunca é sobrescrito.
6. **A área do paciente identifica por e-mail**, não por contato: o token e o cookie levam `(tenantId, email)`, e a lista junta todos os cadastros daquele psicólogo com esse e-mail.
7. **Antiabuso:** no máximo 2 pedidos pendentes por telefone; excedente e campo isca respondem igual a sucesso, sem criar nada.
8. **Fora desta entrega:** e-mail ao paciente por remarcação ou cancelamento feito pelo psicólogo (spec 5.3), edição do `slug`, exportar e apagar dados do paciente (LGPD, spec 8).

## Global Constraints

- Pedido pendente expira em 48 horas; link de acesso do paciente vale 15 minutos e é de uso único; a sessão do paciente dura 30 dias.
- Token: 32 bytes em base64url, guardado só como hash (`hashInviteToken`).
- Limites por janela de 1 hora: pedidos 10 por IP, 40 por empresa e 3 por telefone; pedidos de link de acesso 10 por IP e 3 por e-mail.
- Nunca pedir nem guardar motivo; o formulário público só tem nome, telefone, e-mail, modalidade e horário.
- As rotas públicas nunca devolvem dado de outro paciente. Corpo e status são iguais exista ou não paciente com aquele telefone ou e-mail.
- E-mails neutros: assunto sem nome do profissional nem motivo. Todo texto em português do Brasil.
- Servidor de 1 GB: sem fila, worker ou dependência nova.
- Testes nunca acessam a rede; o e-mail é capturado por um `Mailer` falso.
- Modelo novo de empresa usa chave composta `(id, tenant_id)`; mensagens de commit em português.

## Review Focus

1. Dois pedidos simultâneos para o mesmo horário: um recebe 202, o outro 409 `SLOT_UNAVAILABLE`, nunca 500 (Task 4).
2. Pedido expirado: aprovar dá 409, o horário volta a ficar livre e a série ou outro paciente consegue ocupá-lo (Tasks 3 e 5).
3. Enumeração: pedir sessão com telefone já cadastrado e com telefone novo, e pedir link com e-mail cadastrado e com e-mail novo, devolvem o mesmo status e o mesmo corpo (Tasks 4 e 6).
4. Token de acesso: segundo uso, token vencido, token inventado e token de outra empresa; cookie do paciente não abre o painel e o JWT do painel não abre a área do paciente (Task 6).
5. Cadastro existente: o nome não muda e o e-mail diferente não é trocado (Task 4).
6. Endereço de empresa que não é psicólogo, com link desligado ou com assinatura vencida: 404 idêntico (Task 4).
7. Horário fora da grade, antes da antecedência mínima, depois da janela de dias ou no passado: 400 ou 409, sem criar nada (Task 4).

---

### Task 1: Banco: status, origem, tabela de acesso e constraint

**Files:**
- Modify: `packages/database/prisma/schema.prisma`, `packages/database/src/index.ts`
- Create: `packages/database/prisma/migrations/<ts1>_public_booking_enums/migration.sql`, `packages/database/prisma/migrations/<ts2>_public_booking/migration.sql`
- Test: `packages/database/test/public-booking.int.test.ts`

**Interfaces:**
- Produces: enum `AppointmentStatus` com `PENDING | DECLINED | EXPIRED`; `AppointmentSource` com `PUBLIC_LINK`; `TenantSettings.publicBookingEnabled Boolean @default(false)`; modelo `PatientAccessToken { id, tenantId, email, tokenHash @unique, expiresAt, usedAt?, createdAt }` (não entra em `TENANT_SCOPED_MODELS`, como `Invite`); `export const INACTIVE_APPOINTMENT_STATUSES = ['CANCELLED', 'DECLINED', 'EXPIRED'] as const` em `@rhrosa/database`.

- [ ] **Step 1: Escreva o teste que falha** (`public-booking.int.test.ts`, no estilo dos testes de banco existentes). Dois agendamentos no mesmo horário e empresa: com o primeiro `PENDING`, o segundo `CONFIRMED` viola `appointments_no_overlap` (23P01). Com o primeiro `DECLINED`, depois `EXPIRED`, depois `CANCELLED`, o segundo é aceito. `PatientAccessToken` com `tokenHash` repetido viola unicidade.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/database exec vitest run public-booking`. Esperado: FAIL (valores de enum inexistentes).
- [ ] **Step 3: Implemente.** Atualize o schema. A migração 1 só faz `ALTER TYPE ... ADD VALUE` (quatro valores): o Postgres não deixa usar valor de enum criado na mesma transação, por isso são dois arquivos. A migração 2 cria a coluna, a tabela (com `tenant_id` e FK para `tenants` com `ON DELETE CASCADE`), e recria `appointments_no_overlap` com `WHERE ("status" NOT IN ('CANCELLED','DECLINED','EXPIRED'))`. Gere o SQL com `prisma migrate diff` como nas entregas anteriores e acrescente a recriação da constraint à mão. Exporte `INACTIVE_APPOINTMENT_STATUSES`.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/database migrate:deploy && pnpm --filter @rhrosa/database build && pnpm --filter @rhrosa/database test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Banco: pedidos pendentes, recusados e expirados, e acesso do paciente"`

### Task 2: Contratos e telefone brasileiro

**Files:**
- Modify: `packages/contracts/src/api/common.ts` (`appointmentStatusSchema`), `packages/contracts/src/api/settings.ts`, `packages/contracts/src/api/overview.ts`, `packages/contracts/src/api/appointments.ts`, `packages/contracts/src/index.ts`
- Create: `packages/contracts/src/api/public.ts`, `packages/contracts/src/phone.ts`
- Test: `packages/contracts/test/contracts.test.ts`

**Interfaces:**
- Produces:
  - `appointmentStatusSchema` com `PENDING | DECLINED | EXPIRED`; `appointmentSourceSchema` com `PUBLIC_LINK`.
  - `normalizeBrPhone(raw: string): string | null`: só dígitos, aceita 10 ou 11 dígitos (DDD + número) com ou sem `55`, devolve `+55DDDNÚMERO`; qualquer outra coisa, `null`.
  - `publicProfileSchema { name, slug, timezone, horizonDays, services: { id, name, durationMinutes }[] }`.
  - `publicBookingRequestSchema { serviceId: uuid, startsAt: ISO, modality: 'IN_PERSON'|'ONLINE', name: string 2..120, phone: phoneSchema, email: email, website?: string }` e `publicOkSchema { ok: true }`.
  - `publicAccessRequestSchema { email }`, `patientExchangeSchema { token: string }`.
  - `patientSessionsSchema { psychologist: { name, slug }, upcoming: { id, startsAt, endsAt, modality, status: 'PENDING'|'CONFIRMED', meetUrl: string|null, recurring: boolean }[] }`.
  - `approveAppointmentRequestSchema { meetUrl?: url }` (`declineAppointment` não tem corpo).
  - `settingsSchema` e a atualização com `publicBookingEnabled: boolean`.
  - `overviewSchema.pendingRequests: { count: number, items: AppointmentView[] }` (até 5).

- [ ] **Step 1: Escreva os testes que falham.** `normalizeBrPhone`: `"(11) 99999-0001"`, `"11999990001"`, `"+55 11 99999-0001"` e `"5511999990001"` dão `"+5511999990001"`; `"999"`, `""`, `"+1 415 555 0100"` dão `null`. `publicBookingRequestSchema` rejeita nome de 1 caractere e e-mail inválido, e aceita e-mail com maiúsculas devolvendo em minúsculas; `website` é opcional.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/contracts test`. Esperado: FAIL.
- [ ] **Step 3: Implemente** os schemas e a função acima, exportados pelo índice. Corrija os `Record<AppointmentStatus, ...>` que o `pnpm typecheck` apontar na API e na web com um rótulo provisório (a Task 8 dá o visual final).
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/contracts build && pnpm --filter @rhrosa/contracts test && pnpm typecheck`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Contratos do link público, do pedido pendente e da área do paciente"`

### Task 3: E-mails e expiração preguiçosa

**Files:**
- Create: `apps/api/src/mail/templates.ts`, `apps/api/src/panel/appointments/pending-expiry.ts`
- Modify: `apps/api/src/automation/ports.ts` (`loadBusy`), `apps/api/src/panel/overview/overview.service.ts`
- Test: `apps/api/test/mail.unit.test.ts` (acrescente), `apps/api/test/pending.int.test.ts`

**Interfaces:**
- Produces:
  - `export const PENDING_TTL_MS = 48 * 60 * 60_000`.
  - `export async function expirePending(tx: TenantTx, now: Date): Promise<number>`: passa para `EXPIRED` os `PENDING` com `createdAt < now - 48 h` e devolve quantos mudaram.
  - Em `templates.ts`, cada função devolve um `MailMessage`: `requestReceivedMail(p: { to; whenText: string })`, `requestApprovedMail(p: { to; whenText; modality; meetUrl?: string | null })`, `requestDeclinedMail(p: { to; whenText })`, `newRequestMail(p: { to; whenText; panelUrl })`, `patientAccessMail(p: { to; link })`; mais `formatWhen(date: Date, timezone: string): string` (ex.: "quinta-feira, 17 de dezembro, às 10:00").
- Consumes: `INACTIVE_APPOINTMENT_STATUSES` (Task 1).

- [ ] **Step 1: Escreva os testes que falham.** Unitário: nenhum assunto contém nome de pessoa nem a palavra "psicólog"; o texto não tem campo de motivo; `requestApprovedMail` inclui `meetUrl` só quando a modalidade é `ONLINE` e há link; `patientAccessMail` menciona os 15 minutos. Integração (`pending.int.test.ts`): `expirePending` expira só o `PENDING` de 49 h, preserva o de 47 h e não toca `CONFIRMED`; depois de expirar, o horário aceita um novo agendamento; `loadBusy` ignora `DECLINED`, `EXPIRED` e `CANCELLED` e conta `PENDING`; a contagem "ao vivo" da visão geral ignora os três.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api exec vitest run mail.unit pending.int`. Esperado: FAIL.
- [ ] **Step 3: Implemente.** `loadBusy` e o filtro `live` do `OverviewService` passam a usar `status: { notIn: [...INACTIVE_APPOINTMENT_STATUSES] }`. Chame `expirePending` no início de `AppointmentsService.list` e de `OverviewService`.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS, sem regressão nos testes de séries e sessões.
- [ ] **Step 5: Commit.** `git commit -m "Expiração de pedidos pendentes e modelos de e-mail ao paciente"`

### Task 4: API pública: perfil, horários e pedido de sessão

**Files:**
- Create: `apps/api/src/public/public.module.ts`, `apps/api/src/public/public.controller.ts`, `apps/api/src/public/public-booking.service.ts`, `apps/api/src/public/public-rate-limiter.ts`
- Modify: `apps/api/src/app.module.ts`
- Test: `apps/api/test/public-booking.int.test.ts`

**Interfaces:**
- Produces (todas `@Public()`, sob `/api/v1/public/psychologists/:slug`):
  - `GET /` → `publicProfileSchema`.
  - `GET /available-dates?serviceId` → `AvailableDates`; `GET /availability?serviceId&date` → `Availability`. Usam as regras reais da empresa (antecedência mínima e janela de dias), não `adminRules`.
  - `POST /requests` com `publicBookingRequestSchema` → `202 { ok: true }`.
  - `PublicRateLimiter extends SimulatorRateLimiter` com as constantes dos limites globais.
  - `PublicBookingService.resolve(slug): Promise<{ tenantId: string; ... }>` lança o 404 único de "agenda indisponível" quando o endereço não existe, não é `PSYCHOLOGIST`, está desligado ou a assinatura está em modo somente leitura (`isReadOnly` de `billing.service`).
- Consumes: `expirePending`, `loadBusy`, templates (Task 3); `normalizeBrPhone` não é usado aqui (o contrato já valida `phoneSchema`).

- [ ] **Step 1: Escreva os testes que falham** (`public-booking.int.test.ts`, com `Mailer` falso). Cubra:
  - perfil, datas e horários livres respeitam a grade e a antecedência mínima, e ocultam o horário que já tem `PENDING`;
  - pedido válido cria `PENDING` com `source PUBLIC_LINK`, sem `notes`, devolve 202, e envia `requestReceivedMail` ao `Contact.email` e `newRequestMail` ao e-mail do administrador;
  - **duas requisições simultâneas** no mesmo horário: `[202, 409 SLOT_UNAVAILABLE]` (Review Focus 1);
  - **enumeração**: telefone já cadastrado e telefone novo dão status e corpo idênticos (Review Focus 3);
  - cadastro existente mantém o nome e não troca o e-mail; cadastro sem e-mail recebe o digitado (Review Focus 5);
  - campo `website` preenchido: 202 e nada criado; terceiro pedido pendente do mesmo telefone: 202 e nada criado;
  - 404 idêntico para slug inexistente, empresa que não é psicólogo, link desligado e assinatura vencida (Review Focus 6);
  - horário fora da grade, antes da antecedência, depois da janela e no passado: 400 ou 409 sem criar nada (Review Focus 7);
  - o 11º pedido do mesmo IP na hora devolve 429.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api exec vitest run public-booking`. Esperado: FAIL (rotas inexistentes).
- [ ] **Step 3: Implemente.** Resolva a empresa pelo `PRISMA` base e rode o resto em `TenantContext.run`. O pedido roda numa transação: `expirePending`, valida o horário com `slotsForDay(rules, ...)`, confere `loadBusy`, acha ou cria o contato por `(tenantId, phone)`, aplica o limite de pendentes por telefone e cria o `Appointment` dentro de um `SAVEPOINT`, tratando a violação da constraint como 409 (mesmo padrão de `bookingPort`). Os e-mails saem depois do commit e nunca derrubam a resposta. O e-mail do administrador vem do primeiro `TenantMembership` com papel `ADMIN`. Registre `PublicModule` no `AppModule`.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "API pública: perfil, horários livres e pedido de sessão"`

### Task 5: Painel: aprovar, recusar e ligar o link

**Files:**
- Modify: `apps/api/src/panel/appointments/appointments.service.ts`, `apps/api/src/panel/appointments/appointments.controller.ts`, `apps/api/src/panel/overview/overview.service.ts`, `apps/api/src/panel/settings/settings.controller.ts`, `apps/api/src/panel/views.ts`
- Test: `apps/api/test/requests.int.test.ts`

**Interfaces:**
- Produces: `POST /appointments/:id/approve` (corpo `approveAppointmentRequestSchema`) e `POST /appointments/:id/decline` (sem corpo), ambos devolvendo `AppointmentView`; `GET /overview` com `pendingRequests`; `GET/PATCH /settings` com `publicBookingEnabled`. Auditoria `appointment.approved` e `appointment.declined`.
- Consumes: `expirePending`, `requestApprovedMail`, `requestDeclinedMail`, `formatWhen` (Task 3).

- [ ] **Step 1: Escreva os testes que falham.** Aprovar `PENDING` vira `CONFIRMED`, grava `meetUrl` só se a sessão for online e envia o e-mail de confirmação; recusar vira `DECLINED`, libera o horário (um novo pedido no mesmo horário passa) e envia o e-mail de recusa; aprovar ou recusar uma sessão que não está `PENDING` dá 409 `CONFLICT`; aprovar um pedido de 49 h dá 409 e o horário fica livre (Review Focus 2); com assinatura vencida, aprovar dá 403 `SUBSCRIPTION_REQUIRED`; uma empresa não aprova pedido de outra (404); `pendingRequests.count` e `items` aparecem na visão geral e somem depois de aprovar; `PATCH /settings` liga e desliga `publicBookingEnabled`.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api exec vitest run requests.int`. Esperado: FAIL.
- [ ] **Step 3: Implemente** os dois métodos no serviço (transação curta, `expirePending` antes de checar o status; e-mails depois do commit, sem derrubar a resposta) e o que falta no controlador de configurações e na visão geral.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Painel: aprovar e recusar pedidos e ligar o link público"`

### Task 6: Área do paciente na API

**Files:**
- Create: `apps/api/src/public/patient-access.service.ts`, `apps/api/src/public/patient-session.service.ts`, `apps/api/src/public/patient-session.guard.ts`
- Modify: `apps/api/src/public/public.controller.ts`, `apps/api/src/public/public.module.ts`
- Test: `apps/api/test/patient-area.int.test.ts`

**Interfaces:**
- Produces:
  - `POST /public/psychologists/:slug/access` com `publicAccessRequestSchema` → `202 { ok: true }`: se existir cadastro com esse e-mail (sem diferenciar maiúsculas) naquela empresa, cria o token e envia `patientAccessMail` com o link `${WEB_ORIGIN}/agenda/<slug>/acesso?token=<t>`; senão, não faz nada. A resposta é a mesma nos dois casos.
  - `POST /public/patient/session` com `patientExchangeSchema` → troca o token (uso único, 15 min) por um cookie `httpOnly` `psy_patient` de 30 dias, no padrão de `session-cookie.ts`.
  - `GET /public/patient/sessions` → `patientSessionsSchema`, só com `PENDING` e `CONFIRMED` futuros dos cadastros com o e-mail do cookie, até 10, ordenados por data; `recurring = seriesId != null`; `meetUrl` só nas confirmadas.
  - `POST /public/patient/logout` limpa o cookie.
  - `PatientSessionService.sign(tenantId, email)` e `verify(token)`: JWT HS256 com `audience: 'patient'`, mesmo `JWT_SECRET`, `exp` de 30 dias; `verify` devolve `null` para audience diferente.
- Consumes: `hashInviteToken` (`apps/api/src/invites/invites.service.ts`); limites por IP e por e-mail (Global Constraints).

- [ ] **Step 1: Escreva os testes que falham.**
  - pedir link com e-mail cadastrado e com e-mail novo dá status e corpo iguais; só o primeiro envia e-mail e só ele grava token (Review Focus 3);
  - o token funciona uma vez: o segundo uso dá 410 `INVITE_USED`; token com mais de 15 min dá 410 `INVITE_EXPIRED`; token inventado dá 404 (Review Focus 4);
  - a lista mostra as sessões do paciente e nenhuma de outro paciente da mesma empresa;
  - psicólogo B, com o mesmo e-mail cadastrado, não aparece na sessão do psicólogo A;
  - o cookie do paciente em `GET /appointments` dá 401 e o JWT do painel em `GET /public/patient/sessions` dá 401;
  - depois do `logout`, a lista dá 401; o 4º pedido de link do mesmo e-mail na hora dá 429.
- [ ] **Step 2: Rode e confirme a falha.** `pnpm --filter @rhrosa/api exec vitest run patient-area`. Esperado: FAIL.
- [ ] **Step 3: Implemente** os serviços e o guard (lê o cookie, valida a audience e coloca `{ tenantId, email }` na requisição). A lista é lida dentro de `TenantContext.run(tenantId, ...)` e filtra `contact.email` com `mode: 'insensitive'`.
- [ ] **Step 4: Rode e confirme.** `pnpm --filter @rhrosa/api test`. Esperado: PASS.
- [ ] **Step 5: Commit.** `git commit -m "Área do paciente: link por e-mail e lista das próximas sessões"`

### Task 7: Web: página pública de agendamento

**Files:**
- Create: `apps/web/src/lib/public-api.ts`, `apps/web/src/app/agenda/[slug]/page.tsx`, `apps/web/src/components/public/booking-flow.tsx`, `apps/web/src/components/public/access-link-form.tsx`
- Test: sem teste automatizado de tela (o repositório não tem ferramenta); verificação por `typecheck`, `lint`, `build` e roteiro manual.

**Interfaces:**
- Consumes: rotas públicas da Task 4 e `POST /access` da Task 6; `normalizeBrPhone` (Task 2).
- Produces: `publicApi.profile(slug)`, `.availableDates(slug, serviceId)`, `.availability(slug, serviceId, date)`, `.request(slug, body)`, `.requestAccess(slug, email)`, sem cookie de painel nem redirecionamento em 401.

- [ ] **Step 1: Implemente a página** `/agenda/[slug]` (tema `psy`, sem o shell do painel, bom no celular). Fluxo: nome do psicólogo → dia (lista de datas livres) → horário → formulário (nome, telefone com máscara simples, e-mail, presencial ou online, campo isca `website` fora da tela e fora da ordem de foco) → confirmação "Pedido enviado. Você receberá um e-mail quando o psicólogo responder" com o aviso das 48 horas. Erro 409 recarrega os horários com a mensagem "Esse horário acabou de ser ocupado". Erro 404 mostra "Esta agenda não está disponível". Rodapé com "Já tenho sessões: ver minha agenda", que abre o `access-link-form` (um campo de e-mail e a mensagem fixa "Se houver sessões com este e-mail, enviamos um link"). Não inclua motivo nem texto livre.
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro, e `/agenda/[slug]` listada no build.
- [ ] **Step 3: Roteiro manual** (com API e web no ar e `helena-souza` com o link ligado): abrir `/agenda/helena-souza`, pedir um horário e conferir que ele some da lista; repetir o mesmo horário numa segunda aba e ver a mensagem de ocupado; abrir um endereço inexistente e ver a tela de indisponível.
- [ ] **Step 4: Commit.** `git commit -m "Página pública de agendamento"`

### Task 8: Web: pedidos no painel

**Files:**
- Create: `apps/web/src/app/painel/pedidos/page.tsx`, `apps/web/src/components/psy/requests-view.tsx`
- Modify: `apps/web/src/components/psy/session-panel.tsx`, `apps/web/src/components/psy/week-calendar.tsx`, `apps/web/src/components/psy/session-row.tsx`, `apps/web/src/components/psy/overview-view.tsx`, `apps/web/src/components/settings/settings-view.tsx`, `apps/web/src/lib/panel-api.ts`, a barra lateral do painel do psicólogo (o item "Pedidos" com contador)
- Test: sem teste automatizado de tela; `typecheck`, `lint`, `build` e roteiro manual.

**Interfaces:**
- Consumes: `approve`, `decline`, `pendingRequests` e `publicBookingEnabled` (Task 5).
- Produces: `panelApi.appointments.approve(id, { meetUrl? })` e `.decline(id)`.

- [ ] **Step 1: Implemente.**
  - Tela **Pedidos**: lista de pendentes com paciente, telefone, data e hora, modalidade, tempo restante para expirar e os botões Aprovar e Recusar. Para sessão online, Aprovar abre um campo opcional para colar o link do Meet.
  - O item de menu mostra o contador de pendentes.
  - Calendário e painel da sessão: `PENDING` em âmbar com borda tracejada e rótulo "Aguardando você"; `DECLINED` e `EXPIRED` só aparecem na lista de pedidos, não no calendário.
  - Visão geral: o cartão "Pedidos para aprovar" passa a usar `pendingRequests` e leva a `/painel/pedidos`.
  - Configurações: cartão "Link público" com interruptor, o endereço completo com botão Copiar e a nota "Só você vê pedidos; o paciente só vê horários livres".
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro.
- [ ] **Step 3: Roteiro manual:** ligar o link em Configurações; fazer um pedido pela página pública; ver o contador no menu; aprovar um pedido online colando um link e um pedido presencial; recusar um terceiro e conferir que o horário volta a ficar livre na página pública.
- [ ] **Step 4: Commit.** `git commit -m "Painel: tela de pedidos, status pendente e link público"`

### Task 9: Web: área do paciente

**Files:**
- Create: `apps/web/src/app/agenda/[slug]/acesso/page.tsx`, `apps/web/src/app/agenda/[slug]/minha-agenda/page.tsx`, `apps/web/src/components/public/patient-sessions.tsx`
- Modify: `apps/web/src/lib/public-api.ts`
- Test: sem teste automatizado de tela; `typecheck`, `lint`, `build` e roteiro manual.

**Interfaces:**
- Consumes: `POST /public/patient/session`, `GET /public/patient/sessions`, `POST /public/patient/logout` (Task 6). Estas chamadas enviam cookie (`credentials: 'include'`).

- [ ] **Step 1: Implemente.** `/agenda/[slug]/acesso?token=` troca o token e redireciona para `/agenda/[slug]/minha-agenda`; token inválido, usado ou vencido mostra a mensagem correspondente e o formulário para pedir outro link. `minha-agenda` lista as próximas sessões (data, hora, modalidade, link do Meet quando confirmada, rótulo "Atendimento semanal" quando recorrente e "Aguardando confirmação" quando pendente) e o botão Sair. Sem cookie, redireciona para `/agenda/[slug]`. Somente leitura: sem botões de cancelar ou remarcar, com o texto "Para remarcar ou cancelar, fale com o seu psicólogo".
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro.
- [ ] **Step 3: Roteiro manual:** pedir o link com o e-mail de um paciente da demo (o e-mail aparece no log, sem chave do Resend); abrir o link e ver as sessões; reabrir o mesmo link e ver a mensagem de uso único; clicar em Sair.
- [ ] **Step 4: Commit.** `git commit -m "Área do paciente na web"`

### Task 10: Dados de demonstração e documentação

**Files:**
- Modify: `packages/database/src/demo-psychologist.ts`, `packages/database/test/demo-psychologist.int.test.ts`, `README.md`, `docs/superpowers/specs/2026-12-15-agenda-psicologos-design.md`
- Test: `packages/database/test/demo-psychologist.int.test.ts`

**Interfaces:**
- Produces: a demo da Helena com `publicBookingEnabled = true` e dois pedidos `PENDING` (`source PUBLIC_LINK`) em horários livres e dentro da janela de dias, de pacientes novos com e-mail; os pacientes atuais continuam com e-mail para testar a área do paciente.

- [ ] **Step 1: Atualize o teste** para esperar o link ligado, dois `PENDING` e nenhum conflito de horário, e rode: `pnpm --filter @rhrosa/database exec vitest run demo-psychologist`. Esperado: FAIL.
- [ ] **Step 2: Implemente** os dados e rode o teste de novo. Esperado: PASS.
- [ ] **Step 3: Documente.** Seção "Link público e área do paciente" no README (endereço, aprovação, expiração de 48 h, e-mails e a variável `RESEND_API_KEY`) e marque a entrega 2 como pronta na seção 7 da spec, com os pontos que ficaram fora (Decisão 8).
- [ ] **Step 4: Verificação final.** `pnpm typecheck && pnpm lint && pnpm test && pnpm --filter @rhrosa/web build`. Esperado: tudo verde.
- [ ] **Step 5: Commit.** `git commit -m "Dados de demonstração e documentação do link público"`
