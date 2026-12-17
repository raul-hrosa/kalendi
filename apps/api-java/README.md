# API Java (Spring Boot)

Reescrita do backend NestJS (`apps/api`) em Java, para estudo. Mesmo contrato HTTP (`/api/v1`), de modo que o
frontend continua funcionando sem mudanças. Desenho: `docs/superpowers/specs/2026-12-16-backend-java-design.md`.

## Status

Fatia 1 (base) concluída: configuração, banco (Flyway), formato de erro, filtros de segurança, health, isolamento
por tenant e documentação OpenAPI. Próximas fatias: 2 autenticação, 3 painel, 4 agendamento público,
5 integrações, 6 mensageria/automação, 7 plataforma, 8 remoção do NestJS.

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
`JWT_SECRET` e `SIMULATOR_JWT_SECRET` (mínimo 32 caracteres) são obrigatórias; sem elas a aplicação não sobe e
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
- **Sessão:** sem cookie de sessão do Servlet. A autenticação por JWT (cookie `httpOnly` ou Bearer) entra na fatia 2.
- **CSRF:** o CSRF do Spring está desligado; a defesa é `SameSite=Lax` + `OriginCheckFilter` + CORS restrito a `WEB_ORIGIN`.
- **Corpo:** máximo de 100 KB (413); sem `Content-Length`, o filtro lê no máximo 100 KB + 1 byte.
- **Actuator:** nenhum endpoint exposto; métricas entram numa fatia de desempenho, em porta de gestão separada.

## Autenticação (fatia 2)

- Login, logout, `/auth/me`, `/auth/switch-tenant` e `/auth/support-session/end`, com o mesmo JWT (HS256) e o mesmo cookie `rhrosa_session` do NestJS: tokens e hashes Argon2 já emitidos continuam válidos.
- `AuthenticationFilter` revalida usuário, vínculo e status da empresa a cada requisição e define o tenant do Hibernate. O modo de cada rota (público, sessão, plataforma, empresa) fica em `RouteModes`; o que não está listado exige token e empresa ativa.
- Rate limit de login no Postgres (`rate_limits`, migration V16): vale para todas as instâncias.
