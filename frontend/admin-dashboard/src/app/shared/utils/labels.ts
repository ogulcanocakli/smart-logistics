/** "READY_FOR_SHIPMENT" -> "Ready for shipment" */
export function humanize(value: string | undefined | null): string {
  if (!value) {
    return '';
  }
  const text = value.replace(/_/g, ' ').toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export type Tone = 'neutral' | 'info' | 'success' | 'warn' | 'danger';

/** Durum -> (renk tonu, ikon). Renk TEK basina anlam tasimaz: her zaman metin + ikon da gosterilir. */
export function statusStyle(status: string): { tone: Tone; icon: string } {
  switch (status) {
    case 'DELIVERED':
    case 'COMPLETED':
    case 'ACTIVE':
    case 'SENT':
    case 'RELEASED':
      return { tone: 'success', icon: 'check_circle' };
    case 'FAILED':
    case 'CANCELLED':
    case 'INACTIVE':
      return { tone: 'danger', icon: 'cancel' };
    case 'CANCELLATION_PENDING':
    case 'COMPENSATING':
    case 'MAINTENANCE':
      return { tone: 'warn', icon: 'warning' };
    case 'SHIPPED':
    case 'DISPATCHED':
      return { tone: 'info', icon: 'local_shipping' };
    case 'CONFIRMED':
    case 'READY':
    case 'READY_FOR_SHIPMENT':
    case 'PREPARING':
    case 'RUNNING':
      return { tone: 'info', icon: 'autorenew' };
    default:
      return { tone: 'neutral', icon: 'schedule' };
  }
}
