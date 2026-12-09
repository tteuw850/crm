import assert from 'node:assert/strict';
import {test} from 'node:test';
import {createRequire} from 'node:module';
import {createElement} from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
const require=createRequire(import.meta.url);
const m=require('../../node_modules/.cache/commercial-preview-test/model.js');
const ui=require('../../node_modules/.cache/commercial-preview-test/CommercialPreviews.js');
const now=Date.parse('2026-11-30T13:00:00Z');
const stages=m.stageLabels.map((label,i)=>({label,code:'demo-'+i}));
const row=(id,stage,outcome='OPEN')=>({id,title:'Fixture '+id,stage,outcome,version:0});
test('pipeline order and outcomes preserve last stage',()=>{
 const p=m.pipeline([row('a','demo-0'),row('b','demo-2','WON'),row('c','demo-1','LOST')],stages);
 assert.deepEqual(p.columns.map(c=>c.items.length),[1,0,0,0]);
 assert.equal(p.closed[0].lastStage,stages[2].label);assert.equal(p.closed[1].stage,'demo-1');
});
test('pipeline rejects unknown stages and duplicate ids',()=>{
 assert.throws(()=>m.pipeline([row('a','unknown')],stages));
 assert.throws(()=>m.pipeline([row('a','demo-0'),row('a','demo-1')],stages));
 assert.throws(()=>m.pipeline([],stages.slice(1)));
});
test('pipeline query and outcome are independent',()=>{
 const p=m.pipeline([row('a','demo-0'),row('b','demo-1','WON')],stages,'fixture b','WON');
 assert.equal(p.closed.length,1);assert.equal(p.columns.flatMap(c=>c.items).length,0);
});
const notice={title:'Test',content:'<script>demo</script>',audience:'GLOBAL',teamIds:[],validFrom:'2026-11-30T12:00:00Z',validUntil:'2026-11-30T14:00:00Z'};
test('notice validity boundary and team isolation',()=>{
 const rows=[{...notice,id:'a'},{...notice,id:'b',audience:'TEAMS',teamIds:['B']},{...notice,id:'c',validUntil:'2026-11-30T13:00:00Z'},{...notice,id:'d',validFrom:'2026-11-30T13:01:00Z'}];
 assert.deepEqual(m.currentNotices(rows,now,['A']).map(r=>r.id),['a']);
 assert.deepEqual(m.currentNotices(rows,now,['B']).map(r=>r.id),['a','b']);
});
test('notice validates limits audience and chronology',()=>{
 assert.deepEqual(m.validateNotice(notice,['A'],now),[]);
 assert.ok(m.validateNotice({...notice,title:' ',teamIds:['A']},['A'],now).includes('TITLE'));
 assert.ok(m.validateNotice({...notice,audience:'TEAMS',teamIds:['B']},['A'],now).includes('AUDIENCE'));
 assert.ok(m.validateNotice({...notice,validUntil:notice.validFrom},['A'],now).includes('VALIDITY'));
});
test('Sao Paulo conversion is independent of browser timezone',()=>{
 assert.equal(m.localToUtc('2026-11-30T17:58'),'2026-11-30T20:58:00.000Z');
 assert.equal(m.localToUtc('2026-02-30T10:00'),null);
 assert.equal(m.localToUtc('2026-11-30T99:00'),null);
});
const task={id:'a',title:'Fixture',priority:'NORMAL',status:'OPEN',dueAt:'2026-11-30T13:00:00Z',assigneeId:'demo'};
test('overdue only for open and strictly before clock',()=>{
 const rows=[task,{...task,id:'b',dueAt:'2026-11-30T12:59:59Z'},{...task,id:'c',status:'COMPLETED',dueAt:'2026-11-30T12:00:00Z'}];
 assert.deepEqual(m.tasks(rows,now,'OVERDUE','ALL').map(r=>r.id),['b']);
 assert.equal(m.tasks(rows,now,'COMPLETED','ALL')[0].overdue,false);
 assert.equal(m.tasks(rows,now,'ALL','URGENT').length,0);
});
test('CSV size UTF8 and null guard',()=>{
 assert.equal(m.decodeCsv(new TextEncoder().encode('name,phone')), 'name,phone');
 assert.throws(()=>m.decodeCsv(new Uint8Array(48*1024+1)));
 assert.throws(()=>m.decodeCsv(Uint8Array.from([0xff])));
 assert.throws(()=>m.decodeCsv(new Uint8Array([0])));
});
const p={rows:[{row:2,status:'READY'}],ready:1,duplicates:0,blocked:0,token:'demo'};
test('CSV preview must match content and counts',()=>{
 assert.equal(m.previewMatches('a','a',p),true);
 assert.equal(m.previewMatches('a','b',p),false);
 assert.throws(()=>m.importSummary({...p,ready:2}));
 assert.throws(()=>m.importSummary({...p,rows:[...p.rows,...p.rows]}));
 assert.equal(m.importSummary({...p,rows:[{row:2,status:'INVALID'}],ready:0,blocked:1}).canSimulateCommit,false);
});
test('post-sale requires sale reference and hides tracking without order',()=>{
 const r={id:'x',title:'Case',state:'PENDING',responsibleId:'a',saleId:'demo-sale',orderReference:null,tracking:{carrier:'demo',trackingCode:'demo',trackingStatus:null}};
 assert.equal(m.aftersales([r],'ALL')[0].tracking,null);
 assert.equal(m.aftersales([{...r,saleId:''}],'ALL').length,0);
 assert.equal(m.aftersales([r],'ALL','b').length,0);
});
test('campaign period is inclusive and never changes status',()=>{
 const r={id:'x',name:'Demo',channel:'demo',status:'demo-status',startsOn:'2026-11-01',endsOn:'2026-11-30',assigneeId:'demo'};
 assert.equal(m.campaigns([r],'2026-11-30')[0].status,'demo-status');
 assert.equal(m.campaigns([r],'2026-12-01').length,0);
});
for(const name of ['PipelinePreview','NoticePreview','TaskPreview','CsvPreview','AfterSalesPreview','CampaignPreview']){
 test(name+' renders synthetic data with no external action',()=>{
  const html=renderToStaticMarkup(createElement(ui[name]));
  assert.match(html,/dados fictícios/);
  assert.doesNotMatch(html,/action="https?:|href="https?:|dangerouslySetInnerHTML/);
  assert.ok(html.includes('<section'));
 });
}
