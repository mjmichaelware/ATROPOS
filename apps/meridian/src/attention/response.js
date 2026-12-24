function saved(text='Saved',hist=false){
 commit(hist);dialog.close();render();say(text)
}
function elapsed(){const s=d.session;return s?s.elapsed+(s.start?Math.max(0,(Date.now()-s.start)/1000):0):0}
function clock(){
 const s=Math.floor(elapsed());document.querySelectorAll('.clock').forEach(el=>el.textContent=[Math.floor(s/3600),Math.floor(s/60)%60,s%60].map(j=>String(j).padStart(2,'0')).join(':'))
}
function session(){
 mode='session'
 const s=d.session
 popup(s.app?'App timer':'Focus session',`<div class="private tint"><h3>${esc(s.title)}</h3><span class="clock"></span><button class="btn light" data-a="pause">${s.start?'Pause':'Resume'}</button></div>`+form(`<p>${esc(s.app?'Counts elapsed time until you pause or finish, even while another app is open.':goal(s.goal)?.next)}</p>`+field('body','What did you do or notice?','',2)+(s.app?'':field('next','Where should you begin next time?')),'Finish & save')+b('discard','Discard','','danger bare'))
 clock()
}
function submit(e){
 e.preventDefault()
 const f=Object.fromEntries(new FormData(e.target))
 if(e.target.id==='quick'){
 if(!f.body.trim())return
 d.notes.unshift({...f,id:id(),date:today()});draft='';$('#quicknote').value='';saved('Note captured');return
 }
 if(e.target.id!=='editor')return
 if(mode==='settings'){d.name=f.name.trim()||d.name;saved();return}
 if(mode==='session'){
 const s=d.session,mins=Math.round(elapsed()/6)/10
 d.logs.unshift({id:id(),page:'Time',date:s.date,name:s.title,value:mins,unit:'min',kind:s.app?'App timer':'Focus',goal:s.goal,body:f.body})
 if(!s.app){
 d.notes.unshift({id:id(),date:today(),goal:s.goal,type:'Handoff',body:f.body||s.title+' · '+mins+' min',next:f.next})
 if(f.next)goal(s.goal).next=f.next
 }
 eventLog('Finished · '+s.title+' · '+mins+' min',s.goal);d.session=null;saved('Session recorded');return
 }
 const key=mode==='progress'?'goals':mode
 const x={...(mid?find(key,mid):{}),...f,id:mid||id()}
 if(mode==='tasks'){x.done=!!f.done;x.pin=!!f.pin;x.completed=x.done?x.completed||today():'';eventLog((x.done?'Completed · ':mid?'Updated · ':'Added · ')+x.title,x.goal)}
 if(mode==='progress'){
 if(f.reflection)d.notes.unshift({id:id(),type:'Reflection',goal:mid,date:today(),body:f.reflection})
 delete x.reflection;eventLog(x.name+' · '+(x.value?x.value+' '+x.unit:'Progress logged'),mid)
 }
 if(mode==='goals'){x.since=x.since||today();x.focus=x.focus||x.name;eventLog((mid?'Updated · ':'Started · ')+x.name,x.id)}
 if(mode==='links'&&x.from===x.to)return err('Choose two different intentions.')
 if(mode==='notes'){
 if(x.next&&x.goal)goal(x.goal).next=x.next
 if(!mid&&f.body===draft){draft='';if($('#quicknote'))$('#quicknote').value=''}
 }
 if(mode==='history')x.hidden=!!f.hidden
 if(mode==='logs'){x.page=pg;x.unit=pg==='Finances'?'USD':pg==='Time'?(x.kind==='Viewing events'?'events':'min'):f.unit}
 if(mode==='repos'&&(x.file.startsWith('/')||x.file.split('/').includes('..')||/[;&|<>$`\n]/.test(x.test)))return err('Use a relative file and one verification command.')
 if(mode==='snapshots'){
 for(const k of ['languages','areas'])if(f[k].trim()&&f[k].trim().split('\n').length!==Object.keys(breakdown(f[k])).length)return err('Use one unique name and whole line count per row.')
 x.repo=rep;x.total=+f.total;orig='';dest=x.id
 }
 put(key,x);saved('Saved',mode==='history')
}
function parseImport(){
 try{
 const input=$('#csv').value.trim()
 let rows=[]
 if(input.startsWith('[')){
 const days={}
 for(const o of JSON.parse(input)){
 if(!o.time||!o.titleUrl?.includes('youtube.com/watch'))continue
 const day=today(new Date(o.time).getTime());days[day]=(days[day]||0)+1
 }
 rows=Object.entries(days).map(([date,value])=>({date,name:'YouTube',kind:'Viewing events',unit:'events',value}))
 }else{
 rows=input.split(/\r?\n/).filter(l=>l.trim()&&!/^date,/i.test(l)).map(l=>{
 const [day,name,n]=l.split(/[,\t]/).map(t=>t.trim())
 if(!/^\d{4}-\d\d-\d\d$/.test(day)||new Date(day).toISOString().slice(0,10)!==day||!name||!n||!Number.isFinite(+n)||+n<0||+n>1440)throw Error()
 return {date:day,name,kind:'Daily app total',value:+n,unit:'min'}
 })
 }
 if(!rows.length||rows.length>3600)throw Error()
 importRows=rows
 popup('Review import',`<p>${rows.length} daily records · ${num(rows.reduce((a,i)=>a+i.value,0))} ${rows[0].unit}. This replaces matching days for the same app and measurement.</p>`+b('applyImport','Save totals','Check','btn'))
 }catch{err('Provide valid dates, app names and minutes or YouTube watch-history JSON with viewing links. Limit a batch to 3,600 daily totals.')}
}
