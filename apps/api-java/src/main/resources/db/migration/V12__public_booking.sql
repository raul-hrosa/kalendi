-- AlterTable
ALTER TABLE "tenant_settings" ADD COLUMN     "public_booking_enabled" BOOLEAN NOT NULL DEFAULT false;

-- CreateTable
CREATE TABLE "patient_access_tokens" (
    "id" UUID NOT NULL,
    "tenant_id" UUID NOT NULL,
    "email" TEXT NOT NULL,
    "token_hash" TEXT NOT NULL,
    "expires_at" TIMESTAMPTZ(3) NOT NULL,
    "used_at" TIMESTAMPTZ(3),
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "patient_access_tokens_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "patient_access_tokens_token_hash_key" ON "patient_access_tokens"("token_hash");

-- CreateIndex
CREATE INDEX "patient_access_tokens_tenant_id_email_idx" ON "patient_access_tokens"("tenant_id", "email");

-- AddForeignKey
ALTER TABLE "patient_access_tokens" ADD CONSTRAINT "patient_access_tokens_tenant_id_fkey" FOREIGN KEY ("tenant_id") REFERENCES "tenants"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- Pedido pendente ocupa o horário; recusado, expirado e cancelado o liberam.
ALTER TABLE "appointments" DROP CONSTRAINT "appointments_no_overlap";

ALTER TABLE "appointments"
  ADD CONSTRAINT "appointments_no_overlap"
  EXCLUDE USING gist (
    "tenant_id" WITH =,
    tstzrange("scheduled_at", "ends_at", '[)') WITH &&
  ) WHERE ("status" NOT IN ('CANCELLED', 'DECLINED', 'EXPIRED'));
