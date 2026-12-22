import type { FlowInstance, PauseCategory } from './types';

type Reason = { value: PauseCategory; label: string };

const upperReasons: Reason[] = [
  { value: 'FAMILY_CIRCUMSTANCES', label: 'Сімейні обставини пацієнта' },
  { value: 'MEDICAL_CONTRAINDICATIONS', label: 'Медичні протипокази' },
  { value: 'VLC_PASSING', label: 'Проходження пацієнтом ВЛК' },
  { value: 'PROSTHETIST_ABSENCE', label: 'Відсутність протезиста-ортезиста (відрядження / лікарняний)' },
  { value: 'OTHER', label: 'Інше' },
];

const defaultReasons: Reason[] = [
  { value: 'OPERATIVE_INTERVENTION', label: 'Оперативне втручання у пацієнта' },
  { value: 'VLC_PASSING', label: 'Проходження ВЛК' },
  { value: 'WENT_ABROAD', label: 'Поїхав за кордон' },
  { value: 'REAMPUTATION', label: 'Реампутація' },
];

export function pauseReasons(name: string | null) {
  return name === 'TP-UL-01' || name === 'TP-UL-02'
    ? { options: upperReasons, initial: null }
    : { options: defaultReasons, initial: defaultReasons[0].value };
}

export function pauseDescription(instance: FlowInstance) {
  const { pauseCategory, pauseNote, templateName } = instance;
  if (pauseCategory === 'OTHER' && pauseNote) return 'Інше — ' + pauseNote;
  // Existing pauses can still carry a category removed from the menu.
  return pauseReasons(templateName).options.find(reason => reason.value === pauseCategory)?.label
    ?? defaultReasons.find(reason => reason.value === pauseCategory)?.label;
}
