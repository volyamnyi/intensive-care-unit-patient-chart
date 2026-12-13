import heading from '../assets/equipment/print-heading.png';
import contacts from '../assets/equipment/print-contacts.png';
import type { EquipmentSheet } from '../equipment/checkSheet';
import { blankLineCount, isLongSheet, spareLineFor } from '../equipment/printSheet';
import './equipment-print.css';

/**
 * Paper form ЗП-СОП-14-14/05. The heading and contacts are the two provided
 * PNGs in `src/assets/equipment/` (279x56 and 334x83), not redrawn.
 */

export default function EquipmentPrintSheet({ sheet }: { sheet: EquipmentSheet }) {
  const [date, time] = sheet.time.split(' ');
  const spare = spareLineFor(sheet);
  const blanks = blankLineCount(sheet);
  return (
    <section
      className={isLongSheet(sheet) ? 'equipment-paper paper-long' : 'equipment-paper'}
      data-check-id={sheet.id}
      data-revision={sheet.revision}
    >
      <img className="paper-heading" src={heading} alt="" />
      <h2>
        Чек-лист
        <br />
        належного функціонування медичного обладнання
        <br />
        відділення «Центр реабілітації»
      </h2>
      <p className="paper-code">Форма ЗП-СОП-14-14/05</p>
      <p>Дата: {date}</p>
      <p>Час: {time}</p>
      <table>
        <colgroup>
          <col className="paper-number" />
          <col />
          <col className="paper-yes" />
          <col className="paper-no" />
        </colgroup>
        <thead>
          <tr>
            <th rowSpan={2}>№</th>
            <th rowSpan={2}>
              Назва медичного обладнання
              <br />
              {sheet.location}
            </th>
            <th colSpan={2}>справність</th>
          </tr>
          <tr>
            <th>так</th>
            <th>ні</th>
          </tr>
        </thead>
        <tbody>
          {sheet.items.map((item, index) => (
            <tr key={item.id}>
              <td>{index + 1}</td>
              <td>{item.name}</td>
              <td>{item.ok ? '✓' : ''}</td>
              <td>{item.ok ? '' : '✓'}</td>
            </tr>
          ))}
          {Array.from({ length: blanks }, (_, index) => (
            <tr key={`blank-${index}`} data-blank="true">
              {/* A non-breaking space keeps an unnumbered row from collapsing
                  to zero height in print (the archive used a plain space). */}
              <td>{spare?.numbered ? sheet.items.length + index + 1 : '\u00A0'}</td>
              <td />
              <td />
              <td />
            </tr>
          ))}
        </tbody>
      </table>
      <div className="paper-sign">
        <p>Перевірку здійснив/ла:</p>
        <div>
          ПІП <span>{sheet.inspector}</span>
          <label>
            Підпис <i />
          </label>
        </div>
      </div>
      <img className="paper-contacts" src={contacts} alt="" />
    </section>
  );
}