# Backend Java, Fatia 1 (Base) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Subir `apps/api-java` com Spring Boot: configuração validada, banco via Flyway, formato de erro, filtros de segurança, health, contexto de tenant com isolamento provado por teste. É a base das fatias 2 a 8.

**Architecture:** Monólito modular, pacote por funcionalidade sob `com.rhrosa.automation`. Tudo o que for comum fica em `common`. O isolamento por tenant usa `@TenantId` do Hibernate (fallback `@Filter` se o spike da Task 7 falhar). O NestJS continua intacto e rodando; o Java usa porta e banco próprios.

**Tech Stack:** Java 25, Spring Boot (última versão estável do start.spring.io), Maven Wrapper, Spring Web/Security/Data JPA/Validation, PostgreSQL 16, Flyway, springdoc-openapi (versão compatível com a do Boot), JUnit 5, Testcontainers, ArchUnit.

**Spec:** `docs/superpowers/specs/2026-12-16-backend-java-design.md`

## Global Constraints

- Mesmo contrato HTTP do NestJS: prefixo `/api/v1`, erros em `{ "error": { "code", "message", "details?" } }`, códigos de `packages/contracts/src/errors.ts`.
- Java 25 (instalado), Maven com wrapper (`./mvnw`), sem Maven global.
- Porta do Java: `JAVA_API_PORT`, padrão **3002** (o NestJS usa 3001). Banco de desenvolvimento: `JAVA_DATABASE_URL`, padrão `postgresql://rhrosa:rhrosa_dev@localhost:54329/rhrosa_java`. Testes usam Testcontainers (`postgres:16-alpine`), nunca o banco de dev.
- Variáveis de ambiente com os **mesmos nomes** do `.env.example` (`DATABASE_URL` não é usada pelo Java; ver acima). `NODE_ENV=production` ativa o perfil Spring `production`.
- `spring.jpa.hibernate.ddl-auto=validate`; `spring.jpa.open-in-view=false`. Schema só muda por Flyway.
- Cabeçalhos de resposta (exceto `/api/docs`): `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`, `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'`; `Strict-Transport-Security: max-age=31536000; includeSubDomains` só em produção.
- Mutações (POST/PUT/PATCH/DELETE) com `Origin` diferente de `WEB_ORIGIN` (sem barras finais) recebem 403 `FORBIDDEN`, exceto `/api/v1/channels/whatsapp/webhook` e `/api/v1/billing/webhook`. Sem `Origin` passa.
- `JWT_SECRET` e `SIMULATOR_JWT_SECRET` com no mínimo 32 caracteres; em produção, devem ser diferentes entre si.
- Corpo de requisição limitado a 100 KB (igual ao Express): excesso devolve 413.
- Erros 5xx devolvem só `{"code":"INTERNAL","message":"Erro interno"}`; a causa vai para o log.
- Commits só depois de o autor autorizar no início da execução. Mensagem termina com `Co-Authored-By: Claude Sonnet 5.5 <noreply@anthropic.com>`.

## Review Focus

Entradas que a spec implica e nenhuma tarefa de negócio cobre; cada uma tem teste na tarefa dona:

1. JSON malformado ou corpo vazio em rota que exige corpo: 400 `VALIDATION_FAILED`, nunca 500 (Task 4).
2. Senha da `DATABASE_URL` com caracteres especiais codificados (`%40`, `%2F`, `:`): o parser decodifica (Task 2).
3. Contexto de tenant da requisição anterior não vaza para a próxima na mesma thread (Task 7).
4. `Origin: null` (iframe sandbox) e `Origin` com barra final ou caixa diferente (Task 5).
5. Corpo acima de 100 KB, inclusive sem `Content-Length` (chunked): 413 sem ler tudo (Task 5).

---

## File Structure

