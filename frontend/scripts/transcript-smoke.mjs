import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import { chromium } from 'playwright';

// UI-only fixtures: no Twilio call, model request or real case mutation is made.
const url = process.env.CASELINE_TEST_URL || 'http://127.0.0.1:8280';
const directory = new URL('../../.local/screenshots/', import.meta.url);
await fs.mkdir(directory, { recursive: true });
const browser = await chromium.launch({ headless: true, ...(process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH
  ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH } : {}) });
const errors = [];
function deferred() {
  let resolve;
  const promise = new Promise(done => { resolve = done; });
  return { promise, resolve };
}
async function within(promise) {
  let timer;
  try {
    return await Promise.race([promise, new Promise((_, reject) => {
      timer = setTimeout(() => reject(new Error('Timed out waiting for the test request')), 10000);
    })]);
  } finally { clearTimeout(timer); }
}

try {
  for (const viewport of [{ width: 1440, height: 1000 }, { width: 390, height: 844 }]) {
    const context = await browser.newContext({ viewport });
    const page = await context.newPage();
    page.setDefaultTimeout(10000);
    page.on('pageerror', error => errors.push(error.message));
    let phoneReads = 0, phoneWrites = 0, consoleWrites = 0, signedIn = true;
    let holdConsole = false, failPhone = false;
    const consoleRequested = deferred(), releaseConsole = deferred(), consoleFinished = deferred();
    const sessions = [
      { id: 'phone-fixture', transport: 'TWILIO', createdAt: '2026-12-28T12:00:00Z', turns: 2 },
      { id: 'console-fixture', transport: 'CONSOLE', createdAt: '2026-12-28T11:00:00Z', turns: 1 },
    ];
    const initial = [
      { id: 'm1', role: 'user', content: 'What is the latest case?', mode: 'LOCAL_REHEARSAL' },
      { id: 'm2', role: 'assistant', content: 'CL-1006: rapid ATM withdrawals after a PIN reset. Source EV-1006-A. A risk flag is not a confirmed fraud finding.', mode: 'LOCAL_REHEARSAL' },
    ];
    const updated = [...initial,
      { id: 'm3', role: 'user', content: 'Escalate this case', mode: 'LOCAL_REHEARSAL' },
      { id: 'm4', role: 'assistant', content: 'Escalate CL-1006 to the Fraud Operations review queue? No change has been made yet.', mode: 'LOCAL_REHEARSAL' },
    ];
    await page.route('**/api/**', async route => {
      const path = new URL(route.request().url()).pathname;
      const method = route.request().method();
      const respond = (data, status = 200) => route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(data) });
      if (path === '/api/v1/session') return respond({ username: signedIn ? 'operator' : '', canWrite: true,
        csrfToken: 'fixture-token', demo: true, aiMode: 'LOCAL_REHEARSAL', voiceEnabled: false });
      if (path === '/api/logout') { signedIn = false; return route.fulfill({ status: 204 }); }
      if (path === '/api/v1/cases') return respond([{ id: 'CL-1006', title: 'Synthetic ATM case',
        channel: 'ATM', amount: 1800, currency: 'GBP', status: 'OPEN', risk: 92,
        observedAt: '2026-12-28T12:00:00Z', evidence: [] }]);
      if (path === '/api/v1/audit') return respond([]);
      if (path === '/api/v1/conversations') return respond(method === 'GET' ? sessions : { id: 'console-new' });
      if (path === '/api/v1/conversations/phone-fixture/turns') {
        if (method === 'POST') { phoneWrites++; return respond({}, 409); }
        phoneReads++;
        if (failPhone) return respond({}, 404);
        return respond(phoneReads === 1 ? initial : updated);
      }
      if (path === '/api/v1/conversations/console-fixture/turns' && method === 'GET') {
        if (holdConsole) {
          consoleRequested.resolve();
          await releaseConsole.promise;
        }
        try { await respond([{ id: 'console-old', role: 'assistant', content: 'Historical console answer', mode: 'LOCAL_REHEARSAL' }]); }
        catch { /* The history request is deliberately aborted when selecting a new conversation. */ }
        finally { consoleFinished.resolve(); }
        return;
      }
      if (path === '/api/v1/conversations/console-new/turns' && method === 'POST') {
        consoleWrites++;
        return respond({ conversationId: 'console-new', text: 'New console answer', mode: 'LOCAL_REHEARSAL',
          sources: [], caseId: null, confirmationRequired: false });
      }
      errors.push(`Unexpected API request: ${method} ${path}`);
      return respond({}, 404);
    });
    try {
      await page.goto(url);
      await page.getByRole('button', { name: 'Assistant', exact: true }).click();
      await page.getByRole('button', { name: /Phone conversation/ }).click();
      await page.getByText('Phone transcript', { exact: true }).waitFor();
      await page.locator('.message.assistant').filter({ hasText: 'rapid ATM withdrawals' }).waitFor();
      assert.equal(await page.getByLabel('Message CaseLine').count(), 0);
      await page.locator('.message.assistant').filter({ hasText: 'No change has been made yet' }).waitFor();
      assert.ok(phoneReads >= 2, 'Phone transcript must refresh without another selection');
      assert.equal(await page.getByRole('button', { name: 'Confirm escalation', exact: true }).count(), 0);
      assert.equal(await page.getByText('Caller', { exact: true }).count(), 2);
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false);
      await page.screenshot({ path: new URL(`phone-transcript-${viewport.width}.png`, directory).pathname, fullPage: true });

      await page.getByRole('button', { name: 'Cases', exact: true }).click();
      const readsAfterLeaving = phoneReads;
      await page.waitForTimeout(3300);
      assert.equal(phoneReads, readsAfterLeaving, 'Phone history must stop polling outside Assistant');
      await page.getByRole('button', { name: 'Open CL-1006', exact: true }).click();
      await page.getByRole('button', { name: 'Discuss case', exact: true }).click();
      await page.getByText('New console answer', { exact: true }).waitFor();
      assert.equal(consoleWrites, 1, 'Discuss case must create a console conversation, not write to the selected phone history');
      assert.equal(phoneWrites, 0);

      holdConsole = true;
      await page.getByRole('button', { name: /Console conversation/ }).click();
      await within(consoleRequested.promise);
      await page.getByRole('button', { name: 'New conversation', exact: true }).click();
      releaseConsole.resolve();
      await within(consoleFinished.promise);
      await page.getByLabel('Message CaseLine').fill('latest case');
      await page.getByRole('button', { name: 'Send message', exact: true }).click();
      await page.getByText('New console answer', { exact: true }).waitFor();
      assert.equal(await page.getByText('Historical console answer', { exact: true }).count(), 0,
        'A late history response must not overwrite a new conversation');
      assert.equal(consoleWrites, 2);
      assert.equal(phoneWrites, 0);

      failPhone = true;
      await page.getByRole('button', { name: /Phone conversation/ }).click();
      await page.getByRole('alert').filter({ hasText: 'no longer available' }).waitFor();
      const readsAfterMissing = phoneReads;
      await page.waitForTimeout(3300);
      assert.equal(phoneReads, readsAfterMissing, 'A deleted transcript must not keep polling');
      await page.getByRole('button', { name: 'Sign out', exact: true }).filter({ visible: true }).click();
      await page.getByRole('heading', { name: 'Sign in', exact: true }).waitFor();
      assert.equal(await page.locator('.message').count(), 0);
      console.log(`PASS ${viewport.width}px: auto-refresh, read-only phone transcript, stale-response cancellation, separate console send, missing-history handling, logout`);
    } finally {
      releaseConsole.resolve();
      await context.close();
    }
  }
  assert.deepEqual(errors, []);
} finally { await browser.close(); }
