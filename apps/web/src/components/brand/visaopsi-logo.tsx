import { cn } from '@/components/ui/cn';

/** Cores da marca, do kit (visaopsi_brand_kit): `ink` para fundo claro, `onDark` para fundo escuro. */
const INK = {
  symbol: '#145C43',
  leaf: '#66C58F',
  cut: '#F6FBF8',
  visa: '#145C43',
  opsi: '#2E7D5B',
};
const ON_DARK = {
  symbol: '#145C43',
  leaf: '#66C58F',
  cut: '#F6FBF8',
  visa: '#F6FBF8',
  opsi: '#9BE0B8',
};

/** O símbolo (folha com o Ψ), nas coordenadas do kit. */
function Symbol({ c }: { c: typeof INK }) {
  return (
    <g>
      <path
        d="M18 18 C28 7 47 7 57 18 L77 52 L58 84 C53 93 40 93 35 84 L8 37 C2 27 8 18 18 18Z"
        fill={c.symbol}
      />
      <path
        d="M51 18 C61 7 80 7 90 18 L66 61 L52 84 C47 93 34 93 29 84 L18 65 L39 65 L52 45 L42 30Z"
        fill={c.leaf}
        opacity={0.95}
      />
      <path
        d="M39 39 V65 M29 39 V47 C29 57 34 62 45 62 C56 62 61 57 61 47 V39 M45 62 V77"
        fill="none"
        stroke={c.cut}
        strokeWidth={7}
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </g>
  );
}

/**
 * Logo da Visão Psi. O `viewBox` recorta a margem do desenho original do kit (o conteúdo ocupa só ~380 dos
 * 520 de largura), para o logo não parecer pequeno ao lado do texto da tela. O texto do nome é desenhado em SVG com a fonte da página (Inter), então a marca
 * fica igual à do kit sem depender de uma imagem. `onDark` é a versão para fundos escuros.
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
        viewBox="0 3 92 94"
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
      viewBox="6 10 380 100"
      role="img"
      aria-label="Visão Psi"
      className={cn('h-9 w-auto', className)}
    >
      <g transform="translate(8 8) scale(1.05)">
        <Symbol c={c} />
      </g>
      <text
        x="118"
        y="79"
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
