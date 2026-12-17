import { cn } from '@/components/ui/cn';

/** Cores da marca, do kit (visaopsi_brand_kit): `ink` para fundo claro, `onDark` para fundo escuro. */
const INK = {
  left: '#145C43',
  right: '#2E7D5B',
  cut: '#F6FBF8',
  visa: '#145C43',
  opsi: '#2E7D5B',
};
const ON_DARK = {
  left: '#F6FBF8',
  right: '#9BE0B8',
  cut: '#145C43',
  visa: '#F6FBF8',
  opsi: '#9BE0B8',
};

/** Escudo simétrico (a "folha" da marca), de 0 a 100 em largura e altura, e a sua metade esquerda. */
const SHIELD =
  'M14 24C14 15 20 10 29 10H71C80 10 86 15 86 24V44C86 69 70 86 50 95C30 86 14 69 14 44Z';
const LEFT_HALF = 'M50 10H29C20 10 14 15 14 24V44C14 69 30 86 50 95Z';

/**
 * O símbolo: um escudo simétrico, metade em cada verde, com o Ψ vazado no centro.
 * Redesenhado a partir do kit, cujo símbolo original tinha duas formas sobrepostas e desalinhadas.
 */
function Symbol({ c }: { c: typeof INK }) {
  return (
    <g>
      <path d={SHIELD} fill={c.right} />
      <path d={LEFT_HALF} fill={c.left} />
      <path
        d="M35 29V46C35 56 41 62 50 62C59 62 65 56 65 46V29M50 24V77"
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
      viewBox="0 0 372 100"
      role="img"
      aria-label="Visão Psi"
      className={cn('h-9 w-auto', className)}
    >
      <Symbol c={c} />
      <text
        x="112"
        y="70"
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
