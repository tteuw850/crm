import { AuthFailure, retryDeadline } from '../login/auth-client';
export type Kind = 'PERSON' | 'COMPANY';
export type Draft = { kind: Kind; name: string; email: string | null; phone: string | null; document: string | null; city: string | null; uf: string | null };
export type Customer = Draft & { id: string; active: boolean; ownerUserId: string; teamId: string; version: number; createdAt: string; updatedAt: string; favorite: boolean };
export type History = { id: string; version: number; changedFields: string[]; actorId: string; occurredAt: string; action: string };
export type Page<T> = { items: T[]; nextCursor: string | null };
export type Filters = { q?: string; city?: string; uf?: string; kind?: Kind; favoriteOnly?: boolean; includeInactive?: boolean; limit?: number; cursor?: string };
export type Receipt = { id: string; version: number };
export const ufs = 'AC AL AP AM BA CE DF ES GO MA MT MS MG PA PB PR PE PI RJ RN RS RO RR SC SP SE TO'.split(' ');
const root = '/api/v1/customers';
const object = (v: unknown): v is Record<string, unknown> => typeof v === 'object' && v !== null && !Array.isArray(v);
const uuid = (v: unknown): v is string => typeof v === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const version = (v: unknown): v is number => typeof v === 'number' && Number.isSafeInteger(v) && v >= 0;
const nullable = (v: unknown): v is string | null => v === null || typeof v === 'string';
const date = (v: unknown): v is string => typeof v === 'string' && Number.isFinite(Date.parse(v));
const bad = (): never => { throw new AuthFailure(503); };
function customer(v: unknown): Customer {
  if (!object(v) || !uuid(v.id) || !uuid(v.ownerUserId) || !uuid(v.teamId) || !version(v.version) || (v.kind !== 'PERSON' && v.kind !== 'COMPANY') || typeof v.name !== 'string' || !nullable(v.email) || !nullable(v.phone) || !nullable(v.document) || !nullable(v.city) || !nullable(v.uf) || typeof v.active !== 'boolean' || typeof v.favorite !== 'boolean' || !date(v.createdAt) || !date(v.updatedAt)) return bad();
  return { id:v.id, kind:v.kind, name:v.name, email:v.email, phone:v.phone, document:v.document, city:v.city, uf:v.uf, active:v.active, ownerUserId:v.ownerUserId, teamId:v.teamId, version:v.version, createdAt:v.createdAt, updatedAt:v.updatedAt, favorite:v.favorite };
}
function history(v: unknown): History {
  if (!object(v) || !uuid(v.id) || !uuid(v.actorId) || !version(v.version) || !Array.isArray(v.changedFields) || !v.changedFields.every(x=>typeof x==='string') || !date(v.occurredAt) || typeof v.action !== 'string') return bad();
  return {id:v.id, version:v.version, changedFields:v.changedFields, actorId:v.actorId, occurredAt:v.occurredAt, action:v.action};
}
function page<T>(v: unknown, parse: (v:unknown)=>T): Page<T> {
  if (!object(v) || !Array.isArray(v.items) || !(v.nextCursor===null || typeof v.nextCursor==='string' && v.nextCursor.length<=128)) return bad();
  return {items:v.items.map(parse),nextCursor:v.nextCursor};
}
function receipt(v: unknown): Receipt {
  if(!object(v)||!uuid(v.id)||!version(v.version)) return bad();
  return {id:v.id,version:v.version};
}
function path(id:string){if(!uuid(id))throw new AuthFailure(400);return root+'/'+id;}
function query(filters:Filters){
  const q=new URLSearchParams();
  for(const k of ['q','city','uf','kind','favoriteOnly','includeInactive','limit','cursor'] as const){
    const v=filters[k];if(v!==undefined&&v!=='')q.set(k,String(v));
  }
  return q.size?'?'+q.toString():'';
}
export function createCustomerClient(fetcher:typeof fetch=fetch){
  async function request(url:string,method:'GET'|'POST'|'PATCH'|'PUT',status:number,body?:unknown,key?:string,signal?:AbortSignal){
    const headers=new Headers({Accept:'application/json, application/problem+json'});
    const timeout=AbortSignal.timeout(10000);
    const combined=signal?AbortSignal.any([signal,timeout]):timeout;
    const options={credentials:'same-origin',cache:'no-store',redirect:'error',signal:combined} as const;
    try{
      if(method!=='GET'){
        if(!key||!(/^[!-~]{1,128}$/).test(key))throw new AuthFailure(400);
        const csrf=await fetcher('/api/v1/auth/csrf',{...options,method:'GET',headers});
        if(csrf.status!==200)throw failure(csrf);
        if(!csrf.headers.get('Content-Type')?.toLowerCase().includes('application/json'))return bad();
        const token:unknown=await csrf.json();
        if(!object(token)||typeof token.csrfToken!=='string'||!token.csrfToken.trim())return bad();
        headers.set('X-CSRF-Token',token.csrfToken);headers.set('Idempotency-Key',key);headers.set('Content-Type','application/json');
      }
      const response=await fetcher(url,{...options,method,headers,body:body===undefined?undefined:JSON.stringify(body)});
      if(response.status!==status)throw failure(response);
      if(!response.headers.get('Content-Type')?.toLowerCase().includes('application/json'))return bad();
      return await response.json() as unknown;
    }catch(e){if(e instanceof AuthFailure)throw e;throw new AuthFailure(503);}
  }
  function failure(r:Response){return new AuthFailure([400,401,403,404,409,429,503].includes(r.status)?r.status:503,r.status===429?retryDeadline(r.headers.get('Retry-After')):null);}
  return {
    list:async(f:Filters,signal?:AbortSignal)=>page(await request(root+query(f),'GET',200,undefined,undefined,signal),customer),
    get:async(id:string,signal?:AbortSignal)=>{const v=customer(await request(path(id),'GET',200,undefined,undefined,signal));if(v.id!==id)return bad();return v;},
    create:async(d:Draft&{ownerId?:string;teamId?:string},key:string,signal?:AbortSignal)=>receipt(await request(root,'POST',201,d,key,signal)),
    update:async(id:string,v:number,changes:Partial<Draft>,key:string,signal?:AbortSignal)=>{const r=receipt(await request(path(id),'PATCH',200,{...changes,expectedVersion:v},key,signal));if(r.id!==id)return bad();return r;},
    favorite:async(id:string,v:number,favorite:boolean,key:string,signal?:AbortSignal)=>{const raw=await request(path(id)+'/favorite','PUT',200,{expectedVersion:v,favorite},key,signal);const r=receipt(raw);if(r.id!==id||!object(raw)||raw.favorite!==favorite||r.version!==v)return bad();return {...r,favorite};},
    history:async(id:string,limit:number,cursor?:string,signal?:AbortSignal)=>page(await request(path(id)+'/history'+query({limit,cursor}),'GET',200,undefined,undefined,signal),history),
  };
}