```
apps/api-java/
  pom.xml, mvnw, mvnw.cmd, .mvn/            wrapper e dependências
  src/main/java/com/rhrosa/automation/
    AutomationApplication.java
    config/AppProperties.java               record @ConfigurationProperties("app") + validação
    config/DatabaseUrlParser.java           postgresql://... -> JDBC
    config/DataSourceConfig.java            monta o DataSource a partir do parser
    common/error/{ErrorCode,AppException,ApiError,GlobalExceptionHandler}.java
    common/web/{RequestIdFilter,SecurityHeadersFilter,OriginCheckFilter,BodySizeLimitFilter}.java
    common/web/SecurityConfig.java          cadeia Spring Security + CORS
    common/tenant/{TenantContext,TenantContextFilter,TenantIdentifierResolver,HibernateTenantConfig}.java
    health/HealthController.java
    tenant/Tenant.java, tenant/TenantRepository.java          (global)
    contacts/Contact.java, contacts/ContactRepository.java     (de empresa; só o necessário p/ provar isolamento)
  src/main/resources/application.yml, application-production.yml, db/migration/V1..V15
  src/test/java/com/rhrosa/automation/...   um teste por tarefa + support/PostgresIT.java
```

---

### Task 1: Esqueleto do projeto

**Files:**
- Create: `apps/api-java/` (gerado), `src/test/java/com/rhrosa/automation/support/PostgresIT.java`, `src/test/java/com/rhrosa/automation/ContextLoadsIT.java`
- Modify: `.gitignore` (acrescentar `apps/api-java/target/`)

**Interfaces:**
- Produces: `abstract class PostgresIT` (anotada `@SpringBootTest` + `@Testcontainers`, com `@ServiceConnection PostgreSQLContainer<?>` estático `postgres:16-alpine`); todas as tarefas seguintes estendem esta classe. Classe principal `com.rhrosa.automation.AutomationApplication`.

- [ ] **Step 1:** Gerar o projeto: `curl https://start.spring.io/starter.zip -d type=maven-project -d language=java -d javaVersion=25 -d groupId=com.rhrosa -d artifactId=automation -d name=automation -d packageName=com.rhrosa.automation -d dependencies=web,security,data-jpa,validation,postgresql,flyway,actuator,testcontainers -o <scratchpad>/api-java.zip`, extrair para `apps/api-java/` (se o Java 25 não for oferecido, use o maior LTS aceito e anote no README). Acrescentar ao `pom.xml`: `org.flywaydb:flyway-database-postgresql`, `springdoc-openapi-starter-webmvc-ui` (versão compatível com o Boot), `com.tngtech.archunit:archunit-junit5` (test).
- [ ] **Step 2:** Escrever `ContextLoadsIT extends PostgresIT` com `@Test void contextLoads() {}`. Rodar `./mvnw -q test -Dtest=ContextLoadsIT` em `apps/api-java`. Esperado: FAIL (Flyway sem migrations não quebra, mas `PostgresIT` ainda não existe).
- [ ] **Step 3:** Criar `PostgresIT` e `application.yml` (porta `${JAVA_API_PORT:3002}`, `spring.config.import: optional:file:../../.env[.properties]`, `spring.profiles.active: ${NODE_ENV:development}`, `open-in-view: false`, `ddl-auto: validate`, `server.shutdown: graceful`, `server.forward-headers-strategy: none`, `server.error.include-message: never`). Em `application-production.yml`, deixar vazio por ora (preenchido nas Tasks 5 e 8).
- [ ] **Step 4:** Rodar o teste; Esperado: PASS (contexto sobe com Postgres do Testcontainers). Docker precisa estar ativo.
- [ ] **Step 5:** Commit `feat(api-java): esqueleto Spring Boot com Testcontainers`.

---

### Task 2: Configuração validada e DataSource

**Files:**
- Create: `config/AppProperties.java`, `config/DatabaseUrlParser.java`, `config/DataSourceConfig.java`
- Test: `config/DatabaseUrlParserTest.java`, `config/AppPropertiesTest.java`

