async function refresh(){
 try{feed=await fetchJSON('feed')}catch{if(!feed)feed={error:true};else say('Refresh unavailable. Saved details remain visible.')}
 if(pg==='Connections'||pg==='Development')render()
 if(pg==='Today'&&feed&&!feed.error&&$('#brief'))$('#brief').innerHTML=brief()
}
function connections(){
 const f=feed
 return title(names['Connections'],b('refresh','Refresh','RefreshCw','btn light'))+`<p>The phone runs independently. The hosted site keeps its own accounts and schedule.</p>`+
 (!f||f.error?empty(f?'Snapshot unavailable. Try Refresh.':'Checking sources…'):!f.date?
 '<div class="grid">'+(f.dialogue?card('Dialogue','<p>Ask a model on this device a question. You choose every word it receives.</p>'+b('dialogue','Ask a question','NotebookPen','btn light')):'')+card('Local workspace','<p>Data remains in this installation. Transfer a copy with Settings and Export JSON.</p>'+b('settings','Manage my data'))+card('Time & attention','<p>Use an app timer or import daily totals. Video history is counted separately from minutes.</p>'+b('go:Time','View time'))+'</div>':`<div class="grid">
 ${card('Google Calendar',`<small>Snapshot · ${date(f.date,true)}</small>${f.calendar.map(c=>`<p>${date(c.date,true)} · ${esc(c.title)}</p>`).join('')}${b('calendar','Compare with my plan')}`)}
 ${card('Gmail',`<small>Snapshot · ${date(f.date,true)}</small><p>${num(f.unread)} unread messages in the selected filter.</p>`)}
 ${card('Google Drive','<small>Last edit dates · '+date(f.date,true)+'</small>'+f.files.map((i,j)=>`<a class="item" target="_blank" rel="noreferrer" href="${esc(i.url)}">${ico('Link2',16)}<span>${esc(i.title)}<small>${date(f.driveDates?.[j],true)||'Date unavailable'}</small></span></a>`).join(''))}
 ${f.git?card('GitHub',`<p>${esc(f.git.sha.slice(0,8))}<small>${date(f.git.date,true)} · ${esc(f.git.runs.join(', ')||'No verified CI result for this commit')}</small></p>`):''}
 ${card('Android & YouTube','<p>No app-usage feed is connected. Use a timer or import daily totals and viewing events.</p>'+b('go:Time','Open time tracking'))}
 ${card('Private workspace','<p>Your site stores your steps, journal, personal history and logs. No bank or wearable is connected.</p>'+b('settings','Manage my data'))}</div>`)
}
