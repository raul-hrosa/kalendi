import type { AppointmentView } from '@rhrosa/contracts';
import { Badge, type BadgeTone } from '@/components/ui/badge';
import { contactLabel, formatShortDay, formatTime, initials } from '@/lib/format';

export const STATUS_LABEL: Record<AppointmentView['status'], string> = {
  CONFIRMED: 'Confirmada',
  COMPLETED: 'Realizada',
  NO_SHOW: 'Faltou',
  CANCELLED: 'Não acontecerá',
  PENDING: 'Aguardando você',
  DECLINED: 'Recusada',
  EXPIRED: 'Expirada',
};

export const STATUS_TONE: Record<AppointmentView['status'], BadgeTone> = {
  CONFIRMED: 'brand',
  COMPLETED: 'success',
  NO_SHOW: 'danger',
  CANCELLED: 'neutral',
  PENDING: 'warning',
  DECLINED: 'neutral',
  EXPIRED: 'neutral',
};

/** Tons dos avatares com iniciais: variam por paciente, sem significar nada. */
const AVATARS = [
  'bg-brand-100 text-brand-800',
  'bg-sky-100 text-sky-900',
  'bg-rose-100 text-rose-900',
  'bg-emerald-100 text-emerald-900',
  'bg-amber-100 text-amber-900',
];

export function avatarTone(seed: string): string {
  let h = 0;
  for (const ch of seed) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return AVATARS[h % AVATARS.length]!;
}

/** Linha de sessão: horário, avatar, paciente, modalidade e situação. */
export function SessionRow({
  appointment,
  timezone,
  showDay,
}: {
  appointment: AppointmentView;
  timezone: string;
  showDay?: boolean;
}) {
  const name = contactLabel(appointment.contact);
  return (
    <li className="flex items-center gap-3 py-3">
      <div className={showDay ? 'w-24 shrink-0 text-sm tabular-nums' : 'w-14 shrink-0 text-sm tabular-nums'}>
        <p className="font-semibold text-stone-900">{formatTime(appointment.scheduledAt, timezone)}</p>
        {showDay && (
          <p className="text-xs text-stone-500">{formatShortDay(appointment.scheduledAt, timezone)}</p>
        )}
      </div>
      <span
        aria-hidden="true"
        className={`flex size-10 shrink-0 items-center justify-center rounded-full text-sm font-semibold ${avatarTone(name)}`}
      >
        {initials(name)}
      </span>
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-semibold text-stone-900">{name}</p>
        <p className="text-[13px] text-stone-500">
          {appointment.modality === 'ONLINE' ? 'Online' : 'Presencial'}
        </p>
      </div>
      <Badge tone={STATUS_TONE[appointment.status]}>{STATUS_LABEL[appointment.status]}</Badge>
    </li>
  );
}
