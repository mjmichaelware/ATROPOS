function pursuits(){
 const active=seg||'Active'
 return title(names['Pursuits'],b('goals','New intention','Plus','btn light'))+tabs(['Active','Paused','Completed','All'],active)+`<div class="grid">${d.goals.filter(g=>active==='All'||g.status===active).map(g=>{
 const tasks=d.tasks.filter(t=>t.goal===g.id)
 return `<button data-a="detail:${g.id}" class="card pursuit"><div class="between">${badge(g)}<small>${g.id===d.focus?'Center of attention':esc(g.status)}</small></div><h2>${esc(g.name)}</h2><p>${esc(g.horizon)}</p><small>${g.target?esc((g.value===''?'Unrecorded':g.value)+' / '+g.target+' '+g.unit):tasks.length?tasks.filter(t=>t.done).length+' of '+tasks.length+' steps done':'Open intention'}</small></button>`
 }).join('')||empty('No intentions in this view.')}</div>`
}
function pursuit(){
 const g=goal(picked),group=k=>d[k].filter(i=>i.goal===picked||i.other===picked)
 return b('go:Pursuits','Intentions / '+g.status)+title(g.name,b('goals:'+picked,'Edit','PenLine','btn light')+b('start:'+picked,'Focus','Play','btn'))+
 grid(card('Long horizon',`<p>${esc(g.horizon)}</p><h3>What I’m doing now</h3><p>${esc(g.short||g.focus)}</p><h3>Why it matters</h3><p>${esc(g.why)}</p>${g.target?`<h3>${esc(g.value===''?'No baseline':g.value)} / ${esc(g.target)} ${esc(g.unit)}</h3><div class="bar"><i style="width:${Math.min(100,100*Number(g.value)/Number(g.target))}%"></i></div>`:''}<div class="row wrap">${b('progress:'+picked,'Log progress')}${b('summary:'+picked,'Progress summary')}</div>`,badge(g))+
 card('Steps',group('tasks').map(step).join('')||empty('Choose one small action.'),b('tasks::'+picked,'Step','Plus'))+card('Source notes',group('records').map(n=>item('records:'+n.id,n.title,n.source)).join(''),b('records::'+picked,'Add','Plus')),
 card('Pick up here',`<p>${esc(g.next||'Leave a cue for next time.')}</p>`+b('notes::'+picked+':Handoff','New handoff','NotebookPen'),'','tint')+
 card('Related intentions',d.links.filter(l=>l.status==='Linked'&&[l.from,l.to].includes(picked)).map(l=>{const other=goal(l.from===picked?l.to:l.from);return item('detail:'+other.id,other.name,'','',badge(other))}).join('')+b('map:'+picked,'Explore parallels'))+
 card('Witness',group('notes').map(noteItem).join('')+group('events').slice(0,6).map(eventItem).join(''),b('notes::'+picked,'','Plus','icon','New note')))
}
