import { EQUIPMENT_ENABLED } from './featureGate';

export interface EquipmentCapabilities {
  visible: boolean;
  canCheck: boolean;
  canHistory: boolean;
  canManage: boolean;
  canCorrect: boolean;
}

/**
 * Single capability computation shared by the selector card, the protected
 * route guard and the page tabs. HISTORY supports filling checklists;
 * CORRECT without HISTORY grants nothing; MANAGE alone opens inventory and
 * schedule but never the checklist catalogue.
 */
export function equipmentCapabilities(
  hasRole: (role: string) => boolean,
  hasPermission: (permission: string) => boolean,
): EquipmentCapabilities {
  if (!EQUIPMENT_ENABLED) {
    return { visible: false, canCheck: false, canHistory: false, canManage: false, canCorrect: false };
  }
  const admin = hasRole('ADMINISTRATOR');
  const check = admin || hasPermission('EQUIPMENT_CHECK') || hasPermission('EQUIPMENT_HISTORY');
  const history = admin || hasPermission('EQUIPMENT_HISTORY');
  const manage = admin || hasPermission('EQUIPMENT_MANAGE');
  const correct = admin || (hasPermission('EQUIPMENT_CORRECT') && hasPermission('EQUIPMENT_HISTORY'));
  return {
    visible: check || history || manage,
    canCheck: check,
    canHistory: history,
    canManage: manage,
    canCorrect: correct,
  };
}