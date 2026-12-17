# API Java (Spring Boot)

Backend da plataforma, escrito em Java/Spring Boot como reescrita do antigo NestJS (removido; o histórico do git o
guarda), para estudo. Mantém o contrato HTTP (`/api/v1`), então o frontend não mudou. Desenho:
`docs/superpowers/specs/2026-12-16-backend-java-design.md`.

## Status

Somente psicólogo autônomo: autenticação e sessão, painel (agenda, pacientes, séries, serviços, configurações,
financeiro), agendamento público e área do paciente, cobrança Asaas, cadastro/convites/recuperação de senha, console
da plataforma, demonstração e seed.

Removido de propósito (ficou no histórico do git): o bot de WhatsApp para clínicas e salões (motor de automação,
conversas, simulador, FAQ, módulos, canais e medição de uso). As tabelas e colunas dessas funções ficaram no banco,
sem uso, porque o Flyway não apaga histórico.

Fora do escopo ou adiado, de propósito:

- **Google Agenda/Meet:** removido por enquanto. O psicólogo cola o link da sessão online à mão (`meetUrl`). As tabelas
  `google_connections` e a coluna `appointments.google_event_id` (migration V13) ficaram no banco, sem uso; o Flyway não
  apaga histórico, então um dia saem por uma migration nova.
- **Fila de trabalho no Postgres:** e-mails e avisos saem em thread virtual, sem fila durável. Guardar o corpo dos
  e-mails numa tabela colocaria links de redefinição de senha e de acesso em texto no banco, o que enfraquece
  tokens de uso único. Se a durabilidade passar a importar, a fila deve guardar só o tipo do aviso e o id do
  registro, e remontar o e-mail ao enviar.
- **Medição de desempenho (k6) contra o NestJS:** não foi feita antes da remoção do NestJS, então não há linha de
  base para comparar. O desempenho está coberto por testes de contagem de consultas (sem N+1) nas listas principais.
- **Métricas (Micrometer) e porta de gestão separada.**

## Requisitos

- Java 25 (LTS) e Docker. O Maven vem pelo wrapper (`./mvnw`).

## Subir em desenvolvimento

```bash
docker compose up -d --wait postgres                       # Postgres em localhost:54329
docker exec rhrosa-postgres psql -U rhrosa -d postgres -c "CREATE DATABASE rhrosa_java"   # uma vez
cd apps/api-java
./mvnw spring-boot:run                                     # lê o .env da raiz
```

A API usa a porta **3001** (`API_PORT`, a mesma que o frontend espera) e o banco **rhrosa_java**
(`JAVA_DATABASE_URL`, formato `postgresql://usuario:senha@host:porta/banco`). As migrations Flyway
(`src/main/resources/db/migration`, cópia das migrations do Prisma) rodam na subida.
`JWT_SECRET` (mínimo 32 caracteres) é obrigatória; sem elas a aplicação não sobe e
lista todos os problemas de configuração.

Documentação OpenAPI: <http://localhost:3001/api/docs> (desligada em produção, a menos que `DOCS_ENABLED=true`).
`NODE_ENV=production` ativa o perfil Spring `production` (logs em JSON, HSTS, documentação desligada).

## Testes

```bash
./mvnw test        # unidade + integração (Testcontainers sobe um Postgres 16; precisa de Docker)
```

Os testes de integração estendem `PostgresIT`. O container é um bean `@ServiceConnection` preso ao contexto do
Spring: não use `@Container static` por classe, porque o contexto é reaproveitado entre classes.

## Decisões

- **Isolamento por tenant:** `@TenantId` do Hibernate em toda entidade "de empresa" (ex.: `Contact`). O tenant vem
  de `TenantContext` (ThreadLocal; use `TenantContext.runAs(...)` em webhooks e tarefas). Sem tenant, o Hibernate
  usa um UUID zerado: leituras vêm vazias e escritas falham na FK. Consultas nativas são proibidas
  (`ArchitectureTest`), e só o pacote `common` pode usar `EntityManager`.
- **Sessão:** sem cookie de sessão do Servlet. A autenticação é por JWT (cookie `httpOnly` ou Bearer).
- **CSRF:** o CSRF do Spring está desligado; a defesa é `SameSite=Lax` + `OriginCheckFilter` + CORS restrito a `WEB_ORIGIN`.
- **Corpo:** máximo de 100 KB (413); sem `Content-Length`, o filtro lê no máximo 100 KB + 1 byte.
- **Actuator:** nenhum endpoint exposto; métricas entram numa fatia de desempenho, em porta de gestão separada.

## Autenticação (fatia 2)

- Login, logout, `/auth/me`, `/auth/switch-tenant` e `/auth/support-session/end`, com o mesmo JWT (HS256) e o mesmo cookie `rhrosa_session` do NestJS: tokens e hashes Argon2 já emitidos continuam válidos.
- `AuthenticationFilter` revalida usuário, vínculo e status da empresa a cada requisição e define o tenant do Hibernate. O modo de cada rota (público, sessão, plataforma, empresa) fica em `RouteModes`; o que não está listado exige token e empresa ativa.
- Rate limit de login no Postgres (`rate_limits`, migration V16): vale para todas as instâncias.
