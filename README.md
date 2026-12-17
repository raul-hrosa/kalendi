# RHROSA Automation

Plataforma de atendimento automatizado para pequenos negócios, com simulador de WhatsApp,
painel da empresa e console de operação. A especificação completa está em
[docs/spec.md](docs/spec.md).

## Estrutura

| Pasta                | O que é                                                      |
| -------------------- | ------------------------------------------------------------ |
| `apps/api-java`      | API Java/Spring Boot (`/api/v1`, documentação em `/api/docs`) |
| `apps/web`           | Frontend Next.js: simulador, painel e console                |
| `packages/contracts` | Schemas Zod e tipos compartilhados entre API e frontend      |
| `packages/config`    | Configurações TypeScript compartilhadas                      |

## Requisitos

- Java 25 (a API usa o Maven Wrapper, `./mvnw`)
- Node 24 (`.nvmrc`)
- pnpm, ativado pelo Corepack: `corepack enable pnpm`
- Docker com Compose, para o Postgres

## Primeiros passos

```bash
pnpm install
cp .env.example .env          # preencha JWT_SECRET, SIMULATOR_JWT_SECRET e as senhas do seed
pnpm db:up                    # Postgres em localhost:54329
docker exec rhrosa-postgres psql -U rhrosa -d postgres -c "CREATE DATABASE rhrosa_java"   # uma vez
pnpm build:packages           # compila os contratos usados pelo frontend
SEED_ENABLED=true pnpm api    # sobe a API em :3001; as migrations Flyway e o seed rodam na subida
pnpm dev                      # em outro terminal: web em :3000
```

Depois da primeira vez, `pnpm api` basta (o seed só roda com `SEED_ENABLED=true` e é idempotente).

Para gerar segredos: `openssl rand -base64 48`.

Usuários do seed (senhas definidas no `.env`):

| E-mail                | Acesso                            |
| --------------------- | --------------------------------- |
| `admin@demo.local`    | Painel da Clínica Saúde           |
| `admin@bella.local`   | Painel do Studio Bella            |
| `helena@demo.local`   | Painel da Helena Souza (psicóloga) |
| `operador@demo.local` | Console de operação da plataforma |

Todos os dados do seed são fictícios. O seed não roda em produção.

## Telas

| Endereço                      | O que é                                                     |
| ----------------------------- | ----------------------------------------------------------- |
| `/simulator/clinica-saude`    | Simulador de WhatsApp: converse com o bot como um cliente   |
| `/login`                      | Entrada do painel e do console                              |
| `/painel`                     | Painel da empresa: dashboard, conversas, agendamentos etc.  |
| `/apresentacao/clinica-saude` | Modo apresentação: simulador e conversas lado a lado        |
| `/platform`                   | Console de operação da RHROSA (só operadores)               |
| `/convite/<token>`            | Aceite de convite ou redefinição de senha (link do console) |

Roteiro de demonstração: abra o modo apresentação, agende pelo simulador, peça um
atendente, responda pelo painel e devolva a conversa ao bot.

## Agenda para psicólogos

O mesmo repositório atende psicólogos autônomos: uma conta por profissional, com
cadastro de pacientes, agenda semanal com atendimentos recorrentes, controle de pagamento por sessão e
assinatura (R$ 19,90 no plano Básico; o Completo, com WhatsApp, vem em outra entrega).

- **Entrar na demonstração:** `helena@demo.local` (senha em `SEED_ADMIN_PASSWORD`), empresa
  `helena-souza`. O botão "Restaurar demonstração" (painel e console) recria pacientes, atendimentos recorrentes e cinco semanas de histórico
  (uma falta e dois pagamentos pendentes), sempre relativos ao dia atual.
- **Criar conta de verdade:** `/cadastro` abre a conta, a sessão e 14 dias de teste grátis.
  Depois do teste, a conta vira somente leitura até a assinatura (`/painel/assinatura`).
