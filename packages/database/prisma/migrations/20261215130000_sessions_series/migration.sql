-- CreateEnum
CREATE TYPE "AppointmentModality" AS ENUM ('IN_PERSON', 'ONLINE');

-- AlterTable
ALTER TABLE "appointments" ADD COLUMN     "cancel_reason" TEXT,
ADD COLUMN     "meet_url" TEXT,
ADD COLUMN     "modality" "AppointmentModality" NOT NULL DEFAULT 'IN_PERSON',
ADD COLUMN     "paid" BOOLEAN NOT NULL DEFAULT false,
ADD COLUMN     "series_id" UUID;

-- CreateTable
CREATE TABLE "appointment_series" (
    "id" UUID NOT NULL,
    "tenant_id" UUID NOT NULL,
    "contact_id" UUID NOT NULL,
    "service_id" UUID NOT NULL,
    "weekday" INTEGER NOT NULL,
    "start_time" TEXT NOT NULL,
    "modality" "AppointmentModality" NOT NULL DEFAULT 'IN_PERSON',
    "starts_on" DATE NOT NULL,
    "session_count" INTEGER NOT NULL,
    "ended_at" TIMESTAMPTZ(3),
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "appointment_series_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "appointment_series_tenant_id_contact_id_idx" ON "appointment_series"("tenant_id", "contact_id");

-- CreateIndex
CREATE UNIQUE INDEX "appointment_series_id_tenant_id_key" ON "appointment_series"("id", "tenant_id");

-- AddForeignKey
ALTER TABLE "appointments" ADD CONSTRAINT "appointments_series_id_fkey" FOREIGN KEY ("series_id") REFERENCES "appointment_series"("id") ON DELETE SET NULL ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "appointment_series" ADD CONSTRAINT "appointment_series_tenant_id_fkey" FOREIGN KEY ("tenant_id") REFERENCES "tenants"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "appointment_series" ADD CONSTRAINT "appointment_series_contact_id_tenant_id_fkey" FOREIGN KEY ("contact_id", "tenant_id") REFERENCES "contacts"("id", "tenant_id") ON DELETE RESTRICT ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "appointment_series" ADD CONSTRAINT "appointment_series_service_id_tenant_id_fkey" FOREIGN KEY ("service_id", "tenant_id") REFERENCES "services"("id", "tenant_id") ON DELETE RESTRICT ON UPDATE CASCADE;


-- Relação opcional: o Prisma só cria a FK simples (id). O trigger garante que a série
-- é da mesma empresa da sessão (mesmo padrão de appointments.conversation_id).
CREATE FUNCTION appointments_check_series_tenant() RETURNS trigger AS $$
BEGIN
  IF NEW."series_id" IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM "appointment_series" s
    WHERE s."id" = NEW."series_id" AND s."tenant_id" = NEW."tenant_id"
  ) THEN
    RAISE EXCEPTION 'series_id pertence a outro tenant' USING ERRCODE = '23503';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER "appointments_series_same_tenant"
  BEFORE INSERT OR UPDATE OF "series_id", "tenant_id" ON "appointments"
  FOR EACH ROW EXECUTE FUNCTION appointments_check_series_tenant();
