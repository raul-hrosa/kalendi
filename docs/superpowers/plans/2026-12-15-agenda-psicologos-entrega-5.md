# Entrega 5: segurança, LGPD e e-mail de remarcação. Plano de implementação

> **Para quem executa:** SUB-SKILL OBRIGATÓRIA: use superpowers:subagent-driven-development (recomendado) ou superpowers:executing-plans para executar tarefa por tarefa. Os passos usam caixas de seleção (`- [ ]`).

**Objetivo:** fechar o que impede cobrar o primeiro psicólogo: seis lacunas de segurança, exportar e anonimizar paciente (LGPD) e e-mail ao paciente quando a sessão é remarcada ou cancelada.

**Arquitetura:** mudanças pequenas e independentes sobre o que já existe. Segurança entra como limitadores, middleware e uma coluna de validade de sessão; LGPD como dois endpoints no módulo de contatos, com a anonimização numa transação; o e-mail reaproveita `Mailer` e `templates.ts`. Recuperação de senha reaproveita a tabela `Invite` (propósito `PASSWORD_RESET`) e a tela `/convite/[token]`.

**Stack:** NestJS, Prisma 7, Zod (`@rhrosa/contracts`), Next.js, vitest. Sem dependência nova.

**Spec:** `docs/superpowers/specs/2026-12-15-lgpd-seguranca-design.md` (lê junto: é a autoridade).

**Branch:** crie `feature/lgpd-seguranca` a partir de `feature/meet-automatico` antes da Tarefa 1.

## Global Constraints

- Mensagens e textos de tela em português do Brasil.
- Comandos: Node 24 (`export PATH="/c/Users/raul-/AppData/Local/nvm/v24.12.0:$PATH"` no Bash). Banco: Docker `rhrosa-postgres`. Depois de mudar `packages/contracts` ou `packages/database`, rode `pnpm --filter @rhrosa/contracts build` e `pnpm --filter @rhrosa/database build`; migração nova com `pnpm --filter @rhrosa/database migrate:deploy`.
- Migrações novas: `prisma migrate diff --from-schema <copia-do-schema-antigo> --to-schema packages/database/prisma/schema.prisma --script`, sem a linha "Loaded Prisma config". Nomes: `20261219100000_session_invalidation` e `20261219110000_contact_erased`.
- Nenhuma senha, token, e-mail de paciente ou conteúdo de sessão em log ou auditoria (auditoria leva só ids e contagens).
- Resposta pública nunca revela se um e-mail ou telefone existe.
- Falha de envio de e-mail nunca desfaz a ação do psicólogo.
- Sem dependência nova (nada de `helmet`).
- Ao fim de cada tarefa: `pnpm typecheck`, `pnpm lint` e a suíte da API verdes antes do commit. Commits terminam com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

Entradas e condições que o desenho implica e que os testes de cada tarefa devem fixar (cada linha tem teste na tarefa dona):

1. `X-Forwarded-For` forjado com `TRUST_PROXY_HOPS=1` não muda o IP usado no limite (Tarefa 1).
2. Rajada de logins errados do mesmo IP atinge `429`, e um login correto de outro IP continua funcionando (Tarefa 1).
3. Webhooks (WhatsApp, Asaas) e a volta do OAuth do Google não podem ser quebrados pela checagem de `Origin` (Tarefa 3).
4. Token emitido antes de sair ou de redefinir a senha deixa de valer; o novo vale (Tarefa 5).
5. `forgot-password` responde igual com e sem conta, inclusive para conta suspensa (Tarefa 6).
6. Anonimizar não muda valor recebido, sessões realizadas nem indicadores; paciente de outra empresa responde 404 e nada muda (Tarefas 7 e 8).
7. Apagar paciente com sessão futura online apaga o evento do Google e libera o horário (Tarefa 8).

---

### Tarefa 1: Limite de tentativas no login e `trust proxy`

