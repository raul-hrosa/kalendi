# Reescrita do backend em Java (Spring Boot)

Data: 2026-12-16. Status: aguardando aprovação.

## Intenção

Trocar o backend atual (NestJS/TypeScript em `apps/api`, mais os pacotes `engine` e `database`) por um backend Java, **para estudo do autor**. O valor está em aprender o ecossistema Spring de verdade, então o código deve ser Java/Spring idiomático, e não uma tradução literal do Nest.

## Objetivos

- Backend Java com o **mesmo contrato HTTP** do atual: mesmas rotas, JSON, códigos de erro, cookie de sessão e regras. O front Next.js (`apps/web`) continua funcionando sem alterações.
- Paridade funcional com o que existe hoje: autenticação, convites e recuperação de senha, painel, agendamento público, plataforma multiempresa, cobrança (Asaas), Google Calendar/Meet, WhatsApp, e-mail (Resend), simulador, demo e motor de automação.
- Testes automatizados portados para cada fatia (JUnit 5 + Testcontainers).
- **Segurança e desempenho são prioridade**: ver as seções próprias abaixo. Cada fatia só fecha com seus testes de segurança passando e sem regressão de consultas por endpoint; no fim, a comparação de carga Node × Java.
- No fim, o NestJS e os pacotes TypeScript sem uso são removidos (troca total).

## Fora do escopo

- Mudanças no front, funcionalidades novas ou mudanças de regra de negócio.
- RLS no Postgres (hoje o isolamento é na aplicação; continua assim).
- Otimização de desempenho, deploy e CI novos (o CI atual é ajustado só se necessário).

## O que seria um fracasso mesmo funcionando

- Código Java que parece TypeScript transliterado (classes anêmicas por toda parte, `Map<String,Object>` no lugar de tipos).
- A API Java responder diferente da atual e quebrar o front.

## Restrições e fatos do projeto atual

- Banco: PostgreSQL, 25 modelos, migrations SQL em `packages/database/prisma/migrations`. Chaves compostas `(tenantId, id)` em várias tabelas.
- Isolamento por tenant: extensão do Prisma injeta `tenantId` em 17 modelos "de empresa"; Tenant, User, AuditLog, TenantMembership e Invite são globais.
- Sessão: JWT HS256 (issuer `rhrosa-api`, audience `panel`), 12 h, no cookie `httpOnly`/`SameSite=Lax` ou `Authorization: Bearer`. Há também sessão de suporte (60 min, claims `supportBy`/`supportReason`) e um token do simulador com outro segredo.
- Configuração por variáveis de ambiente (`.env.example`), validada na subida.
- Ambiente local: Java 25 LTS, Docker; sem Maven (usar Maven Wrapper).

## Abordagens consideradas

- **A. Spring Boot + JPA/Hibernate (escolhida).** Mais usada no mercado; mais "mágica" a aprender (lazy loading, N+1).
- B. Spring Boot + jOOQ/JdbcClient. Mais explícita, mas deixa o JPA de fora do estudo.
- C. Quarkus/Micronaut. Menor comunidade e mercado.

Migração: projeto novo em `apps/api-java`, em fatias, com o NestJS rodando até o fim.

## Design

**Stack (escolhas minhas):** Java 25 (o instalado, LTS), Spring Boot 3.5.x ou o 4.x estável da época, Maven com wrapper, Spring Web, Spring Security, Spring Data JPA, Bean Validation, Flyway, springdoc-openapi, Testcontainers, JUnit 5, MockMvc/RestAssured.

**Estrutura:** monólito modular, pacote por funcionalidade (`auth`, `panel.appointments`, `billing`, `platform`...), espelhando os módulos atuais. O motor de automação e a disponibilidade ficam em um pacote `engine` em Java puro, sem dependência de Spring, para serem testáveis isoladamente.

**Banco:** as migrations SQL atuais são copiadas para `db/migration` como `V1__...`, `V2__...` (Flyway), na mesma ordem. Entidades JPA mapeiam as tabelas existentes (nada de `ddl-auto`). O Java usa um banco próprio no desenvolvimento, para não conflitar com `_prisma_migrations`.

**Tenant:** tenant resolvido do JWT e guardado em contexto por requisição; as entidades "de empresa" são filtradas e preenchidas automaticamente (preferência: `@TenantId` do Hibernate; se as chaves compostas impedirem, `@Filter` + listener). Um teste de isolamento portado de `isolation.int.test.ts` prova que não há vazamento entre empresas.

**Autenticação:** Spring Security com filtro próprio que lê cookie ou Bearer, valida o JWT HS256 com os mesmos claims, senha com o mesmo hash já gravado no banco, rate limit de login/cadastro/recuperação equivalentes. Mantendo o formato, tokens emitidos pelo NestJS continuam válidos durante a transição.

**Contrato:** DTOs como `record` + Bean Validation, no lugar dos schemas Zod; erros num `@RestControllerAdvice` que reproduz o formato de `all-exceptions.filter.ts`. OpenAPI gerado pelo springdoc. Os `packages/contracts` continuam existindo para o front.

