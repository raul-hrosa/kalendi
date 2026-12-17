-- Pedidos de parceria vindos da landing page (programa de psicólogos parceiros do piloto).
-- Tabela global: não pertence a nenhuma empresa.
CREATE TABLE "partner_applications" (
    "id" UUID NOT NULL,
    "name" TEXT NOT NULL,
    "email" TEXT NOT NULL,
    "phone" TEXT NOT NULL,
    "crp" TEXT NOT NULL,
    "experience" TEXT NOT NULL,
    "format" TEXT NOT NULL,
    "challenge" TEXT,
    "source" TEXT NOT NULL DEFAULT 'landing',
    "status" TEXT NOT NULL DEFAULT 'NEW',
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "partner_applications_pkey" PRIMARY KEY ("id"),
    CONSTRAINT "partner_applications_status_check" CHECK ("status" IN ('NEW', 'CONTACTED', 'APPROVED', 'REJECTED'))
);

-- Um pedido por e-mail, sem diferenciar maiúsculas: o segundo é descartado em silêncio.
CREATE UNIQUE INDEX "partner_applications_email_key" ON "partner_applications"(LOWER("email"));
CREATE INDEX "partner_applications_status_created_idx" ON "partner_applications"("status", "created_at" DESC);
