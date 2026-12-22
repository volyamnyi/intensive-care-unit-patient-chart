import { useEffect, useMemo, useState } from 'react';
import { prostheticsOrderApi } from '@/api/prosthetics';
import { localNumber, matchedNumber, type OrderReference } from './orderNumber';

// Older orders have only the internal MIS key. Group lookups by patient and
// limit concurrent requests when a dashboard contains many historical rows.
export function useOrderNumbers(orders?: readonly OrderReference[] | null) {
  const [numbers, setNumbers] = useState<Map<string, string>>(() => new Map());
  useEffect(() => {
    const groups = new Map<string, OrderReference[]>();
    for (const order of orders ?? []) {
      const { patientId, orderNumber } = order;
      if (!patientId || localNumber(order) || !orderNumber?.startsWith('MIS-' + patientId + '-')) continue;
      const group = groups.get(patientId) ?? [];
      group.push(order);
      groups.set(patientId, group);
    }
    if (!groups.size) return;
    const controller = new AbortController();
    const queue = groups.entries();
    async function load() {
      for (const [patientId, group] of queue) {
        if (controller.signal.aborted) return;
        try {
          const { data } = await prostheticsOrderApi.listMisDocuments(patientId, controller.signal);
          if (controller.signal.aborted) return;
          const found = new Map<string, string>();
          for (const order of group) {
            const value = matchedNumber(order, data);
            if (value && order.orderNumber) found.set(order.orderNumber, value);
          }
          if (found.size) setNumbers(previous => new Map([...previous, ...found]));
        } catch {
          // An unavailable patient must not block the rest of the list.
        }
      }
    }
    for (let i = 0; i < Math.min(groups.size, 3); i++) void load();
    return () => controller.abort();
  }, [orders]);

  return useMemo(() => (order?: OrderReference | null) => {
    if (!order) return null;
    return localNumber(order) ?? (order.patientId && order.orderNumber?.startsWith('MIS-' + order.patientId + '-')
      ? numbers.get(order.orderNumber) ?? null : null);
  }, [numbers]);
}

export function useOrderNumber(order?: OrderReference | null) {
  const patientId = order?.patientId ?? null;
  const orderNumber = order?.orderNumber ?? null;
  const misOrderNumber = order?.misOrderNumber;
  const rows = useMemo(() => [{ patientId, orderNumber, misOrderNumber }],
    [patientId, orderNumber, misOrderNumber]);
  return useOrderNumbers(rows)(order);
}