**Interfaces:**
- Produces: `record DatabaseUrlParser.Parsed(String jdbcUrl, String username, String password)`; `static Parsed DatabaseUrlParser.parse(String url)`.
- Produces: `@ConfigurationProperties("app") @Validated record AppProperties(String nodeEnv, URI webOrigin, int trustProxyHops, String jwtSecret, String simulatorJwtSecret, Boolean docsEnabled, String databaseUrl)` com `boolean production()` e `boolean docsOn()` (= `docsEnabled` se definido, senão `!production()`). Variáveis mapeadas em `application.yml`: `app.node-env=${NODE_ENV:development}`, `app.web-origin=${WEB_ORIGIN:http://localhost:3000}`, `app.trust-proxy-hops=${TRUST_PROXY_HOPS:0}`, `app.jwt-secret=${JWT_SECRET:}`, `app.simulator-jwt-secret=${SIMULATOR_JWT_SECRET:}`, `app.docs-enabled=${DOCS_ENABLED:}`, `app.database-url=${JAVA_DATABASE_URL:postgresql://rhrosa:rhrosa_dev@localhost:54329/rhrosa_java}`.

- [ ] **Step 1: Testes do parser** (JUnit puro): `parsesBasicUrl` (`postgresql://rhrosa:rhrosa_dev@localhost:54329/rhrosa` → `jdbc:postgresql://localhost:54329/rhrosa`, usuário `rhrosa`, senha `rhrosa_dev`); `decodesPercentEncodedPassword` (`postgres://u:p%40ss%2Fw%3Ard@h:5432/d` → senha `p@ss/w:rd`); `acceptsPostgresSchemeAndDefaultPort` (porta ausente → 5432); `keepsQueryParams` (`?sslmode=require` vai para o JDBC URL); `rejectsOtherSchemes` (`mysql://...` → `IllegalArgumentException`).
- [ ] **Step 2: Testes de AppProperties** (validator direto, sem Spring): `jwtSecretShorterThan32Fails` (mensagem cita `JWT_SECRET`); `productionRejectsEqualSecrets`; `developmentAllowsEqualSecrets`; `docsOnDefaultsToNotProduction`; `reportsAllProblemsAtOnce` (dois erros → ambos na mensagem de falha).
- [ ] **Step 3:** Rodar: Esperado FAIL (classes ausentes).
- [ ] **Step 4:** Implementar `DatabaseUrlParser.parse` (via `java.net.URI`, decodificando `userInfo` com `URLDecoder`), `AppProperties` com Bean Validation + `@AssertTrue` para a regra de produção, `DataSourceConfig` criando `HikariDataSource` (pool máx. 10, `connectionTimeout` 5 s, `maxLifetime` 30 min). Falha de configuração deve listar todos os problemas e abortar a subida.
- [ ] **Step 5:** Rodar `./mvnw -q test -Dtest='DatabaseUrlParserTest,AppPropertiesTest'`. Esperado PASS. Rodar `ContextLoadsIT` (passa a usar o `DataSource` do `@ServiceConnection`; garanta que `DataSourceConfig` não o sobrescreva em teste: `@ConditionalOnMissingBean`).
- [ ] **Step 6:** Commit `feat(api-java): configuração validada e DataSource`.

---

### Task 3: Migrations Flyway e entidades Tenant e Contact

**Files:**
- Create: `src/main/resources/db/migration/V1__init.sql` … `V15__contact_erased.sql` (copiadas de `packages/database/prisma/migrations/*/migration.sql`, na ordem das pastas), `tenant/Tenant.java`, `tenant/TenantRepository.java`, `contacts/Contact.java`, `contacts/ContactRepository.java`
- Test: `db/MigrationsIT.java`

**Interfaces:**
- Produces: `Tenant` (tabela `tenants`: `UUID id`, `name`, `slug`, `BusinessType businessType`, `timezone`, `TenantStatus status`, `Instant createdAt`, `Instant updatedAt`; enums Java com os valores `ACTIVE/SUSPENDED/ARCHIVED` e `CLINIC/SALON/PSYCHOLOGIST/OTHER`), `TenantRepository extends JpaRepository<Tenant, UUID>`.
- Produces: `Contact` (tabela `contacts`: `UUID id`, `UUID tenantId`, `name`, `phone`, `email`, `PaymentRule paymentRule` (`PAY_AT_SESSION/PAY_LATER`), `Instant erasedAt`, `createdAt`, `updatedAt`), `ContactRepository extends JpaRepository<Contact, UUID>`. Enums do Postgres mapeados com `@Enumerated(STRING)` + `@JdbcTypeCode(SqlTypes.NAMED_ENUM)`.

