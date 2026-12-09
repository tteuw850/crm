import assert from 'node:assert/strict';
import { test } from 'node:test';
import { backendIsUp, requestJson, HttpError } from '../../services/backend-http.ts';

process.env.CRM_BFF_BACKEND='http://127.0.0.1:8181';
const reply = (body, status = 200) => async () => new Response(JSON.stringify(body), { status });
test('UP contract, URL, GET, no-cache and timeout signal', async () => {
  let called = false;
  assert.equal(await backendIsUp(async (url, init) => {
    called = true;
    assert.equal(url, 'http://127.0.0.1:8181/actuator/health');
    assert.equal(init.method, 'GET');
    assert.equal(init.cache, 'no-store');
    assert.equal(init.redirect, 'error');
    assert.ok(init.signal instanceof AbortSignal);
    return reply({ status: 'UP' })();
  }), true);
  assert.equal(called, true);
});
test('DOWN is not connected', async () => assert.equal(await backendIsUp(reply({ status: 'DOWN' })), false));
test('invalid shape is not connected', async () => assert.equal(await backendIsUp(reply({ status: 'up' })), false));
test('HTTP failure is not connected even if body says UP', async () => assert.equal(await backendIsUp(reply({ status: 'UP' }, 503)), false));
test('malformed JSON is not connected', async () => assert.equal(await backendIsUp(async () => new Response('bad')), false));
test('network failure is not connected', async () => assert.equal(await backendIsUp(async () => { throw new Error('offline'); }), false));
test('timeout is not connected', async () => {
  let aborted = false;
  assert.equal(await backendIsUp(async (_url, init) => {
    await new Promise((_, reject) => {
      const timer = setTimeout(() => reject(new Error('timeout test failed')), 5000);
      init.signal.addEventListener('abort', () => { aborted = true; clearTimeout(timer); reject(init.signal.reason); }, { once: true });
    });
  }), false);
  assert.equal(aborted, true);
});
test('typed HTTP error', async () => {
  await assert.rejects(requestJson('/actuator/health', reply({}, 403)), e => e instanceof HttpError && e.status === 403);
});
test('reject external or non-API path before requesting', async () => {
  let calls = 0;
  for (const path of ['https://example.com', '//example.com/api/v1/test', '/api/v1/../../private']) {
    await assert.rejects(requestJson(path, async () => { calls++; return reply({})(); }));
  }
  assert.equal(calls, 0);
});
