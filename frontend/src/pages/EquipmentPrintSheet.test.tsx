import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { render } from '@testing-library/react';
import EquipmentPrintSheet from './EquipmentPrintSheet';
import { blankLineCount, isLongSheet, spareLineFor } from '../equipment/printSheet';
import type { EquipmentSheet } from '../equipment/checkSheet';

// Vitest's CSS pipeline returns an empty string for `?raw`; read the file from
// disk so the print contract is asserted against the real stylesheet.
const printCss = readFileSync(resolve(import.meta.dirname, 'equipment-print.css'), 'utf8');

function sheet(overrides: Partial<EquipmentSheet> = {}): EquipmentSheet {
  return {
    id: '52800000-0000-4000-8000-000000000001',
    location: '612 кабінет',
    inspector: 'Інспектор',
    kind: 'weekly',
    time: '10.12.2026 09:00',
    revision: 0,
    items: [],
    ...overrides,
  };
}

function items(count: number) {
  return Array.from({ length: count }, (_, index) => ({
    id: 100 + index,
    name: `Позиція ${index + 1}`,
    ok: index % 2 === 0,
    note: null,
  }));
}

function blankFirstCells(container: HTMLElement): string[] {
  return Array.from(container.querySelectorAll('tr[data-blank="true"]')).map(
    (row) => row.querySelector('td')?.textContent ?? '',
  );
}

describe('spare lines', () => {
  it('keeps the four archive exceptions and their numbering mode', () => {
    expect(spareLineFor(sheet({ location: '612 кабінет' }))).toEqual({ rows: 4, numbered: true });
    expect(spareLineFor(sheet({ location: '712 кабінет' }))).toEqual({ rows: 6, numbered: true });
    expect(spareLineFor(sheet({ location: '717 кабінет' }))).toEqual({ rows: 6, numbered: false });
    expect(spareLineFor(sheet({ location: '617 кабінет' }))).toEqual({ rows: 7, numbered: false });
    expect(spareLineFor(sheet({ location: '813 кабінет' }))).toBeNull();
    expect(spareLineFor(sheet({ location: '612 кабінет', kind: 'extra' }))).toBeNull();
  });

  it('adds only the missing rows for weekly checks', () => {
    expect(blankLineCount(sheet({ location: '612 кабінет', items: [] }))).toBe(4);
    expect(blankLineCount(sheet({ location: '612 кабінет', items: items(2) }))).toBe(2);
    expect(blankLineCount(sheet({ location: '612 кабінет', items: items(4) }))).toBe(0);
    expect(blankLineCount(sheet({ location: '612 кабінет', items: items(7) }))).toBe(0);
    expect(blankLineCount(sheet({ location: '612 кабінет', kind: 'extra', items: [] }))).toBe(0);
    expect(blankLineCount(sheet({ location: '813 кабінет', items: [] }))).toBe(0);
  });
});