**Arquivos:**
- Criar: `apps/api/src/auth/login-rate-limiter.ts`
- Modificar: `apps/api/src/config/env.ts`, `apps/api/src/bootstrap.ts`, `apps/api/src/auth/auth.controller.ts`, `apps/api/src/auth/auth.module.ts`, `apps/api/test/support.ts`, `.env.example`
- Teste: `apps/api/test/login-throttle.int.test.ts`

**Interfaces:**
- Produz: `LoginRateLimiter extends SimulatorRateLimiter` (`apps/api/src/simulator/rate-limiter.ts`), com `LOGIN_PER_IP = {limit: 10, windowMs: 15*60_000}` e `LOGIN_PER_EMAIL_IP = {limit: 5, windowMs: 15*60_000}`; `Env.TRUST_PROXY_HOPS: number` (coerce, inteiro >= 0, padrão 0).
- Consome: `SimulatorRateLimiter.consume(key, rule)`, que lança `AppError RATE_LIMITED` (429, `retryAfterSeconds` nos detalhes).

- [ ] **Passo 1: testes que falham** (`login-throttle.int.test.ts`):
  - "o 11º login do mesmo IP responde 429, mesmo com a senha certa";
  - "o 6º login errado para o mesmo e-mail e IP responde 429";
  - "o 429 traz o cabeçalho `Retry-After` e corpo neutro, sem dizer se o e-mail existe";
  - "um login correto bem-sucedido não esgota o limite por e-mail" (credenciais certas não contam no limite por e-mail+IP; só falhas contam);
  - "`TRUST_PROXY_HOPS=1`: duas requisições com `X-Forwarded-For` diferentes têm contadores diferentes, e um `X-Forwarded-For` com dois IPs usa o da direita, não o primeiro" (defina `process.env.TRUST_PROXY_HOPS='1'` no topo do arquivo antes de `createApp`).
  O `createApp` de `test/support.ts` deve elevar os limites do `LoginRateLimiter` por padrão (por exemplo 100000), e esse teste os restaura para os valores reais.
- [ ] **Passo 2: rode e confira a falha.** Esperado: FAIL (rota não limita, variável não existe).
- [ ] **Passo 3: implemente** `LoginRateLimiter`; no `login` do controller, consuma por IP **antes** de verificar a senha e por `e-mail normalizado + IP` somente quando a credencial falhar (espelhe a ordem para não deixar o IP esgotar por sucessos: consuma o IP em toda tentativa, e o e-mail+IP só na falha). Traduza `RATE_LIMITED` para `Retry-After` no `AllExceptionsFilter` se ainda não o faz. Em `configureApp`, `app.getHttpAdapter().getInstance().set('trust proxy', env.TRUST_PROXY_HOPS)` (número de saltos; 0 desliga). Documente `TRUST_PROXY_HOPS` no `.env.example`. Quando o limite estourar, registre `auth.login_throttled` na auditoria (IP e e-mail em hash SHA-256, nunca o e-mail em claro), no máximo uma vez por janela.
- [ ] **Passo 4: rode** `pnpm --filter @rhrosa/api exec vitest run login-throttle auth` e depois a suíte completa. Esperado: PASS.
- [ ] **Passo 5: commit** `Limite de tentativas no login e trust proxy configurável`.

---

### Tarefa 2: Cabeçalhos de segurança da API, documentação e segredos

**Arquivos:**
- Criar: `apps/api/src/common/security-headers.ts`
- Modificar: `apps/api/src/bootstrap.ts`, `apps/api/src/config/env.ts`, `.env.example`
- Teste: `apps/api/test/security.int.test.ts`

