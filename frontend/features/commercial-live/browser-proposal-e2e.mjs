import assert from 'node:assert/strict';
import {spawn,spawnSync,fork} from 'node:child_process';
import net from 'node:net';
import {mkdtemp,readFile,rm,writeFile,access} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {once} from 'node:events';
const backend=process.argv[2];
assert.match(backend,/^http:\/\/127\.0\.0\.1:[0-9]+$/);
const origin='http://localhost:3107';
const portOpen=port=>new Promise(resolve=>{const s=net.connect({host:'127.0.0.1',port});s.setTimeout(800);s.once('connect',()=>{s.destroy();resolve(true)});s.once('error',()=>resolve(false));s.once('timeout',()=>{s.destroy();resolve(true)})});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const wait=async(f,label,ms=25000)=>{const end=Date.now()+ms;while(Date.now()<end){try{const v=await f();if(v)return v}catch{}await sleep(200)}throw new Error('timeout: '+label)};
const profile=await mkdtemp(join(tmpdir(),'crm-e2e-'));
let server,browser,ws,browserSocket,closeBrowser,debugPort,successful=false,cleanupFailed=false;
let passed=0;
const pass=s=>console.log('PASS '+(++passed)+' '+s);
try{
 const occupied=await portOpen(3107);
 assert.equal(occupied,false,'local test port occupied');
 server=fork('features/commercial-live/e2e-proposal-server.mjs',[],{env:{...process.env,CRM_BFF_BACKEND:backend,CRM_BFF_BROWSER_ORIGIN:origin},stdio:['ignore','inherit','inherit','ipc'],windowsHide:true});
 await wait(async()=>server.exitCode===null&&(await fetch(origin+'/api/v1/auth/csrf',{signal:AbortSignal.timeout(1000)})).status===200,'Next BFF');
 browser=spawn('C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',['--headless=new','--remote-debugging-port=0','--no-first-run','--no-default-browser-check','--disable-background-networking','--disable-breakpad','--disable-crash-reporter','--disable-crashpad-for-testing','--user-data-dir='+profile,'about:blank'],{stdio:'ignore',windowsHide:true});
 const port=await wait(async()=>Number((await readFile(join(profile,'DevToolsActivePort'),'utf8')).split('\n')[0]),'Chrome CDP');
 debugPort=port;
 const version=await (await fetch('http://127.0.0.1:'+port+'/json/version')).json();
 browserSocket=new WebSocket(version.webSocketDebuggerUrl);await once(browserSocket,'open');
 const tabs=await (await fetch('http://127.0.0.1:'+port+'/json/list')).json();
 ws=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);await once(ws,'open');
 let serial=0;const pending=new Map();
 ws.addEventListener('message',e=>{const m=JSON.parse(e.data);const p=pending.get(m.id);if(p){pending.delete(m.id);m.error?p.reject(new Error(m.error.message)):p.resolve(m.result)}});
 const cdp=(method,params={})=>new Promise((resolve,reject)=>{const id=++serial;const timer=setTimeout(()=>{pending.delete(id);reject(new Error('CDP timeout: '+method))},31070);pending.set(id,{resolve:v=>{clearTimeout(timer);resolve(v)},reject:e=>{clearTimeout(timer);reject(e)}});ws.send(JSON.stringify({id,method,params}))});
 closeBrowser=()=>{if(browserSocket.readyState===WebSocket.OPEN)browserSocket.send(JSON.stringify({id:1,method:'Browser.close'}));return Promise.resolve()};
 const ev=async expression=>{const r=await cdp('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(r.exceptionDetails)throw new Error('browser eval failed');return r.result.value};
 await cdp('Page.enable');await cdp('Runtime.enable');
 await cdp('Page.addScriptToEvaluateOnNewDocument',{source: String.raw`
 (()=>{const original=window.fetch.bind(window),queue=[];let enabled=false,seq=0;
 window.__dispatchRequests=[];
 window.__revisionTest={enable(){enabled=true},disable(){enabled=false},requests(){return queue.map(({id,url,done})=>({id,url,done}))},
 release(id,status){const x=queue.find(x=>x.id===id&&!x.done);if(!x)throw Error('unknown pending request');x.done=true;
  if(status)x.resolve(new Response(JSON.stringify({status}),{status,headers:{'Content-Type':'application/problem+json'}}));else x.resolve(x.response)}};
 window.fetch=async(input,init)=>{const url=new URL(typeof input==='string'?input:input instanceof Request?input.url:String(input),location.href);
  if(url.origin===location.origin&&/^\/api\/v1\/proposals\/[0-9a-f-]{36}\/dispatches$/.test(url.pathname)&&init?.method==='POST')window.__dispatchRequests.push({url:url.pathname,key:new Headers(init.headers).get('Idempotency-Key'),body:JSON.parse(init.body)});
  if(!enabled||url.origin!==location.origin||!/^\/api\/v1\/proposals\/[0-9a-f-]{36}\/revisions\/[1-9][0-9]*$/.test(url.pathname))return original(input,init);
  const id=++seq;const response=await original(input,{...init,signal:undefined});
  return new Promise(resolve=>queue.push({id,url:url.pathname,done:false,response,resolve}));
 };
 window.__downloads=[];
 const click=HTMLAnchorElement.prototype.click;
 HTMLAnchorElement.prototype.click=function(){if(this.href.startsWith('blob:')&&this.download.startsWith('proposal-')){
  const name=this.download;original(this.href).then(r=>r.arrayBuffer()).then(b=>crypto.subtle.digest('SHA-256',b)).then(b=>window.__downloads.push({name,digest:Array.from(new Uint8Array(b),n=>n.toString(16).padStart(2,'0')).join('')}));return;}return click.call(this)};
 })();
 `});

 const go=async path=>{await cdp('Page.navigate',{url:origin+path});await wait(()=>ev('location.pathname === '+JSON.stringify(path)+' && document.readyState === "complete"'),'navigate '+path)};
 const contains=s=>wait(()=>ev('document.body.innerText.includes('+JSON.stringify(s)+')'),'visible '+s);
 const click=async(s)=>{await wait(()=>ev('!!Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled)'),'button '+s);await ev('Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled).click()')};
 const fill=async(selector,value)=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+')'),'field '+selector);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');const p=e.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(p,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("input",{bubbles:true}));e.dispatchEvent(new Event("change",{bubbles:true}));return true})()')};
 async function login(name){
   await go('/login');await fill('#login-email',name+'@example.test');await fill('#login-password','Synthetic-Commercial-Test-Password');await click('Entrar');await contains('Sessão confirmada pelo servidor.');
 }
 const select=async(selector,label)=>{const value=await wait(()=>ev('Array.from(document.querySelectorAll('+JSON.stringify(selector+' option')+')).find(o=>o.textContent==='+JSON.stringify(label)+')?.value'),'option '+label);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("change",{bubbles:true}));return true})()');};
 const logout=async()=>{assert.equal(await ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch("/api/v1/auth/logout",{method:"POST",headers:{"X-CSRF-Token":v.csrfToken}})).then(r=>r.status)'),204)};
 await login('internal');await go('/proposals');await contains('Nenhuma proposta encontrada.');await click('Nova proposta');
 await fill('[aria-label="Título da proposta"]','Browser proposal v1');await fill('[aria-label="Descrição item 1"]','Synthetic drone');await fill('[aria-label="Quantidade item 1"]','2');await fill('[aria-label="Valor unitário item 1"]','12.34');await fill('[aria-label="Desconto absoluto"]','1.68');
 await select('[aria-label="Cliente da proposta"]','Proposal Customer A');await select('[aria-label="Oportunidade da proposta"]','Proposal linked opportunity');
 await select('[aria-label="Condição de pagamento"]','Parcelado');await fill('[aria-label="Número de parcelas"]','3');
 await click('Salvar proposta');await contains('Browser proposal v1');await click('Visualizar proposta');await contains('Total: R$ 23,00');
 const proposalId=await ev('fetch("/api/v1/proposals").then(r=>r.json()).then(p=>p.items[0].id)');assert.match(proposalId,/^[0-9a-f-]{36}$/);pass('linked creation with exact backend total');
 const pdfDigest=rev=>ev('fetch("/api/v1/proposals/'+proposalId+'/revisions/'+rev+'/document").then(async r=>{if(r.status!==200||!r.headers.get("Content-Disposition")?.startsWith("attachment;")||r.headers.get("Content-Type")!=="application/pdf")throw Error("PDF response");const b=await r.arrayBuffer();if(new TextDecoder().decode(b.slice(0,5))!=="%PDF-")throw Error("PDF bytes");return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",b)),n=>n.toString(16).padStart(2,"0")).join("")})');
 const digest=await pdfDigest(1);await contains('Pagamento: 3 parcelas');await contains('Proposta nº');await ev('window.confirm=()=>true');
 const chosen=await wait(()=>ev('document.querySelector("[aria-label=\'Atendimento autorizado\'] option:nth-child(2)")?.textContent'),'eligible conversation');
 await select('[aria-label="Atendimento autorizado"]',chosen);await click('Enviar PDF FAKE');await contains('Operação concluída.');
 await wait(()=>ev('fetch("/api/v1/proposals/'+proposalId+'/dispatches").then(r=>r.json()).then(p=>p.items.some(x=>x.state==="DONE"))'),'FAKE worker DONE',30000);
 await click('Atualizar situação dos envios');await contains('DONE · revisão 1');
 await contains(digest);assert.equal(await ev('fetch("/api/v1/proposals/'+proposalId+'").then(r=>r.json()).then(p=>p.state)'),'DRAFT');
 const sent=await ev('window.__dispatchRequests[0]');assert.ok(sent.key);
 const post=async(key,body)=>ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch('+JSON.stringify(sent.url)+',{method:"POST",headers:{"Content-Type":"application/json","X-CSRF-Token":v.csrfToken,"Idempotency-Key":'+JSON.stringify(key)+'},body:'+JSON.stringify(JSON.stringify(body))+'})).then(r=>r.status)');
 assert.equal(await post(sent.key,sent.body),202);assert.equal(await post(crypto.randomUUID(),sent.body),409);
 pass('HTTP/BFF concrete FAKE document, replay and duplicate rejection');
 await select('[aria-label="Atendimento autorizado"]',chosen);await ev('document.querySelector("[aria-label=\'Confirmar reenvio intencional\']").click()');await click('Reenviar PDF FAKE');
 await wait(()=>ev('fetch("/api/v1/proposals/'+proposalId+'/dispatches").then(r=>r.json()).then(p=>p.items.filter(x=>x.state==="DONE").length===2)'),'intentional resend DONE',30000);
 await click('Atualizar situação dos envios');await wait(()=>ev('Array.from(document.querySelectorAll("[aria-label=\'Envios FAKE\'] p")).filter(e=>e.textContent.includes("DONE · revisão 1")).length===2'),'two DONE in UI');
 await contains('Reenvio explícito');pass('intentional resend requires prior terminal result');
 async function evidence(text){await fill('[aria-label="Evidência comercial"]',text);await ev('(()=>{const e=document.querySelector("[aria-label=\'Confirmar simulação comercial\']");if(!e.checked)e.click();return e.checked})()')}
 await evidence('Simulação: registro comercial de envio');await click('Marcar Aguardando');await contains('Aguardando · versão 1');
 await evidence('Simulação: solicitação de contraproposta');await click('Marcar Contraproposta');await contains('Contraproposta · versão 2');
 await click('Nova revisão');await fill('[aria-label="Título da proposta"]','Browser proposal v2');await fill('[aria-label="Valor unitário item 1"]','15.00');
 await select('[aria-label="Condição de pagamento"]','Personalizado');await fill('[aria-label="Condições personalizadas"]','Pagamento mediante confirmação simulada');
 await click('Salvar proposta');await contains('Browser proposal v2');await contains('Total: R$ 28,32');await contains('Revisão 2');await contains('Pagamento mediante confirmação simulada');
 assert.equal(await pdfDigest(1),digest);assert.notEqual(await pdfDigest(2),digest);pass('counteroffer with evidence, versioned payment and immutable document');
 await click('Ver revisão 1');await contains('Total: R$ 23,00');pass('historical revision in UI');
 await ev('window.__revisionTest.enable()');
 const request=async(n)=>wait(()=>ev('window.__revisionTest.requests().filter(x=>!x.done).length>='+n),'held HTTP revision '+n);
 const disabled=()=>ev('Array.from(document.querySelectorAll("button")).find(e=>e.textContent.trim()==="Baixar PDF")?.disabled===true');
 const section=rev=>ev('!!document.querySelector('+JSON.stringify('section[aria-label="Revisão '+rev+'"]')+')');
 await click('Ver revisão 1');await request(1);assert.equal(await disabled(),true);assert.equal(await section(1),false);assert.equal(await section(2),false);
 await click('Ver revisão 2');await request(2);assert.equal(await disabled(),true);
 await click('Ver revisão 1');await request(3);assert.equal(await disabled(),true);
 const held=await ev('window.__revisionTest.requests().filter(x=>!x.done)');
 assert.deepEqual(held.map(x=>x.url.split('/').at(-1)),['1','2','1']);
 await ev('window.__revisionTest.release('+held[2].id+')');await wait(()=>section(1),'latest revision 1');await wait(async()=>!(await disabled()),'enabled exact revision');
 await ev('window.__revisionTest.release('+held[1].id+');window.__revisionTest.release('+held[0].id+')');await sleep(350);
 assert.equal(await section(1),true);assert.equal(await section(2),false);assert.equal(await disabled(),false);
 await click('Baixar PDF');const download=await wait(()=>ev('window.__downloads[0]'),'historical document download');assert.equal(download.name,'proposal-'+proposalId+'-r1.pdf');assert.equal(download.digest,digest);
 pass('rapid actual HTTP revisions released out of order; exact historic PDF downloaded');
 await click('Ver revisão 1');await request(1);const failed=await ev('window.__revisionTest.requests().find(x=>!x.done).id');
 await ev('window.__revisionTest.release('+failed+',503)');await wait(()=>ev('!!document.querySelector("[role=alert]")'),'revision error');
 assert.equal(await disabled(),true);assert.equal(await section(1),false);assert.equal(await section(2),false);
 await click('Ver revisão 1');await request(1);const retried=await ev('window.__revisionTest.requests().find(x=>!x.done).id');await ev('window.__revisionTest.release('+retried+')');
 await wait(()=>section(1),'same revision retry');await wait(async()=>!(await disabled()),'download restored after authorized retry');
 await ev('window.__revisionTest.disable()');pass('failed revision blocks download and same revision retry restores it');

 await logout();await login('external');await go('/proposals');await contains('Nenhuma proposta encontrada.');assert.equal(await ev('fetch("/api/v1/proposals/'+proposalId+'/revisions/1/document").then(r=>r.status)'),404);assert.equal(await ev('fetch("/api/v1/proposals/'+proposalId+'").then(r=>r.status)'),404);pass('other team and portfolio cannot read or download');
 await logout();successful=true;

}catch(e){console.error('BROWSER SCENARIO FAILED',e.message)}finally{
 const exited=p=>!p||p.exitCode!==null||p.signalCode!==null;
 async function grace(p,ms){if(!exited(p))await Promise.race([once(p,'exit'),sleep(ms)]);}
 try{
   if(closeBrowser)await closeBrowser();
   await grace(browser,10000);
   if(ws)ws.close();if(browserSocket)browserSocket.close();
   if(server?.connected)server.send('shutdown');
   await grace(server,10000);
   for(const p of [browser,server])if(!exited(p)){
      cleanupFailed=true;console.error('GRACEFUL EXIT FAILED',p.pid);
      // Restrict emergency cleanup to child processes created by this test.
      if(process.platform==='win32')spawnSync('taskkill.exe',['/PID',String(p.pid),'/T','/F'],{stdio:'ignore',timeout:10000,windowsHide:true});
      else p.kill();
      await grace(p,5000);
   }
   // A detached crash handler must not be killed by name. Only the exact unique
   // profile path may identify a leftover test process. First allow natural exit.
   let removed=false;
   for(let i=0;i<20;i++){try{await rm(profile,{recursive:true,force:true,maxRetries:0});removed=true;break}catch(e){if(!['EBUSY','EPERM','ENOTEMPTY'].includes(e.code))throw e;await sleep(500)}}
   if(!removed)throw new Error('temporary Chrome profile remains: '+profile);
   assert.equal(await access(profile).then(()=>true,()=>false),false);
   assert.equal(await portOpen(3107),false,'Next port still bound');
   if(debugPort)assert.equal(await portOpen(debugPort),false,'Chrome debug port still bound');
   if(!exited(browser)||!exited(server))throw new Error('test child still alive');
   if(server&&server.exitCode!==0)throw new Error('Next graceful shutdown failed: '+server.exitCode);
   console.log('BROWSER RESOURCES RELEASED');
 }catch(e){cleanupFailed=true;console.error('BROWSER CLEANUP FAILED',e.message)}
 // No success if cleanup fails. Java still validates commercial data for exit 2.
 process.exit(successful?(cleanupFailed?2:0):1);
}
