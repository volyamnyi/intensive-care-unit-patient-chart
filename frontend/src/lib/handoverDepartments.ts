/**
 * Fixed MIS departments of the shift-handover module.
 *
 * Production always has exactly these two MIS departments, so the administrator
 * picks a department from a list instead of typing a free-form name and MIS id.
 */
export const HANDOVER_MIS_DEPARTMENTS = [
  { misDepartmentId: 19, name: 'Хірургія' },
  { misDepartmentId: 37, name: 'Реабілітація' },
] as const;

export type HandoverMisDepartment = (typeof HANDOVER_MIS_DEPARTMENTS)[number];
