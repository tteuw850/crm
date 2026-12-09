// Isolated presentation model. No API, permission grant, persistence or side effects.
export type Outcome = 'OPEN'|'WON'|'LOST';
export const stageLabels = ['Qualificação','Levantamento da necessidade','Proposta enviada','Negociação'] as const;
export type Stage = {code:string; label:typeof stageLabels[number]};
export type Opportunity = {id:string; title:string; stage:string; outcome:Outcome; version:number};
export function pipeline(rows:readonly Opportunity[], stages:readonly Stage[], query='', outcome:Outcome|'ALL'='ALL'){
  if(stages.length!==4 || stages.some((s,i)=>s.label!==stageLabels[i]||!s.code) || new Set(stages.map(s=>s.code)).size!==4)
    throw new Error('INVALID_STAGE_CATALOG');
  const ids=new Set<string>(); const known=new Set(stages.map(s=>s.code));
  for(const r of rows){
    if(!r.id||ids.has(r.id)||!known.has(r.stage)||!['OPEN','WON','LOST'].includes(r.outcome)||!Number.isSafeInteger(r.version)||r.version<0)
      throw new Error('INVALID_OPPORTUNITY_PAGE');
    ids.add(r.id);
  }
  const filtered=rows.filter(r=>r.title.toLowerCase().includes(query.trim().toLowerCase())&&(outcome==='ALL'||r.outcome===outcome));
  return {columns:stages.map(s=>({...s,items:filtered.filter(r=>r.stage===s.code&&r.outcome==='OPEN')})),
    closed:filtered.filter(r=>r.outcome!=='OPEN').map(r=>({...r,lastStage:stages.find(s=>s.code===r.stage)!.label}))};
}
export type NoticeDraft={title:string;content:string;audience:'GLOBAL'|'TEAMS';teamIds:string[];validFrom:string;validUntil:string};
export type Notice=NoticeDraft&{id:string};
export const noticeLimits={title:120,content:4000,teams:10} as const; // proposal only
const instant=(s:string)=>/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,3})?Z$/.test(s)&&Number.isFinite(Date.parse(s));
export function validateNotice(d:NoticeDraft,knownTeams:readonly string[],now:number){
  const errors:string[]=[];
  if(!d.title.trim()||d.title.length>noticeLimits.title)errors.push('TITLE');
  if(!d.content.trim()||d.content.length>noticeLimits.content)errors.push('CONTENT');
  if(d.audience==='GLOBAL'?d.teamIds.length!==0:d.audience!=='TEAMS'||!d.teamIds.length||d.teamIds.length>noticeLimits.teams||
      new Set(d.teamIds).size!==d.teamIds.length||d.teamIds.some(id=>!knownTeams.includes(id)))errors.push('AUDIENCE');
  if(!instant(d.validFrom)||!instant(d.validUntil)||Date.parse(d.validFrom)>=Date.parse(d.validUntil)||Date.parse(d.validUntil)<=now)errors.push('VALIDITY');
  return errors;
}
// Explicit Sao Paulo wall time, never the browser's machine timezone. Reject ambiguous/invalid inputs.
export function localToUtc(s:string):string|null{
  if(!/^20\d{2}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(s))return null;
  const base=Date.parse(s+':00Z');if(!Number.isFinite(base))return null;
  const f=new Intl.DateTimeFormat('sv-SE',{timeZone:'America/Sao_Paulo',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'});
  const candidates=[120,180].map(m=>new Date(base+m*60000)).filter(d=>f.format(d).replace(' ','T')===s);
  return candidates.length===1?candidates[0].toISOString():null;
}
export function currentNotices(rows:readonly Notice[],now:number,teams:readonly string[]){
  return rows.filter(r=>instant(r.validFrom)&&instant(r.validUntil)&&Date.parse(r.validFrom)<=now&&now<Date.parse(r.validUntil)&&
    (r.audience==='GLOBAL'&&r.teamIds.length===0||r.audience==='TEAMS'&&r.teamIds.some(t=>teams.includes(t))));
}
export type Task={id:string;title:string;priority:'NORMAL'|'URGENT';status:'OPEN'|'COMPLETED'|'CANCELLED';dueAt:string;assigneeId:string};
export function tasks(rows:readonly Task[],now:number,status:'ALL'|Task['status']|'OVERDUE',priority:'ALL'|Task['priority'],query=''){
  return rows.map(r=>({...r,overdue:r.status==='OPEN'&&instant(r.dueAt)&&Date.parse(r.dueAt)<now}))
    .filter(r=>(status==='ALL'||status==='OVERDUE'&&r.overdue||status===r.status)&&(priority==='ALL'||priority===r.priority)&&r.title.toLowerCase().includes(query.trim().toLowerCase()));
}
export const csvMaxBytes=48*1024;
export function decodeCsv(bytes:Uint8Array){
  if(bytes.byteLength===0||bytes.byteLength>csvMaxBytes)throw new Error('CSV_SIZE');
  const value=new TextDecoder('utf-8',{fatal:true,ignoreBOM:true}).decode(bytes);
  if(value.includes('\0')||!value.trim())throw new Error('CSV_INVALID');
  return value;
}
export type ImportRow={row:number;status:'READY'|'DUPLICATE'|'INVALID'|'CONFLICT'|'POLICY_DENIED';code?:string};
export type Preview={rows:readonly ImportRow[];ready:number;duplicates:number;blocked:number;token:string};
export function importSummary(p:Preview){
  if(!p.token||p.rows.length>250||new Set(p.rows.map(r=>r.row)).size!==p.rows.length||
     p.rows.some(r=>!Number.isInteger(r.row)||r.row<2||!['READY','DUPLICATE','INVALID','CONFLICT','POLICY_DENIED'].includes(r.status)))
    throw new Error('INVALID_PREVIEW');
  const ready=p.rows.filter(r=>r.status==='READY').length,duplicates=p.rows.filter(r=>r.status==='DUPLICATE').length;
  const blocked=p.rows.length-ready-duplicates;
  if(ready!==p.ready||duplicates!==p.duplicates||blocked!==p.blocked)throw new Error('INVALID_PREVIEW_COUNTS');
  return {ready,duplicates,blocked,canSimulateCommit:blocked===0&&p.rows.length>0};
}
export function previewMatches(csv:string,previewedCsv:string,p:Preview){
  return csv===previewedCsv&&importSummary(p).canSimulateCommit;
}
export type AfterSale={id:string;title:string;state:'PENDING'|'IN_PROGRESS'|'COMPLETED';responsibleId:string;saleId:string;orderReference:string|null;tracking:{carrier:string|null;trackingCode:string|null;trackingStatus:string|null}|null};
export function aftersales(rows:readonly AfterSale[],state:'ALL'|AfterSale['state'],responsible='',query=''){
  return rows.filter(r=>r.saleId&&(state==='ALL'||r.state===state)&&(!responsible||r.responsibleId===responsible)&&r.title.toLowerCase().includes(query.trim().toLowerCase()))
    .map(r=>({...r,tracking:r.orderReference?r.tracking:null}));
}
export type Campaign={id:string;name:string;channel:string;status:string;startsOn:string;endsOn:string;assigneeId:string};
export function campaigns(rows:readonly Campaign[],activeOn:string,query=''){
  if(activeOn&&!/^\d{4}-\d{2}-\d{2}$/.test(activeOn))throw new Error('INVALID_DATE');
  return rows.filter(r=>r.name.toLowerCase().includes(query.trim().toLowerCase())&&(!activeOn||r.startsOn<=activeOn&&activeOn<=r.endsOn));
}