**Interfaces:**
- Produz: `securityHeaders(env: Env): RequestHandler`; `Env.DOCS_ENABLED: boolean` (padrão `true` fora de produção, `false` em produção; aceita `true`/`false`).
- Regras de segredo (em `envSchema`, `superRefine`): em `NODE_ENV=production`, `GOOGLE_CLIENT_ID`/`GOOGLE_CLIENT_SECRET`/`GOOGLE_REDIRECT_URI` presentes sem `CHANNEL_SECRETS_KEY` é erro; `JWT_SECRET` igual a `SIMULATOR_JWT_SECRET` é erro.

- [ ] **Passo 1: testes que falham:**
  - "toda resposta da API leva `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` e `Cache-Control: no-store`";
  - "a API leva `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`";
  - "HSTS (`Strict-Transport-Security`) só aparece com `NODE_ENV=production`" (teste unitário de `securityHeaders` com dois `Env`);
  - "com `DOCS_ENABLED=false`, `/api/docs` responde 404; ligada, responde 200 e a CSP estrita não é aplicada a ela" (a documentação precisa de scripts);
  - "`envSchema` em produção recusa Google sem `CHANNEL_SECRETS_KEY` e recusa `JWT_SECRET` igual ao do simulador" (testes unitários de `envSchema.safeParse`).
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** o middleware (registre em `configureApp` antes do CORS; exclua o prefixo `/api/docs` da CSP e do `no-store` se ele quebrar a página), a variável `DOCS_ENABLED` e as regras de segredo; só chame `SwaggerModule.setup` quando `DOCS_ENABLED`.
- [ ] **Passo 4: rode** `pnpm --filter @rhrosa/api exec vitest run security` e a suíte completa. Esperado: PASS.
- [ ] **Passo 5: commit** `Cabeçalhos de segurança, documentação desligável e validação de segredos`.

---

### Tarefa 3: Checagem de `Origin` nas mutações e revisão dos logs

**Arquivos:**
- Criar: `apps/api/src/common/origin-check.ts`
- Modificar: `apps/api/src/bootstrap.ts`
- Teste: `apps/api/test/origin-check.int.test.ts`

**Interfaces:**
- Produz: `originCheck(env: Env): RequestHandler`. Recusa com `403` (corpo no formato `AppError`, código `FORBIDDEN`) `POST|PUT|PATCH|DELETE` cujo `Origin` exista e difira de `WEB_ORIGIN`. Sem `Origin`, passa. Dispensa as rotas de webhook (`/api/v1/channels/whatsapp/webhook`, `/api/v1/billing/webhook`) e o GET de callback do Google (é `GET`, já fora da regra).

- [ ] **Passo 1: testes que falham:**
  - "POST de login com `Origin` estranho responde 403 e não autentica";
  - "POST com `Origin` igual a `WEB_ORIGIN` passa; sem `Origin` passa";
  - "PATCH e DELETE com `Origin` estranho respondem 403";
  - "o webhook do WhatsApp e o do Asaas com `Origin` estranho não são barrados pela checagem" (podem responder outro erro por assinatura ausente, mas nunca o 403 da origem);
  - "GET com `Origin` estranho passa".
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** o middleware e registre em `configureApp`. Confira em `apps/api/src/app.module.ts` (`LoggerModule`) que `redact` cobre `authorization`, `cookie` e `set-cookie` (já cobre) e que nenhum log de `body` de login, `forgot-password` ou `/auth/invites/*/accept` é emitido; se algum for, adicione ao `redact`. Registre no commit o que foi revisado.
- [ ] **Passo 4: rode** os testes novos, `pnpm --filter @rhrosa/web typecheck` e a suíte completa da API. Confirme na prática que o login pela web (`WEB_ORIGIN`) continua funcionando. Esperado: PASS.
- [ ] **Passo 5: commit** `Recusa mutações de origem estranha e revisão dos logs`.

---

### Tarefa 4: Cabeçalhos de segurança do Next.js

**Arquivos:**
- Modificar: `apps/web/next.config.ts`
- Teste: sem teste automatizado de tela; verificação por `curl -I` com o app compilado.

