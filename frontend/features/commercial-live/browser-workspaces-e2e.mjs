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
 const cdp=(method,params={})=>new Promise((resolve,reject)=>{const id=++serial;const timer=setTimeout(()=>{pending.delete(id);reject(new Error('CDP timeout: '+method))},30000);pending.set(id,{resolve:v=>{clearTimeout(timer);resolve(v)},reject:e=>{clearTimeout(timer);reject(e)}});ws.send(JSON.stringify({id,method,params}))});
 closeBrowser=()=>{if(browserSocket.readyState===WebSocket.OPEN)browserSocket.send(JSON.stringify({id:1,method:'Browser.close'}));return Promise.resolve()};
 const ev=async expression=>{const r=await cdp('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(r.exceptionDetails)throw new Error('browser eval failed');return r.result.value};
 await cdp('Page.enable');await cdp('Runtime.enable');
 const go=async path=>{await cdp('Page.navigate',{url:origin+path});await wait(()=>ev('location.pathname === '+JSON.stringify(path)+' && document.readyState === "complete"'),'navigate '+path)};
 const contains=s=>wait(()=>ev('document.body.innerText.includes('+JSON.stringify(s)+')'),'visible '+s);
 const click=async(s)=>{await wait(()=>ev('!!Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled)'),'button '+s);await ev('Array.from(document.querySelectorAll("button,a")).find(e=>e.textContent.trim()==='+JSON.stringify(s)+'&&!e.disabled).click()')};
 const fill=async(selector,value)=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+')'),'field '+selector);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');const p=e.tagName==="TEXTAREA"?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(p,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("input",{bubbles:true}));e.dispatchEvent(new Event("change",{bubbles:true}));return true})()')};
 async function login(name){
   await go('/login');await fill('#login-email',name+'@example.test');await fill('#login-password','Synthetic-Commercial-Test-Password');await click('Entrar');await contains('Sessão confirmada pelo servidor.');
 }
 const select=async(selector,value)=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+') && Array.from(document.querySelector('+JSON.stringify(selector)+').options).some(o=>o.value==='+JSON.stringify(value)+')'),'select '+selector);await ev('(()=>{const e=document.querySelector('+JSON.stringify(selector)+');Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype,"value").set.call(e,'+JSON.stringify(value)+');e.dispatchEvent(new Event("change",{bubbles:true}));return true})()')};
 const clickSelector=async selector=>{await wait(()=>ev('!!document.querySelector('+JSON.stringify(selector)+')'),'selector '+selector);await ev('document.querySelector('+JSON.stringify(selector)+').click()')};
 const logout=async()=>{assert.equal(await ev('fetch("/api/v1/auth/csrf").then(r=>r.json()).then(v=>fetch("/api/v1/auth/logout",{method:"POST",headers:{"X-CSRF-Token":v.csrfToken}})).then(r=>r.status)'),204)};
 await login('master');await go('/customers');await contains('Synthetic Customer A');
 await clickSelector('[aria-label="Detalhes de Synthetic Customer A"]');await contains('Equipamentos vinculados');await contains('Nenhum equipamento encontrado.');
 await click('Novo equipamento');await fill('[aria-label="Modelo do equipamento"]','Browser workspace drone');await fill('[aria-label="Série do equipamento"]','BROWSER-S-001');await click('Salvar equipamento');await contains('Browser workspace drone');
 await click('Editar equipamento');await fill('[aria-label="Modelo do equipamento"]','Browser workspace edited');await fill('[aria-label="Série do equipamento"]','BROWSER-S-002');await click('Salvar equipamento');await contains('Browser workspace edited');
 await click('Histórico do equipamento');await contains('Browser workspace drone');await contains('BROWSER-S-002');await contains('Versão 1');pass('equipment creation, edit and persisted before/after history');
 await go('/leads');await contains('Fila de leads');await contains('Somente metadados');await click('Atribuir lead');
 const external=await wait(()=>ev('Array.from(document.querySelectorAll(\'select[aria-label="Responsável do lead"] option\')).find(o=>o.textContent.startsWith("external"))?.value'),'external destination');
 await select('select[aria-label="Responsável do lead"]',external);await click('Confirmar responsável');await contains('Operação concluída.');
 await click('Leads atribuídos');await contains('Synthetic workspace lead');await select('select[aria-label="Classificar lead"]','HOT');await contains('Quente');await contains('Operação concluída.');
 await click('Transferir lead');const internal=await wait(()=>ev('Array.from(document.querySelectorAll(\'select[aria-label="Responsável do lead"] option\')).find(o=>o.textContent.startsWith("internal"))?.value'),'internal destination');
 await select('select[aria-label="Responsável do lead"]',internal);await click('Confirmar responsável');await contains('Operação concluída.');await click('Histórico do lead');await contains('TRANSFER');await contains('CLASSIFY');await contains('Quente');pass('manual assignment, classification and transfer with history');
 await go('/sellers');await contains('Gestão de vendedores e equipes');await contains('Vendedor interno');await click('Consultar vínculo do vendedor');await contains('Equipes:');await click('Usuários e vínculos');await contains('internal');
 await click('Equipes');await contains('Equipes');await click('Perfis');await contains('Perfis cadastrados');await contains('Master');pass('administration user, team, seller and role directories');
 await logout();await login('external');await go('/customers');await contains('Synthetic Customer B');assert.equal(await ev('document.body.innerText.includes("Synthetic Customer A")'),false);
 await go('/leads');await click('Leads atribuídos');await contains('Nenhum lead encontrado.');assert.equal(await ev('document.body.innerText.includes("Synthetic workspace lead")'),false);
 await go('/sellers');await contains('Acesso não autorizado ou sessão expirada.');pass('external portfolio and administrative denial');
 await logout();await login('internal');await go('/leads');await click('Leads atribuídos');await contains('Synthetic workspace lead');await contains('Quente');assert.equal(await ev('document.body.innerText.includes("Transferir lead")'),false);
 await go('/customers');await contains('Synthetic Customer A');await clickSelector('[aria-label="Detalhes de Synthetic Customer A"]');await contains('Browser workspace edited');pass('destination seller sees transferred lead and own equipment, no transfer');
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
   assert.equal(await portOpen(3000),false,'Next port still bound');
   if(debugPort)assert.equal(await portOpen(debugPort),false,'Chrome debug port still bound');
   if(!exited(browser)||!exited(server))throw new Error('test child still alive');
   if(server&&server.exitCode!==0)throw new Error('Next graceful shutdown failed: '+server.exitCode);
   console.log('BROWSER RESOURCES RELEASED');
 }catch(e){cleanupFailed=true;console.error('BROWSER CLEANUP FAILED',e.message)}
 // No success if cleanup fails. Java still validates commercial data for exit 2.
 process.exit(successful?(cleanupFailed?2:0):1);
}