- [ ] **Step 1: Teste** `MigrationsIT extends PostgresIT`: `appliesAllFifteenMigrations` (`flyway_schema_history` com 15 linhas de sucesso); `createsExpectedTables` (existem `tenants`, `contacts`, `appointments`, `messages`, `audit_logs`, `faq_entries`, 25 tabelas de domínio no total, ignorando `flyway_schema_history`); `keepsBtreeGistConstraint` (extensão `btree_gist` presente); `hibernateValidatesMappings` (o contexto sobe com `ddl-auto=validate`; `tenantRepository.count()` e `contactRepository.count()` retornam 0).
- [ ] **Step 2:** Rodar `-Dtest=MigrationsIT`. Esperado FAIL.
- [ ] **Step 3:** Copiar e renomear as 15 migrations por script de uma linha (shell), sem editar o SQL. Se alguma falhar no Flyway (ex.: delimitadores), corrigir apenas o necessário e anotar no README. Criar as duas entidades e repositórios.
- [ ] **Step 4:** Rodar o teste. Esperado PASS.
- [ ] **Step 5:** Criar o banco de dev uma vez: `docker exec rhrosa-postgres psql -U rhrosa -c "CREATE DATABASE rhrosa_java"` e conferir que `./mvnw spring-boot:run` sobe e aplica as migrations.
- [ ] **Step 6:** Commit `feat(api-java): migrations Flyway e entidades base`.

---

### Task 4: Formato de erro

**Files:**
- Create: `common/error/ErrorCode.java`, `AppException.java`, `ApiError.java`, `GlobalExceptionHandler.java`
- Test: `common/error/ErrorFormatIT.java` (usa um controller de teste `@TestConfiguration` com rotas que lançam cada erro)

**Interfaces:**
- Produces: `enum ErrorCode` com os 14 códigos de `errors.ts` (nomes idênticos); `class AppException extends RuntimeException(ErrorCode code, String message, HttpStatus status, Object details)` com construtor curto (status 400); `record ApiError(Body error)` com `record Body(String code, String message, Object details)` (campo `details` omitido quando nulo, via `@JsonInclude(NON_NULL)`).

- [ ] **Step 1: Testes** (MockMvc, rota de teste pública): `appExceptionKeepsCodeStatusAndDetails`; `validationFailureIs400WithFieldDetails` (DTO com `@NotBlank` → 400 `VALIDATION_FAILED`, `details` lista campos); `malformedJsonIs400NotFound500` e `emptyBodyOnRequiredBodyIs400` (Review Focus 1); `unknownRouteIs404NotFound` (autenticado); `statusToCodeMapping` (exceções do Spring mapeiam por status como no Nest: `400→VALIDATION_FAILED, 401→UNAUTHORIZED, 403→FORBIDDEN, 404→NOT_FOUND, 409→CONFLICT, 429→RATE_LIMITED`; qualquer outro status, como 405, mantém o status e usa `INTERNAL`); `unexpectedExceptionIs500GenericAndDoesNotLeak` (corpo é exatamente `{"error":{"code":"INTERNAL","message":"Erro interno"}}`, mensagem real não aparece); `rateLimitedSetsRetryAfter` (`details.retryAfterSeconds=30` → cabeçalho `Retry-After: 30`); `dataIntegrityDuplicateIs409` (violação de unique → 409 `CONFLICT` "Registro duplicado"); `entityNotFoundIs404` ("Registro não encontrado").
- [ ] **Step 2:** Rodar. Esperado FAIL.
- [ ] **Step 3:** Implementar `@RestControllerAdvice GlobalExceptionHandler extends ResponseEntityExceptionHandler`-style (um `@ExceptionHandler(Exception.class)` final para o 500, log com `error`). Configurar `AuthenticationEntryPoint`/`AccessDeniedHandler` na Task 8 usando o mesmo `ApiError`.
- [ ] **Step 4:** Rodar. Esperado PASS.
- [ ] **Step 5:** Commit `feat(api-java): formato único de erro`.

---

