import fs from 'node:fs'
const get=p=>fs.readFileSync('src/'+p,'utf8')
const client="const icons="+get("form/signs.json")+";\n"+JSON.parse(get("form/order.json")).map(get).join("\n")
const html=get('form/entry.html')
fs.mkdirSync('worker',{recursive:true})
const parts=['const feedSeed='+get('threshold/channels.json'),'const seed='+get('memory/beginnings.json'),'const historySeed=[]','const html='+JSON.stringify(html),'const client='+JSON.stringify(client),'const css='+JSON.stringify(get('form/appearance.css')),'const logo='+JSON.stringify(get('form/seal.svg')),'const art='+JSON.stringify(get('form/horizon.b64')),get('threshold/keeper.js')]
fs.writeFileSync('worker/index.js',parts.join(';\n'))
new Function(client)
