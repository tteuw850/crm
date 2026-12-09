import {AuthFailure,retryDeadline} from '../login/auth-client';
export const proposalStates=['DRAFT','WAITING','COUNTEROFFER','ACCEPTED','REJECTED'] as const;
export type ProposalState=typeof proposalStates[number];
export type LineDraft={description:string;quantity:string;unitValue:string};
export type Payment={kind:'CASH'|'INSTALLMENTS'|'CUSTOM';installments:number|null;details:string|null};
export type Draft={title:string;validUntil:string|null;items:LineDraft[];discount:string;payment?:Payment|null};
export type Terms=Omit<Draft,'items'>&{items:(LineDraft&{subtotal:string})[];subtotal:string;total:string};
export type Revision={revision:number;terms:Terms;createdAt:string;createdBy:string;commercialNumber?:string|null};
export type Proposal={id:string;assigneeId:string;teamId:string;customerId:string|null;opportunityId:string|null;state:ProposalState;version:number;currentRevision:Revision;sentRevision:number|null;sentAt:string|null;acceptedRevision:number|null;acceptedAt:string|null;acceptedBy:string|null;createdAt:string;updatedAt:string};
export type History={id:string;version:number;revision:number;action:string;fromState:ProposalState|null;toState:ProposalState;actorId:string;occurredAt:string;evidence?:string|null;synthetic?:boolean};
export type Destination={conversationId:string;episodeId:string;channelId:string};
export type DispatchState='PENDING'|'PROCESSING'|'DONE'|'DEAD'|'UNKNOWN';
export type Dispatch={id:string;proposalId:string;revision:number;conversationId:string;episodeId:string;messageId:string;documentSha256:string;actorId:string;occurredAt:string;state:DispatchState;attempts:number;failureCode:string|null;previousSendId:string|null};
export type Simulation={id:string;proposalId:string;revision:number;documentSha256:string;actorId:string;occurredAt:string;status:'SIMULATED'};
type Page<T>={items:T[];nextCursor:string|null};
const bad=():never=>{throw new AuthFailure(503)};
function obj(v:unknown):Record<string,unknown>{return typeof v==='object'&&v!==null&&!Array.isArray(v)?v as Record<string,unknown>:bad()}
function str(v:unknown):string{return typeof v==='string'?v:bad()}
function id(v:unknown):string{return typeof v==='string'&&/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(v)?v:bad()}
function num(v:unknown,min=0):number{return typeof v==='number'&&Number.isSafeInteger(v)&&v>=min?v:bad()}
function opt<T>(v:unknown,decode:(v:unknown)=>T):T|null{return v===null?null:decode(v)}
function state(v:unknown):ProposalState{return typeof v==='string'&&proposalStates.includes(v as ProposalState)?v as ProposalState:bad()}
function decimal(v:unknown,scale=2){return typeof v==='string'&&new RegExp('^[0-9]{1,'+(scale===3?9:16)+'}\\.[0-9]{'+scale+'}$').test(v)?v:bad()}
function instant(v:unknown){const x=str(v);return Number.isFinite(Date.parse(x))?x:bad()}
function payment(v:unknown):Payment|null{if(v===undefined||v===null)return null;const p=obj(v);if(p.kind==='CASH'&&p.installments===null&&p.details===null)return {kind:'CASH',installments:null,details:null};if(p.kind==='INSTALLMENTS'&&p.details===null)return {kind:'INSTALLMENTS',installments:num(p.installments,2),details:null};if(p.kind==='CUSTOM'&&p.installments===null&&typeof p.details==='string'&&p.details.trim())return {kind:'CUSTOM',installments:null,details:p.details};return bad()}
function commercialNumber(v:unknown){if(v===undefined||v===null)return null;return typeof v==='string'&&/^[1-9][0-9]{0,18}$/.test(v)?v:bad()}
function date(v:unknown){const x=str(v);return /^\d{4}-\d{2}-\d{2}$/.test(x)?x:bad()}
export function decodeRevision(v:unknown):Revision{
 const r=obj(v),t=obj(r.terms);
 if(!Array.isArray(t.items)||t.items.length<1||t.items.length>100)return bad();
 const items=t.items.map(v=>{const i=obj(v);return {description:str(i.description),quantity:decimal(i.quantity,3),unitValue:decimal(i.unitValue),subtotal:decimal(i.subtotal)}});
 return {revision:num(r.revision,1),terms:{title:str(t.title),validUntil:opt(t.validUntil,date),items,subtotal:decimal(t.subtotal),discount:decimal(t.discount),total:decimal(t.total),...(t.payment===undefined?{}:{payment:payment(t.payment)})},createdAt:instant(r.createdAt),createdBy:id(r.createdBy),...(r.commercialNumber===undefined?{}:{commercialNumber:commercialNumber(r.commercialNumber)})};
}
function proposal(v:unknown):Proposal{const r=obj(v);return {id:id(r.id),assigneeId:id(r.assigneeId),teamId:id(r.teamId),customerId:opt(r.customerId,id),opportunityId:opt(r.opportunityId,id),state:state(r.state),version:num(r.version),currentRevision:decodeRevision(r.currentRevision),sentRevision:opt(r.sentRevision,v=>num(v,1)),sentAt:opt(r.sentAt,instant),acceptedRevision:opt(r.acceptedRevision,v=>num(v,1)),acceptedAt:opt(r.acceptedAt,instant),acceptedBy:opt(r.acceptedBy,id),createdAt:instant(r.createdAt),updatedAt:instant(r.updatedAt)}}
function history(v:unknown):History{const r=obj(v);return {id:id(r.id),version:num(r.version),revision:num(r.revision,1),action:str(r.action),fromState:opt(r.fromState,state),toState:state(r.toState),actorId:id(r.actorId),occurredAt:instant(r.occurredAt),...(r.evidence===undefined?{}:{evidence:opt(r.evidence,str)}),...(r.synthetic===undefined?{}:{synthetic:typeof r.synthetic==='boolean'?r.synthetic:bad()})}}
function destination(v:unknown):Destination{const r=obj(v);return {conversationId:id(r.conversationId),episodeId:id(r.episodeId),channelId:id(r.channelId)}}
function dispatch(v:unknown):Dispatch{const r=obj(v),d=str(r.documentSha256),s=str(r.state);if(!/^[0-9a-f]{64}$/.test(d)||!['PENDING','PROCESSING','DONE','DEAD','UNKNOWN'].includes(s))return bad();return {id:id(r.id),proposalId:id(r.proposalId),revision:num(r.revision,1),conversationId:id(r.conversationId),episodeId:id(r.episodeId),messageId:id(r.messageId),documentSha256:d,actorId:id(r.actorId),occurredAt:instant(r.occurredAt),state:s as DispatchState,attempts:num(r.attempts),failureCode:opt(r.failureCode,str),previousSendId:opt(r.previousSendId,id)}}
function simulation(v:unknown):Simulation{const r=obj(v),digest=str(r.documentSha256);if(r.status!=='SIMULATED'||!/^[0-9a-f]{64}$/.test(digest))return bad();return {id:id(r.id),proposalId:id(r.proposalId),revision:num(r.revision,1),documentSha256:digest,actorId:id(r.actorId),occurredAt:instant(r.occurredAt),status:'SIMULATED'}}
function page<T>(v:unknown,parse:(v:unknown)=>T):Page<T>{const r=obj(v);if(!Array.isArray(r.items)||r.items.length>100||!(r.nextCursor===null||typeof r.nextCursor==='string'&&r.nextCursor.length<=128))return bad();return {items:r.items.map(parse),nextCursor:r.nextCursor}}
const query=(f:Record<string,string|undefined>)=>{const p=new URLSearchParams({limit:'20'});for(const [k,v] of Object.entries(f))if(v)p.set(k,v);return p.toString()};
const base='/api/v1/proposals';
const target=(uid:string)=>base+'/'+id(uid);
const mutation=(v:unknown)=>{const r=obj(v);return {id:id(r.id),version:num(r.version),revision:num(r.revision,1)}};
export const formatMoney=(v:string)=>'R$ '+v.replace(/\.(\d{2})$/,'\u0000$1').replace(/\B(?=(\d{3})+(?!\d))/g,'.').replace('\u0000',',');
export function createProposalClient(fetcher:typeof fetch=fetch){
 async function request(url:string,method:'GET'|'POST'|'PUT',expected:number,body?:object,key?:string,signal?:AbortSignal,pdf=false){
  const headers=new Headers({Accept:pdf?'application/pdf, application/problem+json':'application/json, application/problem+json'});
  const options={credentials:'same-origin',cache:'no-store',redirect:'error',signal:signal?AbortSignal.any([signal,AbortSignal.timeout(15000)]):AbortSignal.timeout(15000)} as const;
  function check(r:Response,status:number){if(r.status!==status)throw new AuthFailure([400,401,403,404,409,422,429,503].includes(r.status)?r.status:503,r.status===429?retryDeadline(r.headers.get('Retry-After')):null)}
  try{if(method!=='GET'){
    if(!key||!body)throw new AuthFailure(400);id(key);
    const res=await fetcher('/api/v1/auth/csrf',{...options,headers:new Headers({Accept:'application/json'})});check(res,200);
    headers.set('X-CSRF-Token',str(obj(await res.json()).csrfToken));headers.set('Content-Type','application/json');headers.set('Idempotency-Key',key);
  }
  const res=await fetcher(url,{...options,headers,method,body:body?JSON.stringify(body):undefined});check(res,expected);
  if(pdf){if(res.headers.get('Content-Type')?.split(';')[0]!=='application/pdf')return bad();const bytes=await res.arrayBuffer();if(bytes.byteLength>4_000_000||new TextDecoder().decode(bytes.slice(0,5))!=='%PDF-')return bad();return new Blob([bytes],{type:'application/pdf'})}
  if(!res.headers.get('Content-Type')?.includes('application/json'))return bad();return await res.json() as unknown;
  }catch(e){if(e instanceof AuthFailure)throw e;return bad()}
 }
 function revPath(uid:string,rev:number){return target(uid)+'/revisions/'+num(rev,1)}
 return {
  list:async(f:{q?:string;state?:ProposalState;assigneeId?:string;cursor?:string},s?:AbortSignal)=>page(await request(base+'?'+query(f),'GET',200,undefined,undefined,s),proposal),
  get:async(uid:string,s?:AbortSignal)=>{const p=proposal(await request(target(uid),'GET',200,undefined,undefined,s));if(p.id!==uid)return bad();return p},
  create:async(d:Draft&{assigneeId?:string;customerId?:string;opportunityId?:string},k:string,s?:AbortSignal)=>mutation(await request(base,'POST',201,d,k,s)),
  revise:async(p:Proposal,d:Draft,k:string,s?:AbortSignal)=>mutation(await request(target(p.id)+'/revisions','POST',201,{expectedVersion:p.version,expectedRevision:p.currentRevision.revision,fromState:p.state,...d},k,s)),
  revision:async(uid:string,rev:number,s?:AbortSignal)=>{const r=decodeRevision(await request(revPath(uid,rev),'GET',200,undefined,undefined,s));if(r.revision!==rev)return bad();return r},
  history:async(uid:string,cursor?:string,s?:AbortSignal)=>page(await request(target(uid)+'/history?'+query({cursor}),'GET',200,undefined,undefined,s),history),
  document:async(uid:string,rev:number,s?:AbortSignal)=>{const blob=await request(revPath(uid,rev)+'/document','GET',200,undefined,undefined,s,true);return blob instanceof Blob?blob:bad()},
  simulate:async(p:Proposal,k:string,s?:AbortSignal)=>{const r=simulation(await request(target(p.id)+'/simulations','POST',201,{expectedVersion:p.version,expectedRevision:p.currentRevision.revision},k,s));if(r.proposalId!==p.id||r.revision!==p.currentRevision.revision)return bad();return r},
  simulations:async(uid:string,cursor?:string,s?:AbortSignal)=>{const p=page(await request(target(uid)+'/simulations?'+query({cursor}),'GET',200,undefined,undefined,s),simulation);if(p.items.some(x=>x.proposalId!==uid))return bad();return p},
  destinations:async(uid:string,cursor?:string,s?:AbortSignal)=>page(await request(target(uid)+'/destinations'+(cursor?'?cursor='+encodeURIComponent(cursor):''),'GET',200,undefined,undefined,s),destination),
  dispatches:async(uid:string,cursor?:string,s?:AbortSignal)=>{const p=page(await request(target(uid)+'/dispatches?'+query({cursor}),'GET',200,undefined,undefined,s),dispatch);if(p.items.some(x=>x.proposalId!==uid))return bad();return p},
  send:async(p:Proposal,d:Destination,previousSendId:string|null,k:string,s?:AbortSignal)=>{const r=obj(await request(target(p.id)+'/dispatches','POST',202,{expectedVersion:p.version,expectedRevision:p.currentRevision.revision,conversationId:d.conversationId,episodeId:d.episodeId,previousSendId,intentionalResend:previousSendId!==null},k,s));const result={id:id(r.id),proposalId:id(r.proposalId),revision:num(r.revision,1),messageId:id(r.messageId)};if(result.proposalId!==p.id||result.revision!==p.currentRevision.revision)return bad();return result},
  state:async(p:Proposal,to:Exclude<ProposalState,'DRAFT'|'ACCEPTED'>,k:string,s?:AbortSignal,evidence?:string)=>mutation(await request(target(p.id)+'/state','PUT',200,{expectedVersion:p.version,expectedRevision:p.currentRevision.revision,fromState:p.state,toState:to,...(evidence?{evidence,synthetic:true}:{})},k,s)),
  accept:async(p:Proposal,k:string,s?:AbortSignal,confirmationEvidence?:string)=>mutation(await request(target(p.id)+'/acceptance','PUT',200,{expectedVersion:p.version,expectedRevision:p.currentRevision.revision,...(confirmationEvidence?{confirmationEvidence,synthetic:true}:{})},k,s))
 }
}