**Interfaces:**
- Produz: função `headers()` do Next aplicada a `/:path*`.

- [ ] **Passo 1: implemente** `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()`, `Strict-Transport-Security: max-age=31536000; includeSubDomains` apenas quando `NODE_ENV === 'production'`, e `Content-Security-Policy: frame-ancestors 'none'; base-uri 'self'; form-action 'self'; object-src 'none'` (sem `script-src`; ver não-objetivos do desenho).
- [ ] **Passo 2: verifique.** `pnpm --filter @rhrosa/web build`, suba com `next start -p 3000` e rode `curl -sI http://localhost:3000/login`. Esperado: os cabeçalhos presentes (sem HSTS, que só vale em produção real). Abra `/login` e `/painel` no navegador para confirmar que nada quebrou com a CSP. Derrube o servidor.
- [ ] **Passo 3: commit** `Cabeçalhos de segurança no site`.

---

### Tarefa 5: Sair e redefinir a senha invalidam as sessões antigas

**Arquivos:**
- Modificar: `packages/database/prisma/schema.prisma` (`User.sessionsValidFrom DateTime? @map("sessions_valid_from") @db.Timestamptz(3)`), `apps/api/src/auth/auth.guard.ts`, `apps/api/src/auth/auth.controller.ts`, `apps/api/src/auth/auth.service.ts`, `apps/api/src/auth/token.service.ts`, `apps/api/src/auth/auth.types.ts`, `apps/api/src/invites/invites.service.ts`
- Criar: migração `20261219100000_session_invalidation`
- Teste: `apps/api/test/session-invalidation.int.test.ts`

**Interfaces:**
- Consome: `TokenService.verify` devolve `PanelClaims` (acrescente `iat: number` em segundos).
- Produz: `AuthService.revokeSessions(userId): Promise<void>` (grava `sessionsValidFrom = agora`); o guard rejeita (`401`, a mesma resposta de sessão inválida) quando `claims.iat < floor(sessionsValidFrom / 1000)`.

**Nota:** o sistema ainda não tem tela de "trocar a senha" (só redefinir), então o desenho "sair, trocar e redefinir" se reduz a sair e redefinir aqui. Uma futura troca de senha deve chamar `revokeSessions`.

- [ ] **Passo 1: testes que falham.** Como o `iat` tem precisão de segundo, espere 1,1 s entre emitir o token e revogar:
  - "depois de `POST /auth/logout`, o cookie antigo responde 401 em `/auth/me`, mesmo reenviado à mão";
  - "um login novo depois do logout vale";
  - "concluir uma redefinição de senha (`/auth/invites/:token/accept` com `PASSWORD_RESET`) invalida os tokens emitidos antes";
  - "logout sem cookie ou com cookie inválido responde 200 e não altera nenhum usuário";
  - "usuário sem `sessionsValidFrom` (nulo) segue válido";
  - "sessão de suporte (`signSupport`) do operador não é afetada por logout de outro usuário".
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** a coluna, a migração, o campo `iat`, a checagem no guard (que já carrega o usuário a cada requisição, sem consulta extra), o logout lendo o cookie (`readSessionToken`) e chamando `revokeSessions` quando o token for válido, e a chamada em `InvitesService.accept` para `PASSWORD_RESET`. Registre na auditoria `auth.logout` (id do usuário, sem dado pessoal).
- [ ] **Passo 4: rode** `pnpm --filter @rhrosa/database migrate:deploy`, rebuild do pacote, os testes novos e a suíte completa. Esperado: PASS.
- [ ] **Passo 5: commit** `Sair e redefinir a senha invalidam as sessões antigas`.

---

### Tarefa 6: Recuperação de senha pelo próprio usuário

