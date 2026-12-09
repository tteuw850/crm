import {AuthFailure,retryDeadline} from '../login/auth-client';
export type Notice={id:string;title:string;content:string;audience:'GLOBAL'|'TEAMS';validFrom:string;validUntil:string};
export type Draft=Omit<Notice,'id'>&{teamIds:string[]};
export type Page<T>={items:T[];nextCursor:string|null};
export type Purchase={customerId:string;status:'FOUND'|'NO_PURCHASE'|'UNMAPPED'|'UNAVAILABLE';lastPurchase:string|null;quality:'FAKE'};
const object=(v:unknown):v is Record<string,unknown>=>!!v&&typeof v==='object'&&!Array.isArray(v);
const uuid=(v:unknown):v is string=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const date=(v:unknown):v is string=>typeof v==='string'&&Number.isFinite(Date.parse(v));
const bad=():never=>{throw new AuthFailure(503)};
function page<T>(v:unknown,parse:(v:unknown)=>T):Page<T>{
 if(!object(v)||!Array.isArray(v.items)||v.items.length>100||!(v.nextCursor===null||typeof v.nextCursor==='string'&&v.nextCursor.length<=128))return bad();
 return {items:v.items.map(parse),nextCursor:v.nextCursor};
}
function notice(v:unknown):Notice{
 if(!object(v)||!uuid(v.id)||typeof v.title!=='string'||typeof v.content!=='string'||(v.audience!=='GLOBAL'&&v.audience!=='TEAMS')||!date(v.validFrom)||!date(v.validUntil)||Date.parse(v.validUntil)<=Date.parse(v.validFrom))return bad();
 return {id:v.id,title:v.title,content:v.content,audience:v.audience,validFrom:v.validFrom,validUntil:v.validUntil};
}
export function createCommercialClient(fetcher:typeof fetch=fetch){
 async function request(path:string,status:number,signal?:AbortSignal,body?:Draft,key?:string):Promise<unknown>{
  const headers=new Headers({Accept:'application/json, application/problem+json'});
  const options={credentials:'same-origin',cache:'no-store',redirect:'error',signal:signal?AbortSignal.any([signal,AbortSignal.timeout(15000)]):AbortSignal.timeout(15000)} as const;
  const check=(r:Response,want:number)=>{if(r.status!==want)throw new AuthFailure([400,401,403,404,409,429,503].includes(r.status)?r.status:503,r.status===429?retryDeadline(r.headers.get('Retry-After')):null);if(!r.headers.get('Content-Type')?.includes('application/json'))return bad();return r.json() as Promise<unknown>};
  try{
   if(body){if(!uuid(key))throw new AuthFailure(400);const csrf=await check(await fetcher('/api/v1/auth/csrf',{...options,headers}),200);if(!object(csrf)||typeof csrf.csrfToken!=='string'||!csrf.csrfToken.trim())return bad();headers.set('X-CSRF-Token',csrf.csrfToken);headers.set('Idempotency-Key',key);headers.set('Content-Type','application/json')}
   return await check(await fetcher('/api/v1/'+path,{...options,headers,method:body?'POST':'GET',body:body?JSON.stringify(body):undefined}),status);
  }catch(e){if(e instanceof AuthFailure)throw e;return bad()}
 }
 return {
  notices:async(history:boolean,cursor?:string,signal?:AbortSignal)=>{const q=new URLSearchParams({limit:'20'});if(cursor)q.set('cursor',cursor);return page(await request('notices'+(history?'/history':'')+'?'+q,200,signal),notice)},
  teams:async(cursor?:string,signal?:AbortSignal)=>{const q=new URLSearchParams({limit:'50'});if(cursor)q.set('cursor',cursor);return page(await request('teams?'+q,200,signal),v=>{if(!object(v)||!uuid(v.id)||typeof v.name!=='string'||typeof v.active!=='boolean')return bad();return {id:v.id,name:v.name,active:v.active}})},
  publish:async(d:Draft,key:string,signal?:AbortSignal)=>{const v=await request('notices',201,signal,d,key);if(!object(v)||!uuid(v.id))return bad();return v.id},
  purchase:async(id:string,signal?:AbortSignal):Promise<Purchase>=>{if(!uuid(id))throw new AuthFailure(400);const v=await request('customers/'+id+'/last-purchase',200,signal);if(!object(v)||v.customerId!==id||v.quality!=='FAKE'||!['FOUND','NO_PURCHASE','UNMAPPED','UNAVAILABLE'].includes(String(v.status))||!(v.lastPurchase===null||typeof v.lastPurchase==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(v.lastPurchase)&&date(v.lastPurchase))||(v.status==='FOUND')!==(v.lastPurchase!==null))return bad();return {customerId:id,status:v.status as Purchase['status'],lastPurchase:v.lastPurchase,quality:'FAKE'}},
 };
}
