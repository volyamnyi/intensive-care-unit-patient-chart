import type { ReactNode } from 'react';
import { FileDown } from 'lucide-react';
import type { PrescriptionList } from '../../types/medication';

type Props = {
  lists: PrescriptionList[];
  children: (list: PrescriptionList) => ReactNode;
};

export default function PrescriptionListGroups({ lists, children }: Props) {
  const imported = lists.filter(list => list.imported);
  const local = lists.filter(list => !list.imported);

  return (
    <div className="flex flex-col gap-4">
      {local.length > 0 && <div className="flex flex-col gap-1">{local.map(children)}</div>}
      {imported.length > 0 && (
        <section
          aria-label="Імпортовані листки"
          className="rounded-2xl border border-sky-200 bg-sky-50/80 p-2 dark:border-sky-800 dark:bg-sky-950/30"
        >
          <h4 className="flex items-center gap-2 px-1 pb-2 pt-0.5 text-sm font-semibold text-sky-900 dark:text-sky-200">
            <FileDown aria-hidden="true" className="size-4" />
            Імпортовані листки
            <span className="ml-auto rounded-full bg-sky-100 px-2 text-xs leading-5 tabular-nums dark:bg-sky-900">
              {imported.length}
            </span>
          </h4>
          <div className="flex flex-col gap-1.5">{imported.map(children)}</div>
        </section>
      )}
    </div>
  );
}