### Task 5: Filtros HTTP (request id, cabeçalhos, origem, tamanho de corpo, CORS)

**Files:**
- Create: `common/web/RequestIdFilter.java`, `SecurityHeadersFilter.java`, `OriginCheckFilter.java`, `BodySizeLimitFilter.java`, `CorsConfig` dentro de `SecurityConfig` (Task 8 completa a cadeia; aqui registrar os filtros como `@Component` com `@Order`)
- Modify: `application.yml` (logging estruturado: `logging.structured.format.console: logstash` no perfil `production`; padrão com `%X{request_id}` fora dele)
- Test: `common/web/WebFiltersIT.java`

**Interfaces:**
- Produces: `RequestIdFilter` aceita `x-request-id` que casa `^[\w-]{1,64}$`, senão gera UUID; grava no cabeçalho de resposta e no `MDC` com chave `request_id`; limpa o MDC no `finally`. Ordem: RequestId → BodySizeLimit → SecurityHeaders → OriginCheck.
- Produces: erros desses filtros usam `ApiError` serializado direto (não passam pelo `@RestControllerAdvice`): helper `ApiErrorWriter.write(HttpServletResponse, HttpStatus, ErrorCode, String)` em `common/error`.

- [ ] **Step 1: Testes** (MockMvc contra `/api/v1/health`, que já deve responder 200 de uma tarefa anterior ou rota de teste): `echoesSafeRequestId`; `replacesUnsafeRequestId` (valor com espaço, CRLF ou 65 caracteres → UUID novo, cabeçalho sem quebra de linha); `setsSecurityHeadersOutsideDocs`; `docsPathHasNoCspNorNoStore` (`/api/docs/x`); `hstsOnlyInProduction` (dois contextos via `@TestPropertySource` com `NODE_ENV`); `postWithForeignOriginIs403`; `postWithSameOriginPasses` (inclui `http://localhost:3000/` com barra e `HTTP://LOCALHOST:3000` com caixa diferente); `postWithOriginNullIs403` (Review Focus 4); `postWithoutOriginPasses`; `getWithForeignOriginPasses`; `webhookPrefixesAreExempt` (`/api/v1/channels/whatsapp/webhook` e `/api/v1/billing/webhook` com Origin estranho passam); `bodyOver100KbIs413` (Content-Length 200000); `chunkedBodyOver100KbIs413WithoutReadingAll` (sem Content-Length, 150 KB; verificar que a leitura parou perto do limite); `corsAllowsConfiguredOriginWithCredentials` (`Access-Control-Allow-Origin` igual a `WEB_ORIGIN` e `Allow-Credentials: true`); `corsOmitsHeadersForOtherOrigin`.
- [ ] **Step 2:** Rodar. Esperado FAIL.
- [ ] **Step 3:** Implementar os quatro filtros (`OncePerRequestFilter`). `BodySizeLimitFilter` rejeita pelo `Content-Length` e, sem ele, envolve o `HttpServletRequest` contando bytes lidos e lançando uma exceção interna convertida em 413 `VALIDATION_FAILED` "Corpo grande demais". Comparação de origem: `trim`, remover `/` finais e comparar sem diferenciar caixa; `null` literal nunca igual. CORS: `allowedOrigins=[WEB_ORIGIN]`, `allowCredentials=true`, métodos GET/POST/PUT/PATCH/DELETE/OPTIONS.
- [ ] **Step 4:** Rodar. Esperado PASS.
- [ ] **Step 5:** Commit `feat(api-java): filtros de segurança HTTP`.

---

### Task 6: Health

**Files:**
- Create: `health/HealthController.java`, `health/DatabaseProbe.java`
- Test: `health/HealthIT.java`

**Interfaces:**
- Produces: `interface DatabaseProbe { void ping(); }` (implementação `JdbcDatabaseProbe` executa `SELECT 1`); `GET /api/v1/health` público.

