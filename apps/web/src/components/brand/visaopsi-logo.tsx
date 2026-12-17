import { cn } from '@/components/ui/cn';

/** Cores da marca, do kit (visaopsi_brand_kit): `ink` para fundo claro, `onDark` para fundo escuro. */
const INK = {
  body: '#145C43',
  leaf: '#66C58F',
  leafOpacity: 0.78,
  cut: '#FFFFFF',
  visa: '#145C43',
  opsi: '#2E7D5B',
};
const ON_DARK = {
  body: '#FFFFFF',
  leaf: '#FFFFFF',
  leafOpacity: 0.55,
  cut: '#145C43',
  visa: '#FFFFFF',
  opsi: '#C9F0DA',
};

/** O "V" de Visão (corpo), a folha clara que o atravessa e o Ψ, de 0 a 100 em largura e altura. */
const BODY =
  'M14 12H33C39 12 43 14 45 18L55 34 65 18C67 14 71 12 77 12H88C96 12 100 18 97 24L63 85C58 93 46 93 41 85L3 24C0 18 4 12 14 12Z';
const LEAF = 'M48 80L76 30C80 20 92 12 98 18C102 22 100 28 97 32L66 86Z';
const PSI = 'M38 41V48C38 56 42 61 49 61C56 61 60 56 60 48V41M49 33V72';

/** O símbolo da marca: V com a folha e o Ψ, como nos logos do kit, desenhado em vetor para valer em qualquer tamanho e fundo. */
function Symbol({ c }: { c: typeof INK }) {
  return (
    <g>
      <path d={BODY} fill={c.body} />
      <path d={LEAF} fill={c.leaf} opacity={c.leafOpacity} />
      <path
        d={PSI}
        fill="none"
        stroke={c.cut}
        strokeWidth={6}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </g>
  );
}

/**
 * Logo da Visão Psi. O texto do nome é desenhado em SVG com a fonte da página (Inter), então a marca fica igual à do
 * kit sem depender de uma imagem. `onDark` é a versão para fundos escuros.
 */
export function VisaOpsiLogo({
  variant = 'horizontal',
  onDark = false,
  className,
}: {
  variant?: 'horizontal' | 'symbol';
  onDark?: boolean;
  className?: string;
}) {
  const c = onDark ? ON_DARK : INK;
  if (variant === 'symbol') {
    return (
      <svg
        viewBox="0 0 100 100"
        role="img"
        aria-label="Visão Psi"
        className={cn('h-9 w-auto', className)}
      >
        <Symbol c={c} />
      </svg>
    );
  }
  return (
    <svg
      viewBox="0 0 388 100"
      role="img"
      aria-label="Visão Psi"
      className={cn('h-9 w-auto', className)}
    >
      <Symbol c={c} />
      <text
        x="118"
        y="74"
        fontSize="62"
        fontWeight="750"
        letterSpacing="-2"
        style={{ fontFamily: 'var(--font-inter), Inter, Arial, sans-serif' }}
      >
        <tspan fill={c.visa}>Visa</tspan>
        <tspan fill={c.opsi}>Opsi</tspan>
      </text>
    </svg>
  );
}
