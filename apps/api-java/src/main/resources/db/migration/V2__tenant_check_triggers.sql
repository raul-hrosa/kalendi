-- DropForeignKey
ALTER TABLE "appointments" DROP CONSTRAINT "appointments_conversation_tenant_fkey";

-- DropForeignKey
ALTER TABLE "conversation_outcomes" DROP CONSTRAINT "conversation_outcomes_execution_tenant_fkey";
-- 3.0 Relações opcionais: o Prisma só cria a FK simples (id). Os triggers abaixo
-- garantem que o registro referenciado é da mesma empresa. (Uma FK composta seria
-- removida pelo Prisma nas próximas migrations; triggers ele não toca.)
CREATE FUNCTION appointments_check_conversation_tenant() RETURNS trigger AS $$
BEGIN
  IF NEW."conversation_id" IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM "conversations" c
    WHERE c."id" = NEW."conversation_id" AND c."tenant_id" = NEW."tenant_id"
  ) THEN
    RAISE EXCEPTION 'conversation_id pertence a outro tenant' USING ERRCODE = '23503';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER "appointments_conversation_same_tenant"
  BEFORE INSERT OR UPDATE OF "conversation_id", "tenant_id" ON "appointments"
  FOR EACH ROW EXECUTE FUNCTION appointments_check_conversation_tenant();

CREATE FUNCTION outcomes_check_execution_tenant() RETURNS trigger AS $$
BEGIN
  IF NEW."execution_id" IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM "automation_executions" e
    WHERE e."id" = NEW."execution_id" AND e."tenant_id" = NEW."tenant_id"
  ) THEN
    RAISE EXCEPTION 'execution_id pertence a outro tenant' USING ERRCODE = '23503';
  END IF;
  RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER "conversation_outcomes_execution_same_tenant"
  BEFORE INSERT OR UPDATE OF "execution_id", "tenant_id" ON "conversation_outcomes"
  FOR EACH ROW EXECUTE FUNCTION outcomes_check_execution_tenant();