- [ ] **Step 1: Testes:** `returnsOkWhenDatabaseUp` (200, corpo exato `{"status":"ok","database":"ok"}`); `returns503WhenDatabaseDown` (`@MockitoBean DatabaseProbe` lançando; 503 com `{"error":{"code":"INTERNAL","message":"Banco indisponível"}}`); `isPublic` (sem credenciais); `isNotLoggedAtInfo` (não aparece no log de acesso, equivalente ao `autoLogging.ignore`).
- [ ] **Step 2:** Rodar. Esperado FAIL.
- [ ] **Step 3:** Implementar. Não expor nenhum endpoint do Actuator na porta pública (`management.endpoints.web.exposure.include=` vazio); métricas do Micrometer entram na fatia de desempenho, em porta de gestão separada (`management.server.port`, só `127.0.0.1`).
- [ ] **Step 4:** Rodar. Esperado PASS.
- [ ] **Step 5:** Commit `feat(api-java): endpoint de health`.

---

### Task 7: Contexto de tenant e isolamento

**Files:**
- Create: `common/tenant/TenantContext.java`, `TenantContextFilter.java`, `TenantIdentifierResolver.java`, `HibernateTenantConfig.java`
- Modify: `contacts/Contact.java` (`@TenantId` em `tenantId`)
- Test: `common/tenant/TenantIsolationIT.java`

**Interfaces:**
- Produces: `final class TenantContext { static Optional<UUID> current(); static <T> T runAs(UUID tenantId, Supplier<T> fn); static void runAs(UUID tenantId, Runnable fn); }` (ThreadLocal restaurado no `finally`; compatível com threads virtuais). O `TenantContextFilter` define o contexto a partir de um atributo de requisição `tenantId` (preenchido pelo filtro de autenticação na fatia 2) e **sempre limpa no `finally`**.
- Produces: `TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID>` devolve o tenant atual ou o sentinela `00000000-0000-0000-0000-000000000000` (nenhum registro o possui; a FK `tenant_id → tenants.id` rejeita escrita).

- [ ] **Step 1: Spike e testes** (`PostgresIT`, dois tenants A e B criados por `TenantRepository`; cada um com 2 contatos criados dentro de `runAs`): `findAllReturnsOnlyCurrentTenant`; `findByIdOfOtherTenantIsEmpty`; `customJpqlQueryIsScoped` (`@Query("select c from Contact c where c.phone = :p")` com o mesmo telefone nos dois tenants devolve 1); `countAndExistsAreScoped`; `saveFillsTenantFromContext` (contato criado em A tem `tenantId == A` sem setar); `saveWithoutTenantContextFails` (lança exceção, nada gravado); `deleteByIdOfOtherTenantDeletesNothing`; `contextDoesNotLeakBetweenRequests` (duas chamadas MockMvc seguidas na mesma thread; a segunda sem tenant não enxerga contatos da primeira; Review Focus 3); `contextRestoredAfterNestedRunAs`.
- [ ] **Step 2:** Rodar. Esperado FAIL. **Se `findByIdOfOtherTenantIsEmpty` falhar mesmo com `@TenantId` implementado**, trocar por `@FilterDef/@Filter` ativado por um `SessionFactory` interceptor e registrar a decisão no README (o desenho já prevê o fallback).
- [ ] **Step 3:** Implementar conforme as interfaces. Registrar `hibernate.tenant_identifier_resolver` em `HibernateTenantConfig` (`HibernatePropertiesCustomizer`).
- [ ] **Step 4:** Rodar. Esperado PASS.
- [ ] **Step 5:** Commit `feat(api-java): contexto de tenant com isolamento no Hibernate`.

---

### Task 8: Spring Security (nega por padrão) e documentação OpenAPI

**Files:**
- Create: `common/web/SecurityConfig.java`
- Modify: `application.yml`, `application-production.yml`
- Test: `common/web/SecurityConfigIT.java`

**Interfaces:**
- Consumes: `ApiErrorWriter` (Task 5), `AppProperties.docsOn()` (Task 2).
- Produces: `SecurityFilterChain` stateless: sem sessão, sem form/basic, `csrf` desativado (a defesa é `SameSite=Lax` + `OriginCheckFilter`), público apenas `GET /api/v1/health` e, se `docsOn()`, `/api/docs/**` e `/v3/api-docs/**` (ajustar caminhos do springdoc para `/api/docs` e `/api/docs/json`); todo o resto `authenticated()`. `AuthenticationEntryPoint` → 401 `UNAUTHORIZED` "Não autenticado"; `AccessDeniedHandler` → 403 `FORBIDDEN`. A fatia 2 acrescenta o filtro JWT antes de `AuthorizationFilter`.

