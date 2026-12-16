-- O Postgres não deixa usar um valor de enum criado na mesma transação:
-- os valores entram aqui e a migração seguinte os usa.
ALTER TYPE "AppointmentSource" ADD VALUE 'PUBLIC_LINK';
ALTER TYPE "AppointmentStatus" ADD VALUE 'PENDING';
ALTER TYPE "AppointmentStatus" ADD VALUE 'DECLINED';
ALTER TYPE "AppointmentStatus" ADD VALUE 'EXPIRED';
