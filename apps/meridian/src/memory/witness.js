function noteItem(n){return item('notes:'+n.id,n.body,[date(n.date,true),n.type,goal(n.goal)?.name||'At the margin',n.where].filter(Boolean).join(' · '),[n.meaning&&'My reading — '+n.meaning,n.challenge&&'Open question — '+n.challenge,n.next&&'Next — '+n.next].filter(Boolean).join(' · '))}
function eventItem(n){return `<div class="log">${esc(n.text)}<small>${date(n.date,true)} · ${esc(goal(n.goal)?.name||'Workspace')}</small></div>`}
function journal(){
 const active=seg||'Notes'
 return title(names['Journal'],b('summary','Summary','NotebookPen','btn light'))+tabs(['Notes','At the margin','Activity'],active)+(active==='Activity'?card('',d.events.map(eventItem).join('')||empty('Step completions, progress and sessions will appear here.')):grid(card('',options('kind',[['','All types'],...types],filter,'Filter by type','kind')+(d.notes.filter(n=>(!filter||n.type===filter)&&(active!=='At the margin'||!n.goal)).map(noteItem).join('')||empty('No entries yet. A sentence is enough to begin.'))),quick()))
}
