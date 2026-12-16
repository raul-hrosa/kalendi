import { formatBrPhoneInput, sanitizeNameInput } from '@rhrosa/contracts';
import { forwardRef, type ChangeEvent, type ComponentProps } from 'react';
import { Input } from './field';

/**
 * Campos que só aceitam o que faz sentido para o dado: quem digita (ou cola) texto fora do
 * formato vê o texto ser limpo na hora. O servidor valida de novo: isto é conforto, não segurança.
 */
type Base = Omit<ComponentProps<typeof Input>, 'value' | 'onChange' | 'type'> & {
  value: string;
  onValueChange: (value: string) => void;
};

/** Telefone brasileiro com máscara (11) 99999-0001. Use `normalizeBrPhone` para enviar. */
export const PhoneInput = forwardRef<HTMLInputElement, Base>(function PhoneInput(
  { value, onValueChange, ...rest },
  ref,
) {
  return (
    <Input
      ref={ref}
      type="tel"
      inputMode="tel"
      autoComplete="tel-national"
      placeholder="(11) 99999-0001"
      maxLength={16}
      {...rest}
      value={value}
      onChange={(e: ChangeEvent<HTMLInputElement>) => onValueChange(formatBrPhoneInput(e.target.value))}
    />
  );
});

/** Nome de pessoa: letras, espaço, apóstrofo, ponto e hífen. */
export const NameInput = forwardRef<HTMLInputElement, Base>(function NameInput(
  { value, onValueChange, maxLength = 80, ...rest },
  ref,
) {
  return (
    <Input
      ref={ref}
      type="text"
      autoComplete="name"
      maxLength={maxLength}
      spellCheck={false}
      {...rest}
      value={value}
      onChange={(e: ChangeEvent<HTMLInputElement>) => onValueChange(sanitizeNameInput(e.target.value))}
    />
  );
});

/** E-mail sem espaços e em minúsculas, com teclado de e-mail no celular. */
export const EmailInput = forwardRef<HTMLInputElement, Base>(function EmailInput(
  { value, onValueChange, ...rest },
  ref,
) {
  return (
    <Input
      ref={ref}
      type="email"
      inputMode="email"
      autoComplete="email"
      autoCapitalize="none"
      spellCheck={false}
      maxLength={254}
      {...rest}
      value={value}
      onChange={(e: ChangeEvent<HTMLInputElement>) =>
        onValueChange(e.target.value.replace(/\s/g, '').toLowerCase())
      }
    />
  );
});

/** Endereço público (agenda/seu-nome): minúsculas, números e hífen. Acentos viram letras simples. */
export function toSlugInput(raw: string): string {
  return raw
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/\s+/g, '-')
    .replace(/[^a-z0-9-]/g, '')
    .replace(/-{2,}/g, '-')
    .replace(/^-/, '');
}

export const SlugInput = forwardRef<HTMLInputElement, Base>(function SlugInput(
  { value, onValueChange, ...rest },
  ref,
) {
  return (
    <Input
      ref={ref}
      type="text"
      autoComplete="off"
      autoCapitalize="none"
      spellCheck={false}
      maxLength={40}
      {...rest}
      value={value}
      onChange={(e: ChangeEvent<HTMLInputElement>) => onValueChange(toSlugInput(e.target.value))}
    />
  );
});

/** Endereço de reunião: sem espaços, teclado de URL no celular. */
export const UrlInput = forwardRef<HTMLInputElement, Base>(function UrlInput(
  { value, onValueChange, ...rest },
  ref,
) {
  return (
    <Input
      ref={ref}
      type="url"
      inputMode="url"
      autoComplete="off"
      autoCapitalize="none"
      spellCheck={false}
      maxLength={500}
      {...rest}
      value={value}
      onChange={(e: ChangeEvent<HTMLInputElement>) => onValueChange(e.target.value.replace(/\s/g, ''))}
    />
  );
});
