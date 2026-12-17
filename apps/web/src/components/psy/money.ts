const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

/** Valor em reais (como a API devolve): 180 → "R$ 180,00"; sem valor → "Sem valor". */
export const formatMoney = (value: number | null) =>
  value === null ? 'Sem valor' : brl.format(value);

/** Centavos em reais: 18000 → "R$ 180,00". */
export const formatCents = (cents: number) => brl.format(cents / 100);
