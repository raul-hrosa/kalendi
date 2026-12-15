/**
 * Telefone digitado por um brasileiro (com ou sem máscara, com ou sem 55) em E.164.
 * Aceita DDD + 8 ou 9 dígitos; qualquer outra coisa devolve `null`.
 */
export function normalizeBrPhone(raw: string): string | null {
  const digits = raw.replace(/\D/g, '');
  const national = digits.length > 11 && digits.startsWith('55') ? digits.slice(2) : digits;
  if (!/^[1-9]\d[2-9]\d{7,8}$/.test(national)) return null;
  return `+55${national}`;
}
