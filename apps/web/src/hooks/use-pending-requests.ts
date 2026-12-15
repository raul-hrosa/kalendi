'use client';

import { useCallback, useEffect, useState } from 'react';
import { panelApi } from '@/lib/panel-api';

const EVENT = 'psy:requests-changed';

/** Avisa o menu que a lista de pedidos mudou (aprovou, recusou, expirou). */
export function notifyRequestsChanged() {
  window.dispatchEvent(new Event(EVENT));
}

/** Quantidade de pedidos pendentes do link público, para o contador do menu. */
export function usePendingRequestsCount(enabled: boolean, refreshKey: string): number {
  const [count, setCount] = useState(0);

  const load = useCallback(async () => {
    try {
      const res = await panelApi.appointments.list({ status: ['PENDING'], limit: 100 });
      setCount(res.items.length);
    } catch {
      // O contador é só um aviso: se falhar, não atrapalha o resto do painel.
    }
  }, []);

  useEffect(() => {
    if (!enabled) return;
    void load();
    window.addEventListener(EVENT, load);
    return () => window.removeEventListener(EVENT, load);
  }, [enabled, load, refreshKey]);

  return enabled ? count : 0;
}
