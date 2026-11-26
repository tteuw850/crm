// Test-only HTTP fixture: serves contract responses on an isolated loopback
// origin and forwards non-auth GETs to the isolated Next build. Not a BFF.
import assert from 'node:assert/strict';
import http from 'node:http';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium, expect: baseExpect } = require(process.env.PLAYWRIGHT_MODULE || '@playwright/test');
const expect = baseExpect.configure({ timeout: 30000 }); const target = 'http://127.0.0.1:3104';
const origin = 'http://127.0.0.1:3105';
const view = { id: '00000000-0000-4000-8000-000000000001', name: 'Fixture', email: 'fixture@example.test', status: 'ACTIVE', roleCode: 'MASTER', teamIds: [], capabilities: [] };
const prefix = '/api/v1/auth/';
let mode = 200, posts = 0, calls = [], session = false;
function send(res, status, body, headers = {}) {
  res.writeHead(status, { 'Cache-Control': 'no-store', 'Content-Type': 'application/json', ...headers });
  res.end(body === undefined ? undefined : JSON.stringify(body));
}
const fixture = http.createServer(async (req,res) => {
  try {
    const path = new URL(req.url, origin).pathname;
    if (!path.startsWith(prefix)) {
      if (req.method !== 'GET') return send(res,405,{});
      const upstream = http.get(target + req.url, r => {
        res.writeHead(r.statusCode, r.headers); r.pipe(res);
      });
      upstream.on('error', () => { if (!res.headersSent) send(res,503,{}); else res.end(); });
      return;
    }
    const action = path.slice(prefix.length);
    calls.push(action);
    const cookie = req.headers.cookie || '';
    const valid = session && cookie.includes('a304_fixture_session=test-session');
    if (action === 'me' && req.method === 'GET') return send(res,valid ? 200 : 401,valid ? view : {});
    if (action === 'csrf' && req.method === 'GET') {
      return send(res,200,{csrfToken:valid ? 'session-csrf' : 'pre-csrf'},
        valid ? {} : {'Set-Cookie':'a304_fixture_pre=test-pre; HttpOnly; SameSite=Lax; Path=/'});
    }
    if (action === 'login' && req.method === 'POST') {
      posts++;
      const chunks = []; for await (const chunk of req) chunks.push(chunk);
      const data = JSON.parse(Buffer.concat(chunks).toString());
      assert.deepEqual(Object.keys(data).sort(),['email','password']);
      assert.equal(data.email,'fixture@example.test');
      assert.equal(data.password,' fixture password ');
      assert.equal(req.headers.origin,origin);
      assert.equal(req.headers['x-csrf-token'],'pre-csrf');
      assert.ok(cookie.includes('a304_fixture_pre=test-pre'));
      await new Promise(resolve=>setTimeout(resolve,350));
      if (mode !== 200) return send(res,mode,{title:'synthetic failure'},mode===429 ? {'Retry-After':'2'} : {});
      session = true;
      return send(res,200,view,{'Set-Cookie':['a304_fixture_session=test-session; HttpOnly; SameSite=Lax; Path=/','a304_fixture_pre=; Max-Age=0; HttpOnly; SameSite=Lax; Path=/']});
    }
    if (action === 'logout' && req.method === 'POST') {
      assert.ok(valid); assert.equal(req.headers.origin,origin); assert.equal(req.headers['x-csrf-token'],'session-csrf');
      session = false;
      return send(res,204,undefined,{'Set-Cookie':'a304_fixture_session=; Max-Age=0; HttpOnly; SameSite=Lax; Path=/'});
    }
    return send(res,404,{});
  } catch(error) { console.error('Fixture assertion:', error.message); send(res,500,{}); }
});
await new Promise((resolve,reject) => { fixture.once('error',reject); fixture.listen(3105,'127.0.0.1',resolve); });
let browser;
let count = 0;
const pass = label => console.log('PASS ' + (++count) + ' - ' + label);
try {
  browser = await chromium.launch({headless:true,...(process.env.SHELL_BROWSER_PATH ? {executablePath:process.env.SHELL_BROWSER_PATH} : {})});
  const ctx = await browser.newContext({viewport:{width:1440,height:900},colorScheme:'light'});
  const page = await ctx.newPage(); page.setDefaultTimeout(30000);
  const errors = [];
  page.on('pageerror',e=>errors.push(e.message));
  const response = await page.goto(target + '/login',{waitUntil:'domcontentloaded',timeout:90000});
  assert.equal(response.status(),200);
  await expect(page.locator('form').getByRole('alert')).toContainText('indisponível');
  await expect(page.getByRole('button',{name:'Entrar',exact:true})).toBeEnabled();
  pass('real build without BFF fails closed');
  await page.goto(origin + '/login',{waitUntil:'domcontentloaded',timeout:90000});
  const email = page.getByLabel('E-mail',{exact:true});
  const password = page.getByLabel('Senha',{exact:true});
  const submit = page.getByRole('button',{name:'Entrar',exact:true});
  await expect(submit).toBeEnabled();
  await submit.click();
  await expect(email).toBeFocused();
  await expect(email).toHaveAttribute('aria-invalid','true');
  assert.equal(posts,0);
  pass('validation and keyboard focus without network mutation');
  const fill = async () => { await email.fill('fixture@example.test'); await password.fill(' fixture password '); };
  await fill();
  await page.getByRole('button',{name:'Mostrar senha'}).click();
  await expect(password).toHaveAttribute('type','text');
  await page.getByRole('button',{name:'Ocultar senha'}).click();
  await expect(password).toHaveAttribute('type','password');
  pass('password visibility toggle');
  for (const [status,message] of [[401,'E-mail ou senha incorretos'],[403,'autorizar'],[429,'Muitas tentativas'],[503,'indisponível']]) {
    mode = status;
    await fill();
    await submit.click();
    await expect(page.getByRole('button',{name:'Entrando...'})).toBeDisabled();
    await expect(page.locator('form').getByRole('alert')).toContainText(message);
    await expect(password).toHaveValue('');
    if (status === 429) {
      await expect(page.getByRole('button',{name:'Aguarde'})).toBeDisabled();
      await expect(submit).toBeEnabled({timeout:6000});
    }
    pass('HTTP ' + status + ' response and cleared password');
  }
  mode = 200;
  await fill();
  const start = posts;
  await submit.click();
  await expect(page.getByRole('button',{name:'Entrando...'})).toBeDisabled();
  await expect(page.getByText('Sessão confirmada pelo servidor.')).toBeVisible();
  assert.equal(posts,start+1);
  assert.deepEqual(calls.slice(-3),['csrf','login','me']);
  const cookies = await ctx.cookies(origin);
  assert.ok(cookies.some(c=>c.name==='a304_fixture_session' && c.httpOnly));
  assert.ok(!cookies.some(c=>c.name==='a304_fixture_pre'));
  assert.ok(!(await page.evaluate(()=>document.cookie)).includes('a304_fixture_session'));
  pass('same-origin HTTP pre-session CSRF, login, confirmed me, HttpOnly and two Set-Cookie headers');
  await page.reload({waitUntil:'domcontentloaded',timeout:90000});
  await expect(page.getByText('Sessão confirmada pelo servidor.')).toBeVisible();
  pass('reload restores only server-confirmed session');
  await page.getByRole('button',{name:'Sair',exact:true}).click();
  await expect(submit).toBeEnabled();
  assert.ok(!(await ctx.cookies(origin)).some(c=>c.name==='a304_fixture_session'));
  assert.deepEqual(calls.slice(-2),['csrf','logout']);
  pass('logout obtains fresh CSRF and clears cookie');
  await page.getByRole('button',{name:'Tema escuro',exact:true}).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme','dark');
  await page.getByRole('button',{name:'Tema claro',exact:true}).click();
  await expect(page.locator('html')).toHaveAttribute('data-theme','light');
  pass('existing light/dark theme');
  for (const width of [768,360]) {
    await page.setViewportSize({width,height:800});
    await expect(submit).toBeVisible();
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
  }
  pass('tablet and mobile without horizontal overflow');
  assert.ok(!(await page.evaluate(()=>JSON.stringify(localStorage))).includes('test-session'));
  assert.ok(!(await page.evaluate(()=>JSON.stringify(sessionStorage))).includes('test-session'));
  assert.deepEqual(errors,[]);
  pass('no session secret in web storage and no uncaught page errors');
  await ctx.close();
  console.log('Browser checks passed: ' + count);
} finally {
  if (browser) await browser.close();
  fixture.closeAllConnections();
  await new Promise(resolve=>fixture.close(resolve));
}