**Integrações:** Asaas, Google, WhatsApp e Resend via cliente HTTP do Spring (`RestClient`), atrás das mesmas interfaces (ports) que existem hoje, o que permite fakes nos testes. Segredos de canal com AES-256 como hoje (`CHANNEL_SECRETS_KEY`).

**Ordem das fatias** (cada uma termina com testes portados passando):
1. Base: projeto, Flyway, entidades, config, erros, health, logs, tenant.
2. Autenticação, convites, recuperação de senha, cadastro.
3. Painel: contatos/pacientes, serviços, agenda, séries, conversas, FAQ, dashboard, visão geral.
4. Agendamento público e área do paciente.
5. Integrações: Google/Meet, e-mail, cobrança.
6. Mensageria, WhatsApp, simulador e motor de automação (`engine` + runner).
7. Plataforma (multiempresa), demo e seed.
8. Remoção do NestJS e pacotes obsoletos; README e CI atualizados.

## Segurança (prioridade do autor)

Piso: tudo o que o backend atual já faz, com teste equivalente ao `security.int.test.ts`, `origin-check`, `login-throttle` etc. Acima do piso:

- **Senhas:** Argon2id (Spring Security `Argon2PasswordEncoder`), lendo os hashes já gravados (formato PHC do `@node-rs/argon2`); verificação em tempo constante e rehash quando os parâmetros mudarem.
- **Tokens:** JWT HS256 com chave mínima de 32 bytes validada na subida, `exp`/`iss`/`aud` obrigatórios, tolerância de relógio curta. A invalidação de sessão existente (`session-invalidation`) é mantida.
- **Cabeçalhos e CSRF:** mesmos cabeçalhos (CSP `default-src 'none'`, `no-store`, HSTS em produção, `nosniff`, `X-Frame-Options`), mesma checagem de `Origin` em mutações, `SameSite=Lax` + `Secure` + `httpOnly`; CORS restrito a `WEB_ORIGIN`.
- **Limites de taxa:** login, cadastro, recuperação de senha e simulador mantidos, mas **em Postgres/cache compartilhado em vez de memória**, para funcionar com mais de uma instância (melhoria sobre o atual).
- **Isolamento entre empresas:** filtro automático + teste de isolamento por entidade; consultas nativas e JPQL proibidas de omitir o tenant (teste de arquitetura com ArchUnit).
- **Entrada:** Bean Validation em todo DTO, tamanho máximo de corpo, sem SQL concatenado (só parâmetros), sem desserialização de tipos arbitrários.
- **Segredos e logs:** `CHANNEL_SECRETS_KEY` com AES-256-GCM, segredos nunca em log (mesmas máscaras de token na URL e de cabeçalhos); dados de paciente tratados como sensíveis (LGPD): exportação e exclusão de paciente portadas e testadas.
- **Webhooks:** assinatura HMAC (WhatsApp `X-Hub-Signature-256`, Asaas) comparada em tempo constante, com corpo cru; idempotência por id externo.
- **Dependências:** OWASP Dependency-Check (ou `mvn versions`/Dependabot) no CI; SpotBugs/Error Prone como verificação de build.

## Desempenho (prioridade do autor)

- **Banco:** índices revisados contra as consultas reais (hoje há 18 índices declarados); proibição de N+1 (`@EntityGraph`/`JOIN FETCH` nas listagens, e teste que conta consultas por endpoint com Hibernate Statistics); projeções/DTOs direto na consulta nas telas de listagem e dashboard, em vez de carregar entidades inteiras; paginação por chave (keyset) nas listas grandes, como conversas e mensagens; `open-in-view` desligado.
- **Pool e threads:** HikariCP dimensionado e com métricas; **threads virtuais** (Java 21+, já disponíveis no 25) para I/O bloqueante nas integrações externas, com timeouts e *circuit breaker* (Resilience4j) em Asaas, Google, WhatsApp e Resend, para uma integração lenta não derrubar a API.
- **Cache:** só onde a leitura é frequente e a invalidação é simples (configuração do tenant, plano/módulos, serviços), com Caffeine e TTL curto; nada de dados de paciente em cache compartilhado.
- **Trabalho em segundo plano:** envio de e-mail, mensagens e runner fora da requisição, com fila no Postgres (`SELECT ... FOR UPDATE SKIP LOCKED`) em vez de memória, para sobreviver a reinício.
- **Medição:** Micrometer + Actuator (`/health`, métricas); testes de carga com k6 ou Gatling nos fluxos críticos (login, agenda do dia, agendamento público, webhook do WhatsApp), comparando **Node atual × Java** com os mesmos dados de demo. Metas só são fixadas depois da primeira medição do NestJS atual (linha de base), e não antes.
- **Subida e memória:** perfil de produção com Spring AOT/CDS ou, se valer a pena depois, GraalVM native image; fora do escopo inicial.

## Deixado para quem implementar

Versão exata do Spring Boot, escolha entre `@TenantId` e `@Filter`, forma de reutilizar o hash de senha atual (Argon2/bcrypt, conferir em `auth.service.ts`), agendador (`@Scheduled`) para expiração de pendências e runner, e estratégia de dados de seed no Java.
