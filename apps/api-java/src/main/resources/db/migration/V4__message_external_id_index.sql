-- CreateIndex
CREATE INDEX "messages_tenant_id_external_id_idx" ON "messages"("tenant_id", "external_id");

