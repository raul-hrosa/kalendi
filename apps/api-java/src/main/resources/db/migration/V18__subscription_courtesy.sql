-- Cortesia: acesso liberado pelo console até esta data, sem passar pelo provedor de cobrança.
ALTER TABLE "subscriptions" ADD COLUMN "courtesy_until" TIMESTAMPTZ(3);
