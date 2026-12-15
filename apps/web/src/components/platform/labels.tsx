'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { PlatformApiError } from './api';
import { Badge } from './ui';

export const STATUS_LABEL = { ACTIVE: 'Ativa', SUSPENDED: 'Suspensa', ARCHIVED: 'Arquivada' };
export const BUSINESS_LABEL = { CLINIC: 'Clínica', SALON: 'Salão', PSYCHOLOGIST: 'Psicólogo', OTHER: 'Outro' };
export const CHANNEL_LABEL = { SIMULATOR: 'Simulador', WHATSAPP_CLOUD: 'WhatsApp' };
export const PLAN_LABEL = {
  ESSENTIAL: 'Essencial',
  PROFESSIONAL: 'Profissional',
  CUSTOM: 'Personalizado',
};
export const CATEGORY_LABEL = {
  SERVICE: 'Atendimento (janela de 24h)',
  UTILITY: 'Utilidade',
  MARKETING: 'Marketing',
  AUTHENTICATION: 'Autenticação',
};

export function StatusBadge({ status }: { status: keyof typeof STATUS_LABEL }) {
  const tone = status === 'ACTIVE' ? 'green' : status === 'SUSPENDED' ? 'amber' : 'slate';
  return <Badge tone={tone}>{STATUS_LABEL[status]}</Badge>;
}

export function errorMessage(error: unknown) {
  if (error instanceof PlatformApiError) return error.message;
  return 'Algo deu errado. Tente de novo.';
}

/**
 * Carrega dados de uma função assíncrona, com recarga. Mantém os dados anteriores na
 * recarga (sem piscar a tela) e ignora respostas de chamadas antigas.
 */
export function useLoader<T>(load: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  const seq = useRef(0);
  const run = useCallback(load, deps);
  const reload = useCallback(async () => {
    const current = ++seq.current;
    setLoading(true);
    try {
      const result = await run();
      if (current === seq.current) {
        setData(result);
        setError(null);
      }
    } catch (e) {
      if (current === seq.current) setError(e);
    } finally {
      if (current === seq.current) setLoading(false);
    }
  }, [run]);
  useEffect(() => {
    void reload();
  }, [reload]);
  return { data, setData, error, loading, reload };
}
