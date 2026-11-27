import { prototypeClinicalSections, visibleSectionFields, type PrototypeSections } from './prototypeClinicalSections';

/** Both archive and report read this frozen data, never the current draft. */
export function PrototypeClinicalSnapshot({ sections, patientId }: {
  sections: PrototypeSections;
  patientId: string;
}) {
  return (
    <div className="space-y-2">
      {prototypeClinicalSections.map(section => {
        const data = sections[section.id];
        return (
          <section key={section.id} className="space-y-1 border-t pt-2">
            <h4 className="font-medium">{section.title}</h4>
            {data.mode === 'none' ? <p className="whitespace-pre-wrap break-words">{data.absenceReason}</p> : <>
              {section.id === 'tasks' && <p>taskId: {patientId}-TASK-1 (демо)</p>}
              <dl className="space-y-1">
                {visibleSectionFields(section.id, data).map(field => (
                  <div key={field.key}>
                    <dt>{field.label}</dt>
                    <dd className="whitespace-pre-wrap break-words">{field.options
                      ? field.options.find(option => option.value === data.values[field.key])?.label ?? 'Не вказано'
                      : data.values[field.key]}</dd>
                  </div>
                ))}
              </dl>
            </>}
          </section>
        );
      })}
    </div>
  );
}
