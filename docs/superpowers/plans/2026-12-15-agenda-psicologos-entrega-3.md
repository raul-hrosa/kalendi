# Agenda para psicólogos, entrega 3 (Google Meet automático): Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** O psicólogo conecta a conta Google e cada sessão online confirmada ganha um evento no Google Agenda dele, com link do Meet próprio, mantido em dia quando a sessão muda.

**Architecture:** Uma porta `GoogleCalendar` (implementação HTTP sobre `fetch` e uma versão falsa para testes) isolada atrás de um `MeetService`, que os serviços de sessão chamam depois do commit, como já fazem com o e-mail. A conexão guarda só o refresh token cifrado (`encryptSecret`). Falha do Google nunca desfaz a ação do psicólogo.

**Tech Stack:** NestJS, Prisma 7, Zod (`@rhrosa/contracts`), `jose` (já usado), `fetch` nativo, Next.js, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-15-meet-automatico-design.md` (e a seção 5.6 de `2026-12-15-agenda-psicologos-design.md`). Planos anteriores: entregas 1 e 2 na mesma pasta.

## Global Constraints

- Um evento por sessão, na agenda principal (`primary`), título exatamente `Sessão`, sem descrição, sem convidados; fuso da empresa.
- Escopos OAuth: `https://www.googleapis.com/auth/calendar.events`, `openid`, `email`. Nada além disso.
- Link colado à mão **nunca** é sobrescrito. Só se cria evento para sessão `ONLINE`, `CONFIRMED`, sem `meetUrl`, com conexão `CONNECTED`.
- O token de acesso não é gravado. O refresh token é guardado com `encryptSecret(plain, env.CHANNEL_SECRETS_KEY)`.
- Falha do Google: nunca desfaz nem atrasa a ação do psicólogo; a sessão fica sem link. `invalid_grant` marca a conexão `BROKEN`.
- Concorrência de criação em lote: 3. Máximo de 52 sessões por atendimento recorrente (já existente).
- Sem `GOOGLE_CLIENT_ID`/`GOOGLE_CLIENT_SECRET`/`GOOGLE_REDIRECT_URI`, a função fica desligada ("Indisponível") e nada muda.
- Sem teste automatizado de tela; telas terminam com `typecheck`, `lint`, `build`. Textos em português do Brasil. Mensagens de commit terminam com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

- Sessão com link manual e conexão ativa: nenhum evento é criado e o link não muda (Task 4, 5).
- Google responde 404/410 ao remarcar ou apagar um evento já apagado à mão: não é erro; o link é limpo (Task 4).
- `invalid_grant` ao renovar: conexão vira `BROKEN`, a ação do psicólogo segue funcionando (Task 4, 5).
- Atendimento recorrente com falha no meio: as outras sessões seguem; o que faltou é completado depois (Task 6).
- Pessoa sem papel ADMIN, ou sessão de outra empresa, não conecta nem gera link (Task 3, 5).
- `state` do retorno do Google adulterado, vencido ou de outra empresa/usuário é recusado (Task 3).

---

### Task 1: Banco, contratos e configuração

**Files:**
- Modify: `packages/database/prisma/schema.prisma`; create `packages/database/prisma/migrations/20261218100000_google_meet/migration.sql`
- Modify: `packages/contracts/src/api/` (novo `google.ts`, export no índice), `apps/api/src/config/env.ts`
- Test: `packages/database/test/google-meet.int.test.ts`

