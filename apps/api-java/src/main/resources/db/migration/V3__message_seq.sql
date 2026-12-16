-- AlterTable
ALTER TABLE "messages" ADD COLUMN     "seq" BIGSERIAL NOT NULL;

-- CreateIndex
CREATE UNIQUE INDEX "messages_seq_key" ON "messages"("seq");

