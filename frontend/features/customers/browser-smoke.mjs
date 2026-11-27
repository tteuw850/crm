// Playwright fixtures only. No operational API or permissions are replaced.
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
const require=createRequire(import.meta.url);
const {chromium,expect:baseExpect}=require(process.env.PLAYWRIGHT_MODULE||'@playwright/test');
const expect=baseExpect.configure({timeout:30000});
const origin='http://127.0.0.1:3107',root=origin+'/api/v1/customers';
const id='00000000-0000-4000-8000-000000000001',other='00000000-0000-4000-8000-000000000002';
const row={id,kind:'PERSON',name:'Cliente sintético A',email:'fixture@example.test',phone:null,document:null,city:'Cidade teste',uf:'MG',active:true,ownerUserId:id,teamId:id,version:2,createdAt:'2026-11-26T15:00:00Z',updatedAt:'2026-11-26T15:00:00Z',favorite:true};
const second={...row,id:other,name:'Cliente sintético B',favorite:false};
const view={id,name:'Fixture',email:'fixture@example.test',status:'ACTIVE',roleCode:'MASTER',teamIds:[id],capabilities:[]};
let caps=[],status=200,delay=0,calls=[],count=0,browser;
const pass=label=>console.log('PASS '+(++count)+' - '+label);
try{
 browser=await chromium.launch({headless:true,...(process.env.SHELL_BROWSER_PATH?{executablePath:process.env.SHELL_BROWSER_PATH}:{})});
 const ctx=await browser.newContext({viewport:{width:1440,height:900},colorScheme:'light'});
 const page=await ctx.newPage();page.setDefaultTimeout(30000);
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const region=page.getByRole('region',{name:'Clientes',exact:true});
 const list=region.getByRole('region',{name:'Lista de clientes'});
 const open=()=>page.goto(origin+'/customers',{waitUntil:'domcontentloaded',timeout:90000});
 await open();await expect(region.getByRole('alert')).toContainText('indisponível');await expect(list).toHaveCount(0);pass('real build without BFF fails closed');
 await page.route(origin+'/api/v1/auth/me',async route=>route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({...view,capabilities:caps})}));
 await page.route(root+'**',async route=>{
   const url=new URL(route.request().url());
   calls.push({path:url.pathname,q:Object.fromEntries(url.searchParams),method:route.request().method()});
   assert.equal(route.request().method(),'GET');
   if(delay)await new Promise(r=>setTimeout(r,delay));
   if(status!==200)return route.fulfill({status,contentType:'application/problem+json',headers:status===429?{'Retry-After':'2'}:{},body:JSON.stringify({detail:'fixture private'})});
   let data;
   if(url.pathname.endsWith('/'+id))data=row;
   else if(url.pathname.endsWith('/'+other))data=second;
   else if(url.searchParams.get('q')==='vazio')data={items:[],nextCursor:null};
   else if(url.searchParams.get('cursor')==='next')data={items:[second],nextCursor:null};
   else data={items:[row],nextCursor:'next'};
   await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify(data)});
 });
 await open();await expect(region.getByRole('alert')).toContainText('não autorizado');assert.equal(calls.length,0);pass('MASTER without read cannot query customers');
 caps=['customer.read','customer.create','customer.update','customer.favorite.manage','customer.history.read'];
 delay=700;await open();await expect(list.getByText('Carregando clientes...')).toBeVisible();await expect(list.getByText(row.name,{exact:false})).toBeVisible();delay=0;
 await expect(region.getByRole('button',{name:'Novo cliente'})).toHaveCount(0);
 await expect(region.getByLabel('Incluir inativos cadastrais')).toHaveCount(0);
 pass('read grant only, candidate actions and inactive filter denied');
 await region.getByRole('button',{name:'Próxima',exact:true}).click();await expect(list.getByText(second.name,{exact:false})).toBeVisible();assert.equal(calls.at(-1).q.cursor,'next');
 await region.getByRole('button',{name:'Anterior',exact:true}).click();await expect(list.getByText(row.name,{exact:false})).toBeVisible();assert.ok(!calls.at(-1).q.cursor);
 pass('opaque cursor next and previous');
 await region.getByLabel('Buscar',{exact:true}).fill('nome & cidade');await region.getByLabel('Cidade',{exact:true}).fill('Cidade teste');await region.getByLabel('UF',{exact:true}).selectOption('MG');await region.getByLabel('Tipo',{exact:true}).selectOption('PERSON');await region.getByLabel('Somente favoritos').check();
 await region.getByRole('button',{name:'Buscar',exact:true}).click();await expect(list.getByText(row.name,{exact:false})).toBeVisible();
 assert.deepEqual(calls.at(-1).q,{q:'nome & cidade',city:'Cidade teste',uf:'MG',kind:'PERSON',favoriteOnly:'true',includeInactive:'false',limit:'20'});
 pass('search and permitted filters submitted literally');
 await region.getByLabel('Buscar',{exact:true}).fill('vazio');await region.getByRole('button',{name:'Buscar',exact:true}).click();await expect(list.getByText('Nenhum cliente encontrado.')).toBeVisible();
 await region.getByRole('button',{name:'Limpar filtros'}).click();await expect(list.getByText(row.name,{exact:false})).toBeVisible();pass('empty state and reset filters');
 await region.getByRole('button',{name:'Detalhes de '+row.name}).click();await expect(region.getByText('Detalhes do cliente',{exact:true})).toBeVisible();await expect(region.getByText('fixture@example.test',{exact:true})).toBeVisible();
 for(const name of ['Editar','Remover favorito','Favoritar','Ver histórico'])await expect(region.getByRole('button',{name,exact:true})).toHaveCount(0);
 pass('detail and denied edit/favorite/history');
 await region.getByRole('button',{name:'Voltar à lista'}).click();
 caps=['customer.read','customer.inactive.read'];await open();await expect(region.getByLabel('Incluir inativos cadastrais')).toBeVisible();await region.getByLabel('Incluir inativos cadastrais').check();await region.getByRole('button',{name:'Buscar',exact:true}).click();await expect(list.getByText(row.name,{exact:false})).toBeVisible();assert.equal(calls.at(-1).q.includeInactive,'true');pass('explicit inactive capability');
 for(const [code,label] of [[401,'Sessão expirada'],[403,'não autorizado'],[429,'Limite de consultas'],[503,'indisponível']]){
   status=code;await open();await expect(region.getByRole('alert')).toContainText(label);await expect(list).toHaveCount(0);
   if(code===401)await expect(region.getByRole('link',{name:'Entrar novamente'})).toHaveAttribute('href','/login');
   if(code===429){await expect(region.getByRole('button',{name:'Verificar novamente'})).toBeDisabled();await expect(region.getByRole('button',{name:'Verificar novamente'})).toBeEnabled({timeout:10000});}
   pass('HTTP '+code+' hides data');
 }
 status=200;await open();await expect(list.getByText(row.name,{exact:false})).toBeVisible();
 caps=[];await page.evaluate(()=>window.dispatchEvent(new Event('focus')));await expect(region.getByRole('alert')).toContainText('não autorizado');await expect(list).toHaveCount(0);pass('permission revocation on revalidation');
 caps=['customer.read'];await open();await expect(list.getByText(row.name,{exact:false})).toBeVisible();
 await page.getByRole('button',{name:'Tema escuro',exact:true}).click();await expect(page.locator('html')).toHaveAttribute('data-theme','dark');
 await page.getByRole('button',{name:'Tema claro',exact:true}).click();await expect(page.locator('html')).toHaveAttribute('data-theme','light');pass('existing themes');
 await region.getByLabel('Buscar',{exact:true}).focus();await expect(region.getByLabel('Buscar',{exact:true})).toBeFocused();await page.keyboard.press('Enter');await expect(list.getByText(row.name,{exact:false})).toBeVisible();
 await expect(region.getByRole('heading',{name:'Clientes',level:1})).toHaveCount(1);await expect(list.getByRole('list')).toHaveCount(1);pass('keyboard, labels, heading and semantic list');
 for(const width of [768,360]){await page.setViewportSize({width,height:800});await expect(region).toBeVisible();assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));}pass('tablet and mobile without overflow');
 const storage=await page.evaluate(()=>JSON.stringify({local:localStorage,session:sessionStorage}));assert.ok(!storage.includes('fixture@example.test')&&!storage.includes('customer.read'));assert.deepEqual(errors,[]);assert.ok(calls.every(c=>c.method==='GET'));pass('no customer data or capabilities persisted, no mutations, zero page errors');
 await ctx.close();console.log('Browser checks passed: '+count);
}finally{if(browser)await browser.close();}
