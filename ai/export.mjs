/* Schritt 1: Konten aus Firestore lesen, je Konto ein Profil (profile.md) für die KI schreiben.
   Ohne FIREBASE_SA: LOCAL_USERS=datei.json ({uid:{...}}) für Tests. */
import fs from 'node:fs';
import {MEDIA,LBL,j,TMDB,writeJ,WEEK,WEEKDAY,kindOf} from './lib.mjs';

const WISH=process.env.ONLY_UID||'';
const MIN_LIKES=WISH?1:5;
/* optional: nur diese Konten (GitHub-Variable AI_UIDS, kommagetrennt) – schützt das Abo vor fremden Konten */
const ALLOW=new Set(String(process.env.AI_UIDS||'').split(',').map(x=>x.trim()).filter(Boolean));
async function loadUsers(){
  if(process.env.LOCAL_USERS)return Object.entries(JSON.parse(fs.readFileSync(process.env.LOCAL_USERS,'utf8')));
  const {default:admin}=await import('firebase-admin');
  admin.initializeApp({credential:admin.credential.cert(JSON.parse(process.env.FIREBASE_SA))});
  if(WISH){const d=await admin.firestore().doc('artifacts/fundus/users/'+WISH).get();return d.exists?[[d.id,d.data()]]:[]}
  const s=await admin.firestore().collection('artifacts/fundus/users').get();
  return s.docs.map(d=>[d.id,d.data()]);
}
const baseName=n=>String(n).replace(/\s+(Amazon|Apple TV|Apple TV Plus|Prime Video|Roku Premium)?\s*Channels?$/i,'').replace(/\s+(Standard|Basic)?\s*with Ads$/i,'').replace(/\s+Free$/i,'').replace(/\+$/,' Plus').trim();
let PROV=null;
async function provNames(ids){
  if(!ids||!ids.length)return [];
  if(!PROV){PROV={};for(const t of ['movie','tv'])try{const d=await j('https://api.themoviedb.org/3/watch/providers/'+t+'?api_key='+TMDB+'&watch_region=DE');(d.results||[]).forEach(p=>PROV[p.provider_id]=p.provider_name)}catch(e){}}
  return [...new Set(ids.map(i=>PROV[i]?baseName(PROV[i]):null).filter(Boolean))];
}
const PLAT={pc:'PC',playstation:'PlayStation',xbox:'Xbox',nintendo:'Nintendo Switch',mobile:'Smartphone'};
const line=it=>{
  const bits=[it.year&&it.m!=='buch'?it.year:'',it.m==='buch'?it.authorName||'':'',(it.genres||[]).slice(0,3).join(', ')].filter(Boolean);
  return '- '+it.title+(bits.length?' ('+bits.join('; ')+')':'');
};