describe('EquipmentPrintSheet', () => {
  it('renders the form with both provided images and the heading/code', () => {
    const { container } = render(<EquipmentPrintSheet sheet={sheet()} />);
    expect(container.querySelector('.paper-heading')).toBeInTheDocument();
    expect(container.querySelector('.paper-contacts')).toBeInTheDocument();
    expect(container.textContent).toContain('Форма ЗП-СОП-14-14/05');
    expect(container.textContent).toContain('Дата: 10.12.2026');
    expect(container.textContent).toContain('Час: 09:00');
    expect(container.textContent).toContain('612 кабінет');
  });

  it('numbers four and six blank rows and leaves six and seven blank unnumbered', () => {
    const numberedFour = render(<EquipmentPrintSheet sheet={sheet({ location: '612 кабінет' })} />);
    expect(blankFirstCells(numberedFour.container)).toEqual(['1', '2', '3', '4']);
    numberedFour.unmount();

    const numberedSix = render(<EquipmentPrintSheet sheet={sheet({ location: '712 кабінет' })} />);
    expect(blankFirstCells(numberedSix.container)).toEqual(['1', '2', '3', '4', '5', '6']);
    numberedSix.unmount();

    const unnumberedSix = render(<EquipmentPrintSheet sheet={sheet({ location: '717 кабінет' })} />);
    expect(blankFirstCells(unnumberedSix.container)).toEqual(Array(6).fill('\u00A0'));
    unnumberedSix.unmount();

    const unnumberedSeven = render(<EquipmentPrintSheet sheet={sheet({ location: '617 кабінет' })} />);
    expect(blankFirstCells(unnumberedSeven.container)).toEqual(Array(7).fill('\u00A0'));
  });

  it('continues numbering after inspected positions and never adds blanks to extra checks', () => {
    const weekly = render(<EquipmentPrintSheet sheet={sheet({ items: items(2) })} />);
    expect(blankFirstCells(weekly.container)).toEqual(['3', '4']);
    weekly.unmount();

    const extra = render(<EquipmentPrintSheet sheet={sheet({ kind: 'extra', items: [] })} />);
    expect(blankFirstCells(extra.container)).toEqual([]);
  });

  it('puts both checks in the right columns and never prints the defect note', () => {
    const { container } = render(
      <EquipmentPrintSheet
        sheet={sheet({
          items: [
            { id: 1, name: 'Справна', ok: true, note: null },
            { id: 2, name: 'Несправна', ok: false, note: 'Не тримає' },
          ],
        })}
      />,
    );
    const rows = container.querySelectorAll('tbody tr:not([data-blank="true"])');
    expect(rows).toHaveLength(2);
    expect(rows[0].querySelectorAll('td')[2].textContent).toBe('✓');
    expect(rows[0].querySelectorAll('td')[3].textContent).toBe('');
    expect(rows[1].querySelectorAll('td')[2].textContent).toBe('');
    expect(rows[1].querySelectorAll('td')[3].textContent).toBe('✓');
    expect(container.textContent).not.toContain('Не тримає');
  });

  it('prints the actual inspector as ПІП and leaves the signature line empty', () => {
    const { container } = render(<EquipmentPrintSheet sheet={sheet()} />);
    expect(container.querySelector('.paper-sign span')?.textContent).toBe('Інспектор');
    expect(container.querySelector('.paper-sign i')?.textContent).toBe('');
    expect(container.textContent).toContain('Перевірку здійснив/ла:');
    expect(container.textContent).toContain('Підпис');
  });

  it('switches to the compact paper-long mode at 20 positions and stays stable above it', () => {
    expect(isLongSheet(sheet({ items: items(19) }))).toBe(false);
    expect(isLongSheet(sheet({ items: items(20) }))).toBe(true);
    expect(isLongSheet(sheet({ items: items(22) }))).toBe(true);
    expect(isLongSheet(sheet({ items: items(60) }))).toBe(true);

    const normal = render(<EquipmentPrintSheet sheet={sheet({ items: items(19), location: '813 кабінет' })} />);
    expect(normal.container.querySelector('.equipment-paper')?.className).toBe('equipment-paper');
    normal.unmount();

    const compact = render(<EquipmentPrintSheet sheet={sheet({ items: items(22), location: '813 кабінет' })} />);
    expect(compact.container.querySelector('.equipment-paper')?.className).toBe(
      'equipment-paper paper-long',
    );
    expect(compact.container.querySelectorAll('tbody tr')).toHaveLength(22);
    expect(blankFirstCells(compact.container)).toEqual([]);
  });

  it('keeps every row for a long inventory without an empty trailing sheet', () => {
    const { container } = render(
      <EquipmentPrintSheet sheet={sheet({ items: items(60), location: '813 кабінет' })} />,
    );
    expect(container.querySelectorAll('tbody tr')).toHaveLength(60);
    expect(container.querySelectorAll('tr[data-blank="true"]')).toHaveLength(0);
  });
});

describe('print CSS contract', () => {
  it('isolates the print set from the screen and uses a named A4 portrait page', () => {
    expect(printCss).toContain('.equipment-print-set {display:none}');
    expect(printCss).toContain('@page equipment-check {size:A4 portrait;margin:0}');
    expect(printCss).toContain('html:has(.equipment-print-set) {page:equipment-check}');
    expect(printCss).toContain(
      '.equipment:has(.equipment-print-set)>:not(.equipment-print-set):not(.equipment-journal)',
    );
    expect(printCss).toContain(
      '.equipment-journal:has(.equipment-print-set)>:not(.equipment-print-set)',
    );
    expect(printCss).toContain('.equipment-paper + .equipment-paper {break-before:page}');
    expect(printCss).toContain('.equipment-paper tr,.paper-sign {break-inside:avoid}');
    expect(printCss).not.toMatch(/@page\s*\{/);
  });
});