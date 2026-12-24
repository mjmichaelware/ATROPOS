'use strict'
const $=s=>document.querySelector(s),root=$('#root'),dialog=$('dialog')
let sources=[],d,v,h,hv,feed,pg='Today',picked='cs',showAll=false,filter='',rep='main',orig='',dest='',seg='',mid='',edit='',detail='',tick,tm,mode='',showHidden=false,playing,slider=null,center='cs',plane='Actions',queued=false,busy=false,bad='',toastTimer,dirty=0,importRows=[],draft='',scope='',search=''
const esc=x=>String(x??'').replace(/[<>"'&]/g,t=>({'<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;','&':'&amp;'}[t]))
const id=()=>crypto.randomUUID(),today=(n=Date.now())=>new Intl.DateTimeFormat('sv-SE',{timeZone:'America/Denver',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date(n))
const date=(s,year=false)=>s?new Date(s.slice(0,10)+'T12:00:00Z').toLocaleDateString('en-US',{month:'short',day:'numeric',timeZone:'UTC',...(year?{year:'numeric'}:{})}):''
const num=x=>Number(x).toLocaleString('en-US'),money=x=>Number(x).toLocaleString('en-US',{style:'currency',currency:'USD'}), find=(k,i)=>(k==='history'?h:d[k]).find(x=>x.id===i),goal=i=>find('goals',i)
function ico(name,size=19){return name?`<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${(icons[name]||icons.Leaf).map(([k,a])=>`<${k} ${Object.entries(a).map(([i,j])=>`${i}="${j}"`).join(' ')}/>`).join('')}</svg>`:''}
const b=(key,label,icon='',c='bare',title='')=>`<button type="button" data-a="${esc(key)}" class="${c}" ${title?'aria-label="'+esc(title)+'" title="'+esc(title)+'"':''}>${ico(icon,c==='icon'?21:18)}${esc(label)}</button>`
// Persisted keys and historical labels stay readable across editions.
const names={Today:'Here & now',Pursuits:'Intentions','Life map':'Parallels',Journal:'Witness',Library:'Memory',Finances:'Stewardship',Health:'Embodiment',Time:'Attention',Development:'Craft',Connections:'Channels'}
const measure=x=>num(new TextEncoder().encode(JSON.stringify(x)).length)
const title=(name,tools='')=>`<div class="between title"><h1>${esc(name)}</h1><div class="row wrap">${tools}</div></div>`
const card=(name,body,tool='',cl='')=>`<section class="card ${cl}">${name?`<div class="between"><h2>${esc(name)}</h2>${tool}</div>`:''}${body}</section>`
const empty=t=>`<p class="muted">${esc(t)}</p>`,badge=g=>`<span class="badge ${esc(g?.id||'')}">${ico(g?.icon||'Leaf',21)}</span>`
const item=(a,t,s='',p='',i='')=>`<button class="item" type="button" data-a="${esc(a)}">${i}<span class="grow"><strong>${esc(t)}</strong>${s?`<small>${esc(s)}</small>`:''}${p?`<span class="desc">${esc(p)}</span>`:''}</span>${ico('PenLine',16)}</button>`
const choices=(opts,val)=>opts.map(x=>{const [k,t]=Array.isArray(x)?x:[x,x];return `<option value="${esc(k)}"${k===val?' selected':''}>${esc(t)}</option>`}).join('')
const options=(name,arr,val,label='',mode='')=>`<select name="${name}" aria-label="${esc(label||name)}" ${mode?`data-change="${mode}"`:''}>${choices(arr,val)}</select>`
const goalopts=(empty='At the margin')=>[...(empty?[['',empty]]:[]),...d.goals.map(g=>[g.id,g.name])]
const tabs=(arr,active)=>`<div class="tabs">${arr.map(n=>b('tab:'+n,n,'',active===n?'on':'')).join('')}</div>`
const grid=(l,r)=>`<div class="cols"><div class="stack">${l}</div><div class="stack">${r}</div></div>`
function say(t){let x=$('#toast');clearTimeout(toastTimer);x.hidden=false;x.textContent=t;toastTimer=setTimeout(()=>x.hidden=true,2600)}
function status(){const el=$('#save');if(el)el.innerHTML=bad?`<div class="warn">${esc(bad)} ${b('retry','Retry save')} ${b('settings','Export a copy')}</div>`:busy?'<small>Saving…</small>':''}