**Interfaces:**
- Produces: modelo `GoogleConnection { id, tenantId @unique, googleEmail, refreshTokenSealed, status GoogleConnectionStatus (CONNECTED|BROKEN), connectedAt, updatedAt }` com escopo de empresa (mesmo padrão de `ContactEmail`/tabelas com `tenantId` e FK composta onde houver); `Appointment.googleEventId String?`; contratos `googleStatusSchema = { available: boolean, status: 'NOT_CONNECTED'|'CONNECTED'|'BROKEN', googleEmail: string|null }`, `googleConnectResponseSchema = { url: string }`; env `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `GOOGLE_REDIRECT_URI` (todas opcionais).

- [ ] **Step 1: Escreva o teste** `google-meet.int.test.ts`: `GoogleConnection` é única por empresa (a segunda para a mesma empresa falha), é apagada junto com a empresa, e `Appointment.googleEventId` aceita nulo e texto. Rode: `pnpm --filter @rhrosa/database exec vitest run google-meet`. Esperado: FAIL (modelo ausente).
- [ ] **Step 2: Implemente** o schema e a migração (gere com `prisma migrate diff`, como nas entregas anteriores), os contratos e as variáveis de ambiente. Rebuild de `contracts` e `database`.
- [ ] **Step 3: Rode** o teste e `pnpm typecheck`. Esperado: PASS.
- [ ] **Step 4: Commit** `Banco e contratos do Google Meet`.

### Task 2: Porta GoogleCalendar, implementação HTTP e versão falsa

**Files:**
- Create: `apps/api/src/google/google-calendar.ts` (interface e erros), `apps/api/src/google/google-http-calendar.ts`, `apps/api/src/google/fake-google-calendar.ts` (usada só nos testes, exportada de `apps/api/test/`)
- Test: `apps/api/test/google-calendar.unit.test.ts`

**Interfaces:**
- Produces:
  ```ts
  export interface GoogleCalendar {
    buildAuthUrl(state: string): string;
    exchangeCode(code: string): Promise<{ refreshToken: string; googleEmail: string }>;
    createMeetEvent(refreshToken: string, input: { startsAt: Date; endsAt: Date; timezone: string; requestId: string }): Promise<{ eventId: string; meetUrl: string }>;
    moveEvent(refreshToken: string, eventId: string, input: { startsAt: Date; endsAt: Date; timezone: string }): Promise<void>;
    deleteEvent(refreshToken: string, eventId: string): Promise<void>;
    revoke(refreshToken: string): Promise<void>;
  }
  export const GOOGLE_CALENDAR = Symbol('GOOGLE_CALENDAR');
  export class GoogleAuthRevokedError extends Error {}   // invalid_grant
  export class GoogleEventGoneError extends Error {}     // 404 ou 410 ao mover
  export class GoogleTemporaryError extends Error {}     // 429, 5xx, rede
  ```
  `deleteEvent` trata 404/410 como sucesso. O módulo fornece a implementação HTTP quando as três variáveis existem; senão `GOOGLE_CALENDAR` resolve para `null`.

- [ ] **Step 1: Escreva os testes** com `fetch` substituído: `createMeetEvent` envia `POST /calendar/v3/calendars/primary/events?conferenceDataVersion=1` com `summary: 'Sessão'`, sem `attendees` e sem `description`, `conferenceData.createRequest.conferenceSolutionKey.type = 'hangoutsMeet'` e o `requestId` recebido, `start/end` com `timeZone`, e devolve `hangoutLink`; `exchangeCode` devolve o refresh token e o e-mail do `id_token`; resposta `invalid_grant` vira `GoogleAuthRevokedError`; 429 e 503 viram `GoogleTemporaryError`; `deleteEvent` com 404 não lança; `moveEvent` com 404 lança `GoogleEventGoneError`; `buildAuthUrl` inclui `access_type=offline`, `prompt=consent`, os três escopos e o `state`. Rode: `pnpm --filter @rhrosa/api exec vitest run google-calendar`. Esperado: FAIL.
- [ ] **Step 2: Implemente** a interface e a classe HTTP (access token via `grant_type=refresh_token`, em memória por empresa até 5 minutos antes de vencer) e o `FakeGoogleCalendar` (grava as chamadas, devolve `https://meet.google.com/fake-<n>`, permite programar falhas).
- [ ] **Step 3: Rode** os testes. Esperado: PASS.
- [ ] **Step 4: Commit** `Porta do Google Agenda com implementação HTTP e versão falsa`.

### Task 3: Conexão da conta Google (OAuth)

**Files:**
- Create: `apps/api/src/google/google.module.ts`, `google-connection.service.ts`, `google.controller.ts`
- Modify: `apps/api/src/app.module.ts`
- Test: `apps/api/test/google-connection.int.test.ts`

**Interfaces:**
- Consumes: `GOOGLE_CALENDAR` (Task 2), `encryptSecret`/`decryptSecret`, `jose` para o `state`.
- Produces: `GoogleConnectionService { status(tenantId): GoogleStatus; connectUrl(auth): Promise<string>; handleCallback(auth, code, state): Promise<void>; disconnect(tenantId): Promise<void>; load(tenantId): Promise<{ refreshToken: string } | null>; markBroken(tenantId): Promise<void> }`. Rotas (painel, exigem empresa ativa e papel ADMIN): `GET /integrations/google/status`, `POST /integrations/google/connect` → `{ url }`, `GET /integrations/google/callback?code&state` (redireciona para `${WEB_ORIGIN}/painel/settings?google=conectado` ou `?google=erro`), `DELETE /integrations/google`.

