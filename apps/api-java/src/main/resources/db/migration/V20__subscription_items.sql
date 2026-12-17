-- O que a empresa contratou: uma linha por plano ou complemento, com o preço da hora da compra. Mudanças futuras
-- (downgrade, remoção) ficam agendadas pelas datas, sem tarefa em segundo plano: vale o que está ativo agora.
CREATE TABLE "subscription_items" (
    "id" UUID NOT NULL,
    "tenant_id" UUID NOT NULL,
    "kind" TEXT NOT NULL,
    "item_key" TEXT NOT NULL,
    "price_cents" INTEGER NOT NULL,
    "starts_at" TIMESTAMPTZ(3) NOT NULL,
    "ends_at" TIMESTAMPTZ(3),

    CONSTRAINT "subscription_items_pkey" PRIMARY KEY ("id"),
    CONSTRAINT "subscription_items_kind_check" CHECK ("kind" IN ('PLAN', 'ADDON')),
    CONSTRAINT "subscription_items_price_check" CHECK ("price_cents" >= 0),
    CONSTRAINT "subscription_items_tenant_fkey" FOREIGN KEY ("tenant_id") REFERENCES "subscriptions"("tenant_id") ON DELETE CASCADE
);

CREATE INDEX "subscription_items_tenant_idx" ON "subscription_items"("tenant_id");

-- Histórico da assinatura: plano trocado, complemento incluído ou removido, pagamento, atraso, cancelamento.
CREATE TABLE "subscription_events" (
    "id" UUID NOT NULL,
    "tenant_id" UUID NOT NULL,
    "type" TEXT NOT NULL,
    "data" JSONB NOT NULL DEFAULT '{}',
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "subscription_events_pkey" PRIMARY KEY ("id"),
    CONSTRAINT "subscription_events_tenant_fkey" FOREIGN KEY ("tenant_id") REFERENCES "tenants"("id") ON DELETE CASCADE
);

CREATE INDEX "subscription_events_tenant_idx" ON "subscription_events"("tenant_id", "created_at" DESC);

-- Quem já assina ganha o item do plano com o valor que paga hoje: ninguém passa a pagar outro valor.
INSERT INTO "subscription_items" ("id", "tenant_id", "kind", "item_key", "price_cents", "starts_at")
SELECT gen_random_uuid(), s."tenant_id", 'PLAN', s."plan_key",
       COALESCE(tp."monthly_price_cents", p."monthly_price_cents"), s."created_at"
FROM "subscriptions" s
JOIN "plans" p ON p."key" = s."plan_key"
LEFT JOIN "tenant_plans" tp ON tp."tenant_id" = s."tenant_id";
