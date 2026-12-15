const brl = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' });

/** Centavos em reais: 18000 → "R$ 180,00". */
export const formatCents = (cents: number) => brl.format(cents / 100);
