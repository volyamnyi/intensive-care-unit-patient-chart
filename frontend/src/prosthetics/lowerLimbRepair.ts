import type { MisOrderDocument, ProstheticsDraft } from './types';

/** MIS document template id for «Замовлення на ремонт ( нижні кінцівки )». */
export const LOWER_LIMB_REPAIR_TEMPLATE_ID = 346;
export const LOWER_LIMB_REPAIR_TITLE = 'Замовлення на ремонт нижніх кінцівок';

export function isLowerLimbRepairDocument(
  doc: Pick<MisOrderDocument, 'documentTemplateId'> | null | undefined,
): boolean {
  return doc?.documentTemplateId === LOWER_LIMB_REPAIR_TEMPLATE_ID;
}

export function isLowerLimbRepairDraft(
  draft: Pick<ProstheticsDraft, 'misDocumentTemplateId'>,
): boolean {
  return draft.misDocumentTemplateId != null
    && String(draft.misDocumentTemplateId).trim() === String(LOWER_LIMB_REPAIR_TEMPLATE_ID);
}
