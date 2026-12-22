// Loads the screen in a headless browser with a stand-in for the Android side. Saves ui_*.png and exits with 1 on failure.
// Run: node tests/ui.js [output folder]. Needs Playwright for Node.
const { chromium } = require('playwright'); const path = require('path');
const STUB = `window.__c=[];window.__t=0;window.__files=[3,2,1].map(d=>({name:'2026-11-1'+d+'_16-10-00.wav',rate:48000,secs:30,bytes:2880044}));
const bump=(t,c,w)=>Math.exp(-((t-c)**2)/w);
window.__make=()=>{const avg=[],lo=[],hi=[],bt=[],bi=[],bo=[],s1=[],s2=[],trace=new Array(2970).fill(0).map(()=>20+Math.random()*30);let t=.5,i=0;
 while(t<29){const iv=.74+.05*Math.sin(i/3);s1.push(t);s2.push(t+.31);bt.push(t);bi.push(iv);bo.push(i==9?1:i==20?2:i==27?4:0);for(let k=-12;k<50;k++){const q=Math.round((t-.3)*100)+k;if(q>=0&&q<2970)trace[q]+=700*bump(k/100,0,.0009)+480*bump(k/100,.31,.0006);}t+=iv;i++;}
 for(let i=0;i<200;i++){const t=i*.005-.15,v=10+60*bump(t,0,.0009)+45*bump(t,.31,.0006)+60*bump(t,.74,.0009);avg.push(v);lo.push(v*.8);hi.push(v*1.25);}
 return {reliable:true,why:'',seconds:30,rate:81.1,cycle:.74,s1s2:.31,spread:.05,beats:34,found:.97,slow:74.2,fast:88.7,change:.018,above:21.3,pitch:82,between:-0.9,rhythm:true,early:1,pauses:1,swing:.08,uneven:!!window.__uneven,traceAt:.3,trace,bt,bi,bo,s1,s2,step:.005,pre:.15,avg,lo,hi};};
window.Android=new Proxy({},{get:(t,k)=>(...a)=>{__c.push(k+':'+a.join(','));
 if(k=='microphones')return JSON.stringify([{id:7,name:'Phone microphone (bottom) #7'},{id:9,name:'Phone microphone (back) #9'}]);
 if(k=='unprocessed'||k=='rename')return true;
 if(k=='list')return JSON.stringify(__files);
 if(k=='remove'){const n=a[0].split('\\n');__files=__files.filter(f=>!n.includes(f.name));return 0;}
 if(k=='listen')window.__listen=true;
 if(k=='startRec'){window.__listen=false;window.__rec=true;}
 if(k=='analyse')window.__ana=a[0];
 if(k=='analysis'){if(!window.__ana)return 'null';const n=window.__ana;window.__ana=null;return JSON.stringify({name:n,a:window.__bad?{reliable:false,why:'the beats are too faint or too noisy',seconds:30,trace:__make().trace,traceAt:.3,bt:[],bo:[],bi:[],s1:[],s2:[],avg:[]}:__make()});}
 if(k=='wave'){const d=[];const from=Math.max(a[0],__t-1200);for(let i=from;i<__t;i++){const ph=(i%83)/100,e=Math.exp(-((ph-.1)**2)/.0008)+.7*Math.exp(-((ph-.4)**2)/.0004),n=Math.abs(Math.sin(i*12.9898)*43758.5453%1)*.6;d.push((-(e*30+n)).toFixed(2),(e*28+n).toFixed(2),(e*20+n).toFixed(2));}return '{"n":'+__t+',"d":['+d.join(',')+']}';}
 if(k=='status'){const live=window.__rec||window.__listen;if(live)__t+=10;const s1=[],s2=[];if(live&&window.__rate)for(let b=Math.ceil((__t-1000)/83)*83;b<__t-60;b+=83)if(b>=0){s1.push(b+10);s2.push(b+40);}
  return JSON.stringify({rec:!!window.__rec,listen:!!window.__listen,count:window.__count||0,secs:window.__rec?12.4:0,limit:30,level:.35,clip:false,rate:live?window.__rate||0:0,marks:[s1,s2],info:'48.0 kHz · unprocessed · mic bottom',busy:false,play:window.__play||null,pos:3,dur:30,msg:null});}
}})`;
(async () => {
  const out = process.argv[2] || __dirname, shot = n => path.join(out, n), fails = [];
  const check = (what, ok) => { console.log((ok ? 'PASS  ' : 'FAIL  ') + what); if (!ok) fails.push(what); };
  const b = await chromium.launch(), pg = await b.newPage({ viewport: { width: 393, height: 830 }, deviceScaleFactor: 1 });
  const errs = []; pg.on('pageerror', e => errs.push(String(e)));
  await pg.addInitScript(STUB); await pg.goto('file://' + path.join(__dirname, '..', 'app', 'assets', 'index.html'));
  const text = s => pg.textContent(s), press = t => pg.click(`button:text-is("${t}")`), calls = () => pg.evaluate('__c'), wait = ms => pg.waitForTimeout(ms);
  await wait(500); const first = await calls();
  check('listens on its own before anything is recorded', first.includes('listen:') && !first.includes('startRec:') && (await text('#q')).includes('Searching'));
  check('the newest recording shows its measurements and graphs at once', (await text('.ana')).includes('beats per minute') && await pg.locator('.ana canvas').count() === 5 && await pg.locator('.chip:text-is("STATS")').count() === 2);
  await pg.evaluate('window.__rate=72.3'); await wait(6000); await pg.screenshot({ path: shot('ui_listen.png') });
  check('live heartbeat shows 72 bpm', await text('#bpm') === '72' && await text('#q') === 'bpm' && await pg.isVisible('#bpm'));
  const ink = await pg.evaluate(`(()=>{const c=document.getElementById('scope'),d=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let n=0;for(let i=0;i<d.length;i+=4)if(d[i+1]>150&&d[i]<160)n++;return n})()`);
  check('the graph is drawn while listening (' + ink + ' pixels)', ink > 700);
  const cfg0 = (await calls()).filter(c => c.startsWith('config')).pop(); check('defaults: 20-200 Hz, beat-locked, 30 s, raised pitch (' + cfg0 + ')', cfg0 === 'config:9,0,20,200,0,-0.2,30,250');
  await press('SETTINGS'); await pg.click('#seg button[data-f=wide]'); await pg.click('#view button[data-v=wave]'); await pg.selectOption('#hum', '50'); await pg.selectOption('#nr', '0.1'); await pg.selectOption('#shift', '0'); await wait(200);
  await pg.screenshot({ path: shot('ui_settings.png') }); const cfg = (await calls()).filter(c => c.startsWith('config')).pop();
  check('settings reach the app (' + cfg + ')', cfg === 'config:9,0,20,600,50,0.1,30,0'); await pg.click('#view button[data-v=smooth]'); await press('SETTINGS');
  await pg.evaluate('window.__count=2'); await pg.click('#recb'); await wait(300); check('countdown', await text('#bpm') === '2' && await text('#q') === 'hold still');
  await pg.evaluate('window.__count=0'); await wait(300); await pg.screenshot({ path: shot('ui_rec.png') });
  check('recording clock, settings locked', await text('#clock') === '00:12 / 00:30' && await pg.isDisabled('#dur'));
  await pg.evaluate(`window.__rec=false;__files.unshift({name:'2026-11-20_08-00-00.wav',rate:48000,secs:30,bytes:2880044})`); await wait(700);
  check('a new recording is opened and measured at once', (await calls()).includes('analyse:2026-11-20_08-00-00.wav') && (await text('.ana')).includes('81beats per minute'));
  await pg.setViewportSize({ width: 393, height: 1500 }); await wait(200); await pg.evaluate('render()'); await wait(200); await pg.screenshot({ path: shot('ui_measure.png') }); await pg.setViewportSize({ width: 393, height: 830 });
  const an = await text('.ana'); check('measurements', ['74–89', '18 ms', '310 ms', '430 ms', '740 ms', '82 Hz', '21 dB', '-0.9 dB', '42%'].every(t => an.includes(t)));
  await pg.locator('canvas[aria-label="Rate over time"]').click({ position: { x: 100, y: 40 } }); check('tapping a beat shows its values', /Beat \d+ at [\d.]+ s: \d+ per minute/.test(await text('.ana')));
  await pg.locator('canvas[aria-label="Whole recording"]').click({ position: { x: 72, y: 40 } }); await wait(200); const c1 = await calls(); check('tapping the whole recording plays from there', c1.includes('play:2026-11-20_08-00-00.wav') && c1.some(c => c.startsWith('seek:0.')));
  check('irregularities named', an.includes('1 early beat, 1 pause') && an.includes('8%beats that jump'));
  const seeks = (await calls()).filter(c => c.startsWith('seek')).length; await pg.locator('.ev button').first().click(); await wait(150); check('tapping an irregular beat plays it', (await calls()).filter(c => c.startsWith('seek')).length === seeks + 1);
  await press('SEND HEARTBEAT'); check('send heartbeat', (await calls()).includes('send:2026-11-20_08-00-00.wav'));
  await press('MORE'); for (const t of ['SAVE MP3', 'SAVE RAW WAV', 'SHARE RAW WAV', 'SAVE FILTERED WAV', 'SAVE GRAPH CSV', 'RENAME']) await press(t); const c2 = await calls();
  check('exports', ['saveMp3', 'saveRaw', 'shareRaw', 'saveFiltered', 'saveCsv'].every(k => c2.includes(k + ':2026-11-20_08-00-00.wav')));
  await pg.click('.top'); await press('SELECT'); check('nothing marked: send and delete are off', await pg.isDisabled('#sel button:text-is("DELETE")'));
  await pg.click('.r:nth-child(2) .top'); await pg.click('.r:nth-child(3) .top'); await wait(100); await pg.screenshot({ path: shot('ui_select.png') });
  const two = '2026-11-13_16-10-00.wav\n2026-11-12_16-10-00.wav'; await press('SEND MP3'); check('bulk send', (await calls()).includes('send:' + two));
  await press('DELETE'); check('bulk delete asks first', !(await calls()).some(c => c.startsWith('remove')) && (await text('#sel')).includes('DELETE 2 FOREVER'));
  await press('DELETE 2 FOREVER'); await wait(100); check('bulk delete', (await calls()).includes('remove:' + two) && await pg.locator('.r').count() === 2 && await text('#count') === 'Recordings: 2');
  await press('SELECT'); await press('ALL'); check('mark all', (await text('#count')).startsWith('2 of 2')); await press('CANCEL');
  await pg.evaluate('window.__bad=true'); await pg.click('.r:nth-child(2) .top'); await wait(400); const bad = await text('.ana'); check('no clear heartbeat: says so and shows no rate', bad.includes('No clear heartbeat') && !bad.includes('per minute'));
  const page = await text('#app'); check('no medical text', !/diagnos|disease|doctor|murmur|medical|ECG/i.test(page));
  check('fits the width, no script errors ' + errs, await pg.evaluate('document.documentElement.scrollWidth<=window.innerWidth') && !errs.length);
  console.log(fails.length ? 'UI FAIL' : 'UI PASS'); await b.close(); process.exit(fails.length ? 1 : 0);
})();
