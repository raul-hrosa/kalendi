-- Valor combinado com o paciente e valor de uma sessão em particular. Os dois são opcionais: o valor efetivo é
-- appointments.price, depois contacts.session_price, depois services.price.
ALTER TABLE "contacts" ADD COLUMN "session_price" DECIMAL(10,2) CHECK ("session_price" >= 0);
ALTER TABLE "appointments" ADD COLUMN "price" DECIMAL(10,2) CHECK ("price" >= 0);
