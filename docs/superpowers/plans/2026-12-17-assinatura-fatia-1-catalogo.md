# Assinatura — fatia 1: catálogo de planos e complementos

**Goal:** planos, complementos e a ligação entre eles viram dados cadastrados no console; o checkout passa a ler o catálogo.

**Spec:** docs/superpowers/specs/2026-12-17-assinatura-planos-addons-design.md (fatias 2 a 4 terão planos próprios).

## Global Constraints
- Java 25, Spring Boot 4.2.0, Hibernate 7, Flyway imutável (próxima migration: V19), Postgres 16 nos testes (Testcontainers).
- Sem SQL nativo fora das exceções do ArchUnit; entidades do catálogo são globais (sem `@TenantId`).
- Chave de plano/complemento: `^[A-Z][A-Z0-9_]{1,29}$`. Preço em centavos, inteiro de 0 a 1.000.000.
- Recursos conhecidos (registro no código): `WHATSAPP_MESSAGES` (cota, inteiro 1 a 1.000.000) e `VIDEO_ROOM` (liga/desliga, sem cota).
- Nada bloqueia nada: nenhum código consulta os recursos nesta fatia.
- Textos em português; erros no formato `FieldErrors` do projeto. Toda ação do console grava auditoria.
- Quem assina hoje não muda de valor: BASIC (1990) segue ativo; COMPLETE (4990) entra **inativo** (hoje o botão é "Em breve") com `WHATSAPP_MESSAGES` cota 300.

## Review Focus
- Editar o preço de um plano não altera assinaturas existentes (hoje só `subscriptions.plan_key` aponta para o plano).
- Plano ou complemento inativo não pode ser contratado, mas assinatura que já o tem segue funcionando.
- Complemento ligado a plano inexistente, recurso fora do registro, cota em recurso liga/desliga e cota ausente em recurso com cota: 400.
- Chave repetida: 409. Chave inexistente em PATCH: 404. Corpo vazio no PATCH: 400.
- Só operador da plataforma acessa o cadastro (403 para os demais).

### Task 1: Migration, entidades e registro de recursos
**Files:** Create `db/migration/V19__catalog.sql`; `catalog/{Plan,Addon,FeatureGrant,Feature,PlanRepository,AddonRepository}.java`; Test `catalog/CatalogMigrationIT.java`.
**Interfaces:** Produces `Plan`/`Addon` (key, name, description, monthlyPriceCents, active, sortOrder, features: List<FeatureGrant>; Plan também addonKeys: Set<String>), `Feature` enum (`WHATSAPP_MESSAGES(QUOTA)`, `VIDEO_ROOM(FLAG)`, `kind()`, `label()`), `FeatureGrant(String featureKey, Integer quota)`.
- [ ] Teste: BASIC ativo com 1990; COMPLETE inativo com 4990 e `WHATSAPP_MESSAGES` cota 300; `subscriptions.plan_key` aceita texto fora de BASIC/COMPLETE só se o plano existir (FK).
- [ ] Migration: cria `plans`, `addons`, `plan_addons`, `plan_features`, `addon_features`; `subscriptions.plan_key` vira `text` com FK para `plans`; insere os dois planos.

### Task 2: API do console
**Files:** Create `platform/PlatformCatalogController.java`, `platform/PlatformCatalogService.java`; Modify `platform/PlatformInputs.java`; Test `platform/PlatformCatalogIT.java`.
**Interfaces:** `GET /api/v1/platform/catalog` → `{plans, addons, features}`; `POST /catalog/plans|addons` (201); `PATCH /catalog/plans/{key}|addons/{key}`. Corpo: `key` (só no POST), `name` (1–60), `description` (0–200, opcional), `monthlyPriceCents`, `active`, `sortOrder`, `features:[{key, quota?}]`, e em plano `addonKeys:[...]`. PATCH aceita qualquer subconjunto e substitui as listas enviadas.
- [ ] Testes para cada linha do Review Focus, além de criar, editar, listar e a auditoria (`catalog.plan_created`, `catalog.plan_updated`, `catalog.addon_created`, `catalog.addon_updated`).

### Task 3: Checkout lê o catálogo
**Files:** Delete `billing/PlanKey.java`; Modify `billing/{Subscription,BillingService,BillingController,BillingGateway,AsaasGateway,BillingView}.java`, `tenant/TenantProvisioner.java` se referenciar o enum; Create `billing/PlansView.java`; Tests `BillingIT`, `AsaasGatewayTest`.
**Interfaces:** `Subscription.planKey` passa a `String`; `BillingGateway.NewSubscription(name, email, String planName, int priceCents, UUID tenantId)`; `GET /api/v1/billing/plans` → planos ativos com complementos ativos que aceitam. Checkout com plano inexistente ou inativo: 400 em `planKey`, sem chamar o provedor.
- [ ] Testes de BillingIT passam a usar um plano ativo criado por helper (COMPLETE nasce inativo); um teste novo cobre plano inativo e `GET /billing/plans`. `tenant_plans` continua sincronizado: BASIC→ESSENTIAL, COMPLETE→PROFESSIONAL, demais→CUSTOM, incluídas = cota de `WHATSAPP_MESSAGES` do plano ou 0.

### Task 4: Contratos e telas
**Files:** Modify `packages/contracts/src/api/{billing,platform}.ts` (+ teste); Modify `apps/web/src/components/psy/plans.tsx`, `apps/web/src/lib/panel-api.ts`, `apps/web/src/components/platform/{api.ts,shell.tsx}`; Create `apps/web/src/app/platform/(console)/catalogo/page.tsx` e `components/platform/catalog-view.tsx`.
- [ ] `PSYCHOLOGIST_PLANS` e `planKeySchema` enum saem; `planKey` vira string. `plans.tsx` lista `GET /billing/plans`. O console ganha a tela "Planos" (planos e complementos, com formulário de criar/editar).

### Fechamento
- [ ] `./mvnw clean verify`, contratos, typecheck e lint verdes; commit; merge `--ff-only` na `main`.
