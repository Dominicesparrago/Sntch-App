// This scans the bundled demo's static template source, never executing it.
export function discoverDemo(source: string) {
  type Result = {
    key: string; from: string; to?: string; label: string; element: string;
    action: 'navigate' | 'switch-tab' | 'go-back' | 'open-modal'; evidence: string
  }
  const result: Result[] = []
  const declarations = [...source.matchAll(/^V\.(\w+)\s*=/gm)]
  const routes = new Set(declarations.map(m => m[1]))
  const seen = new Set<string>()
  const add = (from: string, action: Result['action'], label: string, element: string, evidence: string, to?: string) => {
    if (to && (to === from || !routes.has(to))) return
    const identity = JSON.stringify([from, to, action, element, evidence])
    if (seen.has(identity)) return
    seen.add(identity)
    const key = Array.from(identity).reduce((n, c) => Math.imul(n ^ c.charCodeAt(0), 16777619), 2166136261) >>> 0
    result.push({ key: key.toString(36), from, action, label, element, evidence, to })
  }
  const helpers = new Map<string, string[]>()
  for (const [, name, body] of source.matchAll(/^function\s+(\w+)\([^\n]*?\)\{([\s\S]*?)(?=^function |^const |^V\.|^\s*<\/script>)/gm)) {
    if (['go', 'root', 'back', 'render'].includes(name)) continue
    const dest = [...body.matchAll(/\b(?:go|root)\((?:([\w.]+)\s*\?\s*)?'(\w+)'(?:\s*:\s*'(\w+)')?\)/g)]
      .flatMap(m => [m[2], m[3]].filter(Boolean))
    if (dest.length) helpers.set(name, dest)
  }
  for (const [i, route] of declarations.entries()) {
    const from = route[1]
    const chunk = source.slice(route.index, declarations[i + 1]?.index ?? source.indexOf('\nfunction render'))
    const clean = (s: string) => s.replace(/\$\{[^}]*\}/g, '').replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim()
    for (const [, tag, before, code, after, contents] of chunk.matchAll(/<(\w+)\b([^<>\n]*?)onclick="([^"\n]+)"([^<>\n]*)>([^\n]*?)<\/\1>/g)) {
      if (code.includes("root('${")) continue
      const handler = code.replace(/\\'/g, "'")
      const aria = `${before} ${after}`.match(/aria-label="([^"]+)"/)?.[1]
      const first = contents.match(/^\s*<(?:b|strong)[^>]*>(.*?)<\/(?:b|strong)>/)?.[1]
      const conditionalText = contents.match(/^\s*\$\{[^?]*\?'([^']+)':'([^']+)'\}\s*$/)
      const text = (aria || clean(first ?? contents) || conditionalText?.[2] || '').slice(0, 68)
      const element = text || `<${tag}> · ${handler.slice(0, 60)}`
      const evidence = `Bundled demo · ${from} · onclick="${code}"`
      const explicit = [...handler.matchAll(/\b(?:go|root)\('(\w+)'\)/g)]
      if (explicit.length) for (const m of explicit) add(from, 'navigate', text || `Open ${m[1]}`, element, evidence, m[1])
      else if (/\bback\(\)/.test(handler)) add(from, 'go-back', text || 'Back', element, evidence)
      else if (/\bask\(/.test(handler)) add(from, 'open-modal', text || 'Open dialog', element, evidence)
      else {
        const fn = handler.match(/^(\w+)\(/)?.[1]
        if (fn) for (const to of helpers.get(fn) ?? []) add(from, 'navigate', text || `Open ${to}`, element, `${evidence} → ${fn}()`, to)
      }
    }
    if (/\btop_\('/.test(chunk)) add(from, 'go-back', 'Back', 'Back', `Bundled demo · ${from} uses top_(), which calls back()`)
  }
  const tabs = source.match(/^const TAB=.*$/m)?.[0] ?? ''
  if (source.includes("root('${t[2]}')")) for (const [, group] of tabs.matchAll(/(?:teacher|student):\[(.*?)(?=\],\w+:\[|\]\};)/g)) {
    const entries = [...group.matchAll(/\[IC\.\w+,'([^']+)','(\w+)'\]/g)]
    for (const [, , from] of entries) for (const [, label, target] of entries)
      add(from, 'switch-tab', label, label, `Bundled demo · TAB → ${target}`, target)
  }
  return result
}