- [ ] **Step 1: Testes:** `unknownRouteWithoutCredentialsIs401WithApiError`; `healthIsPublic`; `docsAvailableOutsideProduction` (200 em `/api/docs`); `docsDisabledInProductionByDefault` (404 ou 401, sem UI) e `docsEnabledInProductionWhenDocsEnabledTrue`; `noSessionCookieIsEverSet` (nenhuma resposta traz `Set-Cookie: JSESSIONID`); `springSecurityDefaultPasswordNotGenerated` (log não contém "Using generated security password").
- [ ] **Step 2:** Rodar. Esperado FAIL.
- [ ] **Step 3:** Implementar. `application-production.yml`: `springdoc.api-docs.enabled`/`swagger-ui.enabled` ligados ao `DOCS_ENABLED` (padrão `false`), logging estruturado, `server.servlet.session.cookie.secure=true`.
- [ ] **Step 4:** Rodar. Esperado PASS. Rodar a suíte inteira: `./mvnw -q verify`. Esperado todos PASS.
- [ ] **Step 5:** Commit `feat(api-java): segurança padrão e documentação OpenAPI`.

---

### Task 9: Regras de arquitetura, CI e README

**Files:**
- Create: `src/test/java/com/rhrosa/automation/ArchitectureTest.java`, `apps/api-java/README.md`
- Modify: `.github/workflows/ci.yml` (job `api-java`: `actions/setup-java` Java 25 distribuição `temurin`, `cache: maven`, `./mvnw -B verify` em `apps/api-java`; Docker já existe no runner)

**Interfaces:**
- Consumes: pacotes criados nas tarefas anteriores.

- [ ] **Step 1: Teste ArchUnit:** `onlyCommonMayCreateNativeQueries` (nenhuma classe fora de `..common..` chama `EntityManager.createNativeQuery`); `nativeQueryAnnotationRequiresTenantFilter` (métodos com `@Query(nativeQuery = true)` em repositórios de entidades `@TenantId` são proibidos nesta fatia: falha listando o método); `controllersDoNotAccessRepositories` (pacotes `..health..` e futuros `..panel..`: controllers só falam com services); `noFieldInjection` (nenhum `@Autowired` em campo).
- [ ] **Step 2:** Rodar. Esperado PASS (a base ainda é pequena) e FAIL se alguém violar depois.
- [ ] **Step 3:** README em português: como subir (`docker compose up -d`, criar `rhrosa_java`, `./mvnw spring-boot:run`), portas, variáveis, como rodar testes, decisão do Task 7, plano das 8 fatias. Ajustar o CI.
- [ ] **Step 4:** Rodar `./mvnw -B verify` limpo (`./mvnw clean verify`). Esperado: BUILD SUCCESS, todos os testes das Tasks 1 a 9 passando.
- [ ] **Step 5:** Commit `docs(api-java): README, regras de arquitetura e CI`.

---

## Self-Review

- **Cobertura da spec (fatia 1):** projeto, Flyway, entidades, config (Tasks 1 a 3), erros (4), logs com request id e tenant no contexto (5, 7), health (6), tenant (7), segurança e cabeçalhos, CSRF/CORS, limite de corpo (5, 8), ArchUnit (9), CI (9). Segurança de senha, JWT e rate limit ficam para a fatia 2. Medição de desempenho (linha de base do NestJS) é a **primeira tarefa da fatia 2**, para não atrasar a base; HikariCP com métricas aparece na Task 2 apenas como dimensionamento.
- **Consistência:** `ApiErrorWriter` (Task 5) usado na Task 8; `AppProperties.docsOn()` (Task 2) usado na Task 8; `TenantContext.runAs` (Task 7) é o contrato que a fatia 2 e os testes seguintes devem usar.
- **Proporção:** o plano descreve interfaces e testes; os corpos ficam com quem implementa.
