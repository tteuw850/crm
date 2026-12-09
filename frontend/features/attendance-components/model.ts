export type AttendanceState = 'WAITING' | 'IN_PROGRESS' | 'ESCALATED' | 'CLOSED';
export type Load<T> = {status:'loading'} | {status:'error'; message:string} | {status:'ready'; data:T};
export type ConversationRow = {
 id:string; version:number; state:AttendanceState; channelLabel:string; teamLabel?:string;
 assigneeLabel?:string; customerLabel?:string; updatedAt:string; metadataOnly:boolean;
 deadlineAt?:string|null; expiredAttempts?:number|null;
};
export type AttachmentRef = {id:string; label:string};
export type MessageRow = {id:string; direction:'INBOUND'|'OUTBOUND'; text?:string|null;
 occurredAt:string; status:string; attachments:readonly AttachmentRef[]};
export type CustomerSummary = {name:string; city?:string|null; uf?:string|null; portfolioOwner?:string|null;
 teamLabel?:string|null; lastPurchase?:string|null};
export type Detail = {conversationId:string; version:number; access:'METADATA_ONLY'|'CONTENT';
 messages:Load<{items:readonly MessageRow[]; nextCursor:string|null}>;
 customer:Load<CustomerSummary|null>};
export const labels:Record<AttendanceState,string>={WAITING:'Aguardando',IN_PROGRESS:'Em andamento',ESCALATED:'Escalonado',CLOSED:'Encerrado'};
const normalize=(v:string)=>v.normalize('NFD').replace(/\p{Diacritic}/gu,'').toLocaleLowerCase('pt-BR').trim();
export function filterRows(rows:readonly ConversationRow[],state:AttendanceState|'ALL',channel:string,q:string){
 const term=normalize(q);
 return rows.filter(r=>(state==='ALL'||r.state===state)&&(!channel||r.channelLabel===channel)&&
 (!term||normalize([r.id,r.channelLabel,r.teamLabel,r.assigneeLabel,labels[r.state],
   r.metadataOnly?undefined:r.customerLabel].filter(Boolean).join(' ')).includes(term)));
}
export function canShowContent(row:ConversationRow|undefined,detail:Detail|undefined):detail is Detail{
 return !!row&&!!detail&&!row.metadataOnly&&detail.access==='CONTENT'&&
 row.id===detail.conversationId&&row.version===detail.version;
}
export function deadlineLabel(deadline:string|null|undefined){
 if(!deadline)return 'Prazo indisponível';
 const at=new Date(deadline);if(!Number.isFinite(at.getTime()))return 'Prazo indisponível';
 return new Intl.DateTimeFormat('pt-BR',{timeZone:'America/Sao_Paulo',dateStyle:'short',timeStyle:'short'}).format(at);
}