- [ ] **Step 1: Escreva os testes** (com o fake): status sem variáveis de ambiente = `available: false`; `connect` devolve uma URL cujo `state` é um JWT de 10 minutos com empresa e usuário; callback com `state` válido grava a conexão com o refresh token **cifrado** (o texto no banco não contém o token) e `CONNECTED`; callback com `state` adulterado, vencido, de outra empresa ou de outro usuário não grava nada e redireciona com `?google=erro`; reconectar substitui a conexão; `disconnect` chama `revoke` e apaga a linha; quem não é ADMIN recebe 403 no `connect` e no `disconnect`. Rode. Esperado: FAIL.
- [ ] **Step 2: Implemente.** O `state` não é guardado: repetir um callback não tem efeito, porque o código do Google é de uso único. Ao conectar, dispare o preenchimento de links das sessões futuras (Task 6 expõe `MeetService.backfillAll`; aqui chame-o por um ponto injetável que é um no-op até a Task 6).
- [ ] **Step 3: Rode** os testes e a suíte da API. Esperado: PASS.
- [ ] **Step 4: Commit** `Conexão da conta Google por OAuth`.

### Task 4: MeetService

**Files:**
- Create: `apps/api/src/google/meet.service.ts`
- Modify: `apps/api/src/google/google.module.ts`
- Test: `apps/api/test/meet-service.int.test.ts`

**Interfaces:**
- Consumes: `GoogleConnectionService.load/markBroken`, `GOOGLE_CALENDAR`.
- Produces:
  ```ts
  MeetService {
    ensureLink(tenantId: string, appointmentId: string): Promise<'CREATED' | 'SKIPPED' | 'FAILED'>;
    ensureMany(tenantId: string, ids: string[]): Promise<void>;           // concorrência 3
    onMoved(tenantId: string, appointmentId: string): Promise<void>;
    onCancelled(tenantId: string, appointmentId: string): Promise<void>;  // apaga o evento e limpa o link e o eventId
    backfillWeek(tenantId: string, from: Date, to: Date, max = 10): Promise<void>;
    backfillAll(tenantId: string): Promise<void>;                          // sessões futuras online confirmadas sem link
  }
  ```
  `ensureLink` devolve `SKIPPED` quando a sessão não é online, não está confirmada, já tem `meetUrl`, ou não há conexão `CONNECTED`. Grava `meetUrl` e `googleEventId` juntos. O `requestId` do evento é o id da sessão (idempotência no Google).

- [ ] **Step 1: Escreva os testes** (fake): cria evento e grava `meetUrl` e `googleEventId` para sessão online confirmada sem link; **não** cria com link manual, presencial, cancelada ou sem conexão (`SKIPPED`, zero chamadas); `GoogleAuthRevokedError` marca a conexão `BROKEN` e devolve `FAILED` sem lançar; `GoogleTemporaryError` devolve `FAILED` e deixa a sessão sem link; `onMoved` chama `moveEvent` com o novo horário; `moveEvent` com `GoogleEventGoneError` limpa `meetUrl` e `googleEventId`; `onCancelled` apaga o evento e limpa os dois campos, e um evento já apagado no Google não gera erro; `ensureMany` com 7 ids nunca tem mais de 3 chamadas simultâneas; `backfillWeek` respeita o máximo e só pega sessões sem link. Rode. Esperado: FAIL.
- [ ] **Step 2: Implemente** o serviço. Toda chamada ao Google vai dentro de `try/catch`; nenhuma exceção sai do serviço.
- [ ] **Step 3: Rode** os testes. Esperado: PASS.
- [ ] **Step 4: Commit** `MeetService: criar, mover e apagar eventos com link do Meet`.

### Task 5: Ligar o Meet às ações da sessão

**Files:**
- Modify: `apps/api/src/panel/appointments/appointments.service.ts`, `appointments.controller.ts`, `apps/api/src/panel/panel.module.ts` (importar `GoogleModule`)
- Test: `apps/api/test/meet-appointments.int.test.ts`

**Interfaces:**
- Consumes: `MeetService` (Task 4).
- Produces: rota `POST /appointments/:id/meet` (gera o link; 200 com a sessão atualizada; 409 se não for online confirmada ou já tiver link; 503 `Google não conectado` se não houver conexão `CONNECTED`).

