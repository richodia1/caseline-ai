import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import { chromium } from 'playwright';

const url = process.env.CASELINE_TEST_URL || 'http://127.0.0.1:8280';
const directory = new URL('../../.local/screenshots/', import.meta.url);
await fs.mkdir(directory, {recursive:true});
const browser = await chromium.launch({headless:true, ...(process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ? {executablePath:process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH} : {})});
const problems = [];
try {
  for (const viewport of [{width:1440,height:1000},{width:390,height:844}]) {
    const context = await browser.newContext({viewport});
    const page = await context.newPage();
    page.on('pageerror', error => problems.push(error.message));
    await page.goto(url);
    await page.getByLabel('Username', {exact:true}).fill('operator');
    await page.getByLabel('Password', {exact:true}).fill(process.env.CASELINE_TEST_PASSWORD || 'practice-only-change-me');
    await page.getByRole('button', {name:'Sign in', exact:true}).click();
    await page.getByRole('heading',{name:'Cases',exact:true}).waitFor();
    await page.getByRole('button',{name:'Open CL-1006',exact:true}).click();
    await page.getByRole('heading',{name:'Recorded evidence',exact:true}).waitFor();
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false, 'Page must not overflow horizontally');
    await page.screenshot({path:new URL(`cases-${viewport.width}.png`,directory).pathname,fullPage:true});
    await page.getByRole('button',{name:'Assistant',exact:true}).click();
    await page.getByRole('button',{name:'What is the latest case?',exact:true}).click();
    await page.locator('.message.assistant').filter({hasText:'CL-1006'}).waitFor();
    await page.getByLabel('Message CaseLine').fill('How many confirmed fraud cases came from ATM this year?');
    await page.getByRole('button',{name:'Send message',exact:true}).click();
    await page.locator('.message.assistant').filter({hasText:'analyst-confirmed fraud cases'}).waitFor();
    if (process.env.CASELINE_TEST_MUTATIONS === 'true' && viewport.width === 1440) {
      await page.getByLabel('Message CaseLine').fill('Escalate CL-1006');
      await page.getByRole('button',{name:'Send message',exact:true}).click();
      await page.getByRole('button',{name:'Confirm escalation',exact:true}).click();
      await page.locator('.message.assistant').filter({hasText:'is now in the Fraud Operations review queue'}).waitFor();
    }
    await page.screenshot({path:new URL(`assistant-${viewport.width}.png`,directory).pathname,fullPage:true});
    await page.getByRole('button',{name:'Audit trail',exact:true}).click();
    await page.getByRole('heading',{name:'Recent activity',exact:true}).waitFor();
    assert.ok(await page.locator('.audit-row').count() > 0);
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false);
    await page.screenshot({path:new URL(`audit-${viewport.width}.png`,directory).pathname,fullPage:true});
    await page.getByRole('button',{name:'Sign out',exact:true}).filter({visible:true}).click();
    await page.getByRole('heading',{name:'Sign in',exact:true}).waitFor();
    await context.close();
    console.log(`PASS ${viewport.width}px: login, evidence, assistant, counts, audit, logout, no page overflow`);
  }
  assert.deepEqual(problems, []);
} finally { await browser.close(); }
