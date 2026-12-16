-- A auditoria continua somente inserção, com uma exceção: quando uma empresa é removida,
-- a FK (ON DELETE SET NULL) precisa anular tenant_id. O registro sobrevive à empresa,
-- sem nenhuma outra coluna alterada.
CREATE OR REPLACE FUNCTION audit_logs_block_changes() RETURNS trigger AS $$
BEGIN
  IF TG_OP = 'UPDATE'
     AND OLD.tenant_id IS NOT NULL
     AND NEW.tenant_id IS NULL
     AND (to_jsonb(NEW) - 'tenant_id') = (to_jsonb(OLD) - 'tenant_id') THEN
    RETURN NEW;
  END IF;
  RAISE EXCEPTION 'audit_logs é somente inserção';
END;
$$ LANGUAGE plpgsql;
