import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';

/** index.css `?raw` comes back empty through the Vitest CSS pipeline — read it. */
function readIndexCss(): string {
  return readFileSync(resolve(import.meta.dirname, '../../../index.css'), 'utf8');
}

const s = readIndexCss();

/** Extract the body of a CSS block by scanning braces from `from`. */
function block(selectorStart: string, source: string = s): string {
  const i = source.indexOf(selectorStart);
  expect(i, `selector not found: ${selectorStart}`).toBeGreaterThanOrEqual(0);
  const open = source.indexOf('{', i);
  let depth = 0;
  for (let j = open; j < source.length; j++) {
    if (source[j] === '{') depth++;
    else if (source[j] === '}') { depth--; if (depth === 0) return source.slice(open + 1, j); }
  }
  throw new Error(`unterminated block: ${selectorStart}`);
}

describe('#475 whole-row blood-component blink — CSS contract', () => {
  it('defines @keyframes prescriptionRowBlink', () => {
    expect(s).toContain('@keyframes prescriptionRowBlink');
    const kb = block('@keyframes prescriptionRowBlink');
    expect(kb).toContain('opacity');
    // ~1s cycle, 50% duty, <=3 flashes/sec
    expect(kb).not.toContain('0.1s');
  });

  it('animation is on a per-cell ::before overlay, not on <tr> background', () => {
    expect(s).toContain('.prescription-row--blood-component td::before');
    const before = block('.prescription-row--blood-component td::before');
    expect(before).toContain('content');
    expect(before).toMatch(/position:\s*absolute/);
    expect(before).toMatch(/inset:\s*0/);
    expect(before).toMatch(/pointer-events:\s*none/);
    expect(before).toContain('background-color: var(--prescription-blood-component-blink)');
    expect(before).toMatch(/z-index:\s*1\b/);
    expect(before).toMatch(/animation:\s*prescriptionRowBlink\s+1s\s+steps\(1,\s*end\)\s+infinite/);
    // NOT naive tr background animation
    expect(s).not.toMatch(/\.prescription-row--blood-component\s*\{\s*animation/);
  });

  it('cells are positioned so the overlay covers the full cell; content above; no layout shift; no !important on background-color', () => {
    const tdBlock = block('.prescription-row--blood-component td');
    expect(tdBlock).toMatch(/position:\s*relative/);
    expect(tdBlock).toMatch(/isolation:\s*isolate/);
    // does not force background-color
    expect(tdBlock).not.toContain('background-color');
    // whole block: no !important background-color anywhere in my rules
    const myRules = s.slice(s.indexOf('@keyframes prescriptionRowBlink'));
    expect(myRules).not.toMatch(/background-color:[^;]*!important/);
    expect(myRules).not.toMatch(/background-color\s*!important/);
    // content-above rule present and does not set position (absolute form intact)
    expect(s).toContain('.prescription-row--blood-component td > *');
  });

  it('defines the token in light AND dark', () => {
    expect(s).toContain('--prescription-blood-component-blink:');
    expect(s).toContain('--prescription-blood-component-static:');
    // dark override exists (token re-declared inside .dark)
    const dark = block('.dark');
    expect(dark).toContain('--prescription-blood-component-blink');
    expect(dark).toContain('--prescription-blood-component-static');
  });

  it('honors prefers-reduced-motion: no infinite animation; meaning retained (static tint + class + data-*)', () => {
    const reduceIdx = s.indexOf('@media (prefers-reduced-motion: reduce)', s.indexOf('@keyframes prescriptionRowBlink'));
    expect(reduceIdx).toBeGreaterThan(0);
    const reduceBlock = s.slice(reduceIdx, reduceIdx + 800);
    expect(reduceBlock).toContain('.prescription-row--blood-component td::before');
    expect(reduceBlock).toMatch(/animation:\s*none/);
    expect(reduceBlock).toContain('opacity: 1');
    expect(reduceBlock).toContain('var(--prescription-blood-component-static)');
  });

  it('does not break the existing global reduced-motion gate or interaction rules', () => {
    expect(s).toContain('[data-active-pair="true"]');
    expect(s).toContain('@keyframes interactionAlertIn');
    expect(s).toContain('@media (forced-colors: active)');
    // existing animation keyframes still present
    expect(s).toContain('@keyframes pulse');
    expect(s).toContain('@keyframes checkPop');
  });
});
