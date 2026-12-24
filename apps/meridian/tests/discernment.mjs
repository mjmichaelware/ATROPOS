// Run with Node after assembling the independent package.
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {fileURLToPath} from 'node:url'

const base = fileURLToPath(new URL('../src/', import.meta.url))
const get = p => fs.readFileSync(base + p, 'utf8')
const record = p => JSON.parse(get(p))
const app = record('form/order.json').map(get).join('\n')
const views = app.split("document.addEventListener('submit'")[0]
const run = new Function('assert', 'icons', 'seed', 'briefing', 'window', 'document',
  views + '\n' + String.raw`
  d=seed
  feed=briefing
  assert.equal(d.records.length+d.notes.length+d.events.length,0)
  assert.equal(d.links[0].status,'Proposed')
  assert.ok(mapView().includes(esc(d.links[0].boundary)))
  d.links[0].status='Linked'
  assert.ok(mapView().includes('Limit —'))
  d.notes.push({id:'one',goal:'cs',type:'Thought',date:'2026-01-01',
    body:'<text>',meaning:'Reading',challenge:'Doubt',next:'Look again'})
  h=[{id:'test',body:'Separate sample'}]
  assert.ok(journal().includes('&lt;text&gt;'))
  assert.ok(journal().includes('Doubt'))
  assert.ok(!matches('Separate sample').includes('Separate sample'))
  assert.ok(!summary('cs').includes('Separate sample'))
  for (const view of [dashboard,pursuits,pursuit,mapView,journal,library,connections,projects]) {
    const html=view()
    assert.ok(html.length>80)
    assert.doesNotMatch(html,/undefined|NaN|<text>/)
  }
  for(pg of ['Finances','Health','Time']) assert.ok(tracking().includes('Entries'))
  for(seg of ['Metrics','Build & tests','Work','Handoff']) assert.ok(projects().includes(esc(seg)))
  feed.dialogue=true
  assert.ok(connections().includes('Ask a question'))
  let output=''
  popup=(t,html)=>{output=html}
  editor('links','practice')
  assert.ok(output.includes('Where does this parallel end?'))
  editor('notes','one')
  assert.ok(output.includes('What could change my reading?'))
  console.log('Portable views, reflection, parallels, privacy and handoff checks passed.')
`)
run(assert, record('form/signs.json'), record('memory/beginnings.json'),
    record('threshold/channels.json'), {addEventListener(){}}, {querySelector(){return null}})
