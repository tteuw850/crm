import {AuthFailure,retryDeadline} from '../login/auth-client';
export const stages=['QUALIFICATION','NEEDS_ASSESSMENT','PROPOSAL_SENT','NEGOTIATION'] as const;
export const stageLabels={QUALIFICATION:'Qualificação',NEEDS_ASSESSMENT:'Levantamento da necessidade',PROPOSAL_SENT:'Proposta enviada',NEGOTIATION:'Negociação'} as const;
export type Stage=typeof stages[number];
export type Outcome='OPEN'|'WON'|'LOST';
export type TaskStatus='OPEN'|'COMPLETED'|'CANCELLED';
export type Priority='NORMAL'|'URGENT';
export type Opportunity={id:string;title:string;stage:Stage;outcome:Outcome;assigneeId:string;teamId:string;customerId:string|null;leadId:string|null;estimatedValue:string|null;expectedCloseDate:string|null;nextAction:string|null;nextActionDate:string|null;lossReason:string|null;version:number};
export type Task={id:string;title:string;description:string|null;assigneeId:string;teamId:string;priority:Priority;dueAt:string;status:TaskStatus;overdue:boolean;customerId:string|null;version:number};
export type Option={id:string;name:string;teamId:string};
export type Page<T>={items:T[];nextCursor:string|null};
export type Mutation={id:string;version:number};
export type RoutingCalendar={version:number;holidays:string[]};
export type RoutingAlert={key:{conversationId:string;episodeId:string;teamId:string};createdAt:string};
function routingCalendar(v:unknown):RoutingCalendar{const r=obj(v);if(!Array.isArray(r.holidays)||r.holidays.length>500||r.holidays.some(d=>typeof d!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(d)))return bad();return {version:version(r.version),holidays:r.holidays.map(str)}}
export type CampaignAudience='GLOBAL'|'TEAMS';
export type CampaignDraft={title:string;description:string|null;startsOn:string;endsOn:string;audience:CampaignAudience;teamIds:string[]};
export type Campaign=CampaignDraft&{id:string;version:number};
export type CampaignLinked={id:string;title:string;outcome:Outcome;teamId:string};
export type AfterSalesState='PENDING'|'IN_PROGRESS'|'COMPLETED';
export type Tracking={carrier:string|null;trackingCode:string|null;trackingStatus:string|null};
export type AfterSalesDraft={saleId:string;customerId:string;ownerId:string;responsibleId:string;orderReference:string|null;title:string};
export type AfterSales=AfterSalesDraft&{id:string;teamId:string;state:AfterSalesState;tracking:Tracking;version:number};
export type AfterSalesHistory={id:string;version:number;action:string;fromState:AfterSalesState|null;toState:AfterSalesState;responsibleId:string;trackingStatus:string|null;occurredAt:string};
export type SyntheticSale={saleId:string;customerId:string;customerName:string;ownerId:string;teamId:string;orderReference:string|null;quality:'SYNTHETIC'};
export type VisitState='SCHEDULED'|'COMPLETED'|'CANCELLED'|'NO_SHOW';
export type VisitDraft={customerId:string;assigneeId:string;startsAt:string;durationMinutes:number;notes:string|null};
export type Visit=VisitDraft&{id:string;customerName:string;teamId:string;state:VisitState;version:number};
export type VisitHistory={id:string;version:number;action:string;oldStart:string|null;newStart:string;oldDuration:number|null;newDuration:number;oldState:VisitState|null;newState:VisitState;occurredAt:string;actorId:string};
export type ImportStatus='READY'|'DUPLICATE'|'INVALID'|'CONFLICT'|'POLICY_DENIED';
export type ImportPreview={rows:{row:number;status:ImportStatus;code:string|null}[];ready:number;duplicates:number;blocked:number;token:string};
export type ImportResult={id:string;created:number;duplicates:number};
export function decodeImportPreview(v:unknown):ImportPreview{
 const r=obj(v);if(!Array.isArray(r.rows)||r.rows.length>250||r.rows.length<1)return bad();
 const rows=r.rows.map(x=>{const a=obj(x);return {row:version(a.row),status:code(a.status,['READY','DUPLICATE','INVALID','CONFLICT','POLICY_DENIED'] as const),code:opt(a.code)}});
 const ready=version(r.ready),duplicates=version(r.duplicates),blocked=version(r.blocked),token=str(r.token);
 if(rows.some((x,i)=>x.row!==i+2)||ready!==rows.filter(x=>x.status==='READY').length||duplicates!==rows.filter(x=>x.status==='DUPLICATE').length||blocked!==rows.length-ready-duplicates||!token||token.length>2048)return bad();
 return {rows,ready,duplicates,blocked,token};
}
export type Movement={id:string;version:number;fromStage:Stage|null;toStage:Stage;fromOutcome:Outcome|null;toOutcome:Outcome;lossReason:string|null;occurredAt:string;actorId:string};
export type TaskHistory={id:string;version:number;changedFields:string[];action:string;occurredAt:string;actorId:string};
export type OpportunityData={title:string;estimatedValue:string|null;expectedCloseDate:string|null;nextAction:string|null;nextActionDate:string|null};
export type OpportunityCreate=OpportunityData&{stage:Stage;assigneeId?:string;customerId?:string};
export type TaskDraft={title:string;description:string|null;assigneeId:string;priority:Priority;dueAt:string;customerId:string|null};
type Filter={activeOn?:string;audience?:CampaignAudience;responsibleId?:string;from?:string;until?:string;state?:VisitState|AfterSalesState;q?:string;stage?:Stage;outcome?:Outcome;status?:TaskStatus;priority?:Priority;overdue?:boolean;assigneeId?:string;limit?:number;cursor?:string};
const uuid=(v:unknown):v is string=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const bad=():never=>{throw new AuthFailure(503)};
const inputId=(id:string)=>{if(!uuid(id))throw new AuthFailure(400);return id};
function obj(v:unknown):Record<string,unknown>{if(!v||typeof v!=='object'||Array.isArray(v))return bad();return v as Record<string,unknown>}
function str(v:unknown):string{if(typeof v!=='string')return bad();return v}
function opt(v:unknown):string|null{return v===null?null:str(v)}
function id(v:unknown):string{return uuid(v)?v:bad()}
function optId(v:unknown):string|null{return v===null?null:id(v)}
function version(v:unknown):number{return typeof v==='number'&&Number.isSafeInteger(v)&&v>=0?v:bad()}
function code<T extends string>(v:unknown,allowed:readonly T[]):T{return typeof v==='string'&&allowed.includes(v as T)?v as T:bad()}
const outcomes=['OPEN','WON','LOST'] as const, statuses=['OPEN','COMPLETED','CANCELLED'] as const, priorities=['NORMAL','URGENT'] as const;
function time(v:unknown){const s=str(v);if(!Number.isFinite(Date.parse(s)))return bad();return s}
function opp(v:unknown):Opportunity{const r=obj(v);return {id:id(r.id),title:str(r.title),stage:code(r.stage,stages),outcome:code(r.outcome,outcomes),assigneeId:id(r.assigneeId),teamId:id(r.teamId),customerId:optId(r.customerId),leadId:optId(r.leadId),estimatedValue:r.estimatedValue===null?null:typeof r.estimatedValue==='number'?String(r.estimatedValue):str(r.estimatedValue),expectedCloseDate:opt(r.expectedCloseDate),nextAction:opt(r.nextAction),nextActionDate:opt(r.nextActionDate),lossReason:opt(r.lossReason),version:version(r.version)}}
function task(v:unknown):Task{const r=obj(v);if(typeof r.overdue!=='boolean')return bad();return {id:id(r.id),title:str(r.title),description:opt(r.description),assigneeId:id(r.assigneeId),teamId:id(r.teamId),priority:code(r.priority,priorities),dueAt:time(r.dueAt),status:code(r.status,statuses),overdue:r.overdue,customerId:optId(r.customerId),version:version(r.version)}}
function campaign(v:unknown):Campaign{const r=obj(v);if(!Array.isArray(r.teamIds)||r.teamIds.length>10)return bad();return {id:id(r.id),title:str(r.title),description:opt(r.description),startsOn:str(r.startsOn),endsOn:str(r.endsOn),audience:code(r.audience,['GLOBAL','TEAMS'] as const),teamIds:r.teamIds.map(id),version:version(r.version)}}
function linkedCampaign(v:unknown):CampaignLinked{const r=obj(v);return {id:id(r.id),title:str(r.title),outcome:code(r.outcome,outcomes),teamId:id(r.teamId)}}
const afterSalesStates=['PENDING','IN_PROGRESS','COMPLETED'] as const;
function tracking(v:unknown):Tracking{const r=obj(v);return {carrier:opt(r.carrier),trackingCode:opt(r.trackingCode),trackingStatus:opt(r.trackingStatus)}}
function aftersales(v:unknown):AfterSales{const r=obj(v);return {id:id(r.id),saleId:id(r.saleId),customerId:id(r.customerId),ownerId:id(r.ownerId),teamId:id(r.teamId),responsibleId:id(r.responsibleId),orderReference:opt(r.orderReference),title:str(r.title),state:code(r.state,afterSalesStates),tracking:tracking(r.tracking),version:version(r.version)}}
function aftersalesHistory(v:unknown):AfterSalesHistory{const r=obj(v);return {id:id(r.id),version:version(r.version),action:str(r.action),fromState:r.fromState===null?null:code(r.fromState,afterSalesStates),toState:code(r.toState,afterSalesStates),responsibleId:id(r.responsibleId),trackingStatus:opt(r.trackingStatus),occurredAt:time(r.occurredAt)}}
function syntheticSale(v:unknown):SyntheticSale{const r=obj(v);return {saleId:id(r.saleId),customerId:id(r.customerId),customerName:str(r.customerName),ownerId:id(r.ownerId),teamId:id(r.teamId),orderReference:opt(r.orderReference),quality:code(r.quality,['SYNTHETIC'] as const)}}
const visitStates=['SCHEDULED','COMPLETED','CANCELLED','NO_SHOW'] as const;
function duration(v:unknown){const n=version(v);if(n<1||n>1440)return bad();return n}
function visit(v:unknown):Visit{const r=obj(v);return {id:id(r.id),customerId:id(r.customerId),customerName:str(r.customerName),assigneeId:id(r.assigneeId),teamId:id(r.teamId),startsAt:time(r.startsAt),durationMinutes:duration(r.durationMinutes),notes:opt(r.notes),state:code(r.state,visitStates),version:version(r.version)}}
function visitHistory(v:unknown):VisitHistory{const r=obj(v);return {id:id(r.id),version:version(r.version),action:str(r.action),oldStart:r.oldStart===null?null:time(r.oldStart),newStart:time(r.newStart),oldDuration:r.oldDuration===null?null:duration(r.oldDuration),newDuration:duration(r.newDuration),oldState:r.oldState===null?null:code(r.oldState,visitStates),newState:code(r.newState,visitStates),occurredAt:time(r.occurredAt),actorId:id(r.actorId)}}
function movement(v:unknown):Movement{const r=obj(v);return {id:id(r.id),version:version(r.version),fromStage:r.fromStage===null?null:code(r.fromStage,stages),toStage:code(r.toStage,stages),fromOutcome:r.fromOutcome===null?null:code(r.fromOutcome,outcomes),toOutcome:code(r.toOutcome,outcomes),lossReason:opt(r.lossReason),occurredAt:time(r.occurredAt),actorId:id(r.actorId)}}
function taskHistory(v:unknown):TaskHistory{const r=obj(v);if(!Array.isArray(r.changedFields))return bad();return {id:id(r.id),version:version(r.version),changedFields:r.changedFields.map(str),action:str(r.action),occurredAt:time(r.occurredAt),actorId:id(r.actorId)}}
function page<T>(v:unknown,parse:(v:unknown)=>T):Page<T>{const r=obj(v);if(!Array.isArray(r.items)||r.items.length>100||!(r.nextCursor===null||typeof r.nextCursor==='string'&&r.nextCursor.length<=128))return bad();return {items:r.items.map(parse),nextCursor:r.nextCursor}}
function query(f:Filter){const p=new URLSearchParams();for(const [k,v] of Object.entries(f))if(v!==undefined&&v!=='')p.set(k,String(v));return p.toString()}
export type Equipment={id:string;customerId:string;model:string;serial:string|null;createdAt:string;version:number};
export type EquipmentHistory={id:string;version:number;action:'REGISTER'|'EDIT';beforeModel:string|null;beforeSerial:string|null;afterModel:string;afterSerial:string|null;actorId:string;occurredAt:string};
export type LeadClassification='COLD'|'WARM'|'HOT';
export type LeadState='WAITING'|'IN_PROGRESS'|'FINISHED';
export type ManagedLead={id:string;name:string;phone:string;email:string|null;interest:string|null;origin:string|null;state:LeadState;classification:LeadClassification|null;assigneeId:string;teamId:string;customerId:string|null;version:number;createdAt:string;updatedAt:string};
export type LeadHistory={id:string;version:number;action:'CLASSIFY'|'TRANSFER'|'ASSIGN'|'CLAIM';beforeAssignee:string|null;afterAssignee:string|null;beforeTeam:string;afterTeam:string;beforeClassification:LeadClassification|null;afterClassification:LeadClassification|null;actorId:string;occurredAt:string};
function classification(v:unknown):LeadClassification|null{return v===null?null:code(v,['COLD','WARM','HOT'] as const)}
function managedLead(v:unknown):ManagedLead{const r=obj(v);return {id:id(r.id),name:str(r.name),phone:str(r.phone),email:opt(r.email),interest:opt(r.interest),origin:opt(r.origin),state:code(r.state,['WAITING','IN_PROGRESS','FINISHED'] as const),classification:classification(r.classification),assigneeId:id(r.assigneeId),teamId:id(r.teamId),customerId:optId(r.customerId),version:version(r.version),createdAt:time(r.createdAt),updatedAt:time(r.updatedAt)}}
function equipmentHistory(v:unknown):EquipmentHistory{const r=obj(v);return {id:id(r.id),version:version(r.version),action:code(r.action,['REGISTER','EDIT'] as const),beforeModel:opt(r.beforeModel),beforeSerial:opt(r.beforeSerial),afterModel:str(r.afterModel),afterSerial:opt(r.afterSerial),actorId:id(r.actorId),occurredAt:time(r.occurredAt)}}
function leadHistory(v:unknown):LeadHistory{const r=obj(v);return {id:id(r.id),version:version(r.version),action:code(r.action,['CLASSIFY','TRANSFER','ASSIGN','CLAIM'] as const),beforeAssignee:optId(r.beforeAssignee),afterAssignee:optId(r.afterAssignee),beforeTeam:id(r.beforeTeam),afterTeam:id(r.afterTeam),beforeClassification:classification(r.beforeClassification),afterClassification:classification(r.afterClassification),actorId:id(r.actorId),occurredAt:time(r.occurredAt)}}
export type QueueLead={id:string;teamId:string;version:number;createdAt:string};
export type IdentityUser={id:string;name:string;email:string;status:'PENDING_ACTIVATION'|'ACTIVE'|'DISABLED';roleCode:string|null;teamIds:string[];version:number};
export type IdentityTeam={id:string;name:string;active:boolean;version:number};
export type IdentitySeller={id:string;userId:string;type:'INTERNAL'|'EXTERNAL';active:boolean;routingStatus:'PARTICIPATING'|'PAUSED'|'NOT_APPLICABLE';version:number};
export type IdentityRole={code:string;name:string;permissionCodes:string[]};
function bool(v:unknown):boolean{return typeof v==='boolean'?v:bad()}
function strings(v:unknown):string[]{if(!Array.isArray(v)||v.length>1000)return bad();return v.map(str)}
function equipment(v:unknown):Equipment{const r=obj(v);return {id:id(r.id),customerId:id(r.customerId),model:str(r.model),serial:opt(r.serial),createdAt:time(r.createdAt),version:version(r.version)}}
function queueLead(v:unknown):QueueLead{const r=obj(v);return {id:id(r.id),teamId:id(r.teamId),version:version(r.version),createdAt:time(r.createdAt)}}
function identityUser(v:unknown):IdentityUser{const r=obj(v);return {id:id(r.id),name:str(r.name),email:str(r.email),status:code(r.status,['PENDING_ACTIVATION','ACTIVE','DISABLED'] as const),roleCode:r.roleCode===null?null:code(r.roleCode,['MASTER','SUPERVISOR','SELLER_INTERNAL','SELLER_EXTERNAL'] as const),teamIds:strings(r.teamIds).map(id),version:version(r.version)}}
function identityTeam(v:unknown):IdentityTeam{const r=obj(v);return {id:id(r.id),name:str(r.name),active:bool(r.active),version:version(r.version)}}
function identitySeller(v:unknown):IdentitySeller{const r=obj(v);return {id:id(r.id),userId:id(r.userId),type:code(r.type,['INTERNAL','EXTERNAL'] as const),active:bool(r.active),routingStatus:code(r.routingStatus,['PARTICIPATING','PAUSED','NOT_APPLICABLE'] as const),version:version(r.version)}}
function identityRole(v:unknown):IdentityRole{const r=obj(v);return {code:code(r.code,['MASTER','SUPERVISOR','SELLER_INTERNAL','SELLER_EXTERNAL'] as const),name:str(r.name),permissionCodes:strings(r.permissionCodes)}}
function workspaceQuery(f:Record<string,string|undefined>){const p=new URLSearchParams({limit:'20'});for(const [k,v] of Object.entries(f))if(v!==undefined&&v!=='')p.set(k,v);return p.toString()}
export function createWorkClient(fetcher:typeof fetch=fetch){
 async function request(path:string,method:'GET'|'POST'|'PATCH'|'PUT'='GET',body?:object,key?:string,signal?:AbortSignal):Promise<unknown>{
  const headers=new Headers({Accept:'application/json, application/problem+json'});
  const options={credentials:'same-origin',cache:'no-store',redirect:'error',signal:signal?AbortSignal.any([signal,AbortSignal.timeout(15000)]):AbortSignal.timeout(15000)} as const;
  async function check(r:Response,status:number){if(r.status!==status)throw new AuthFailure([400,401,403,404,409,429,503].includes(r.status)?r.status:503,r.status===429?retryDeadline(r.headers.get('Retry-After')):null);if(!r.headers.get('Content-Type')?.includes('application/json'))return bad();return r.json() as Promise<unknown>}
  try{
   if(method!=='GET'){if(!uuid(key)||!body)throw new AuthFailure(400);const csrf=obj(await check(await fetcher('/api/v1/auth/csrf',{...options,headers}),200));headers.set('X-CSRF-Token',str(csrf.csrfToken));headers.set('Content-Type','application/json');headers.set('Idempotency-Key',key)}
   return await check(await fetcher('/api/v1/'+path,{...options,method,headers,body:body?JSON.stringify(body):undefined}),method==='POST'&&(/\/equipment$/.test(path)||['opportunities','tasks','visits','aftersales','campaigns','lead-imports'].includes(path))?201:200);
  }catch(e){if(e instanceof AuthFailure)throw e;return bad()}
 }
 async function mutate(path:string,method:'POST'|'PUT'|'PATCH',body:object,key:string,signal?:AbortSignal):Promise<Mutation>{const r=obj(await request(path,method,body,key,signal));return {id:id(r.id),version:version(r.version)}}
 async function detail<T extends {id:string}>(path:string,expected:string,parse:(v:unknown)=>T,signal?:AbortSignal){const r=parse(await request(path+inputId(expected),'GET',undefined,undefined,signal));if(r.id!==expected)return bad();return r}
 return {
  equipment:async(customerId:string,f:{model?:string;serial?:string;cursor?:string},s?:AbortSignal)=>{const target=inputId(customerId);const result=page(await request('customers/'+target+'/equipment?'+workspaceQuery(f),'GET',undefined,undefined,s),equipment);if(result.items.some(e=>e.customerId!==target))return bad();return result},
   createEquipment:(customer:string,d:{model:string;serial:string|null},key:string,s?:AbortSignal)=>mutate('customers/'+inputId(customer)+'/equipment','POST',d,key,s),
   editEquipment:(customer:string,e:Equipment,d:{model:string;serial:string|null},key:string,s?:AbortSignal)=>mutate('customers/'+inputId(customer)+'/equipment/'+inputId(e.id),'PUT',{expectedVersion:e.version,...d},key,s),
   equipmentHistory:async(customer:string,e:string,cursor?:string,s?:AbortSignal)=>page(await request('customers/'+inputId(customer)+'/equipment/'+inputId(e)+'/history?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),equipmentHistory),
   leads:async(f:{q?:string;state?:LeadState;classification?:LeadClassification;cursor?:string},s?:AbortSignal)=>page(await request('leads?'+workspaceQuery(f),'GET',undefined,undefined,s),managedLead),
   lead:(uid:string,s?:AbortSignal)=>detail('leads/',uid,managedLead,s),
   leadHistory:async(uid:string,cursor?:string,s?:AbortSignal)=>page(await request('leads/'+inputId(uid)+'/history?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),leadHistory),
   leadDestinations:async(cursor?:string,s?:AbortSignal)=>page(await request('leads/assignees?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),v=>{const r=obj(v);return {id:id(r.id),name:str(r.name),teamId:id(r.teamId)}}),
   classifyLead:(l:ManagedLead,c:LeadClassification|null,k:string,s?:AbortSignal)=>mutate('leads/'+inputId(l.id)+'/classification','PUT',{expectedVersion:l.version,classification:c},k,s),
   assignLead:(l:QueueLead,d:string,k:string,s?:AbortSignal)=>mutate('leads/'+inputId(l.id)+'/assignee','PUT',{expectedVersion:l.version,assigneeId:inputId(d)},k,s),
   claimLead:(l:QueueLead,k:string,s?:AbortSignal)=>mutate('leads/'+inputId(l.id)+'/claim','PUT',{expectedVersion:l.version},k,s),
   transferLead:(l:ManagedLead,d:string,k:string,s?:AbortSignal)=>mutate('leads/'+inputId(l.id)+'/transfer','PUT',{expectedVersion:l.version,assigneeId:inputId(d)},k,s),
   patchSeller:async(v:IdentitySeller,d:{active?:boolean;routingStatus?:IdentitySeller['routingStatus']},k:string,s?:AbortSignal)=>request('sellers/'+inputId(v.id),'PATCH',{expectedVersion:v.version,...d},k,s),
   patchTeam:async(v:IdentityTeam,d:{name?:string;active?:boolean},k:string,s?:AbortSignal)=>request('teams/'+inputId(v.id),'PATCH',{expectedVersion:v.version,...d},k,s),
   patchUser:async(v:IdentityUser,d:{name?:string;status?:IdentityUser['status']},k:string,s?:AbortSignal)=>request('users/'+inputId(v.id),'PATCH',{expectedVersion:v.version,...d},k,s),
   leadQueue:async(cursor?:string,s?:AbortSignal)=>page(await request('leads/queue?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),queueLead),
   identityUsers:async(f:{q?:string;status?:IdentityUser['status'];teamId?:string;cursor?:string},s?:AbortSignal)=>page(await request('users?'+workspaceQuery(f),'GET',undefined,undefined,s),identityUser),
   identityUser:(uid:string,s?:AbortSignal)=>detail('users/',uid,identityUser,s),
   identityTeams:async(cursor?:string,s?:AbortSignal)=>page(await request('teams?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),identityTeam),
   identitySellers:async(cursor?:string,s?:AbortSignal)=>page(await request('sellers?'+workspaceQuery({cursor}),'GET',undefined,undefined,s),identitySeller),
   identityRoles:async(s?:AbortSignal)=>{const r=await request('roles','GET',undefined,undefined,s);if(!Array.isArray(r)||r.length>4)return bad();return r.map(identityRole)},
   routingCalendar:async(s?:AbortSignal)=>routingCalendar(await request('routing/calendar','GET',undefined,undefined,s)),
  saveRoutingCalendar:async(v:RoutingCalendar,key:string,s?:AbortSignal)=>routingCalendar(await request('routing/calendar','PUT',{expectedVersion:v.version,holidays:v.holidays},key,s)),
  routingAlerts:async(s?:AbortSignal):Promise<RoutingAlert[]>=>{const r=obj(await request('routing/alerts?limit=100','GET',undefined,undefined,s));if(!Array.isArray(r.items)||r.items.length>100)return bad();return r.items.map(v=>{const a=obj(v),k=obj(a.key);return {key:{conversationId:id(k.conversationId),episodeId:id(k.episodeId),teamId:id(k.teamId)},createdAt:time(a.createdAt)}})},
  campaigns:async(f:Filter,s?:AbortSignal)=>page(await request('campaigns?'+query(f),'GET',undefined,undefined,s),campaign),
  campaign:(id:string,s?:AbortSignal)=>detail('campaigns/',id,campaign,s),
  campaignTeams:async(cursor?:string,s?:AbortSignal)=>page(await request('campaigns/teams?'+query({cursor}),'GET',undefined,undefined,s),v=>{const r=obj(v);return {id:id(r.id),name:str(r.name)}}),
  campaignLinked:async(id:string,cursor?:string,s?:AbortSignal)=>page(await request('campaigns/'+inputId(id)+'/opportunities?'+query({cursor,limit:30}),'GET',undefined,undefined,s),linkedCampaign),
  campaignMetric:async(id:string,s?:AbortSignal)=>{const r=obj(await request('campaigns/'+inputId(id)+'/conversions','GET',undefined,undefined,s));return {wonOpportunities:version(r.wonOpportunities)}},
  createCampaign:(d:CampaignDraft,key:string,s?:AbortSignal)=>mutate('campaigns','POST',d,key,s),
  editCampaign:(c:Campaign,d:CampaignDraft,key:string,s?:AbortSignal)=>mutate('campaigns/'+inputId(c.id),'PATCH',{expectedVersion:c.version,...d},key,s),
  linkCampaign:(c:Campaign,opportunityId:string,key:string,s?:AbortSignal)=>mutate('campaigns/'+inputId(c.id)+'/opportunities/'+inputId(opportunityId),'PUT',{expectedVersion:c.version},key,s),
  aftersales:async(f:Filter,s?:AbortSignal)=>page(await request('aftersales?'+query(f),'GET',undefined,undefined,s),aftersales),
  aftersale:(id:string,s?:AbortSignal)=>detail('aftersales/',id,aftersales,s),
  aftersalesHistory:async(id:string,cursor?:string,s?:AbortSignal)=>page(await request('aftersales/'+inputId(id)+'/history?'+query({cursor,limit:30}),'GET',undefined,undefined,s),aftersalesHistory),
  syntheticSales:async(cursor?:string,s?:AbortSignal)=>page(await request('commercial/synthetic-sales?'+query({cursor}),'GET',undefined,undefined,s),syntheticSale),
  createAfterSales:(d:AfterSalesDraft,key:string,s?:AbortSignal)=>mutate('aftersales','POST',d,key,s),
  editAfterSales:(a:AfterSales,title:string,key:string,s?:AbortSignal)=>mutate('aftersales/'+inputId(a.id),'PATCH',{expectedVersion:a.version,title},key,s),
  changeAfterSales:(a:AfterSales,toState:AfterSalesState,key:string,s?:AbortSignal)=>mutate('aftersales/'+inputId(a.id)+'/state','PUT',{expectedVersion:a.version,fromState:a.state,toState},key,s),
  assignAfterSales:(a:AfterSales,responsibleId:string,key:string,s?:AbortSignal)=>mutate('aftersales/'+inputId(a.id)+'/responsible','PUT',{expectedVersion:a.version,responsibleId:inputId(responsibleId)},key,s),
  trackAfterSales:(a:AfterSales,t:Tracking,key:string,s?:AbortSignal)=>mutate('aftersales/'+inputId(a.id)+'/tracking','PUT',{expectedVersion:a.version,...t},key,s),
  visits:async(f:Filter,s?:AbortSignal)=>page(await request('visits?'+query(f),'GET',undefined,undefined,s),visit),
  visit:(id:string,s?:AbortSignal)=>detail('visits/',id,visit,s),
  visitHistory:async(id:string,cursor?:string,s?:AbortSignal)=>page(await request('visits/'+inputId(id)+'/history?'+query({cursor,limit:30}),'GET',undefined,undefined,s),visitHistory),
  createVisit:(d:VisitDraft,key:string,s?:AbortSignal)=>mutate('visits','POST',d,key,s),
  editVisit:(v:Visit,d:VisitDraft,key:string,s?:AbortSignal)=>mutate('visits/'+inputId(v.id),'PUT',{expectedVersion:v.version,...d},key,s),
  changeVisit:(v:Visit,state:Exclude<VisitState,'SCHEDULED'>,key:string,s?:AbortSignal)=>mutate('visits/'+inputId(v.id)+'/state','PUT',{expectedVersion:v.version,state},key,s),
  visitCustomers:async(owner:string,cursor?:string,s?:AbortSignal)=>page(await request('commercial/visit-customers?'+new URLSearchParams(cursor?{assigneeId:inputId(owner),cursor}:{assigneeId:inputId(owner)}),'GET',undefined,undefined,s),v=>{const r=obj(v);return {id:id(r.id),name:str(r.name)}}),
  previewImport:async(csv:string,ownerId:string,s?:AbortSignal)=>decodeImportPreview(await request('lead-imports/preview','POST',{csv,ownerId:inputId(ownerId)},crypto.randomUUID(),s)),
  commitImport:async(csv:string,ownerId:string,token:string,key:string,s?:AbortSignal):Promise<ImportResult>=>{const r=obj(await request('lead-imports','POST',{csv,ownerId:inputId(ownerId),token},key,s));return {id:id(r.id),created:version(r.created),duplicates:version(r.duplicates)}},
  opportunities:async(f:Filter,signal?:AbortSignal)=>page(await request('opportunities?'+query(f),'GET',undefined,undefined,signal),opp),
  opportunity:(id:string,signal?:AbortSignal)=>detail('opportunities/',id,opp,signal),
  opportunityHistory:async(id:string,cursor?:string,signal?:AbortSignal)=>page(await request('opportunities/'+inputId(id)+'/history?'+query({cursor,limit:30}),'GET',undefined,undefined,signal),movement),
  createOpportunity:(d:OpportunityCreate,key:string,s?:AbortSignal)=>mutate('opportunities','POST',d,key,s),
  editOpportunity:(id:string,v:number,d:Partial<OpportunityData>,key:string,s?:AbortSignal)=>mutate('opportunities/'+inputId(id),'PATCH',{expectedVersion:v,...d},key,s),
  move:(o:Opportunity,toStage:Stage,key:string,s?:AbortSignal)=>mutate('opportunities/'+inputId(o.id)+'/stage','PUT',{expectedVersion:o.version,fromStage:o.stage,toStage},key,s),
  close:(o:Opportunity,outcome:'WON'|'LOST',key:string,s?:AbortSignal)=>mutate('opportunities/'+inputId(o.id)+'/outcome','PUT',{expectedVersion:o.version,fromStage:o.stage,outcome},key,s),
  assign:(o:Opportunity,assigneeId:string,key:string,s?:AbortSignal)=>mutate('opportunities/'+inputId(o.id)+'/assignee','PUT',{expectedVersion:o.version,assigneeId:inputId(assigneeId)},key,s),
  tasks:async(f:Filter,signal?:AbortSignal)=>page(await request('tasks?'+query(f),'GET',undefined,undefined,signal),task),
  task:(id:string,signal?:AbortSignal)=>detail('tasks/',id,task,signal),
  taskHistory:async(id:string,cursor?:string,signal?:AbortSignal)=>page(await request('tasks/'+inputId(id)+'/history?'+query({cursor,limit:30}),'GET',undefined,undefined,signal),taskHistory),
  createTask:(d:TaskDraft,key:string,s?:AbortSignal)=>mutate('tasks','POST',d,key,s),
  editTask:(t:Task,d:TaskDraft,key:string,s?:AbortSignal)=>mutate('tasks/'+inputId(t.id),'PUT',{expectedVersion:t.version,...d},key,s),
  transitionTask:(t:Task,action:'complete'|'cancel',key:string,s?:AbortSignal)=>mutate('tasks/'+inputId(t.id)+'/'+action,'POST',{expectedVersion:t.version},key,s),
  assignees:async(module:'opportunities'|'tasks'|'imports'|'visits'|'aftersales'|'customers',cursor?:string,signal?:AbortSignal)=>page(await request('commercial/assignees?'+new URLSearchParams(cursor?{module,cursor}:{module}),'GET',undefined,undefined,signal),v=>{const r=obj(v);return {id:id(r.id),name:str(r.name),teamId:id(r.teamId)}})
 }
}
