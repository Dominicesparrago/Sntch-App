import { defineConfig } from 'vite'
import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { discoverDemo } from './scripts/discover-flow'

const demo = fileURLToPath(new URL('../user-resources/prototypes/sntch-prototype.html', import.meta.url))
const flowModule = 'virtual:sntch-flow'

export default defineConfig({
  server: { fs: { allow: ['.', '../user-resources/prototypes/sntch-prototype.html'] } },
  base: './',
  plugins: [{
    name: 'sntch-flow-catalog',
    resolveId: id => id === flowModule ? `\0${flowModule}` : undefined,
    load(id) {
      if (id !== `\0${flowModule}`) return
      this.addWatchFile(demo)
      return `export default ${JSON.stringify(discoverDemo(readFileSync(demo, 'utf8')))};`
    },
  }],
})
