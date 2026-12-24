function matches(q){
 const docs=[...d.goals.map(i=>['detail',i.name,i]),...d.tasks.map(i=>['tasks',i.title,i]),...d.notes.map(i=>['notes',i.body,i]),...d.records.map(i=>['records',i.title,i]),...d.repos.map(i=>['repos',i.name,i])]
 return docs.filter(r=>JSON.stringify(r[2]).toLowerCase().includes(q.toLowerCase())).slice(0,45).map(([k,t,i])=>item(k+':'+i.id,t,i.source||i.type||({detail:'Intention',tasks:'Step',repos:'Repository'})[k])).join('')||empty('No matches. Personal history stays separate.')
}
async function click(e){
 if(e.target===dialog){dialog.close();return}
 const el=e.target.closest('[data-a]');if(!el)return
 const [a,i,g,k]=el.dataset.a.split(':')
 if(a==='menu'){document.body.classList.toggle('opened');return}
 document.body.classList.remove('opened')
 if(a==='close'){dialog.close();return}
 if(a==='go'){go(i);return}
 if(a==='detail'){go('Detail',i);return}
 if(a==='map'){go('Life map',i);return}
 if(a==='private'){go('Library');seg='Personal history';render();return}
 if(a==='tab'){seg=i;filter='';if(h&&!busy&&!dirty)h=null;render();return}
 if(a==='all'){showAll=!showAll;render();return}
 if(a==='toggle'){
 const x=find('tasks',i);x.done=!x.done;x.completed=x.done?today():''
 eventLog((x.done?'Completed · ':'Reopened · ')+x.title,x.goal);commit();render();return
 }
 if(a==='focus'){popup('Change focus',d.goals.map(n=>item('choose:'+n.id,n.name,n.focus,'',badge(n))).join(''));return}
 if(a==='choose'){d.focus=i;eventLog('Chose a focus · '+goal(i).name,i);saved('Focus updated');return}
 if(a==='start'||a==='appTimer'||a==='session'){
 if(!d.session){
 const app=a==='appTimer'?$('#appname').value.trim():''
 if(!app&&!i)return say('Enter an app name.')
 d.session={app,title:app||goal(i).focus,goal:i||'',date:today(),elapsed:0,start:Date.now()}
 commit();render()
 }
 session();return
 }
 if(a==='pause'){
 const s=d.session;s.elapsed=elapsed();s.start=s.start?null:Date.now();el.textContent=s.start?'Pause':'Resume';commit();clock();return
 }
 if(a==='discard'||a==='remove'){
 if(el.dataset.sure!=='yes'){el.dataset.sure='yes';el.textContent=a==='remove'?'Confirm removal':'Confirm discard';return}
 if(a==='discard')d.session=null
 else if(mode==='history')h=h.filter(n=>n.id!==mid)
 else d[mode]=d[mode].filter(n=>n.id!==mid)
 saved('Removed',mode==='history');return
 }
 if(a==='play'||a==='now'){
 const range=$('[data-change=timeline]'),max=+range.max
 if(playing||a==='now'){clearInterval(playing);playing=null;if(a==='now')slider=null}
 else{if(slider===null||slider>=max)slider=0;playing=setInterval(()=>{slider++;if(slider>=max){clearInterval(playing);playing=null}render()},1400)}
 render();return
 }
 if(a==='plane'){plane=i;render();return}
 if(a==='center'){center=i;render();return}
 if(a==='accept'||a==='dismiss'){find('links',i).status=a==='accept'?'Linked':'Dismissed';commit();render();return}
 if(a==='refresh'){say('Checking sources…');await refresh();return}
 if(a==='search'){popup('Search workspace','<input id="query" type="search" placeholder="Search intentions, steps, notes and sources"><div id="matches">'+matches('')+'</div>');$('#query').focus();return}
 if(a==='calendar'){
 const list=[...d.tasks.filter(t=>t.date&&!t.done),...(feed?.calendar||[])].sort((x,y)=>x.date.localeCompare(y.date))
 popup('Calendar','<p>Open steps with dates and any linked calendar entries.</p>'+list.map(t=>t.id?item('tasks:'+t.id,t.title,date(t.date,true)+' · '+(goal(t.goal)?.name||'Personal')):`<p>${esc(t.title)}<small>${date(t.date,true)} · Google Calendar</small></p>`).join(''));return
 }
 if(a==='reveal'){if(busy||dirty)return say('Finish saving before opening another copy.')

 try{const r=await fetchJSON('history');if(pg==='Library'&&seg==='Personal history'){h=r.data;hv=r.revision;showHidden=false;render()}}catch{say('Could not load personal history. Try again.')}return
 }
 if(a==='closeHistory'){if(busy||dirty)return say('Finish saving before closing.');h=null;render();return}
 if(a==='showHidden'){showHidden=!showHidden;render();return}
 if(a==='summary'){popup('Progress summary',`<pre id="pre2">${esc(summary(i))}</pre>`+b('copy:2','Copy summary','Copy','btn'));return}
 if(a==='copy'){const t=$('#pre'+i);try{await navigator.clipboard.writeText(t.textContent);el.textContent='Copied'}catch{let r=document.createRange();r.selectNodeContents(t);window.getSelection().removeAllRanges();window.getSelection().addRange(r);el.textContent='Select Copy'}return}
 if(a==='dialogue'){
 popup('Dialogue',field('question','Question for the local model','',5,true,'maxlength="6000"')+'<p>Only the words above go to the model listening on this device. The answer stays here until you close this window.</p>'+b('ask','Send question','','btn')+'<p id="answer" class="lines" aria-live="polite"></p>');return
 }
 if(a==='ask'){
 const question=$('[name=question]').value.trim(),answer=$('#answer')
 if(!question)return say('Enter a question.')
 answer.textContent='Waiting for a response…';el.disabled=true
 try{answer.textContent=(await fetchJSON('dialogue',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify({question})})).answer}
 catch{answer.textContent='Local model unavailable. Check llama-server on port 8080.'}
 finally{el.disabled=false}
 return
 }
 if(a==='measureHistory'){
 const target=$('#historicalSize')
 try{const past=h||(await fetchJSON('history')).data;target.textContent=measure(past)+' bytes of personal history'}catch{target.textContent='History unavailable. Try again.'}
 return
 }
 if(a==='settings'){
 mode='settings'
 popup('Settings',form(field('name','Display name',d.name,'text',true,'maxlength="40"'),'Save name')+`<h3>Memory in use</h3><p>${measure(d)} bytes of workspace data. Each document holds up to 1,450,000 bytes of JSON. File contents and account updates are separate.</p><div id="historicalSize">${b('measureHistory','Measure private history')}</div><h3>Take a copy with you</h3><p>Includes your journal, finance and health logs, intentions, development data and source notes. Your browser selects the download folder.</p>${box('sensitive','Also include sensitive historical records')}${b('export','Export JSON','Download','btn light')}<h3>Privacy and storage</h3><p>This copy keeps records in its own database. Hidden entries stay stored. Exports are plain JSON. Keep them private.</p>${b('go:Connections','Review channels')}`);return
 }
 if(a==='export'){
 const out={...d,sources}
 if($('[name=sensitive]').checked){try{out.personalHistory=h||(await fetchJSON('history')).data}catch{return err('History unavailable. Try again.')}}
 const url=URL.createObjectURL(new Blob([JSON.stringify(out,null,2)],{type:'application/json'}))
 const link=document.createElement('a');link.href=url;link.download='Meridian-'+today()+'.json';link.click();setTimeout(()=>URL.revokeObjectURL(url),10000);return
 }
 if(a==='import'){popup('Import usage',`<p>Choose daily app totals in CSV or a YouTube watch-history JSON file. Only day totals are saved. Video names and links stay out of the workspace.</p><input id="upload" type="file" accept=".csv,.json,.tsv,.txt"><textarea id="csv" rows="5" placeholder="date,app,minutes&#10;2026-12-23,YouTube,35"></textarea>`+b('parse','Review import','','btn'));return}
 if(a==='parse'){parseImport();return}
 if(a==='applyImport'){
 const by=x=>JSON.stringify([x.page||'Time',x.kind,x.date,x.name.toLowerCase()])
 const unique=new Map(importRows.map(o=>[by(o),o]))
 d.logs=[...[...unique.values()].map(o=>({...o,id:id(),page:'Time'})),...d.logs.filter(o=>!unique.has(by(o)))];importRows=[];seg='All';saved('Daily totals imported');return
 }
 if(a==='retry'){flush();return}
 editor(a,i,g,k)
}
document.addEventListener('submit',submit)
document.addEventListener('click',click)
document.addEventListener('input',e=>{if(e.target.id==='query')$('#matches').innerHTML=matches(e.target.value)})
document.addEventListener('change',async e=>{
 const el=e.target,key=el.dataset.change,val=el.value
 if(el.id==='upload'&&el.files[0]){
 if(el.files[0].size>30000000)return err('Choose a file smaller than 30 MB.')
 $('#csv').value=await el.files[0].text()
 }
 if(!key)return
 if(key==='center')center=val
 if(key==='kind')filter=val
 if(key==='repo'){rep=val;orig=dest=''}
 if(key==='orig')orig=val
 if(key==='dest')dest=val
 if(key==='timeline'){slider=+val;clearInterval(playing);playing=null}
 render()
})
document.addEventListener('keydown',e=>{if(e.key==='Escape')document.body.classList.remove('opened');if((e.ctrlKey||e.metaKey)&&e.key==='k'&&!dialog.open){e.preventDefault();$('[data-a=search]')?.click()}})
async function load(){
 try{
 const r=await fetchJSON('state');d=r.data;v=r.revision; sources=d.sources||[];render();setInterval(clock,1000);refresh()
 }catch{root.innerHTML='<div class="opening"><img src="./seal.svg" alt="" width="46"><h1>Meridian</h1><p>The workspace could not be loaded. Restart the app and reopen the local link.</p><a href="./" target="_top">Reload workspace</a></div>'}
}
load()
