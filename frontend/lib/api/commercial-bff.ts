const root='/api/v1/';
const uuid='[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}';
const customer=new RegExp('^customers/'+uuid+'(?:/last-purchase|/equipment)?$');
const proposalItem=new RegExp('^proposals/'+uuid+'$');
const proposalRead=new RegExp('^proposals/'+uuid+'/(history|simulations|destinations|dispatches|revisions/[1-9][0-9]{0,9}(?:/document)?)$');
const proposalDocument=new RegExp('^proposals/'+uuid+'/revisions/[1-9][0-9]{0,9}/document$');
const proposalPost=new RegExp('^proposals/'+uuid+'/(revisions|simulations|dispatches)$');
const proposalPut=new RegExp('^proposals/'+uuid+'/(state|acceptance)$');
const GET=new Set(['proposals','auth/csrf','auth/me','auth/sessions','customers','notices','notices/history','teams','users','sellers','roles','leads','leads/queue','leads/assignees']);
const POST=new Set(['proposals','auth/login','auth/logout','auth/renew','notices','customers']);
const equipmentRoot=new RegExp('^customers/'+uuid+'/equipment$');
const equipmentItem=new RegExp('^customers/'+uuid+'/equipment/'+uuid+'$');
const equipmentHistory=new RegExp('^customers/'+uuid+'/equipment/'+uuid+'/history$');
const leadRead=new RegExp('^leads/'+uuid+'(?:/history)?$');
const leadAction=new RegExp('^leads/'+uuid+'/(classification|assignee|claim|transfer)$');
const identitySeller=new RegExp('^sellers/'+uuid+'$');
const identityTeam=new RegExp('^teams/'+uuid+'$');
const identityUser=new RegExp('^users/'+uuid+'$');
const oppItem=new RegExp('^opportunities/'+uuid+'$');
const taskItem=new RegExp('^tasks/'+uuid+'$');
const visitItem=new RegExp('^visits/'+uuid+'$');
const visitAction=new RegExp('^visits/'+uuid+'/state$');
const campaignItem=new RegExp('^campaigns/'+uuid+'$');
const campaignRead=new RegExp('^campaigns/'+uuid+'/(opportunities|conversions)$');
const campaignLink=new RegExp('^campaigns/'+uuid+'/opportunities/'+uuid+'$');
const aftersalesItem=new RegExp('^aftersales/'+uuid+'$');
const aftersalesAction=new RegExp('^aftersales/'+uuid+'/(state|responsible|tracking)$');
const history=new RegExp('^(opportunities|tasks|visits|aftersales)/'+uuid+'/history$');
const oppAction=new RegExp('^opportunities/'+uuid+'/(stage|outcome|assignee|links)$');
const taskAction=new RegExp('^tasks/'+uuid+'/(complete|cancel)$');
function allowed(method:string,path:string){
 return method==='GET'&&(GET.has(path)||proposalItem.test(path)||proposalRead.test(path)||equipmentHistory.test(path)||leadRead.test(path)||identityUser.test(path)||customer.test(path)||oppItem.test(path)||taskItem.test(path)||visitItem.test(path)||aftersalesItem.test(path)||campaignItem.test(path)||campaignRead.test(path)||history.test(path)||['opportunities','tasks','visits','aftersales','commercial/assignees','commercial/visit-customers','commercial/synthetic-sales','campaigns','campaigns/teams','routing/calendar','routing/alerts'].includes(path))||
 method==='POST'&&(POST.has(path)||proposalPost.test(path)||equipmentRoot.test(path)||['opportunities','tasks','visits','aftersales','campaigns','lead-imports','lead-imports/preview'].includes(path)||taskAction.test(path))||
 method==='PATCH'&&(identityUser.test(path)||identityTeam.test(path)||identitySeller.test(path)||oppItem.test(path)||aftersalesItem.test(path)||campaignItem.test(path))||method==='PUT'&&(proposalPut.test(path)||equipmentItem.test(path)||leadAction.test(path)||oppAction.test(path)||taskItem.test(path)||visitItem.test(path)||visitAction.test(path)||aftersalesAction.test(path)||campaignLink.test(path)||path==='routing/calendar');
}
const cookies=new Set(['crm_dev_session','crm_dev_pre']);
const problem=(status:number)=>Response.json({status,title:'CRM_API_UNAVAILABLE'},{status,headers:{'Cache-Control':'no-store','Content-Type':'application/problem+json'}});
function loopback(value:string|undefined){
 if(!value)return null;
 try{const u=new URL(value);return u.protocol==='http:'&&['127.0.0.1','localhost'].includes(u.hostname)&&!!u.port&&u.pathname==='/'&&!u.search&&!u.hash&&!u.username&&!u.password?u.origin:null}catch{return null}
}
export async function forwardCommercial(req:Request,backend:string|undefined,browser:string|undefined,fetcher:typeof fetch=fetch){
 const destination=loopback(backend),origin=loopback(browser);
 if(!destination||!origin||destination===origin)return problem(503);
 const url=new URL(req.url),path=url.pathname.slice(root.length);
 if(!url.pathname.startsWith(root)||url.search.length>2048||!allowed(req.method,path))return problem(404);
 const incoming=req.headers.get('Origin');
 if((incoming!==null&&incoming!==origin)||(req.method!=='GET'&&incoming!==origin))return problem(403);
 const headers=new Headers({Accept:proposalDocument.test(path)?'application/pdf, application/problem+json':'application/json, application/problem+json'});
 if(incoming)headers.set('Origin',incoming);
 const cookie=(req.headers.get('Cookie')??'').split(';').map(s=>s.trim()).filter(s=>cookies.has(s.split('=',1)[0])).join('; ');
 if(cookie)headers.set('Cookie',cookie);
 for(const name of ['X-CSRF-Token','Idempotency-Key','Content-Type']){
   const value=req.headers.get(name);if(value)headers.set(name,value);
 }
 let body:Uint8Array<ArrayBuffer>|undefined;
 try{
  if(req.method!=='GET'&&req.body){
   if(req.headers.get('Content-Encoding')&&req.headers.get('Content-Encoding')!=='identity')return problem(415);
   const reader=req.body.getReader();const chunks:Uint8Array[]=[];let count=0;
   try{while(true){const {done,value}=await reader.read();if(done)break;count+=value.length;if(count>65536){await reader.cancel();return problem(413)}chunks.push(value)}}finally{reader.releaseLock()}
   if(count){if(headers.get('Content-Type')?.split(';')[0].trim().toLowerCase()!=='application/json')return problem(415);body=new Uint8Array(count);let offset=0;for(const chunk of chunks){body.set(chunk,offset);offset+=chunk.length}}
  }
  const response=await fetcher(destination+root+path+url.search,{method:req.method,headers,body,cache:'no-store',redirect:'error',signal:AbortSignal.any([req.signal,AbortSignal.timeout(15000)])});
  if(response.status>=300&&response.status<400)return problem(503);
  const out=new Headers({'Cache-Control':'no-store'});
  for(const name of ['Content-Type','Retry-After']){const v=response.headers.get(name);if(v)out.set(name,v)}
  if(proposalDocument.test(path)&&response.status===200){
    if(response.headers.get('Content-Type')?.split(';')[0]!=='application/pdf')return problem(503);
    const filename=path.replace(/^proposals\//,'proposal-').replace('/revisions/','-r').replace('/document','.pdf');
    out.set('Content-Disposition','attachment; filename="'+filename+'"');out.set('X-Content-Type-Options','nosniff');
  }
  for(const c of response.headers.getSetCookie())if(cookies.has(c.split('=',1)[0]))out.append('Set-Cookie',c);
  return new Response(response.body,{status:response.status,headers:out});
 }catch{return problem(503)}
}
