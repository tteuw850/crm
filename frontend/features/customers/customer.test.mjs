import assert from 'node:assert/strict';
import { test } from 'node:test';
import { registerHooks } from 'node:module';
// Node's native TS transform needs explicit extensions; Next resolves the same
// relative imports with bundler resolution. Test-only scoped resolution.
registerHooks({resolve(specifier,context,next){
 if(specifier.startsWith('.')&&!/\.[a-z]+$/i.test(specifier))return next(specifier+'.ts',context);
 return next(specifier,context);
}});
const {createCustomerClient}=await import('./customer-client.ts');
const {validateForm,blank,changes}=await import('./customer-form.ts');
const {canUseCustomerAction}=await import('./customer-permissions.ts');
const {fromCapabilities}=await import('../permissions/permissions.ts');
const id='00000000-0000-4000-8000-000000000001';
const row={id,kind:'PERSON',name:'Fixture',email:'fixture@example.test',phone:null,document:null,city:'Cidade',uf:'MG',active:true,ownerUserId:id,teamId:id,version:2,createdAt:'2026-11-26T15:00:00Z',updatedAt:'2026-11-26T15:00:00Z',favorite:false};
const draft={kind:'PERSON',name:'Fixture',email:'fixture@example.test',phone:null,document:null,city:'Cidade',uf:'MG'};
const json=(v,status=200,headers={})=>new Response(JSON.stringify(v),{status,headers:{'Content-Type':'application/json',...headers}});
test('list uses only contractual query parameters and same-origin no-store',async()=>{
 const client=createCustomerClient(async(url,opt)=>{
  assert.equal(url,'/api/v1/customers?q=nome+%26+cidade&uf=MG&favoriteOnly=true&limit=20&cursor=opaque');
  assert.equal(opt.credentials,'same-origin');assert.equal(opt.cache,'no-store');assert.equal(opt.redirect,'error');
  return json({items:[row],nextCursor:'next'});
 });
 assert.equal((await client.list({q:'nome & cidade',uf:'MG',favoriteOnly:true,limit:20,cursor:'opaque'})).items[0].id,id);
});
test('detail projects fields and rejects mismatched ID',async()=>{
 const c=createCustomerClient(async()=>json({...row,private:'not retained'}));
 assert.equal(Object.hasOwn(await c.get(id),'private'),false);
 const d=createCustomerClient(async()=>json({...row,id:'00000000-0000-4000-8000-000000000002'}));
 await assert.rejects(d.get(id),e=>e.status===503);
});
test('invalid ID rejects before fetch',async()=>{
 let n=0;const c=createCustomerClient(async()=>{n++;return json(row)});
 await assert.rejects(c.get('../auth/me'),e=>e.status===400);assert.equal(n,0);
});
test('mutations obtain fresh csrf and use exact version and idempotency key',async()=>{
 const calls=[];
 const c=createCustomerClient(async(url,opt)=>{
  calls.push([url,opt.method,new Headers(opt.headers),opt.body?JSON.parse(opt.body):null]);
  if(url==='/api/v1/auth/csrf')return json({csrfToken:'fixture-csrf'});
  return json({id,version:2,...(opt.method==='PUT'?{favorite:true}:{})},opt.method==='POST'?201:200);
 });
 await c.create(draft,'create-key');await c.update(id,2,{city:null},'update-key');await c.favorite(id,2,true,'favorite-key');
 assert.deepEqual(calls.map(x=>x.slice(0,2)),[['/api/v1/auth/csrf','GET'],['/api/v1/customers','POST'],['/api/v1/auth/csrf','GET'],['/api/v1/customers/'+id,'PATCH'],['/api/v1/auth/csrf','GET'],['/api/v1/customers/'+id+'/favorite','PUT']]);
 for(const i of [1,3,5]){assert.equal(calls[i][2].get('X-CSRF-Token'),'fixture-csrf');assert.ok(calls[i][2].get('Idempotency-Key'));}
 assert.deepEqual(calls[3][3],{city:null,expectedVersion:2});assert.deepEqual(calls[5][3],{expectedVersion:2,favorite:true});
});
test('csrf failure prevents mutation without retry',async()=>{
 let n=0;const c=createCustomerClient(async()=>{n++;return json({},403)});
 await assert.rejects(c.create(draft,'key'),e=>e.status===403);assert.equal(n,1);
});
test('HTTP failures preserve status and retry-after without raw details',async()=>{
 for(const status of [400,401,403,404,409,429,503]){
  const c=createCustomerClient(async()=>json({detail:'fixture private'},status,{'Retry-After':'3'}));
  await assert.rejects(c.list({}),e=>e.status===status&&!e.message.includes('private')&&(status!==429||e.retryAt>=Date.now()));
 }
});
test('malformed response fails closed',async()=>{
 for(const r of [()=>json({items:[{id}],nextCursor:null}),()=>new Response('<html>',{status:200}),()=>json({items:[],nextCursor:42})]){
  await assert.rejects(createCustomerClient(async()=>r()).list({}),e=>e.status===503);
 }
});
test('history pagination projects only contract fields',async()=>{
 const c=createCustomerClient(async(url)=>{assert.equal(url,'/api/v1/customers/'+id+'/history?limit=20&cursor=next');return json({items:[{id,version:1,changedFields:['name'],actorId:id,occurredAt:row.createdAt,action:'UPDATED',before:'private'}],nextCursor:null});});
 const r=await c.history(id,20,'next');assert.deepEqual(r.items[0].changedFields,['name']);assert.equal(Object.hasOwn(r.items[0],'before'),false);
});
test('form normalizes contact and supports explicit clears',()=>{
 const r=validateForm({...blank,name:' Fixture ',email:'FIXTURE@EXAMPLE.TEST',phone:'(37) 99999-0000',uf:'mg'});
 assert.equal(r.draft.name,'Fixture');assert.equal(r.draft.email,'fixture@example.test');assert.equal(r.draft.phone,'+5537999990000');assert.equal(r.draft.uf,'MG');
 assert.deepEqual(changes(row,{...draft,city:null}),{city:null});
});
test('form rejects invalid phone, missing contact and repeated document',()=>{
 assert.ok(validateForm({...blank,name:'Fixture'}).errors.email);
 assert.ok(validateForm({...blank,name:'Fixture',document:'111.111.111-11'}).errors.document);
 assert.ok(validateForm({...blank,name:'Fixture',phone:'123'}).errors.phone);
});
test('approved creation requires persisted read and create; other candidate actions denied',()=>{
 const state=fromCapabilities(['customer.read','customer.create','customer.update','customer.favorite.manage','customer.history.read']);
 assert.equal(canUseCustomerAction(state,'create'),true);
 assert.equal(canUseCustomerAction(fromCapabilities(['customer.create']),'create'),false);
 for(const action of ['update','favorite','history'])assert.equal(canUseCustomerAction(state,action),false);
});
