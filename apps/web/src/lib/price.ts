/** "1.250,50" ou "250.5" → 1250.5; vazio → null; inválido → NaN. */
export function parsePrice(text: string): number | null {
  const t = text.trim().replace(/^R\$\s*/, '');
  if (!t) return null;
  const normalized = t.includes(',') ? t.replace(/\./g, '').replace(',', '.') : t;
  return /^\d+(\.\d{1,2})?$/.test(normalized) ? Number(normalized) : NaN;
}

/** 150 → "150,00"; nulo → "". */
export const priceText = (n: number | null) =>
  n == null
    ? ''
    : n.toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
