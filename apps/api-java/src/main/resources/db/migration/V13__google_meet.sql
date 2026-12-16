
-- CreateEnum
CREATE TYPE "GoogleConnectionStatus" AS ENUM ('CONNECTED', 'BROKEN');

-- AlterTable
ALTER TABLE "appointments" ADD COLUMN     "google_event_id" TEXT;

-- CreateTable
CREATE TABLE "google_connections" (
    "id" UUID NOT NULL,
    "tenant_id" UUID NOT NULL,
    "google_email" TEXT NOT NULL,
    "refresh_token_sealed" TEXT NOT NULL,
    "status" "GoogleConnectionStatus" NOT NULL DEFAULT 'CONNECTED',
    "connected_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT "google_connections_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "google_connections_tenant_id_key" ON "google_connections"("tenant_id");

-- AddForeignKey
ALTER TABLE "google_connections" ADD CONSTRAINT "google_connections_tenant_id_fkey" FOREIGN KEY ("tenant_id") REFERENCES "tenants"("id") ON DELETE CASCADE ON UPDATE CASCADE;

