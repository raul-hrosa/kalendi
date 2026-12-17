import { VisaOpsiLogo } from '@/components/brand/visaopsi-logo';
import { cn } from '@/components/ui/cn';

/** Nome do produto como o paciente e a psicóloga o conhecem (o mesmo dos e-mails e dos textos legais). */
export const PSY_PRODUCT_NAME = 'Visão Psi';

/** Marca do painel da psicóloga: o logo da Visão Psi (kit de marca). */
export function PsyBrand({ className }: { className?: string }) {
  // O `span` impede que o SVG estique até a largura do pai (flex em coluna) e fique centralizado.
  return (
    <span className="flex">
      <VisaOpsiLogo className={cn('h-10', className)} />
    </span>
  );
}
