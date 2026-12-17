# RHROSA Automation

Agenda para psicólogos autônomos: cadastro de pacientes, agenda com atendimentos recorrentes, controle de
pagamento por sessão, agendamento público e área do paciente, mais um console de operação para a equipe.
A especificação original (que previa também o bot de WhatsApp para clínicas e salões, removido) está em
[docs/spec.md](docs/spec.md).

## Estrutura

| Pasta                | O que é                                                      |
| -------------------- | ------------------------------------------------------------ |
| `apps/api-java`      | API Java/Spring Boot (`/api/v1`, documentação em `/api/docs`) |
| `apps/web`           | Frontend Next.js: painel da psicóloga, agendamento público e console |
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
cp .env.example .env          # preencha JWT_SECRET e as senhas do seed
pnpm db:up                    # Postgres em localhost:54329
docker exec rhrosa-postgres psql -U rhrosa -d postgres -c "CREATE DATABASE rhrosa_java"   # uma vez
pnpm build:packages           # compila os contratos usados pelo frontend
SEED_ENABLED=true pnpm api    # sobe a API em :3001; as migrations Flyway e o seed rodam na subida
pnpm dev                      # em outro terminal: web em :3000
```

Depois da primeira vez, `pnpm api` basta (o seed só roda com `SEED_ENABLED=true` e é idempotente).

Para gerar segredos: `openssl rand -base64 48`.

Usuários do seed (senhas definidas no `.env`):

| E-mail                | Acesso                             |
| --------------------- | ---------------------------------- |
| `helena@demo.local`   | Painel da Helena Souza (psicóloga) |
| `operador@demo.local` | Console de operação da plataforma  |

Todos os dados do seed são fictícios. O seed não roda em produção.

## Telas

| Endereço                  | O que é                                                    |
| ------------------------- | ---------------------------------------------------------- |
| `/login`                  | Entrada do painel e do console                             |
| `/cadastro`               | Cadastro de psicóloga (14 dias de teste grátis)            |
| `/painel`                 | Painel: visão geral, agenda, pedidos, pacientes, financeiro |
| `/agenda/<slug>`          | Agendamento público do psicólogo e área do paciente        |
| `/platform`               | Console de operação da RHROSA (só operadores)              |
| `/convite/<token>`        | Aceite de convite ou redefinição de senha                  |

## Agenda para psicólogos

Uma conta por profissional, com cadastro de pacientes, agenda semanal com atendimentos recorrentes, controle de
pagamento por sessão e assinatura (R$ 19,90 no plano Básico; o Completo, com lembretes por WhatsApp, vem em outra entrega).

- **Entrar na demonstração:** `helena@demo.local` (senha em `SEED_ADMIN_PASSWORD`), empresa
  `helena-souza`. O botão "Restaurar demonstração" do painel recria pacientes, atendimentos recorrentes e cinco semanas de histórico
  (uma falta e dois pagamentos pendentes), sempre relativos ao dia atual.
- **Criar conta de verdade:** `/cadastro` abre a conta, a sessão e 14 dias de teste grátis.
  Depois do teste, a conta vira somente leitura até a assinatura (`/painel/assinatura`).
- **Variáveis do `.env`:**
  - `RESEND_API_KEY` e `MAIL_FROM`: e-mail de verificação. Sem a chave, o e-mail só aparece no log da API.
  - `ASAAS_API_KEY` e `ASAAS_BASE_URL`: cobrança. Sem a chave, o checkout responde que a cobrança não está configurada.
  - `ASAAS_WEBHOOK_TOKEN`: segredo do webhook `POST /api/v1/billing/webhook` (cabeçalho `asaas-access-token`).
- `MAIL_BCC`: cópia oculta, só do e-mail de boas-vindas. Vazio: sem cópia.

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

## Segurança e LGPD

**Em produção, configure:**

- `TRUST_PROXY_HOPS=1` (ou o número exato de proxies na frente da API). Com `0`, todos os limites por IP veem o
  IP do proxy e valem para todo mundo junto.
- `DOCS_ENABLED=false`. Vazio já desliga em produção, mas deixe explícito. A documentação (`/api/docs`) não deve
  ficar pública.
- A API **não sobe** com `JWT_SECRET` curto (menos de 32 caracteres) e lista todos os problemas de configuração de uma vez.

**O que já existe:**

- **Login:** no máximo 10 tentativas por IP e 5 falhas por e-mail+IP a cada 15 minutos; depois, 429 com
  `Retry-After`. Não há bloqueio permanente da conta (ninguém trava o acesso de outra pessoa). O limite fica no
  Postgres, então vale para todas as instâncias.
- **Sessões:** sair e redefinir a senha encerram todas as sessões anteriores do usuário (o token tem precisão de 1
  segundo, então um emitido no mesmo segundo do logout pode sobreviver).
- **Recuperação de senha:** "Esqueci minha senha" na tela de entrada. A resposta é sempre a mesma, exista a conta ou
  não; o link vale 1 hora e abre a tela de definir senha. 5 pedidos por IP e 3 por e-mail por hora; o excesso é
  descartado em silêncio.
- **Cabeçalhos:** a API responde com `nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, HSTS (produção) e
  `Cache-Control: no-store`; o site, com os equivalentes mais uma CSP que só limita embutir, base e formulários.
  **Não há `script-src`**: a CSP do site não protege contra script injetado.
- **Origem:** mutações (POST, PUT, PATCH, DELETE) com `Origin` diferente de `WEB_ORIGIN` são recusadas (403),
  exceto o webhook do Asaas, que se autentica por token.
- **Logs:** tokens de convite e de link de acesso são mascarados nas URLs; os logs de requisição guardam só id,
  método e URL.
- **Exportar os dados de um paciente:** botão "Exportar dados" na lista de pacientes (ADMIN e atendente). Baixa um
  JSON com cadastro, sessões e atendimentos recorrentes. É auditado (`contact.exported`).
- **Apagar um paciente:** botão "Apagar" (só ADMIN), com confirmação digitando APAGAR. **Anonimiza**: o cadastro vira
  "Paciente removido" (sem telefone nem e-mail), as anotações das sessões somem, os links de acesso são
  apagados, os atendimentos recorrentes são encerrados e as sessões futuras são canceladas. Valor, status e pagamento das sessões já feitas ficam, para o Financeiro continuar correto. Irreversível.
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