- [ ] **Step 1: Escreva os testes** (fake, via HTTP): aprovar pedido online com conexão cria o evento **antes** do e-mail e o e-mail de aprovação leva o link do Meet; aprovar com link colado no corpo não cria evento; criar sessão avulsa online cria evento; voltar uma sessão para `CONFIRMED` cria evento; remarcar chama `moveEvent`; cancelar apaga o evento; mudar a modalidade para presencial apaga o evento e limpa o link; colar um `meetUrl` manual numa sessão com evento apaga o evento e mantém o link manual; limpar o `meetUrl` apaga o evento; `POST /appointments/:id/meet` gera o link e responde 409/503 nos casos acima e 404 para sessão de outra empresa; com o Google falhando, aprovar, criar, remarcar e cancelar continuam respondendo sucesso. Rode. Esperado: FAIL.
- [ ] **Step 2: Implemente** as chamadas depois do commit em `create`, `approve` (antes de montar o e-mail), `update`, `reschedule` e `cancel`, e a rota nova.
- [ ] **Step 3: Rode** os testes e a suíte da API. Esperado: PASS.
- [ ] **Step 4: Commit** `Meet automático nas ações da sessão`.

### Task 6: Atendimento recorrente e preenchimento de links

**Files:**
- Modify: `apps/api/src/panel/series/series.service.ts`, `apps/api/src/panel/appointments/appointments.service.ts` (lista), `apps/api/src/google/google-connection.service.ts` (ponto de preenchimento ao conectar)
- Test: `apps/api/test/meet-series.int.test.ts`

**Interfaces:**
- Consumes: `MeetService.ensureMany/backfillWeek/backfillAll/onCancelled`.

- [ ] **Step 1: Escreva os testes** (fake): criar um atendimento recorrente online de 6 sessões responde sem esperar o Google (resposta antes do fim das chamadas) e, ao terminar o segundo plano, as 6 sessões têm link; uma falha no meio deixa só aquela sem link; listar a agenda da semana preenche até 10 sessões sem link da semana vista; conectar a conta preenche as sessões futuras online confirmadas que já existiam; encerrar o atendimento recorrente apaga os eventos das sessões canceladas; atendimento presencial não gera chamadas. Rode. Esperado: FAIL.
- [ ] **Step 2: Implemente.** O segundo plano é uma promessa não aguardada com `catch` que só registra no log; nunca usa o contexto da requisição depois de encerrado (abra o contexto da empresa dentro do `MeetService`).
- [ ] **Step 3: Rode** os testes e a suíte completa da API. Esperado: PASS.
- [ ] **Step 4: Commit** `Meet no atendimento recorrente e preenchimento de links pendentes`.

### Task 7: Web: card "Google Meet" e botão na sessão

**Files:**
- Modify: `apps/web/src/lib/panel-api.ts` (`google.status/connect/disconnect`, `appointments.generateMeet`), `apps/web/src/components/settings/settings-view.tsx`, `apps/web/src/components/psy/session-panel.tsx`
- Test: sem teste automatizado de tela; `typecheck`, `lint`, `build` e roteiro manual.

**Interfaces:**
- Consumes: rotas da Task 3 e 5.

- [ ] **Step 1: Implemente.** Card "Google Meet" em Configurações (só psicólogo), com os estados: *Indisponível nesta instalação*; *Não conectado* (botão "Conectar conta Google" que chama `connect` e redireciona para a URL); *Conectado como <e-mail>* (botão "Desconectar", com confirmação); *Precisa reconectar* (aviso e botão "Reconectar"). Lê `?google=conectado|erro` da URL para mostrar a confirmação e limpa o parâmetro. No painel da sessão online confirmada, sem link e com conta conectada, botão "Gerar link do Meet"; o campo manual continua. Quando o link veio do Google, mostre "Criado automaticamente".
- [ ] **Step 2: Verifique.** `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro.
- [ ] **Step 3: Roteiro manual** (API com o fake ativado por variável só em desenvolvimento, ou com credenciais reais do dono): conectar, aprovar um pedido online e ver o link no e-mail do log, remarcar, cancelar, desconectar.
- [ ] **Step 4: Commit** `Painel: conectar o Google e gerar link do Meet`.

### Task 8: Documentação e verificação final

**Files:**
- Modify: `README.md`, `docs/superpowers/specs/2026-12-15-agenda-psicologos-design.md`, `.env.example` se existir

- [ ] **Step 1: Documente.** Seção "Google Meet" no README: variáveis, passo a passo do Google Cloud (projeto, API Google Agenda, tela de consentimento, credenciais "Aplicativo da Web", URI de redirecionamento `<API>/api/v1/integrations/google/callback`), o aviso de "app não verificado" até a verificação e o limite de 100 contas de teste. Marque a entrega 3 como pronta na seção 7 da spec.
- [ ] **Step 2: Verificação final.** `pnpm typecheck && pnpm lint && pnpm test && pnpm --filter @rhrosa/web build`. Esperado: tudo verde.
- [ ] **Step 3: Commit** `Documentação do Google Meet automático`.
