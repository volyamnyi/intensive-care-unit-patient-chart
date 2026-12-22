import { expect, type Locator, type Page } from '@playwright/test';

/** Wait for the rendered date window to change before considering another click. */
export async function revealPrescriptionDay(page: Page, target: Locator) {
  const next = page.getByRole('button', { name: 'Наступні дні призначень' });
  const firstDate = page.getByRole('table').filter({ hasText: 'Препарат / Метод' })
    .locator('th[data-date]').first();
  await expect(firstDate).toBeVisible();
  while (!(await target.isVisible()) && await next.isEnabled()) {
    const previous = await firstDate.getAttribute('data-date');
    await next.click();
    await expect(firstDate).not.toHaveAttribute('data-date', previous!);
  }
  await expect(target).toBeVisible();
}