**Arquivos:**
- Criar: `apps/web/src/app/esqueci-senha/page.tsx`, `apps/web/src/components/auth/forgot-password-form.tsx`
- Modificar: `apps/api/src/auth/auth.controller.ts`, `apps/api/src/auth/auth.service.ts` (ou um `PasswordResetService`), `apps/api/src/mail/templates.ts`, `packages/contracts/src/api/auth.ts` (+ export), `apps/web/src/lib/panel-api.ts` (ou o cliente de auth equivalente), `apps/web/src/components/auth/login-form.tsx`
- Teste: `apps/api/test/forgot-password.int.test.ts`

**Interfaces:**
- Produz: `forgotPasswordRequestSchema = z.object({ email: z.email() })`; `POST /auth/forgot-password` (público) responde sempre `200 {ok: true}`; `passwordResetMail({to, link}): MailMessage` em `templates.ts`; limites `FORGOT_PER_IP {limit: 5, windowMs: 1h}` e `FORGOT_PER_EMAIL {limit: 3, windowMs: 1h}` num limitador próprio (instância separada, como `PublicRateLimiter`).
- Consome: `InvitesService.create({tenantId, email, role, purpose: 'PASSWORD_RESET', createdById})` e `webUrl('/convite/<token>')`; a tela `/convite/[token]` já trata `PASSWORD_RESET`.

- [ ] **Passo 1: testes que falham:**
  - "e-mail de conta existente: o e-mail de redefinição é enviado com um link `/convite/...` que aceita a senha nova";
  - "e-mail inexistente: mesma resposta (status e corpo) e nenhum e-mail enviado";
  - "conta de empresa suspensa ou usuário sem vínculo ativo: mesma resposta e nenhum e-mail";
  - "a resposta não espera o envio" (o handler responde antes do envio terminar; o teste dá um `Mailer` lento e mede que a resposta volta antes);
  - "o 4º pedido do mesmo e-mail na hora responde igual (200), mas não envia e-mail" (o limite não pode revelar nada, então o excedente é descartado em silêncio);
  - "um novo pedido invalida o link anterior" (já garantido por `create`);
  - "depois de redefinir, o login com a senha antiga falha e com a nova passa" (usa a Tarefa 5 para derrubar sessões).
  Use o `Mailer` espiado como em `test/requests.int.test.ts` e espere o envio em segundo plano com um laço curto.
