import assert from 'node:assert/strict';
import {spawn,spawnSync,fork} from 'node:child_process';
import net from 'node:net';
import {mkdtemp,readFile,rm,writeFile,access} from 'node:fs/promises';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {once} from 'node:events';
const backend=process.argv[2];
assert.match(backend,/^http:\/\/127\.0\.0\.1:[0-9]+$/);
const origin='http://localhost:3000';
const portOpen=port=>new Promise(resolve=>{const s=net.connect({host:'127.0.0.1',port});s.setTimeout(800);s.once('connect',()=>{s.destroy();resolve(true)});s.once('error',()=>resolve(false));s.once('timeout',()=>{s.destroy();resolve(true)})});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const wait=async(f,label,ms=25000)=>{const end=Date.now()+ms;while(Date.now()<end){try{const v=await f();if(v)return v}catch{}await sleep(200)}throw new Error('timeout: '+label)};
const profile=await mkdtemp(join(tmpdir(),'crm-e2e-'));
let server,browser,ws,browserSocket,closeBrowser,debugPort,successful=false,cleanupFailed=false;
let passed=0;
const pass=s=>console.log('PASS '+(++passed)+' '+s);
try{
 const occupied=await portOpen(3000);
 assert.equal(occupied,false,'local test port occupied');
 server=fork('features/commercial-live/e2e-next-server.mjs',[],{env:{...process.env,CRM_BFF_BACKEND:backend,CRM_BFF_BROWSER_ORIGIN:origin},stdio:['ignore','inherit','inherit','ipc'],windowsHide:true});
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
 const cdp=(method,params={})=>new Promise((resolve,reject)=>{const id=++serial;const timer=setTimeout(()=>{pending.delete(id);reject(new Error('CDP timeout: '+method))},10000);pending.set(id,{resolve:v=>{clearTimeout(timer);resolve(v)},reject:e=>{clearTimeout(timer);reject(e)}});ws.send(JSON.stringify({id,method,params}))});
 closeBrowser=()=>{if(browserSocket.readyState===WebSocket.OPEN)browserSocket.send(JSON.stringify({id:1,method:'Browser.close'}));return Promise.resolve()};
 const ev=async expression=>{const r=await cdp('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(r.exceptionDetails)throw new Error('browser eval failed');return r.result.value};
 const go=async path=>{await cdp('Page.navigate',{url:origin+path});await wait(()=>ev('location.pathname === '+JSON.stringify(path)+' && document.readyState === "complete"'),'navigate '+path)};
 const contains=s=>wait(()=>ev('document.body.innerText.includes('+JSON.stringify(s)+')'),'visible '+s);
 const click=async(s)=>{await wait(()=>ev('!!Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled)'),'button '+s);await ev('Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled).click()')};
 const fill=async(selector,value)=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+')'),'field '+selector);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');const p=e.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(p,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("input",{bubbles:true}));e.dispatchEvent(new Event("change",{bubbles:true}));return true})()')};
 async function login(name){
   await go('/login');await fill('#login-email',name+'@example.test');await fill('#login-password','Synthetic-Commercial-Test-Password');await click('Entrar');await contains('Sessão confirmada pelo servidor.');
 }
 await go('/notices');await contains('Acesso não autorizado');pass('anonymous route denied');
 await login('master');pass('login form -> BFF -> real session');
 await go('/customers');await contains('Synthetic Customer A');await contains('Synthetic Customer B');await click('Detalhes');await contains('FAKE (simulação)');await contains('Cliente sem vínculo');pass('master customer listing and fake last purchase');
 await go('/notices');await contains('Publicar aviso');
 await fill('form input[maxlength="120"]','Synthetic browser notice');await fill('form textarea','Synthetic browser text');
 await fill('form input[type="datetime-local"]:nth-of-type(1)','2026-11-30T10:00');
 // two distinct date fields under separate labels
 await ev('(()=>{const es=document.querySelectorAll("form input[type=datetime-local]");for(const [i,v] of ["2026-11-30T10:00","2026-11-30T11:00"].entries()){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(es[i],v);es[i].dispatchEvent(new Event("input",{bubbles:true}));es[i].dispatchEvent(new Event("change",{bubbles:true}));}return true})()');
 await click('Publicar');await contains('Aviso publicado.');await contains('Synthetic browser notice');await click('Histórico');await contains('Synthetic browser notice');pass('notice form publish and history via real BFF');
 assert.equal(await ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch("/api/v1/auth/logout",{method:"POST",headers:{"X-CSRF-Token":v.csrfToken}})).then(r=>r.status)'),204);
 await login('external');await go('/customers');await contains('Synthetic Customer B');assert.equal(await ev('document.body.innerText.includes("Synthetic Customer A")'),false);
 await go('/notices');await contains('Synthetic browser notice');assert.equal(await ev('document.body.innerText.includes("Publicar aviso")'),false);assert.equal(await ev('Array.from(document.querySelectorAll("button")).some(e=>e.textContent.trim()==="Histórico")'),false);pass('external portfolio and notice permissions');
 const hidden=await ev('fetch("/api/v1/notices/history").then(r=>r.status)');assert.equal(hidden,403);pass('direct forbidden history request');
 await go('/opportunities');await contains('Funil comercial');await click('Nova oportunidade');
 await fill('form input[maxlength="120"]','Browser synthetic opportunity');
 await click('Salvar oportunidade');await contains('Operação concluída.');await contains('Browser synthetic opportunity');
 await click('Browser synthetic opportunity');await contains('Histórico de movimentações');
 const choose=async(selector,value)=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+')'),'select '+selector);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("change",{bubbles:true}));return true})()')};
 await choose('article select','NEEDS_ASSESSMENT');await click('Mover oportunidade');await contains('Operação concluída.');await click('Browser synthetic opportunity');await contains('versão 1');await choose('article select','QUALIFICATION');await click('Mover oportunidade');await contains('Operação concluída.');await click('Browser synthetic opportunity');await contains('versão 2');
 await cdp('Page.enable');ws.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.method==='Page.javascriptDialogOpening')void cdp('Page.handleJavaScriptDialog',{accept:true})});
 await click('Registrar perda');await click('Confirmar resultado');await contains('Operação concluída.');await contains('Browser synthetic opportunity — Perdida');await click('Browser synthetic opportunity — Perdida · Qualificação');await contains('Histórico de movimentações');pass('opportunity create, advance, return, loss and persistent history');
 await go('/tasks');await contains('Tarefas comerciais');await click('Nova tarefa');await fill('form input[maxlength="120"]','Browser synthetic task');
 const own=await wait(()=>ev('(()=>{const e=document.querySelector("select[aria-label=Responsável]");return e&&Array.from(e.options).find(o=>o.value)?.value})()'),'own assignee');
 await choose('select[aria-label="Responsável"]',own);
 await fill('form input[type="datetime-local"]','2026-11-30T11:00');await click('Salvar tarefa');await contains('Operação concluída.');await click('Browser synthetic task');await contains('Histórico da tarefa');await click('Concluir tarefa');await click('Confirmar tarefa');await contains('Operação concluída.');await contains('Concluída');pass('task create, scoped assignee, history and completion');
 await go('/aftersales');await contains('Pós-venda');await click('Novo acompanhamento');await fill('form input[maxlength="120"]','Browser synthetic aftersales');
 const saleChoice=await wait(()=>ev('(()=>{const e=document.querySelector("select[aria-label=\\"Venda confirmada sintética\\"]");return e&&Array.from(e.options).find(o=>o.value)?.value})()'),'synthetic sale');
 await choose('select[aria-label="Venda confirmada sintética"]',saleChoice);await click('Salvar acompanhamento');await contains('Operação concluída.');await click('Browser synthetic aftersales');await contains('Histórico do pós-venda');await click('Iniciar acompanhamento');await click('Confirmar situação');await contains('Operação concluída.');await contains('Em andamento');pass('aftersales synthetic confirmed sale and state');
 await go('/lead-imports');await contains('Acesso não autorizado');pass('external import denied');
 await go('/visits');await contains('Visitas comerciais');
 // Observe network receipts via CDP without replacing the application's captured fetch.
 await cdp('Network.enable');
 const visitPosts=new Set();let visitResponse;
 ws.addEventListener('message',e=>{const m=JSON.parse(e.data);const p=m.params;
   if(m.method==='Network.requestWillBeSent'&&p.request.method==='POST'&&p.request.url===origin+'/api/v1/visits')visitPosts.add(p.requestId);
   if(m.method==='Network.responseReceived'&&visitPosts.has(p.requestId))visitResponse={requestId:p.requestId,status:p.response.status};
 });
 const initialMonth=await ev('document.querySelector("input[type=month]").value');
 const saoPauloMonth=await ev('new Intl.DateTimeFormat("sv-SE",{timeZone:"America/Sao_Paulo",year:"numeric",month:"2-digit"}).format(new Date())');
 assert.equal(initialMonth,saoPauloMonth);assert.match(initialMonth,/^[0-9]{4}-[0-9]{2}$/);
 await click('Nova visita');
 const firstOption=async selector=>wait(()=>ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');return e&&!e.disabled&&Array.from(e.options).find(o=>o.value)?.value})()'),'authorized option '+selector);
 const ownVisit=await firstOption('select[aria-label="Responsável"]');await choose('select[aria-label="Responsável"]',ownVisit);
 const ownCustomer=await firstOption('select[aria-label="Cliente"]');await choose('select[aria-label="Cliente"]',ownCustomer);
 await fill('form input[type="datetime-local"]','2026-11-30T14:00');await fill('form textarea','Browser synthetic visit');await click('Salvar visita');await contains('Operação concluída.');
 const networkReceipt=await wait(()=>visitResponse,'visit POST receipt');
 const receiptBody=await wait(async()=>{const r=await cdp('Network.getResponseBody',{requestId:networkReceipt.requestId});return JSON.parse(r.base64Encoded?Buffer.from(r.body,'base64').toString('utf8'):r.body)},'visit POST body');
 const receipt={...receiptBody,status:networkReceipt.status};
 assert.equal(receipt.status,201);assert.equal(receipt.version,0);assert.match(receipt.id,/^[a-f0-9-]{36}$/i);
 const read=async path=>ev('fetch("/api/v1/"+'+JSON.stringify(path)+').then(async r=>({status:r.status,body:await r.json()}))');
 const detail=await read('visits/'+receipt.id);assert.equal(detail.status,200);
 assert.equal(detail.body.id,receipt.id);assert.equal(detail.body.customerId,ownCustomer);assert.equal(detail.body.customerName,'Synthetic Customer B');assert.equal(detail.body.assigneeId,ownVisit);
 assert.equal(new Date(detail.body.startsAt).toISOString(),'2026-11-30T17:00:00.000Z');assert.equal(detail.body.state,'SCHEDULED');
 const nov=await read('visits?'+new URLSearchParams({from:'2026-11-01T03:00:00Z',until:'2026-12-01T03:00:00Z',limit:'100'}));
 const dec=await read('visits?'+new URLSearchParams({from:'2026-12-01T03:00:00Z',until:'2027-01-01T03:00:00Z',limit:'100'}));
 assert.equal(nov.status,200);assert.equal(dec.status,200);
 assert.equal(nov.body.items.filter(v=>v.id===receipt.id).length,1);assert.equal(dec.body.items.filter(v=>v.id===receipt.id).length,0);
 assert.equal(await ev('document.querySelector("input[type=month]").value'),initialMonth);
 assert.equal(await ev('!!document.querySelector("form input[type=datetime-local]")'),false);
 console.log('VISIT_MONTH_PROOF POST=201 GET=200 UTC=2026-11-30T17:00:00Z initialMonth='+initialMonth+' NOV=1 DEC=0 formClosed=true');
 // The list deliberately retains its selected month after creation. Explicitly select the fixture month.
 await fill('input[type="month"]','2026-11');await wait(()=>ev('document.querySelector("input[type=month]").value==="2026-11"'),'fixture month selected');
 await click('Lista');await contains('Synthetic Customer B');await wait(()=>ev('!!Array.from(document.querySelectorAll("button")).find(e=>e.textContent.includes("Synthetic Customer B")&&e.textContent.includes("Agendada"))'),'visit listing');
 await ev('Array.from(document.querySelectorAll("button")).find(e=>e.textContent.includes("Synthetic Customer B")&&e.textContent.includes("Agendada")).click()');
 await contains('Histórico da visita');await click('Editar / reagendar');await fill('form input[type="datetime-local"]','2026-11-30T15:00');await click('Salvar visita');await contains('Operação concluída.');pass('visit create and reschedule through real BFF');
 assert.equal(await ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch("/api/v1/auth/logout",{method:"POST",headers:{"X-CSRF-Token":v.csrfToken}})).then(r=>r.status)'),204);
 await login('master');
 await go('/lead-imports');await contains('Importação CSV');
 const chooseNamed=async(selector,name)=>{const value=await wait(()=>ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');return e&&!e.disabled&&Array.from(e.options).find(o=>o.textContent.trim()==='+JSON.stringify(name)+')?.value})()'),'named assignee '+name);await choose(selector,value);return value};
 await chooseNamed('select[aria-label="Responsável"]','internal');
 const csvPath=join(profile,'synthetic.csv');await writeFile(csvPath,'name,phone\nBrowser import,+5537999990000\n');
 await cdp('DOM.enable');const doc=await cdp('DOM.getDocument');const input=await cdp('DOM.querySelector',{nodeId:doc.root.nodeId,selector:'input[type=file]'});await cdp('DOM.setFileInputFiles',{nodeId:input.nodeId,files:[csvPath]});
 await click('Gerar prévia');await contains('Aprovados: 1');await click('Confirmar importação');await contains('Importação concluída');await contains('Importados: 1');pass('CSV real file upload, preview and authenticated import');
 await go('/opportunities');await click('Nova oportunidade');await fill('form input[maxlength="120"]','Browser win initial');await chooseNamed('select[aria-label="Responsável"]','internal');await click('Salvar oportunidade');await contains('Operação concluída.');await click('Browser win initial');await click('Editar oportunidade');await fill('form input[maxlength="120"]','Browser win edited');await click('Salvar oportunidade');await contains('Operação concluída.');await click('Browser win edited');await contains('versão 1');await click('Registrar ganho');await click('Confirmar resultado');await contains('Operação concluída.');await contains('Browser win edited — Ganha');pass('opportunity assignment, edit and won');
 await go('/tasks');await click('Nova tarefa');await fill('form input[maxlength="120"]','Browser cancel initial');await chooseNamed('select[aria-label="Responsável"]','internal');await fill('form input[type="datetime-local"]','2026-11-30T16:00');await click('Salvar tarefa');await contains('Operação concluída.');await click('Browser cancel initial');await click('Editar tarefa');await fill('form input[maxlength="120"]','Browser cancel edited');await chooseNamed('select[aria-label="Responsável"]','supervisor');await click('Salvar tarefa');await contains('Operação concluída.');await click('Browser cancel edited');await click('Cancelar tarefa');await click('Confirmar tarefa');await contains('Operação concluída.');await contains('Cancelada');pass('task edit, reassignment and cancellation');
 await go('/campaigns');await click('Nova campanha');await fill('form input[maxlength="120"]','Browser synthetic campaign');
 await fill('form textarea','Synthetic campaign description');
 
 await ev('(()=>{const es=Array.from(document.querySelectorAll("form input[type=date]")).slice(-2);for(const [i,v] of ["2026-11-29","2026-12-02"].entries()){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(es[i],v);es[i].dispatchEvent(new Event("input",{bubbles:true}));es[i].dispatchEvent(new Event("change",{bubbles:true}));}return true})()');
 await choose('form:has(button[type=submit]) select:has(option[value=GLOBAL])','GLOBAL');
 await click('Salvar campanha');await contains('Operação concluída.');await click('Browser synthetic campaign');await contains('Oportunidades ganhas vinculadas: 0');
 await chooseNamed('select[aria-label="Oportunidade"]','Browser win edited · WON');await click('Vincular oportunidade');await contains('Operação concluída.');
 await click('Browser synthetic campaign');await contains('Oportunidades ganhas vinculadas: 1');pass('campaign global, explicit won link and distinct conversion');
 await go('/routing');await contains('Calendário de distribuição');await fill('input[type=date]','2026-12-07');await click('Adicionar feriado');await click('Salvar e recalcular');await contains('Operação concluída.');await contains('Versão 1');pass('master calendar update and revision');
 await go('/alerts');await contains('Alertas de escalonamento');await contains('Atendimento escalonado');assert.equal(await ev('Array.from(document.querySelectorAll("strong")).filter(e=>e.textContent==="Atendimento escalonado").length'),2);pass('master escalation alerts');
 assert.equal(await ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch("/api/v1/auth/logout",{method:"POST",headers:{"X-CSRF-Token":v.csrfToken}})).then(r=>r.status)'),204);
 await login('supervisor');await go('/alerts');await contains('Atendimento escalonado');assert.equal(await ev('Array.from(document.querySelectorAll("strong")).filter(e=>e.textContent==="Atendimento escalonado").length'),1);await go('/routing');await contains('Acesso não autorizado');pass('supervisor scoped alerts and calendar denial');
 await go('/notices');await contains('Avisos internos');await cdp('Emulation.setDeviceMetricsOverride',{width:360,height:800,deviceScaleFactor:1,mobile:true});assert.equal(await ev('document.documentElement.scrollWidth <= innerWidth+1'),true);pass('mobile notice layout');
 console.log('BROWSER E2E '+passed+' PASS');successful=true;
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
   assert.equal(await portOpen(3000),false,'Next port still bound');
   if(debugPort)assert.equal(await portOpen(debugPort),false,'Chrome debug port still bound');
   if(!exited(browser)||!exited(server))throw new Error('test child still alive');
   if(server&&server.exitCode!==0)throw new Error('Next graceful shutdown failed: '+server.exitCode);
   console.log('BROWSER RESOURCES RELEASED');
 }catch(e){cleanupFailed=true;console.error('BROWSER CLEANUP FAILED',e.message)}
 // No success if cleanup fails. Java still validates commercial data for exit 2.
 process.exit(successful?(cleanupFailed?2:0):1);
}
