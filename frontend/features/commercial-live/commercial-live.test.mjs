import assert from 'node:assert/strict';
import {test} from 'node:test';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,next){if(specifier.startsWith('.')&&!/\.[a-z]+$/i.test(specifier))return next(specifier+'.ts',context);return next(specifier,context)}});
const {forwardCommercial}=await import('../../lib/api/commercial-bff.ts');
const {createCommercialClient}=await import('./client.ts');
const id='00000000-0000-4000-8000-000000000001',origin='http://127.0.0.1:3107',backend='http://127.0.0.1:8081';
const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
test('BFF is off without explicit loopback settings and rejects arbitrary routes',async()=>{
 let calls=0;const fetcher=async()=>{calls++;return json({})};
 assert.equal((await forwardCommercial(new Request(origin+'/api/v1/notices'),undefined,origin,fetcher)).status,503);
 assert.equal((await forwardCommercial(new Request(origin+'/api/v1/notices'),'https://example.test',origin,fetcher)).status,503);
 assert.equal((await forwardCommercial(new Request(origin+'/api/v1/users/'+id+'/role'),backend,origin,fetcher)).status,404);
 assert.equal(calls,0);
});
test('BFF forwards only approved cookies and headers to fixed backend',async()=>{
 const r=await forwardCommercial(new Request(origin+'/api/v1/notices',{headers:{Cookie:'other=private; crm_dev_session=fixture','X-Actor-Id':'fake','Authorization':'Bearer fake'}}),backend,origin,async(url,opts)=>{
  assert.equal(url,backend+'/api/v1/notices');assert.equal(opts.headers.get('Cookie'),'crm_dev_session=fixture');assert.equal(opts.headers.get('Authorization'),null);assert.equal(opts.headers.get('X-Actor-Id'),null);assert.equal(opts.redirect,'error');return json({items:[],nextCursor:null})
 });assert.equal(r.status,200);assert.equal(r.headers.get('Cache-Control'),'no-store');
});
test('BFF denies foreign origin and oversized body',async()=>{
 const make=(o,body)=>new Request(origin+'/api/v1/notices',{method:'POST',headers:{Origin:o,'Content-Type':'application/json'},body});
 const fetcher=async()=>{throw new Error('must not reach backend')};
 assert.equal((await forwardCommercial(make('http://evil.test','{}'),backend,origin,fetcher)).status,403);
 assert.equal((await forwardCommercial(make(origin,'x'.repeat(65537)),backend,origin,fetcher)).status,413);
});
test('purchase client preserves fake status and rejects foreign customer or quality',async()=>{
 const value={customerId:id,status:'UNMAPPED',lastPurchase:null,quality:'FAKE'};
 assert.deepEqual(await createCommercialClient(async()=>json(value)).purchase(id),value);
 for(const bad of [{...value,quality:'REAL'},{...value,customerId:'other'},{...value,status:'FOUND'}])
   await assert.rejects(createCommercialClient(async()=>json(bad)).purchase(id),e=>e.status===503);
});
test('notice mutation requests csrf and sends exact idempotency key',async()=>{
 const calls=[];const c=createCommercialClient(async(url,opt)=>{calls.push([url,new Headers(opt.headers)]);return url.endsWith('csrf')?json({csrfToken:'fixture'}):json({id},201)});
 await c.publish({title:'Notice',content:'Fixture',audience:'GLOBAL',teamIds:[],validFrom:'2026-11-30T12:00:00Z',validUntil:'2026-11-30T13:00:00Z'},id);
 assert.equal(calls[1][0],'/api/v1/notices');assert.equal(calls[1][1].get('Idempotency-Key'),id);assert.equal(calls[1][1].get('X-CSRF-Token'),'fixture');
});
test('backend unavailable stays unavailable, never falls back to demo',async()=>{
 const c=createCommercialClient(async()=>{throw new Error('offline')});await assert.rejects(c.notices(false),e=>e.status===503);
});


test('approved workspace reads and explicit mutations are forwarded; privilege and state routes remain denied',async()=>{
 const paths=['users','sellers','teams','roles','leads','leads/queue','leads/assignees','leads/'+id+'/history','customers/'+id+'/equipment','customers/'+id+'/equipment/'+id+'/history'];
 for(const path of paths){const response=await forwardCommercial(new Request(origin+'/api/v1/'+path),backend,origin,async(url,opts)=>{assert.equal(url,backend+'/api/v1/'+path);assert.equal(opts.method,'GET');return json({})});assert.equal(response.status,200,path)}
 const denied=['users/'+id+'/role','leads/'+id+'/state','teams/'+id+'/members'];
 for(const path of denied){const response=await forwardCommercial(new Request(origin+'/api/v1/'+path,{method:'PUT',headers:{Origin:origin,'Content-Type':'application/json'},body:'{}'}),backend,origin,async()=>{throw Error('must not forward')});assert.equal(response.status,404,path)}
 for(const path of ['leads/'+id+'/classification','leads/'+id+'/transfer','customers/'+id+'/equipment/'+id]){const response=await forwardCommercial(new Request(origin+'/api/v1/'+path,{method:'PUT',headers:{Origin:origin,'Content-Type':'application/json','Idempotency-Key':'fixture','X-CSRF-Token':'fixture'},body:'{}'}),backend,origin,async(url,opts)=>{assert.equal(url,backend+'/api/v1/'+path);assert.equal(opts.headers.get('Idempotency-Key'),'fixture');return json({id,version:1})});assert.equal(response.status,200,path)}
});