const navs=[['Today','Sun'],['Pursuits','Compass'],['Life map','Map'],['Journal','NotebookPen'],['Library','LibraryBig'],['Finances','Landmark'],['Health','HeartPulse'],['Time','Clock3'],['Development','CodeXml'],['Connections','Network']]
function go(page,i){
 if(pg==='Library'&&h&&!busy&&!dirty)h=null
 if(i)picked=i
 if(page==='Life map'&&i)center=i
 clearInterval(playing);playing=null;slider=null;search='';pg=page;seg='';filter='';document.body.classList.remove('opened');dialog.close();render();window.scrollTo(0,0)
}
function render(){
 if($('#quicknote'))draft=$('#quicknote').value
 const nav=([page,icon])=>b('go:'+page,names[page],icon,pg===page||(pg==='Detail'&&page==='Pursuits')?'selected':'')
 const now=new Date(),day=now.toLocaleDateString('en-US',{weekday:'long',month:'long',day:'numeric',year:'numeric',timeZone:'America/Denver'})
 root.innerHTML=`<button class="shade" data-a="menu" aria-label="Close menu"></button><aside><button data-a="go:Today" class="brand"><img src="./seal.svg" alt="">Meridian</button><nav>${navs.slice(0,5).map(nav).join('')}<h5>Practice</h5>${navs.slice(5,9).map(nav).join('')}</nav><div class="bottom"><nav>${nav(navs[9])}${b('settings','Settings','Settings2','')}</nav><button class="profile" data-a="settings"><span>${esc(d.name[0])}</span><span>${esc(d.name)}<small>${ico('LockKeyhole',13)} Private workspace</small></span></button></div></aside>
 <main><header><div class="row">${b('menu','','Menu','icon mobile','Open menu')}<span class="date">${ico('CalendarDays',17)}${esc(day)}</span></div><div class="row">${d.session?'<button data-a="session" class="btn light running">'+ico('Timer',16)+'<span class="clock"></span></button>':''}${b('search','','Search','icon','Search')}${b('notes','Capture','Plus','btn')}</div></header><div id="save"></div>
 ${{Today:dashboard,Pursuits:pursuits,Detail:pursuit,'Life map':mapView,Library:library,Journal:journal,Development:projects,Connections:connections,Health:tracking,Time:tracking,Finances:tracking}[pg]()}
 <footer>${ico('CloudCheck',15)} Private workspace <span>Mountain time</span></footer></main>`
 status();clock()
}
function step(t){
 const g=goal(t.goal)
 return `<div class="task ${t.done?'done':''}"><button class="check" data-a="toggle:${t.id}" role="checkbox" aria-checked="${!!t.done}" aria-label="Complete ${esc(t.title)}">${t.done?ico('Check',16):''}</button><button class="grow" data-a="tasks:${t.id}"><span>${esc(t.title)}</span><small class="meta">${g?`<span class="${g.id}">● ${esc(g.name)}</span>`:''}${t.date?ico('CalendarDays',14)+' '+date(t.date):''}</small></button></div>`
}
const types=['Thought','Question','Reflection','Decision','Blocker','Handoff','Idea','Lesson','Memory']
function quick(){return `<section class="card capture"><div class="between"><h2>${ico('SquarePen',21)} Quick capture</h2>${b('notes','','Plus','icon','Open full note')}</div><form id="quick"><textarea id="quicknote" rows="3" name="body" placeholder="What stands out?" aria-label="Your note" required maxlength="12000">${esc(draft)}</textarea><div class="row">${options('type',types,'Thought','Note type')}${options('goal',goalopts(),'','Intention')}<button class="btn small">Save</button></div></form></section>`}
function brief(){
 if(!feed||!feed.date||feed.error)return ''
 const upcoming=feed.calendar.filter(c=>c.date>=today()).sort((a,b)=>a.date.localeCompare(b.date)).slice(0,3)
 return card('From your accounts','<small>Last saved '+date(feed.date,true)+'</small>'+upcoming.map(c=>b('calendar',date(c.date)+' · '+c.title,'CalendarDays','item')).join('')+b('go:Connections',feed.unread+' unread messages','Network','item'),b('go:Connections','View'))
}
function dashboard(){
 const g=goal(d.focus)||d.goals[0],hour=+new Intl.DateTimeFormat('en-US',{timeZone:'America/Denver',hour:'2-digit',hourCycle:'h23'}).format(new Date()),list=d.tasks.filter(t=>showAll||t.pin).sort((x,y)=>+x.done-+y.done),done=list.filter(t=>t.done).length
 const dates=d.tasks.filter(t=>!t.done&&t.date).sort((x,y)=>x.date.localeCompare(y.date))
 return `<h1 class="hello">Good ${hour<12?'morning':hour<18?'afternoon':'evening'}, ${esc(d.name)}.</h1>
 <section class="hero"><h5>${ico('Focus',18)}Center of attention</h5><h2>${esc(g.focus||g.name)}</h2><p>${esc(g.short||g.horizon)}</p><div class="row">${b('start:'+g.id,d.session?'View session':'Start focus','Play','btn')}<button class="bare" data-a="focus">Change focus ${ico('ChevronDown',16)}</button></div></section>`+
 grid(card('Next steps',`<div class="row progress"><div class="bar"><i style="width:${done*100/(list.length||1)}%"></i></div><small>${done} of ${list.length} done</small></div>${list.map(step).join('')||empty('Add a step to get started.')}${b('all',showAll?'Show pinned steps':'View all steps','ChevronDown','all')}`,b('tasks','Add step','Plus'),'steps')+card('Recent observations',d.notes.slice(0,3).map(noteItem).join('')||empty('Your first capture will appear here, even if you leave it at the margin.'),b('go:Journal','Witness'),'recent'),
 quick()+card('On the horizon',dates.slice(0,4).map(t=>`<button class="upcoming" data-a="tasks:${t.id}"><span>${date(t.date).split(' ')[0]}<b>${Number(t.date.slice(-2))}</b></span><span>${esc(t.title)}<small>${esc(goal(t.goal)?.name)}${t.date<today()?' · Check status':''}</small></span></button>`).join('')+b('calendar','View calendar','CalendarDays','all'),ico('CalendarRange',20))+'<div id="brief">'+brief()+'</div>')
}
