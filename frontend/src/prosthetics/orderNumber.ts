import type { MisOrderDocument } from './types';

export function documentNumber(doc?: MisOrderDocument | null): string | null {
  const number = doc?.orderNumber?.trim();
  if (!number || number.startsWith('MIS-')) return null;
  if (/^\?\?-\d{2}-\d+-\d+$/.test(number)) {
    if (doc?.documentTemplateId === 120) return 'ПВ' + number.slice(2);
    if (doc?.documentTemplateId === 121) return 'ПН' + number.slice(2);
    return null;
  }
  return number;
}

export interface OrderReference {
  patientId: string | null;
  orderNumber: string | null;
  misOrderNumber?: string | null;
}

export function localNumber(order?: OrderReference | null) {
  return order?.misOrderNumber?.trim() || (order?.orderNumber?.startsWith('MIS-')
    ? null : order?.orderNumber?.trim() || null);
}

export function matchedNumber(order: OrderReference, docs: MisOrderDocument[]) {
  const { patientId, orderNumber } = order;
  if (!patientId) return null;
  return documentNumber(docs.find((doc) =>
    doc.documentId != null && orderNumber === 'MIS-' + patientId + '-' + doc.documentId &&
    (doc.patientId == null || String(doc.patientId) === patientId)
  ));
}