- **Variáveis do `.env`:**
  - `RESEND_API_KEY` e `MAIL_FROM`: e-mail de verificação. Sem a chave, o e-mail só aparece no log da API.
  - `ASAAS_API_KEY` e `ASAAS_BASE_URL`: cobrança. Sem a chave, o checkout responde que a cobrança não está configurada.
  - `ASAAS_WEBHOOK_TOKEN`: segredo do webhook `POST /api/v1/billing/webhook` (cabeçalho `asaas-access-token`).
- O simulador de WhatsApp e o console de operação continuam existindo, mas não fazem
  parte deste produto.

### Link público e área do paciente

- **Endereço:** `/agenda/<slug-do-psicólogo>`. O link nasce **desligado**; o psicólogo liga em
  Configurações, "Link público de agendamento". Com a assinatura vencida, o link responde "agenda indisponível".
- **Pedido:** o paciente escolhe um horário livre e informa nome, telefone e e-mail. Não há campo de motivo
  e a página nunca mostra dados de outros pacientes. O pedido fica **pendente** e o horário fica reservado.
- **Aprovação:** em `/painel/pedidos` (e na Visão geral e na Agenda) o psicólogo aprova ou recusa. Em sessão
  online ele pode colar o link do Meet, que vai no e-mail. Pedido sem resposta **expira em 48 horas** e o horário volta a ficar livre.
- **E-mails ao paciente:** pedido recebido, aprovado e recusado, enviados ao e-mail do cadastro. O psicólogo
  recebe um aviso de novo pedido. Sem `RESEND_API_KEY`, os e-mails só aparecem no log da API.
- **Área do paciente:** o paciente informa o e-mail na página do psicólogo e recebe um link de acesso (vale 15
  minutos, uso único). A sessão aberta dura 30 dias e mostra só as próximas sessões, sem remarcar nem cancelar.
- **Demonstração:** a Helena já tem o link ligado e dois pedidos pendentes (`aline@exemplo.com` e
  `diego@exemplo.com`); `marina@exemplo.com` serve para testar a área do paciente.

### Google Meet

Com a conta Google conectada (Configurações, card "Google Meet"), cada sessão **online e confirmada** ganha
um evento na agenda do psicólogo com link do Meet. Título "Sessão", sem convidados e sem dado de paciente.

- **Quando:** ao aprovar um pedido, criar uma sessão, voltar uma sessão para confirmada ou mudar para online.
  Remarcar acompanha o evento; "não acontecerá", cancelar ou mudar para presencial apagam o evento.
- **Link colado à mão sempre vence:** o evento é apagado e fica o link do psicólogo.
- **Atendimento recorrente:** os eventos são criados em segundo plano, 3 por vez. O que faltar é completado ao abrir
  a agenda (até 10 por vez) e ao conectar a conta. O botão "Gerar link do Meet" na sessão cobre qualquer falha.
- **Falhas nunca desfazem a ação do psicólogo.** Se o Google recusar o acesso (revogado), o card pede "Reconectar" e o
  campo manual continua valendo.

Variáveis (vazias: a função fica desligada e o card mostra "indisponível nesta instalação"):

- `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` e `GOOGLE_REDIRECT_URI` (`<API>/api/v1/integrations/google/callback`).
- `CHANNEL_SECRETS_KEY` também é necessária: o acesso ao Google fica guardado cifrado com ela.

Como obter as credenciais (a conta Google do dono do produto, uma vez):

