import { emailAddressSchema, meetUrlSchema, normalizeBrPhone, personNameSchema } from '@rhrosa/contracts';
import { useState } from 'react';

interface Parseable {
  safeParse(value: unknown): { success: boolean; error?: { issues: { message: string }[] } };
}

/** Primeira mensagem de erro de um esquema para o valor, ou `undefined` se estiver certo. */
export function firstIssue(schema: Parseable, value: unknown): string | undefined {
  const r = schema.safeParse(value);
  return r.success ? undefined : (r.error?.issues[0]?.message ?? 'Valor inválido');
}

/** Erros ao vivo de cada tipo de campo; vazio e obrigatório devolve a mensagem de "informe". */
export const check = {
  name: (v: string, empty = 'Informe o nome') => firstIssue(personNameSchema(80, empty), v),
  phone: (v: string) =>
    v.trim() === ''
      ? 'Informe o telefone'
      : normalizeBrPhone(v) === null
        ? 'Telefone incompleto: informe o DDD e o número'
        : undefined,
  email: (v: string, required = true) =>
    v.trim() === '' ? (required ? 'Informe o e-mail' : undefined) : firstIssue(emailAddressSchema, v),
  /** Link de reunião (opcional): só https. */
  meetUrl: (v: string) =>
    v.trim() === '' ? undefined : firstIssue(meetUrlSchema, v.trim()) && 'Use um link completo que comece com https://',
};

/**
 * Marca campos como "já mexidos" ao sair deles, para mostrar o erro só depois de a pessoa
 * passar pelo campo (e não a cada tecla). Depois de enviar, tudo conta como mexido.
 */
export function useTouched() {
  const [touched, setTouched] = useState<Record<string, true>>({});
  return {
    touched,
    touch: (key: string) => setTouched((t) => (t[key] ? t : { ...t, [key]: true })),
    touchAll: (keys: string[]) => setTouched(Object.fromEntries(keys.map((k) => [k, true as const]))),
  };
}
