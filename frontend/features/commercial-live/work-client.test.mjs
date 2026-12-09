import assert from 'node:assert/strict';
import {test} from 'node:test';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,next){if(specifier.startsWith('.')&&!/\.[a-z]+$/i.test(specifier))return next(specifier+'.ts',context);return next(specifier,context)}});
const {createWorkClient,stages}=await import('./work-client.ts');
const {forwardCommercial}=await import('../../lib/api/commercial-bff.ts');
const id='00000000-0000-4000-8000-000000000001',origin='http://127.0.0.1:3107',backend='http://127.0.0.1:8081';
const json=(body,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}});
test('work client rejects unapproved stage and mismatched id',async()=>{
 const o={id,title:'Fixture',stage:'QUALIFICATION',outcome:'OPEN',assigneeId:id,teamId:id,customerId:null,leadId:null,estimatedValue:null,expectedCloseDate:null,nextAction:null,nextActionDate:null,lossReason:null,version:0};
 assert.deepEqual(stages,['QUALIFICATION','NEEDS_ASSESSMENT','PROPOSAL_SENT','NEGOTIATION']);
 assert.deepEqual(await createWorkClient(async()=>json(o)).opportunity(id),o);
 await assert.rejects(createWorkClient(async()=>json({...o,stage:'A'})).opportunity(id),e=>e.status===503);
 await assert.rejects(createWorkClient(async()=>json({...o,id:'00000000-0000-4000-8000-000000000002'})).opportunity(id),e=>e.status===503);
});
test('move and complete use version, csrf and exact methods',async()=>{
 const calls=[];const c=createWorkClient(async(url,opt)=>{calls.push({url,method:opt.method,headers:new Headers(opt.headers),body:opt.body});return url.endsWith('csrf')?json({csrfToken:'fixture'}):json({id,version:3})});
 await c.move({id,stage:'QUALIFICATION',version:2},'NEGOTIATION',id);
 assert.equal(calls[1].method,'PUT');assert.deepEqual(JSON.parse(calls[1].body),{expectedVersion:2,fromStage:'QUALIFICATION',toStage:'NEGOTIATION'});
 assert.equal(calls[1].headers.get('X-CSRF-Token'),'fixture');assert.equal(calls[1].headers.get('Idempotency-Key'),id);
 await c.transitionTask({id,version:2},'complete',id);assert.equal(calls[3].method,'POST');assert.deepEqual(JSON.parse(calls[3].body),{expectedVersion:2});
});
test('BFF mutation methods have same origin and exact path controls',async()=>{
 let called=0;const fetcher=async(url,opt)=>{called++;assert.equal(opt.method,'PUT');return json({id,version:1})};
 const path=origin+'/api/v1/opportunities/'+id+'/stage';
 const req=(url,method,o)=>new Request(url,{method,headers:{Origin:o,'Content-Type':'application/json'},body:'{}'});
 assert.equal((await forwardCommercial(req(path,'PUT','http://evil.test'),backend,origin,fetcher)).status,403);
 assert.equal((await forwardCommercial(req(path+'/extra','PUT',origin),backend,origin,fetcher)).status,404);
 assert.equal((await forwardCommercial(req(path,'PUT',origin),backend,origin,fetcher)).status,200);assert.equal(called,1);
});
test('task client preserves server overdue and refuses malformed payload',async()=>{
 const task={id,title:'Fixture',description:null,assigneeId:id,teamId:id,priority:'URGENT',dueAt:'2026-11-30T13:00:00Z',status:'OPEN',overdue:true,customerId:null,version:2};
 assert.equal((await createWorkClient(async()=>json({items:[task],nextCursor:null})).tasks({overdue:true})).items[0].overdue,true);
 await assert.rejects(createWorkClient(async()=>json({items:[{...task,overdue:'true'}],nextCursor:null})).tasks({}),e=>e.status===503);
});


test('CSV preview counts and row sequence are validated',async()=>{
 const {decodeImportPreview}=await import('./work-client.ts');
 const p={rows:[{row:2,status:'READY',code:null},{row:3,status:'INVALID',code:'INVALID_PHONE'}],ready:1,duplicates:0,blocked:1,token:'synthetic'};
 assert.deepEqual(decodeImportPreview(p),p);assert.throws(()=>decodeImportPreview({...p,blocked:0}),e=>e.status===503);
});
test('visit client carries expected version and explicit state',async()=>{
 const calls=[];const c=createWorkClient(async(url,opt)=>{calls.push({url,method:opt.method,body:opt.body});return url.endsWith('csrf')?json({csrfToken:'fixture'}):json({id,version:3})});
 await c.changeVisit({id,version:2},'NO_SHOW',id);
 assert.equal(calls[1].url,'/api/v1/visits/'+id+'/state');assert.equal(calls[1].method,'PUT');assert.deepEqual(JSON.parse(calls[1].body),{expectedVersion:2,state:'NO_SHOW'});
});

