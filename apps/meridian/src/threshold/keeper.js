const reply=(obj,status=200,type='application/json')=>new Response(type==='application/json'?JSON.stringify(obj):obj,{status,headers:{'content-type':type+'; charset=utf-8','cache-control':'private, no-store','x-content-type-options':'nosniff','referrer-policy':'no-referrer'}})
async function github(repo){
 if(!/^[a-zA-Z0-9_.-]+\/[a-zA-Z0-9_.-]+$/.test(repo||''))return null
 async function get(path){const r=await fetch('https://api.github.com/repos/'+repo+'/'+path,{headers:{'User-Agent':'Meridian-Private-Workspace','Accept':'application/vnd.github+json'},signal:AbortSignal.timeout(5200)});if(!r.ok)throw Error();return r.json()}
 const c=await get('commits/main')
 const w=await get('actions/runs?per_page=6&head_sha='+encodeURIComponent(c.sha)).catch(()=>null)
 return {sha:c.sha,date:c.commit.committer.date,runs:w?.workflow_runs.map(r=>r.name+' · '+(r.conclusion||r.status))||[]}
}
export default {async fetch(req,env){
 // Set this only behind authenticated ChatGPT Sites dispatch, which injects identity.
 // Ordinary public HTTP headers do not establish a user's identity.
 if(env.TRUST_SITES_IDENTITY!=='1')return reply({error:'Configure trusted identity first'},403)
 const url=new URL(req.url),path=url.pathname,user=req.headers.get('oai-authenticated-user-id')
 const job=!user&&!!env.FEED_TOKEN&&req.headers.get('x-meridian-job')===env.FEED_TOKEN&&!req.headers.get('origin')&&path==='/api/feed'
 if(!user&&!job)return reply('<main style="font:21px Georgia;margin:12vh auto;width:80%;max-width:450px"><h1>Meridian</h1><p>This workspace is private.</p><a target="_top" href="/signin-with-chatgpt?return_to=%2F">Sign in with ChatGPT</a></main>',401,'text/html')
 if(path==='/')return reply(html,200,'text/html')
 if(path==='/appearance.css')return reply(css,200,'text/css')
 if(path==='/seal.svg')return reply(logo,200,'image/svg+xml')
 if(path==='/attention.js')return reply(client,200,'text/javascript')
 if(path==='/horizon.webp')return new Response(Uint8Array.from(atob(art),c=>c.charCodeAt(0)),{headers:{'content-type':'image/webp','cache-control':'private,max-age=86400'}})
 if(!['/api/history','/api/state','/api/feed'].includes(path))return reply({},404)
 const feed=path==='/api/feed',hist=path==='/api/history',key=feed?'service:brief':(hist?'history:':'state:')+user
 try{
 const read=()=>env.DB.prepare('SELECT data,revision FROM workspaces WHERE owner=?').bind(key).first()
 if(req.method==='GET'){
 const row=await read(),data=row?JSON.parse(row.data):feed?feedSeed:hist?historySeed:seed
 if(feed){if(job)return reply(data);const git=await github(env.PUBLIC_GITHUB_REPO).catch(()=>null);return reply({...data,git:git||data.git,live:!!git})}
 return reply({data,revision:row?.revision||0})
 }
 if(req.headers.get('sec-fetch-site')==='cross-site'||!req.headers.get('content-type')?.startsWith('application/json'))return reply({},403)
 const input=await req.json().catch(()=>null)
 if(feed){
 if(!job||req.method!=='POST')return reply({},403)
 const date=v=>typeof v==='string'&&/^\d{4}-\d\d-\d\d$/.test(v)
 if(!date(input?.date)||!Number.isInteger(input.unread)||input.unread<0||!Array.isArray(input.calendar)||input.calendar.length>50||!input.calendar.every(i=>date(i.date)&&typeof i.title==='string'&&i.title.length<161))return reply({},400)
 const previous=await read()
 const stored=previous?JSON.parse(previous.data):feedSeed
 const driveDates=Array.isArray(input.driveDates)&&input.driveDates.length===feedSeed.files.length&&input.driveDates.every(date)?input.driveDates:(stored.driveDates||feedSeed.driveDates)
 const value={...feedSeed,git:stored.git||feedSeed.git,driveDates,date:input.date,unread:input.unread,calendar:input.calendar.map(i=>({date:i.date,title:i.title}))}
 if(/^[a-f0-9]{40}$/.test(input.git?.sha)&&date(input.git.date)&&Array.isArray(input.git.runs))value.git={sha:input.git.sha,date:input.git.date,runs:input.git.runs.slice(0,10).map(i=>String(i).slice(0,100))}
 await env.DB.prepare('INSERT INTO workspaces (owner,data,revision) VALUES (?,?,1) ON CONFLICT(owner) DO UPDATE SET data=excluded.data,revision=revision+1').bind(key,JSON.stringify(value)).run()
 return reply({date:value.date,unread:value.unread,events:value.calendar.length})
 }
 if(req.method!=='PUT'||!Number.isSafeInteger(input?.revision)||!input.data||(hist?!Array.isArray(input.data):!['goals','tasks','notes','repos','records','links','events','logs','snapshots'].every(k=>Array.isArray(input.data[k]))))return reply({},400)
 const data=JSON.stringify(input.data),v=input.revision
 if(new TextEncoder().encode(data).length>1450000)return reply({},413)
 const result=await(v===0?env.DB.prepare('INSERT OR IGNORE INTO workspaces (owner,data,revision) VALUES (?,?,1)').bind(key,data):env.DB.prepare('UPDATE workspaces SET data=?,revision=revision+1 WHERE owner=? AND revision=?').bind(data,key,v)).run()
 return result.meta.changes?reply({revision:v+1}):reply({},409)
 }catch{return reply({error:'Storage unavailable'},503)}
}}
