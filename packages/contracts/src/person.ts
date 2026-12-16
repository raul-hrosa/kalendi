import { z } from 'zod';

/** Nome de pessoa: começa por letra e só leva letras (com acento), espaço, apóstrofo, ponto e hífen. */
const PERSON_NAME = /^\p{L}[\p{L}\p{M}' .-]*$/u;

/**
 * Nome de pessoa (paciente, psicólogo). Recusa números, símbolos e texto sem pelo menos 2 letras,
 * como "asd123" ou "@@". O nome de uma empresa pode ter números e não usa este esquema.
 */
export function personNameSchema(max = 80, emptyMessage = 'Informe o nome') {
  return z
    .string()
    .trim()
    .min(1, emptyMessage)
    .max(max, `Use no máximo ${max} caracteres`)
    .regex(PERSON_NAME, 'Use só letras, sem números ou símbolos')
    .refine((s) => (s.match(/\p{L}/gu)?.length ?? 0) >= 2, 'O nome precisa ter pelo menos 2 letras')
    .transform((s) => s.replace(/\s+/g, ' '));
}

/**
 * Limpa o campo de nome enquanto a pessoa digita: tira o que não é letra, espaço, apóstrofo,
 * ponto ou hífen, o que vem antes da primeira letra e os espaços repetidos.
 */
export function sanitizeNameInput(raw: string): string {
  return raw
    .replace(/[^\p{L}\p{M}' .-]/gu, '')
    .replace(/^[^\p{L}]+/u, '')
    .replace(/\s{2,}/g, ' ');
}

/** E-mail em minúsculas, no formato nome@dominio.tld. */
export const emailAddressSchema = z
  .string()
  .trim()
  .toLowerCase()
  .pipe(z.email('Informe um e-mail válido, como nome@exemplo.com'));
