/**
 * Falhas que, ao gravar uma sessão, significam "outro pedido ficou com o horário": a violação da
 * proteção contra horário duplicado e o deadlock (P2034) que o Postgres pode devolver quando
 * duas gravações disputam o mesmo horário ao mesmo tempo.
 */
export const EXCLUSION_VIOLATION =
  /23P01|exclusion constraint|appointments_no_overlap|40P01|deadlock|write conflict/i;
