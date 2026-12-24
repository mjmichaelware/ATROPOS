function popup(title,body){
 dialog.innerHTML=`<div class="modal"><div class="between"><h2>${esc(title)}</h2>${b('close','','X','icon','Close')}</div>${body}<div id="error"></div></div>`
 if(!dialog.open)dialog.showModal()
 dialog.scrollTop=0
}
const err=t=>{$('#error').textContent=t;$('#error').scrollIntoView({block:'nearest'})}
const field=(key,label,v='',kind='text',req=false,more='')=>`<label>${esc(label)}${Array.isArray(kind)?options(key,kind,v,label):typeof kind==='number'?`<textarea name="${key}" rows="${kind}" ${req?'required':''} ${more}>${esc(v)}</textarea>`:`<input name="${key}" type="${kind}" value="${esc(v)}" ${req?'required':''} ${more}>`}</label>`
const box=(key,label,checked=false)=>`<label class="inline"><input type="checkbox" name="${key}" ${checked?'checked':''}>${esc(label)}</label>`
const pair=(one,two)=>`<div class="pair">${one}${two}</div>`
const form=(body,label,remove=false)=>`<form class="stack" id="editor">${body}<div class="savebar">${remove?b('remove','Remove','Trash2','danger bare'):''}<button class="btn">${ico('Check',17)}${esc(label)}</button></div></form>`
function editor(key,i='',g='',kind=''){
 mode=key;mid=i;if(key==='notes'&&!i&&$('#quicknote'))draft=$('#quicknote').value
 const n=i?find(key==='progress'?'goals':key,i):{}
 const f=(k,label,t='text',req=false,df='',more='')=>field(k,label,n[k]??df,t,req,more)
 const pursuit=f('goal','Intention',goalopts(),false,g)
 const dt=f('date','Date','date',true,today()),desc=f('body','Notes',3)
 const send=(t,body,save='Save changes',canRemove=!!i)=>popup(t,form(body,save,canRemove))
 if(key==='notes')send(i?'Edit note':'Capture',f('body','What happened or caught my attention?',4,true,draft,'maxlength="12000"')+pair(f('type','Type',types,false,kind||'Thought'),pursuit)+f('where','Where am I and who is with me?')+f('meaning','How do I understand it?',2)+f('challenge','What could change my reading?',2)+f('next','What do I choose next?')+f('other','Related intention',goalopts('None'))+dt,'Save note')
 if(key==='tasks')send(i?'Edit step':'New step',f('title','Next action','text',true)+pursuit+f('date','Date','date')+f('body','Details or source',3)+box('pin','Pin to Here & now',n.pin??(pg==='Today'))+box('done','Completed',n.done),'Save step')
 if(key==='goals')send(i?'Edit intention':'New intention',f('name','Intention name','text',true,'','maxlength="65"')+pair(f('icon','Symbol',[...new Set([...d.goals.map(g=>g.icon),'Leaf','Languages','FilePenLine','Piano','BookOpen','BriefcaseBusiness','UsersRound','Orbit'])]),f('status','Status',['Active','Paused','Completed']))+f('horizon','Long horizon',2,true)+f('focus','Center of attention','text',false,'','maxlength="85"')+f('short','What would I like to do?',2)+f('why','Why does this matter to me?',2)+f('next','Pick up here',2)+pair(f('date','Target date','date'),f('unit','Unit'))+pair(f('value','Current value','number',false,'','min="0" step="any"'),f('target','Target','number',false,'','min=".01" step="any"')),'Save intention',false)
 if(key==='progress')send('Log progress',f('value','Current value '+(n.unit||''),'number',false,'','min="0" step="any"')+f('reflection','What changed?',3)+f('next','Pick up here',2),'Record progress',false)
 if(key==='links')send('Compare intentions',f('from','From',goalopts(''),false,g)+f('to','To',goalopts(''),false,d.goals.find(t=>t.id!==g)?.id)+f('body','What can carry from one to the other?',3,true)+f('boundary','Where does this parallel end?',2)+f('status','Status',['Linked','Proposed','Dismissed']),'Save parallel')
 if(key==='history'||key==='records')send(key==='history'?'Personal record':'Source note',f('title','Title','text',true)+f('source','Source and pages')+(key==='history'?f('date','Period'):pursuit)+f('body','Account',7,true)+(key==='history'?box('hidden','Hide from history',n.hidden):''),'Save record')
 if(key==='logs'){
 const fin=pg==='Finances',health=pg==='Health',kinds=fin?['Expense','Income','Deposit','Withdrawal']:health?['Sleep','Energy','Movement','Appointment','Check-in','Other']:['App timer','Focus','Offline','Daily app total',...(n.kind==='Viewing events'?['Viewing events']:[])]
 send(i?'Edit entry':'Log '+pg.toLowerCase(),f('kind','Type',kinds)+f('name',fin?'Category or fund':health?'Label':'App or activity','text',true,pg==='Time'?'YouTube':'')+pair(f('value',fin?'USD':health?'Value':n.kind==='Viewing events'?'Events':'Minutes','number',!health,'','min="0" step="any"'),dt)+(health?f('unit','Unit'):'')+desc,'Save entry')
 }
 if(key==='repos')send('Repository settings','<small>Store provider names and configuration only. Leave credentials out.</small>'+f('name','Name','text',true)+f('path','Termux directory','text',true)+f('branch','Branch')+f('file','Next file to edit')+f('test','Single verification command')+Object.entries(repoLabels).map(([k,l])=>f(k,l,3)).join(''),'Save repository',false)
 if(key==='snapshots')send('Code snapshot',pair(dt,f('total','Total lines','number',true,'','min="0"'))+f('commit','Branch and commit')+f('changes','Modified, untracked and change statistics',2)+f('languages','Languages · one name and count per line',4)+f('areas','Areas · one name and count per line',4)+desc,'Save snapshot')
}