- [ ] **Passo 2: rode.** Esperado: FAIL (rota inexistente).
- [ ] **Passo 3: implemente** a rota `@Public()`: valide o corpo, consuma os limitadores (sem lançar: se estourar, apenas pare), responda `200` e continue em segundo plano (promessa não aguardada com `catch` que só registra) buscando o usuário por e-mail normalizado, escolhendo o primeiro vínculo com empresa `ACTIVE` e criando o convite `PASSWORD_RESET` com `createdById` = o próprio usuário. Crie `passwordResetMail` (assunto "Redefinir sua senha", texto com o link, a validade e "se não foi você, ignore"). Web: página `/esqueci-senha` com campo de e-mail, mensagem fixa "Se houver uma conta com este e-mail, enviamos um link" e botão; link "Esqueci minha senha" na tela de login.
- [ ] **Passo 4: verifique.** Testes novos, suíte da API, `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro.
- [ ] **Passo 5: commit** `Recuperação de senha pelo próprio usuário`.

---

### Tarefa 7: Exportar os dados de um paciente

**Arquivos:**
- Modificar: `packages/database/prisma/schema.prisma` (`Contact.erasedAt DateTime? @map("erased_at") @db.Timestamptz(3)`), `apps/api/src/panel/contacts/contacts.controller.ts`, `packages/contracts/src/api/contacts.ts`, `apps/web/src/lib/panel-api.ts`, `apps/web/src/components/psy/patients-table.tsx`
- Criar: migração `20261219110000_contact_erased`
- Teste: `apps/api/test/patient-export.int.test.ts`

**Interfaces:**
- Produz: `GET /contacts/:id/export` (ADMIN ou AGENT) → JSON `{ exportedAt, contact: {name, phone, email, paymentRule, createdAt}, appointments: [{id, scheduledAt, endsAt, status, modality, paid, notes, cancelReason, meetUrl}], series: [{id, weekday, startTime, modality, startsOn, sessionCount, endedAt}] }` com `Content-Disposition: attachment; filename="paciente-<id>.json"`; `patientExportSchema` nos contratos. Auditoria `contact.exported` com `{contactId}`.
- Consome: `ContactsService`, `IdPipe`, `notFound`. Contato com `erasedAt` preenchido responde 404 (já anonimizado, nada a exportar).

- [ ] **Passo 1: testes que falham:**
  - "devolve cadastro, sessões e atendimentos recorrentes do paciente, e só dele";
  - "paciente de outra empresa responde 404";
  - "AGENT também exporta";
  - "registra `contact.exported` sem dado pessoal na auditoria";
  - "resposta tem `Content-Disposition: attachment`";
  - "paciente já anonimizado responde 404".
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** a coluna e a migração, o endpoint e o contrato. Web: botão "Exportar dados" na linha do paciente (ao lado de "Editar") que baixa o arquivo (use `fetch` com credenciais e `Blob`, nome `paciente-<nome>.json` sanitizado). Ajuste a lista e a busca de pacientes (`ContactsService.list`) para ocultar `erasedAt != null`.
- [ ] **Passo 4: verifique.** Migrar, rebuild, testes novos e suíte completa; `pnpm --filter @rhrosa/web typecheck && pnpm lint && pnpm --filter @rhrosa/web build`. Esperado: sem erro.
- [ ] **Passo 5: commit** `Exportar os dados de um paciente`.

---

### Tarefa 8: Apagar (anonimizar) um paciente

**Arquivos:**
- Modificar: `apps/api/src/panel/contacts/contacts.controller.ts`, `apps/api/src/panel/panel.module.ts` (se precisar de `MeetService`, já exportado por `GoogleModule`), `packages/contracts/src/api/contacts.ts`, `apps/web/src/lib/panel-api.ts`, `apps/web/src/components/psy/patients-table.tsx`, `apps/api/src/panel/views.ts` (nome "Paciente removido" já vem do cadastro anonimizado)
- Teste: `apps/api/test/patient-erase.int.test.ts`

**Interfaces:**
- Produz: `POST /contacts/:id/erase` (só ADMIN; `403` para AGENT) com corpo `{ confirm: true }` → `{ erased: true, cancelledSessions: number }`; `eraseContactRequestSchema`, `eraseContactResultSchema` nos contratos.
- Consome: `MeetService.releaseMany(tenantId, ids)` (apaga eventos do Google), `AuditService.record`.

- [ ] **Passo 1: testes que falham** (use `FakeGoogleCalendar` para o Meet, como em `meet-appointments.int.test.ts`):
  - "depois de apagar, o cadastro vira `name='Paciente removido'`, `phone='removido:<id>'`, `email=null`, `paymentRule=null`, `erasedAt` preenchido";
  - "o valor das sessões realizadas, o status e o pagamento não mudam; `notes` das sessões viram nulas" (compare as somas e contagens do Financeiro e da Visão geral antes e depois);
  - "sessões futuras confirmadas ou pendentes viram canceladas com motivo `Paciente removido`, o horário volta a ficar livre e o evento do Google é apagado";
  - "atendimentos recorrentes do paciente ficam encerrados";
  - "conversas, mensagens e demais linhas ligadas às conversas do paciente são apagadas; `Appointment.conversationId` fica nulo" (descubra as tabelas com `grep conversationId packages/database/prisma/schema.prisma` e cubra todas);
  - "links de acesso do paciente (`PatientAccessToken`) com o e-mail antigo, naquela empresa, são apagados";
  - "AGENT recebe 403 e nada muda; corpo sem `confirm: true` recebe 400";
  - "paciente de outra empresa responde 404 e nada muda";
  - "apagar duas vezes responde 404 na segunda";
  - "a auditoria `contact.erased` leva só o id do paciente e as contagens";
  - "um novo pedido pelo link público com o mesmo telefone cria um cadastro novo".
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** a anonimização numa transação (cancele as sessões futuras, anonimize o contato, limpe `notes`, remova as linhas de conversa na ordem das chaves estrangeiras) e, **depois** do commit, apague os eventos do Google das sessões canceladas. Web: botão "Apagar" na linha do paciente que abre um `ConfirmDialog` explicando que é irreversível e exigindo digitar a palavra `APAGAR` antes de habilitar a confirmação; só aparece para ADMIN.
- [ ] **Passo 4: verifique.** Testes novos, suíte completa e verificações da web como na Tarefa 7. Esperado: sem erro.
- [ ] **Passo 5: commit** `Apagar (anonimizar) um paciente`.

---

### Tarefa 9: E-mail ao paciente ao remarcar e ao cancelar

**Arquivos:**
- Modificar: `apps/api/src/mail/templates.ts`, `apps/api/src/panel/appointments/appointments.service.ts`
- Teste: `apps/api/test/session-change-mail.int.test.ts`

**Interfaces:**
- Produz: `sessionRescheduledMail({to, whenText, modality, meetUrl}): MailMessage` (assunto "Sua sessão foi remarcada") e `sessionCancelledMail({to, whenText}): MailMessage` (assunto "Sua sessão foi cancelada"); nenhum dos dois inclui motivo.
- Consome: `formatWhen`, o `Mailer` (injetado no serviço), e o e-mail do cadastro do paciente (`contact.email`).

- [ ] **Passo 1: testes que falham:**
  - "remarcar uma sessão confirmada envia ao e-mail do paciente a nova data e hora, e o link do Meet se for online";
  - "cancelar uma sessão (PATCH `:id/cancel`) envia o aviso e o texto nunca contém o motivo";
  - "paciente sem e-mail: nada é enviado e a ação funciona";
  - "falha do `Mailer` não desfaz remarcar nem cancelar";
  - "encerrar um atendimento recorrente (`POST /appointment-series/:id/end`) não envia e-mail";
  - "cancelar uma sessão já cancelada não reenvia o aviso".
- [ ] **Passo 2: rode.** Esperado: FAIL.
- [ ] **Passo 3: implemente** os dois modelos e o envio depois de cada ação (fogo e esquecimento com `catch`), buscando e-mail e fuso da empresa como `approve` já faz. O envio de remarcar vem **depois** de `meet.onMoved`, para o link já estar atualizado.
- [ ] **Passo 4: rode** os testes novos e a suíte completa. Esperado: PASS.
- [ ] **Passo 5: commit** `E-mail ao paciente ao remarcar e cancelar`.

---

### Tarefa 10: Documentação e verificação final

**Arquivos:**
- Modificar: `README.md`, `.env.example`, `docs/superpowers/specs/2026-12-15-agenda-psicologos-design.md` (seção 8 e a "Situação")

- [ ] **Passo 1: documente.** Seção "Segurança e LGPD" no README: variáveis `TRUST_PROXY_HOPS` e `DOCS_ENABLED` (e os valores de produção: `1` e `false`), limites de login, recuperação de senha, o que o exportar e o apagar fazem, e o que **não** cobre (os não-objetivos do desenho). Marque na seção 8 do desenho principal o que ficou pronto e o que depende de revisão jurídica.
- [ ] **Passo 2: verificação final.** `pnpm typecheck && pnpm lint && pnpm test && pnpm --filter @rhrosa/web build`. Esperado: tudo verde. Rode `pnpm audit --prod` e registre o resultado.
- [ ] **Passo 3: commit** `Documentação de segurança e LGPD`.
