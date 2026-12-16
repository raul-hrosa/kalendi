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

/**
 * Máscara de telefone enquanto a pessoa digita: só dígitos, no máximo DDD + 9 dígitos,
 * no formato (11) 99999-0001. Letras e símbolos somem. O "+55" ou o "55" colado na frente
 * é descartado depois do DDD; um "55" digitado sem "+" é o DDD do Rio Grande do Sul.
 */
export function formatBrPhoneInput(raw: string): string {
  const prefixed = raw.trim().startsWith('+');
  let digits = raw.replace(/\D/g, '');
  // Quem digita o "+55" à mão vê o prefixo até o DDD chegar, em vez de ele virar o DDD 55.
  if (prefixed && (digits === '' || digits === '5' || digits === '55')) return `+${digits}`;
  if ((prefixed || digits.length > 11) && digits.startsWith('55')) digits = digits.slice(2);
  digits = digits.slice(0, 11);
  if (digits.length === 0) return '';
  if (digits.length <= 2) return `(${digits}`;
  const ddd = digits.slice(0, 2);
  const rest = digits.slice(2);
  if (rest.length <= 4) return `(${ddd}) ${rest}`;
  const split = digits.length > 10 ? 5 : 4;
  return `(${ddd}) ${rest.slice(0, split)}-${rest.slice(split)}`;
}