const users=await loadUsers();
fs.rmSync('work',{recursive:true,force:true});fs.mkdirSync('work');
const index=[];let n=0;
for(const [uid,u] of users){
  const st=u.settings||{};
  if(ALLOW.size&&!ALLOW.has(uid)){console.log(uid.slice(0,6)+'…: nicht freigegeben (AI_UIDS)');continue}
  if(WISH&&!(u.wishReq&&u.wishReq.q)){console.log('Kein Wunsch hinterlegt');continue}
  if(!WISH&&st.ai===false){console.log(uid.slice(0,6)+'…: KI-Tipps ausgeschaltet');continue}
  const items=Object.values(u.items||{});
  items.forEach(x=>{if(x.status==='follow'){delete x.status;x.fol=true}});
  const pos=items.filter(x=>x.status==='like'||x.status==='love'||x.fol&&!x.status);
  if(pos.length<MIN_LIKES){console.log(uid.slice(0,6)+'…: zu wenig Bewertungen ('+pos.length+')');continue}
  const dir='work/u'+(++n);fs.mkdirSync(dir);
  const by=(m,s)=>items.filter(x=>x.m===m&&s.includes(x.status)).sort((a,b)=>(b.ts||0)-(a.ts||0));
  let p='# Profil\n\nBewertungen dieses Kontos. ♥ = Lieblingstitel (zählt doppelt), dann „Gefällt mir“ (neueste zuerst).\n';
  for(const m of MEDIA){
    const love=by(m,['love']),like=by(m,['like']).slice(0,40),bad=by(m,['dislike']).slice(0,25),watch=by(m,['watch']).slice(0,25),hide=by(m,['hide']).slice(0,30);
    if(!love.length&&!like.length&&!watch.length&&!bad.length&&!items.some(x=>x.m===m&&(x.fol||x.fav)))continue;
    p+='\n## '+LBL[m]+'\n';
    if(love.length)p+='♥ Lieblinge:\n'+love.map(line).join('\n')+'\n';
    const fol=items.filter(x=>x.m===m&&x.fol);if(fol.length)p+='Verfolgt (schaut gerade, gefällt):\n'+fol.map(line).join('\n')+'\n';
    const fav=items.filter(x=>x.m===m&&x.fav);if(fav.length)p+='Favoriten (schaut oder hört er immer wieder, starkes Geschmackssignal):\n'+fav.map(line).join('\n')+'\n';
    if(like.length)p+='Gefällt mir:\n'+like.map(line).join('\n')+'\n';
    if(bad.length)p+='Gefällt NICHT (Ähnliches meiden):\n'+bad.map(x=>line(x)+(x.nr?' → Grund: '+x.nr:'')).join('\n')+'\n';
    if(watch.length)p+='Schon auf der Merkliste:\n'+watch.map(line).join('\n')+'\n';
    const hr=hide.filter(x=>x.nr),hn=hide.filter(x=>!x.nr);
    if(hr.length)p+='Abgelehnt mit Grund (wichtig!): '+hr.map(x=>x.title+' ('+x.nr+')').join(' · ')+'\n';
    if(hn.length)p+='Kein Interesse: '+hn.map(x=>x.title).join(' · ')+'\n';
  }
  const R=st.rules||{};const rl=Object.entries(R).map(([m,r])=>[m,[r.minYear?'nicht vor '+r.minYear:'',r.minR?'Bewertung ab '+r.minR:'',(r.exG||[]).length?'keine Genres: '+r.exG.join(', '):''].filter(Boolean)]).filter(x=>x[1].length);
  p+='\n# Einstellungen\n';
  p+='Regeln: '+(rl.length?rl.map(([m,a])=>LBL[m]+' – '+a.join(', ')).join('; '):'keine')+'\n';
  const pv=await provNames(st.providers);
  p+='Streamingdienste: '+(pv.length?pv.join(', '):'keine angegeben')+(st.includeFree!==false?' (plus kostenlose Mediatheken)':'')+'\n';
  p+='Game-Plattformen: '+((st.platforms||[]).length?st.platforms.map(x=>PLAT[x]||x).join(', '):'alle')+'\n';
  const hist=((u.ai||{}).hist||[]);
  if(hist.length)p+='\n# Bereits als KI-Tipp gezeigt (nicht wiederholen)\n'+hist.map(h=>h.t).join(' · ')+'\n';
  /* Trefferquote: wie kamen die bisherigen Tipps an? („Kenne ich schon“ ist kein Geschmacksfehler) */
  const hk=new Set(hist.map(h=>h.k));const rate={};
  items.filter(x=>hk.has(x.k)).forEach(x=>{const v=['watch','like','love'].includes(x.status)||x.fol||x.fav?1:['dislike','hide'].includes(x.status)&&x.nr!=='Kenne ich schon'?0:null;if(v===null)return;
    const kk=LBL[kindOf(x)]||x.m;[kk,...new Set((x.genres||[]).map(g=>kk+' / '+g))].forEach(g=>{const r=rate[g]||(rate[g]={n:0,g:0});r.n++;r.g+=v})});
  const rl2=Object.entries(rate).filter(([,r])=>r.n>=3).sort((a,b)=>b[1].n-a[1].n).slice(0,30);
  if(rl2.length)p+='\n# Trefferquote Deiner bisherigen Tipps (gemerkt oder gut bewertet / bewertet)\n'+rl2.map(([g,r])=>g+': '+r.g+'/'+r.n).join(' · ')+'\n';
  /* Zusatzaufgaben */
  const tasks=[];
  if(WISH){writeJ(dir+'/wish.json',{id:u.wishReq.id,q:String(u.wishReq.q).slice(0,300),ts:u.wishReq.ts});fs.writeFileSync(dir+'/profile.md',p);
    writeJ(dir+'/user.json',{uid,items:u.items||{},settings:st,ai:{hist:[]},provNames:pv,tasks:[],week:WEEK});index.push({uid,dir,likes:pos.length});continue}
  const watch=items.filter(x=>x.status==='watch').sort((a,b)=>(b.ts||0)-(a.ts||0)).slice(0,60);
  if(watch.length>=3){tasks.push('order');writeJ(dir+'/watch.json',watch.map(x=>({k:x.k,m:x.m,title:x.title,year:x.year||'',by:x.authorName||'',genres:(x.genres||[]).slice(0,3)})))}
  let conc=null;
  if(st.concerts!==false&&/^\d{5}$/.test(st.plz||'')){
    try{const z=await j('https://api.zippopotam.us/de/'+st.plz);const pl=(z.places||[])[0];
      if(pl){const bands=items.filter(x=>x.m==='musik'&&['love','like','watch'].includes(x.status)).sort((a,b)=>(b.status==='love')-(a.status==='love')||(b.ts||0)-(a.ts||0)).map(x=>x.title);
        const N=12,off=((u.ai||{}).concOff||0)%Math.max(1,bands.length);const pick=bands.length<=N?bands:bands.slice(off).concat(bands.slice(0,off)).slice(0,N);
        conc={plz:st.plz,city:pl['place name'],lat:+pl.latitude,lon:+pl.longitude,radius:+st.radius||150,bands:pick,next:(off+N)%Math.max(1,bands.length)};
        if(pick.length){tasks.push('concerts');writeJ(dir+'/concert_job.json',conc)}}}catch(e){console.log('PLZ nicht auflösbar: '+e.message)}
  }
  if(items.some(x=>['musik','buch'].includes(x.m)&&['love','like'].includes(x.status)))tasks.push('radar');
  tasks.push('gametext');
  if(WEEKDAY==='Sun'||process.env.FORCE_DIGEST==='1')tasks.push('digest');
  /* Bedarf nach Nutzung: Serien haben Vorrang (Ziel ~35 offen, täglich 6–12), Dokus eigener Bereich (Ziel ~15, 3–6).
     Bereiche ohne Aktivität in den letzten 30 Tagen bekommen nur nachgefüllt, wenn fast leer (2 statt täglich 3). */
  const openTips={};((u.ai||{}).tips||[]).forEach(t=>{if(t&&!(u.items||{})[t.k]){const k=kindOf(t);openTips[k]=(openTips[k]||0)+1}});
  const since=Date.now()-30*864e5;const active={};items.forEach(x=>{if((x.ts||0)>=since)active[x.m]=(active[x.m]||0)+1});
  const has=m=>items.some(x=>x.m===m&&['like','love','watch'].includes(x.status));
  const need={};MEDIA.forEach(m=>{
    const o=openTips[m]||0;
    if(!has(m))need[m]=0;
    else if(m==='serie')need[m]=Math.max(6,Math.min(12,35-o));
    else if(!active[m])need[m]=o<8?2:0;
    else need[m]=Math.max(3,Math.min(10,20-o));
  });
  if(has('film')||has('serie'))need.doku=Math.max(3,Math.min(6,15-(openTips.doku||0)));
  p+='\n# Bedarf heute (Anzahl neuer Tipps je Bereich)\n'+[...MEDIA,'doku'].filter(m=>need[m]).map(m=>LBL[m]+': '+need[m]).join(' · ')+'\n';
  p+='Serien haben Vorrang: Liefere den Serien-Bedarf vollständig. Wenn wenige Serien die Regeln erfüllen, suche breiter (andere Länder, ältere Perlen, Miniserien) statt weniger zu liefern.\n';
  p+='Doku = Dokumentarfilme oder Doku-Serien (m: "film" bzw. "serie"); sie zählen nicht zum Film-/Serien-Bedarf.\n';
  p+='\n# Aufgaben heute\n'+tasks.join(', ')+'\n';
  if(conc&&conc.bands.length)p+='Konzerte: Wohnort '+conc.city+' ('+conc.plz+'), Umkreis '+conc.radius+' km. Bands heute: '+conc.bands.join(' · ')+'\n';
  fs.writeFileSync(dir+'/profile.md',p);
  writeJ(dir+'/user.json',{uid,items:u.items||{},settings:st,ai:{hist,gtx:Object.keys((u.ai||{}).gtx||{})},provNames:pv,tasks,conc,week:WEEK,need});
  index.push({uid,dir,likes:pos.length});
  console.log('::notice title=Profil::'+dir+': '+pos.length+' positive Bewertungen, '+p.length+' Zeichen');
}
writeJ('work/index.json',index);
if(!index.length)console.log('Keine Konten mit genug Bewertungen.');
