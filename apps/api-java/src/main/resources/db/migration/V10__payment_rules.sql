-- CreateEnum
CREATE TYPE "PaymentRule" AS ENUM ('PAY_AT_SESSION', 'PAY_LATER');

-- CreateEnum
CREATE TYPE "PaymentOrigin" AS ENUM ('MANUAL', 'RULE');

-- AlterTable
ALTER TABLE "tenant_settings" ADD COLUMN     "default_payment_rule" "PaymentRule" NOT NULL DEFAULT 'PAY_LATER';

-- AlterTable
ALTER TABLE "contacts" ADD COLUMN     "payment_rule" "PaymentRule";

-- AlterTable
ALTER TABLE "appointments" ADD COLUMN     "paid_at" TIMESTAMPTZ(3),
ADD COLUMN     "paid_via" "PaymentOrigin";

