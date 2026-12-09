import assert from 'node:assert/strict';
import { test } from 'node:test';
import { catalog, canAccess, failureState, fromCapabilities, filterNavigation } from './permissions.ts';
const groups = [
  { id:'commercial', items:[{id:'customers'},{id:'attendance'},{id:'leads'},{id:'inactive'}] },
  { id:'system',items:[{id:'sellers'},{id:'settings'},{id:'broadcasts'},{id:'toString'}] },
  { id:'analysis',items:[{id:'reports'},{id:'proposals'}] },
];
const visible = state => filterNavigation(state,groups).flatMap(group => group.items.map(i=>i.id));
test('catalog retains original and approved commercial capabilities',()=> {
  assert.equal(catalog.length,107); assert.equal(new Set(catalog).size,107); assert.ok(catalog.includes('notice.read'));
});
test('deny by default during loading and failures',()=> {
  for(const state of [{status:'loading'},failureState(401),failureState(403),failureState(429),failureState(503)]) {
    assert.equal(canAccess(state,['customer.read']),false); assert.deepEqual(visible(state),[]);
  }
});
test('only exact granted capabilities; no wildcard, role or unknown grants',()=> {
  const state = fromCapabilities(['MASTER','customer.*','CUSTOMER.READ','__proto__','customer.read','customer.read','unknown.capability']);
  assert.deepEqual(state.capabilities,['customer.read']);
  assert.deepEqual(visible(state),['customers']); assert.equal(canAccess(state,['unknown.capability']),false);
});
test('empty requirements and empty grants deny',()=> {
  assert.equal(canAccess(fromCapabilities(['customer.read']),[]),false);
  assert.equal(canAccess(fromCapabilities([]),['customer.read']),false);
});
test('explicit denied real integrations and broadcast never exposed',()=> {
  const state=fromCapabilities(['broadcast.send','external.real.enable']);
  assert.deepEqual(state.capabilities,[]); assert.deepEqual(visible(state),[]);
});
test('all necessary grants required for composite views',()=> {
  assert.deepEqual(visible(fromCapabilities(['conversation.read','customer.inactive.read'])),[]);
  assert.deepEqual(visible(fromCapabilities(['conversation.read','message.read','customer.read','customer.inactive.read'])),['customers','attendance','inactive']);
});
test('read and manage not interchangeable',()=> {
  assert.deepEqual(visible(fromCapabilities(['identity.seller.manage','proposal.create','reports.global.export','reports.team.read'])),[]);
  assert.deepEqual(visible(fromCapabilities(['identity.seller.read','settings.global.manage','proposal.read','reports.global.read'])),['sellers','settings','reports','proposals']);
});
test('unknown modules never visible and empty groups removed',()=> {
  const result=filterNavigation(fromCapabilities(catalog),groups);
  assert.ok(result.every(group=>group.items.length));
  assert.ok(visible(fromCapabilities(catalog)).includes('leads'));
  assert.ok(!visible(fromCapabilities(catalog)).includes('toString'));
  assert.deepEqual(filterNavigation(fromCapabilities(['customer.read']),groups).map(g=>g.id),['commercial']);
  assert.equal(groups[0].items.length,4);
});
test('revocation discards old snapshot',()=> {
  const previous=fromCapabilities(['customer.read','settings.global.manage']);
  assert.deepEqual(visible(previous),['customers','settings']);
  assert.deepEqual(visible(fromCapabilities(['customer.read'])),['customers']);
  assert.deepEqual(visible(failureState(401)),[]);
});
test('status semantics and rate-limit deadline',()=> {
  assert.deepEqual(failureState(401),{status:'unauthenticated'});
  assert.deepEqual(failureState(403),{status:'forbidden'});
  assert.deepEqual(failureState(503),{status:'unavailable'});
  assert.deepEqual(failureState(429,12345),{status:'rate-limited',retryAt:12345});
  assert.deepEqual(failureState(418),{status:'unavailable'});
});
