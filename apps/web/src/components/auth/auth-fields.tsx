'use client';

import { useState, type ComponentProps, type ReactNode } from 'react';
import { cn } from '@/components/ui/cn';
import { Input } from '@/components/ui/field';
import { IconEye, IconEyeOff, IconLock } from '@/components/ui/icons';

/** Campo com um ícone fixo à esquerda, como no desenho da tela de entrada. */
export function WithLeadingIcon({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <div className="relative">
      <span
        aria-hidden="true"
        className="pointer-events-none absolute inset-y-0 left-3 flex items-center text-stone-400"
      >
        {icon}
      </span>
      {children}
    </div>
  );
}

/** Senha com o cadeado à esquerda e o olho para mostrar ou esconder o que foi digitado. */
export function PasswordInput({ className, ...rest }: Omit<ComponentProps<typeof Input>, 'type'>) {
  const [visible, setVisible] = useState(false);
  return (
    <WithLeadingIcon icon={<IconLock className="size-5" />}>
      <Input
        {...rest}
        type={visible ? 'text' : 'password'}
        className={cn('pr-11 pl-10', className)}
      />
      <button
        type="button"
        onClick={() => setVisible((v) => !v)}
        aria-label={visible ? 'Esconder a senha' : 'Mostrar a senha'}
        aria-pressed={visible}
        className="absolute inset-y-0 right-1 my-auto flex size-8 items-center justify-center rounded-md text-stone-500 hover:text-stone-800 focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-brand-600"
      >
        {visible ? <IconEyeOff className="size-5" /> : <IconEye className="size-5" />}
      </button>
    </WithLeadingIcon>
  );
}
