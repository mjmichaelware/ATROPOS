async function fetchJSON(url,opts={}){
 const r=await fetch('./api/'+url,{cache:'no-store',...opts});if(!r.ok)throw Error(String(r.status));return r.json()
}
function commit(history=false){
 dirty|=history?2:1
 if(busy)return
 flush()
}
async function flush(){
 if(busy)return
 busy=true;bad='';status()
 while(dirty){
 const hist=!(dirty&1),bit=hist?2:1
 dirty&=~bit
 try{
 const res=await fetchJSON(hist?'history':'state',{method:'PUT',headers:{'content-type':'application/json'},body:JSON.stringify({data:hist?h:d,revision:hist?hv:v})})
 if(hist)hv=res.revision;else v=res.revision
 }catch(e){dirty|=bit;bad=e.message==='409'?'A newer copy exists. Export your changes before reloading.':e.message==='413'?'Storage limit reached. Export and trim older entries.':'Changes are unsaved. Check the connection and retry.';break}
 }
 busy=false;status()
}
window.addEventListener('beforeunload',e=>{if(busy||dirty){e.preventDefault();e.returnValue=true}})
function eventLog(text,g){d.events.unshift({id:id(),text,goal:g,date:today()});d.events=d.events.slice(0,500)}
function put(key,x){let list=key==='history'?h:d[key],i=list.findIndex(o=>o.id===x.id);if(i<0)list.unshift(x);else list[i]=x}