1. No [Google Cloud Console](https://console.cloud.google.com/), crie um projeto.
2. Em "APIs e serviços > Biblioteca", ative a **Google Calendar API**.
3. Em "Tela de consentimento OAuth", escolha "Externo", preencha nome, e-mail de suporte e domínio, e adicione os
   escopos `.../auth/calendar.events`, `openid` e `email`.
4. Em "Credenciais", crie um **ID do cliente OAuth** do tipo "Aplicativo da Web" e cadastre o URI de
   redirecionamento acima, igual ao `GOOGLE_REDIRECT_URI`.
5. Copie o ID e o segredo para o `.env`.

**Aviso de "app não verificado":** o escopo de eventos do Google Agenda é sensível. Até o Google verificar o app, a
tela de consentimento mostra o aviso e vale só para até **100 contas de teste** (adicionadas na própria tela de
consentimento). Isso não bloqueia o lançamento, porque o campo manual do link continua funcionando; peça a
verificação cedo, porque o prazo é do Google.

## Segurança e LGPD

**Em produção, configure:**

- `TRUST_PROXY_HOPS=1` (ou o número exato de proxies na frente da API). Com `0`, todos os limites por IP veem o
  IP do proxy e valem para todo mundo junto.
- `DOCS_ENABLED=false`. Vazio já desliga em produção, mas deixe explícito. A documentação (`/api/docs`) não deve
  ficar pública.
- A API **não sobe** em produção com `JWT_SECRET` igual ao `SIMULATOR_JWT_SECRET`, nem com Google configurado
  sem `CHANNEL_SECRETS_KEY`.

**O que já existe:**

- **Login:** no máximo 10 tentativas por IP e 5 falhas por e-mail+IP a cada 15 minutos; depois, 429 com
  `Retry-After`. Não há bloqueio permanente da conta (ninguém trava o acesso de outra pessoa). O limite fica em
  memória: vale para uma instância só, como o droplet atual.
- **Sessões:** sair e redefinir a senha encerram todas as sessões anteriores do usuário (o token tem precisão de 1
  segundo, então um emitido no mesmo segundo do logout pode sobreviver).
- **Recuperação de senha:** "Esqueci minha senha" na tela de entrada. A resposta é sempre a mesma, exista a conta ou
  não; o link vale 1 hora e abre a tela de definir senha. 5 pedidos por IP e 3 por e-mail por hora; o excesso é
  descartado em silêncio.
- **Cabeçalhos:** a API responde com `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, HSTS (produção) e
  `Cache-Control: no-store`; o site, com os equivalentes mais uma CSP que só limita embutir, base e formulários.
  **Não há `script-src`**: a CSP do site não protege contra script injetado.
- **Origem:** mutações (POST, PUT, PATCH, DELETE) com `Origin` diferente de `WEB_ORIGIN` são recusadas (403),
  exceto os webhooks da Meta e do Asaas, que se autenticam por assinatura e token.
- **Logs:** tokens de convite e de link de acesso são mascarados nas URLs; os logs de requisição guardam só id,
  método e URL.
- **Exportar os dados de um paciente:** botão "Exportar dados" na lista de pacientes (ADMIN e atendente). Baixa um
  JSON com cadastro, sessões e atendimentos recorrentes. É auditado (`contact.exported`).
- **Apagar um paciente:** botão "Apagar" (só ADMIN), com confirmação digitando APAGAR. **Anonimiza**: o cadastro vira
  "Paciente removido" (sem telefone nem e-mail), as anotações das sessões somem, as conversas e links de acesso são
  apagados, os atendimentos recorrentes são encerrados e as sessões futuras são canceladas (o evento do Google
  também). Valor, status e pagamento das sessões já feitas ficam, para o Financeiro continuar correto. Irreversível.
  É auditado (`contact.erased`), sem dado pessoal na auditoria.
- **Aviso ao paciente:** remarcar ou cancelar uma sessão manda e-mail ao paciente (sem o motivo). Encerrar um
  atendimento recorrente inteiro e apagar um paciente não mandam.

**O que isto não cobre:** encerrar a conta do próprio psicólogo, autenticação em dois fatores, CSP com `script-src`
por nonce, e o texto do contrato e da política de privacidade (revisão jurídica, antes do primeiro cliente pago). O
psicólogo é o controlador dos dados de seus pacientes e a RHROSA é operadora; o pedido de um paciente passa pelo
psicólogo.

## Comandos

| Comando                      | O que faz                                                              |
| ---------------------------- | ---------------------------------------------------------------------- |
| `pnpm dev`                   | Sobe o frontend em modo de observação (a API sobe com `pnpm api`)      |
| `pnpm api`                   | Sobe a API Java (lê o `.env` da raiz)                                  |
| `pnpm api:test`              | Testes da API (Testcontainers sobe um Postgres próprio; precisa de Docker) |
| `pnpm test`                  | Testes dos pacotes TypeScript (contratos)                              |
| `pnpm typecheck`             | Checagem de tipos                                                      |
| `pnpm lint`                  | ESLint                                                                 |
| `pnpm format`                | Prettier                                                               |
| `pnpm db:down`               | Para o Postgres (os dados ficam no volume)                             |

Operador da plataforma: suba a API com `PLATFORM_ADMIN_EMAIL`, `PLATFORM_ADMIN_NAME` e
`PLATFORM_ADMIN_PASSWORD` (mínimo 12 caracteres) no ambiente; a conta é criada ou promovida na subida.

## Multi-tenant

Todo dado de empresa tem `tenant_id`. Na API, os módulos de empresa usam o client
`@TenantId` do Hibernate, que aplica o tenant do contexto em toda consulta e falha se não houver
tenant. O banco reforça isso com chaves estrangeiras compostas `(id, tenant_id)`.
Detalhes na seção 3.0 da spec.

## WhatsApp em desenvolvimento

O canal WhatsApp (spec 4.5) usa a WhatsApp Cloud API com o número de teste gratuito do app
de desenvolvedor da Meta. Ele só envia para os números cadastrados como destinatários no
app (até 5).

1. **Variáveis no `.env`** (veja `.env.example`): `WHATSAPP_ACCESS_TOKEN` (token do usuário
   do sistema), `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_BUSINESS_ACCOUNT_ID`,
   `WHATSAPP_APP_SECRET` (Configurações do app > Básico > Chave secreta do app),
   `WHATSAPP_VERIFY_TOKEN` (texto livre que você escolhe) e `CHANNEL_SECRETS_KEY`
   (`openssl rand -base64 32`).
2. **Ligue o número à empresa** (padrão `clinica-saude`):

   ```bash
   SEED_WHATSAPP_LINK=clinica-saude pnpm api
   ```

   Na subida, cria ou atualiza o `ChannelAccount` WHATSAPP_CLOUD com o `WHATSAPP_PHONE_NUMBER_ID` do `.env`.
   Com `CHANNEL_SECRETS_KEY`, o token vai criptografado (AES-256-GCM) para o `config`.
   Sem a chave, o envio usa `WHATSAPP_ACCESS_TOKEN` do ambiente; esse atalho não vale em
   produção, onde cada empresa conecta o próprio número pelo Embedded Signup.

3. **Exponha a API com um túnel HTTPS** (a Meta exige HTTPS). Com o
   [cloudflared](https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/)
   instalado:

   ```bash
   pnpm api
   cloudflared tunnel --url http://localhost:3001
   ```

   O comando mostra uma URL `https://<nome>.trycloudflare.com`, que muda a cada execução.

4. **Configure o webhook na Meta** (painel do app > WhatsApp > Configuração):
   - URL de callback: `https://<nome>.trycloudflare.com/api/v1/channels/whatsapp/webhook`
   - Token de verificação: o mesmo valor de `WHATSAPP_VERIFY_TOKEN`
   - Em "Campos do webhook", assine o campo `messages` (traz mensagens e status de entrega).

5. **Teste:** mande "oi" do seu celular para o número de teste. O bot responde com o menu
   em botões ou lista. As mensagens aparecem no banco como as do simulador.

Como funciona:

- O webhook valida `X-Hub-Signature-256` com `WHATSAPP_APP_SECRET`. Assinatura errada
  recebe 403; confira o segredo se nada chegar.
- A resposta 200 sai antes do processamento; erros vão para o log da API.
- Status `delivered` atualizam a mensagem e somam no `UsageCounter` do mês (fórmula em
  `apps/api-java/.../usage/UsageMeter.java`).
- O atendente não consegue responder depois de 24h sem mensagem do contato (`WINDOW_CLOSED`).
- Os testes nunca acessam a rede: usam um servidor simulado da Graph API e credenciais de teste
  definidas em `PostgresIT`.
