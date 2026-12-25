import { stripTypeScriptTypes } from 'node:module'
import { readFileSync, writeFileSync } from 'node:fs'
import { Script } from 'node:vm'
for (const name of ['app','episode']) {
 const src = new URL(name+'.ts',import.meta.url)
 const out = new URL('../app/src/main/assets/'+name+'.js',import.meta.url)
 const code = stripTypeScriptTypes(readFileSync(src,'utf8'),{mode:'strip'})
 new Script(code)
 writeFileSync(out,code)
}
