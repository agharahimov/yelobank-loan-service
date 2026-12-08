import { randomBytes, randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';

test('customer registers, submits a loan and retrieves it after reload', async ({ page }) => {
  const suffix = randomUUID().replaceAll('-', '').slice(0, 12);
  const email = `customer-${suffix}@example.test`;
  const phone = `+99450${(BigInt('0x' + suffix) % 10_000_000n).toString().padStart(7, '0')}`;
  const password = randomBytes(24).toString('base64url');
  const purpose = `Synthetic browser application ${suffix}`;

  await page.goto('/#/register');
  await page.getByLabel('Full name').fill('Synthetic Browser Customer');
  await page.getByLabel('FIN code').fill('77' + suffix);
  await page.getByLabel('Phone').fill(phone);
  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password').fill('é'.repeat(37));
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByRole('alert')).toHaveText('Password must be at most 72 UTF-8 bytes.');

  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: 'Create account' }).click();
  await expect(page.getByText('Account created.')).toBeVisible();

  await page.getByLabel('Email address').fill(email);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page.getByRole('heading', { name: 'My loans.' })).toBeVisible();

  await page.getByRole('link', { name: 'New application' }).click();
  await page.getByLabel('Amount (AZN)').fill('1200');
  await page.getByLabel('Term (months)').fill('12');
  await page.getByLabel('Purpose').fill(purpose);
  await page.getByRole('button', { name: 'Submit application' }).click();
  await expect(page.getByRole('heading', { name: purpose })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Accept offer' })).toBeVisible();

  const id = new URL(page.url()).hash.split('/').at(-1);
  await page.goto('/loan/' + id);
  await expect(page.getByRole('heading', { name: purpose })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Loan offer' })).toBeVisible();
  await page.getByRole('button', { name: 'Sign out' }).click();
  await expect(page.getByRole('heading', { name: 'Welcome back.' })).toBeVisible();
});
