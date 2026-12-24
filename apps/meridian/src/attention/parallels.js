function mapView(){
 const days=[...new Set([...d.goals.map(g=>g.since),...d.notes.map(n=>n.date),...d.events.map(e=>e.date),...d.snapshots.map(s=>s.date),today()].filter(Boolean))].sort()
 const k=slider??days.length-1,day=days[k]
 const active=d.goals.filter(g=>g.since<=day)
 const g=active.find(i=>i.id===center)||active[0]||goal('dev')||d.goals[0]
 const links=[...d.links.filter(l=>l.status==='Linked'),...d.notes.filter(n=>n.goal&&n.other&&n.goal!==n.other&&n.date<=day).map(n=>({from:n.goal,to:n.other,body:n.body}))]
 const related=links.filter(l=>[l.from,l.to].includes(g.id))
 const rest=active.filter(i=>i.id!==g.id).sort((x,y)=>+related.some(l=>[l.from,l.to].includes(y.id))-(+related.some(l=>[l.from,l.to].includes(x.id)))).slice(0,10)
 const pos={[g.id]:[50,50]}
 rest.forEach((n,i)=>{const r=i*2*Math.PI/rest.length-Math.PI/2;pos[n.id]=[50+37*Math.cos(r),50+38*Math.sin(r)]})
 const notes=[...d.notes,...d.events,...d.snapshots.map(s=>({...s,text:find('repos',s.repo)?.name+' · '+num(s.total)+' lines',goal:'dev'}))].filter(n=>n.date<=day&&n.goal===g.id).sort((a,b)=>b.date.localeCompare(a.date))
 const graph=`<div class="between">${options('center',active.map(i=>[i.id,i.name]),g.id,'Center map','center')}<small>${date(day,true)}</small></div>
 <div class="map"><svg viewBox="0 0 100 100" preserveAspectRatio="none"><circle cx="50" cy="50" r="38" stroke="#b4c6ba" stroke-width=".25" stroke-dasharray=".7 1" fill="none"/><circle cx="50" cy="50" r="25" stroke="#d9e0d7" stroke-width=".25" fill="none"/>
 ${links.map(l=>{const x=pos[l.from],y=pos[l.to];return x&&y?`<path d="M${x.join(' ')} Q50 40 ${y.join(' ')}" fill="none" stroke="${[l.from,l.to].includes(g.id)?'#49745b':'#a7b4b1'}" stroke-width=".48"/>`:''}).join('')}</svg>
 ${[g,...rest].map(n=>`<button class="node ${n===g?'center':''}" data-a="center:${n.id}" style="left:${pos[n.id][0]}%;top:${pos[n.id][1]}%">${badge(n)}<span>${esc(n.name)}</span></button>`).join('')}</div>
 <div class="row">${b('play','',playing?'Pause':'Play','icon','Replay timeline')}<input data-change="timeline" type="range" min="0" max="${days.length-1}" value="${k}" aria-label="Timeline">${b('now','Now')}</div><small>Replay uses the first recorded dates and shows today’s connections. Select any intention to bring it to the center.</small>`
 return title(names['Life map'],b('links::'+g.id,'Add parallel','Link2','btn light'))+
 grid(card('',graph),card(g.name,`<div class="row wrap">${b('plane:Actions','Horizontal · Actions','',plane==='Actions'?'btn small':'bare')}${b('plane:Purpose','Vertical · Purpose','',plane==='Purpose'?'btn small':'bare')}</div><p>${esc(plane==='Actions'?(g.short||g.focus||'What am I doing?'):(g.why||'What purpose does this serve?'))}</p><h3>Long horizon</h3><p>${esc(g.horizon)}</p>${b('detail:'+g.id,'Open intention')}${notes.slice(0,3).map(n=>eventItem({...n,text:n.text||n.body})).join('')}`,badge(g))+
 card('Shared patterns',related.filter(l=>pos[l.from]&&pos[l.to]).map(l=>item(l.id?'links:'+l.id:'go:Journal',goal(l.from===g.id?l.to:l.from)?.name,l.body,l.boundary?'Limit — '+l.boundary:'')).join('')||empty('Name what carries over and where the comparison ends.')))+
 '<h2 class="section">Possible parallels</h2><div class="grid">'+d.links.filter(l=>l.status==='Proposed').map(l=>card('',`<strong>${esc(goal(l.from)?.name)} · ${esc(goal(l.to)?.name)}</strong><p>${esc(l.body)}</p>${l.boundary?'<p><b>Limit</b> · '+esc(l.boundary)+'</p>':''}<div class="row">${b('accept:'+l.id,'Accept','','btn small')}${b('links:'+l.id,'Edit')}${b('dismiss:'+l.id,'Dismiss')}</div>`)).join('')+'</div>'+
 (d.links.some(l=>l.status==='Dismissed')?'<details><summary>Dismissed ideas</summary>'+d.links.filter(l=>l.status==='Dismissed').map(l=>item('links:'+l.id,l.body)).join('')+'</details>':'')
}
