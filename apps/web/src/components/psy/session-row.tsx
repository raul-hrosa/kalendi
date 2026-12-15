import type { AppointmentView } from '@rhrosa/contracts';
import { Badge, type BadgeTone } from '@/components/ui/badge';
import { contactLabel, formatShortDay, formatTime } from '@/lib/format';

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

/** Linha de sessão: horário, paciente, modalidade e situação. */
export function SessionRow({
  appointment,
  timezone,
  showDay,
}: {
  appointment: AppointmentView;
  timezone: string;
  showDay?: boolean;
}) {
  return (
    <li className="flex items-center gap-3 py-2.5">
      <div className="w-16 shrink-0 text-sm tabular-nums">
        <p className="font-semibold text-stone-900">{formatTime(appointment.scheduledAt, timezone)}</p>
        {showDay && (
          <p className="text-xs text-stone-500">{formatShortDay(appointment.scheduledAt, timezone)}</p>
        )}
      </div>
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium text-stone-900">{contactLabel(appointment.contact)}</p>
        <p className="text-xs text-stone-500">
          {appointment.modality === 'ONLINE' ? 'Online' : 'Presencial'}
        </p>
      </div>
      <Badge tone={STATUS_TONE[appointment.status]}>{STATUS_LABEL[appointment.status]}</Badge>
    </li>
  );
}
