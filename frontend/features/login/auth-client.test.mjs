import assert from 'node:assert/strict';
import { test } from 'node:test';
import { createAuthClient, AuthFailure, retryDeadline } from './auth-client.ts';

const view = { id: '00000000-0000-4000-8000-000000000001', name: 'Fixture', email: 'fixture@example.test', status: 'ACTIVE', roleCode: 'MASTER', teamIds: [], capabilities: [] };
const json = (value, status = 200, headers = {}) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json', ...headers } });
function fixture(responses) {
  const calls = [];
  const client = createAuthClient(async (url, init) => {
    calls.push({ url, init });
    assert.ok(responses.length, 'unexpected request');
    const response = responses.shift();
    if (response instanceof Error) throw response;
    return response;
  });
  return { client, calls };
}
test('login CSRF, exact credentials, same-origin, then me', async () => {
  const { client, calls } = fixture([json({ csrfToken: 'fixture-csrf' }), json(view), json(view)]);
  assert.deepEqual(await client.login('fixture@example.test', ' password '), view);
  assert.deepEqual(calls.map(c => [c.url,c.init.method]), [['/api/v1/auth/csrf','GET'],['/api/v1/auth/login','POST'],['/api/v1/auth/me','GET']]);
  assert.equal(calls[1].init.headers.get('X-CSRF-Token'), 'fixture-csrf');
  assert.deepEqual(JSON.parse(calls[1].init.body), { email: 'fixture@example.test', password: ' password ' });
  for (const { init } of calls) {
    assert.equal(init.credentials, 'same-origin'); assert.equal(init.cache, 'no-store');
    assert.equal(init.redirect, 'error'); assert.ok(init.signal instanceof AbortSignal);
  }
});
for (const status of [400,401,403,429,503]) test('login failure ' + status + ' stops the flow', async () => {
  const { client, calls } = fixture([json({ csrfToken: 'fixture' }), json({ title: 'ignored' },status,{'Retry-After':'30'})]);
  await assert.rejects(client.login('fixture@example.test','pw'), e => e instanceof AuthFailure && e.status === status && (status !== 429 || e.retryAt > Date.now()));
  assert.equal(calls.length,2);
});
test('missing csrf fails without sending credentials', async () => {
  const { client, calls } = fixture([json({})]);
  await assert.rejects(client.login('fixture@example.test','pw'), e => e.status === 503);
  assert.equal(calls.length,1);
});
test('unconfirmed session after login fails closed', async () => {
  const { client } = fixture([json({ csrfToken: 'fixture' }),json(view),json({},401)]);
  await assert.rejects(client.login('fixture@example.test','pw'), e => e.status === 401);
});
test('renew and logout request fresh CSRF and exact status', async () => {
  const { client, calls } = fixture([json({csrfToken:'first'}),new Response(null,{status:204}),json(view),json({csrfToken:'second'}),new Response(null,{status:204})]);
  assert.deepEqual(await client.renew(),view); await client.logout();
  assert.deepEqual(calls.map(c=>c.url.split('/').at(-1)),['csrf','renew','me','csrf','logout']);
  assert.equal(calls[1].init.headers.get('X-CSRF-Token'),'first');
  assert.equal(calls[4].init.headers.get('X-CSRF-Token'),'second');
});
test('network, absent BFF, HTML and malformed identity fail closed', async () => {
  for (const response of [new Error('network'),json({},404),new Response('<html>',{headers:{'Content-Type':'text/html'}}),json({id:'bad'})]) {
    const { client } = fixture([response]);
    await assert.rejects(client.me(), e=>e.status===503);
  }
});
test('only documented fields retained', async () => {
  const { client } = fixture([json({...view,unexpected:'discard'})]);
  assert.deepEqual(await client.me(),view);
});
test('retry-after seconds, date and invalid', () => {
  assert.equal(retryDeadline('10',1000),11000);
  assert.equal(retryDeadline(new Date(20000).toUTCString(),1000),20000);
  assert.equal(retryDeadline('invalid',1000),null);
});
