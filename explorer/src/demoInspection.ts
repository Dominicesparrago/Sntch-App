// Serialized into the sandboxed, bundled demo only. No imports or closures in this function.
export function installDemoInspection(route: () => string) {
  const root = document.querySelector<HTMLElement>('.scr')
  if (!root) return
  let enabled = false, timer = 0, drawing = 0
  const index = new Map<string, HTMLElement | SVGElement>()
  const overlay = document.createElement('div')
  overlay.setAttribute('data-html2canvas-ignore', '')
  overlay.style.cssText = 'display:none;position:fixed;pointer-events:none;z-index:99999;border:1px solid #5388ff;box-shadow:0 0 0 1px #b5ccff'
  document.body.append(overlay)
  const selection = overlay.cloneNode() as HTMLElement
  selection.style.borderColor = '#385abc'
  document.body.append(selection)
  const halo = document.createElement('div')
  halo.style.cssText = 'display:none;position:fixed;pointer-events:none;z-index:99999;left:-11px;top:-11px;width:22px;height:22px;border:1px solid #5388ff99;border-radius:50%;background:#5388ff15'
  document.body.append(halo)
  let selectionId: string | undefined, showHalo = false
  const paintSelection = () => {
    const el = selectionId ? index.get(selectionId) : undefined
    if (!enabled || !el?.isConnected) { selection.style.display = 'none'; return }
    const r = el.getBoundingClientRect()
    Object.assign(selection.style, { display: 'block', left: `${r.left}px`, top: `${r.top}px`, width: `${r.width}px`, height: `${r.height}px` })
  }
  const matches = 'button,a,input,textarea,select,label,img,svg,header,footer,nav,form,p,h1,h2,h3,h4,span,b,strong,small,section,article,main,[role],[onclick],div'
  function key(el: Element): string {
    if (el === root) return 'screen'
    if (el.id && /^[a-zA-Z][\w-]{0,60}$/.test(el.id)) return `#${el.id}`
    const parent = el.parentElement!
    return `${key(parent)}/${el.localName}[${Array.from(parent.children).filter(e => e.localName === el.localName).indexOf(el)}]`
  }
  function kind(el: Element) {
    const tag = el.localName, role = el.getAttribute('role'), cls = el.getAttribute('class') || ''
    if (tag === 'input' && ['checkbox', 'radio'].includes(el.getAttribute('type') || '')) return 'Checkbox'
    if (tag === 'input' || tag === 'textarea') return 'Input'
    if (tag === 'select') return 'Dropdown'
    if (role === 'tab') return 'Tab'
    if (role === 'menu') return 'Menu'
    if (role === 'dialog' || cls.split(' ').includes('sheet')) return 'Modal'
    if (tag === 'button' || role === 'button') return 'Button'
    if (tag === 'a') return 'Link'
    if (tag === 'img') return 'Image'
    if (tag === 'svg') return 'Icon'
    if (tag === 'header') return 'Header'
    if (tag === 'footer') return 'Footer'
    if (tag === 'nav' || cls.split(' ').includes('nav')) return 'Navigation'
    if (tag === 'form') return 'Form'
    if (cls.split(' ').includes('card')) return 'Card'
    if (/^(?:p|h[1-4]|span|label|b|small|strong)$/.test(tag)) return 'Text'
    return 'Container'
  }
  function name(el: Element) {
    if (el === root) return 'Prototype screen'
    const type = kind(el), label = el.getAttribute('aria-label') || el.getAttribute('alt')
    if (label) return label.trim().slice(0, 160)
    // Never serialize user-entered form values, raw markup, or arbitrary event handlers.
    if (['Input', 'Checkbox', 'Dropdown'].includes(type))
      return (el.previousElementSibling?.matches('label') ? el.previousElementSibling.textContent : el.getAttribute('name') || el.getAttribute('id') || type)?.trim().slice(0, 160) || type
    if (['Button', 'Link', 'Text', 'Tab'].includes(type) && !el.closest('[contenteditable]'))
      return (el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 160) || type
    return type
  }
  function publish() {
    if (!enabled || !root) return
    index.clear()
    const area = root.getBoundingClientRect(), w = root.offsetWidth, h = root.offsetHeight
    if (!area.width || !area.height) return
    const items = []
    for (const el of [root, ...root.querySelectorAll<HTMLElement | SVGElement>(matches)].slice(0, 450)) {
      const r = el.getBoundingClientRect(), style = getComputedStyle(el)
      if (!r.width || !r.height || style.display === 'none' || style.visibility === 'hidden') continue
      if (el instanceof SVGElement && el.localName !== 'svg') continue
      if (el.closest('[contenteditable]')) continue
      const id = key(el)
      let p = el.parentElement
      while (p && p !== root && !p.matches(matches)) p = p.parentElement
      const parentId = el === root || !p ? undefined : key(p)
      const type = kind(el), raw = el.getAttribute('onclick') ?? ''
      const toRoute = raw.match(/\b(?:go|root)\('([\w-]+)'\)/)?.[1]
      const href = el.getAttribute('href')
      const url = href && /^https?:\/\//i.test(href) && !/[@?#]/.test(href) ? href.slice(0, 1024) : undefined
      const bounds = { x: (r.left - area.left) / area.width, y: (r.top - area.top) / area.height, w: r.width / area.width, h: r.height / area.height }
      const visible = r.right > area.left && r.left < area.right && r.bottom > area.top && r.top < area.bottom
      const props: Record<string, string | number | boolean> = {
        width: bounds.w * w, height: bounds.h * h, x: bounds.x * w, y: bounds.y * h, tag: el.localName,
        padding: style.padding, margin: style.margin, borderRadius: style.borderRadius, display: style.display, overflow: style.overflow,
        textAlign: style.textAlign, alignItems: style.alignItems, justifyContent: style.justifyContent, color: style.color,
        backgroundColor: style.backgroundColor, fontFamily: style.fontFamily, fontSize: style.fontSize, fontWeight: style.fontWeight,
        border: style.border, opacity: style.opacity, boxShadow: style.boxShadow, visibility: style.visibility,
        clientWidth: el.clientWidth, scrollWidth: el.scrollWidth, clientHeight: el.clientHeight, scrollHeight: el.scrollHeight,
        backgroundImagePresent: style.backgroundImage !== 'none',
      }
      if (el instanceof HTMLImageElement) { props.imageLoaded = el.complete && el.naturalWidth > 0; props.naturalWidth = el.naturalWidth; props.naturalHeight = el.naturalHeight; props.objectFit = style.objectFit }
      index.set(id, el)
      items.push({ id, parentId, bounds, type, name: name(el), visible, properties: props, toRoute, url,
        disabled: ['Button', 'Input', 'Checkbox', 'Dropdown'].includes(type) ? el.matches(':disabled,[aria-disabled="true"]') : undefined,
        action: type === 'Link' && href ? 'link' : raw || type === 'Button' ? 'click' : ['Input', 'Checkbox', 'Dropdown'].includes(type) ? 'input' : undefined })
    }
    parent.postMessage({ type: 'atlas-dom-tree', route: route(), surface: { w, h }, items }, '*')
    paintSelection()
  }
  const queue = () => {
    if (!enabled) return
    clearTimeout(timer); timer = window.setTimeout(publish, 65)
  }
  new MutationObserver(queue).observe(root, { childList: true, subtree: true, attributes: true, characterData: true })
  addEventListener('scroll', queue, true); addEventListener('resize', queue)
  function candidate(target: EventTarget | null, alt: boolean) {
    if (!(target instanceof Element)) return
    const node = target.closest(matches)
    if (!node || !root!.contains(node)) return
    return alt && node !== root ? node.parentElement?.closest(matches) || node : node
  }
  let lastHover = ''
  addEventListener('pointermove', event => {
    if ((!enabled && !showHalo) || event.pointerType === 'touch') return
    const node = enabled ? candidate(event.target, event.altKey) : undefined
    cancelAnimationFrame(drawing)
    drawing = requestAnimationFrame(() => {
      const next = node ? key(node) : ''
      if (showHalo) Object.assign(halo.style, { display: 'block', transform: `translate3d(${event.clientX}px,${event.clientY}px,0)` })
      if (next !== lastHover) {
        lastHover = next
        parent.postMessage({ type: 'atlas-dom-hover', route: route(), id: next }, '*')
      }
      if (!node) { overlay.style.display = 'none'; return }
      const r = node.getBoundingClientRect()
      if (liveHover) Object.assign(overlay.style, { display: 'block', left: `${r.left}px`, top: `${r.top}px`, width: `${r.width}px`, height: `${r.height}px` })
      overlay.title = name(node)
    })
  }, true)
  addEventListener('pointerout', event => {
    if (event.relatedTarget) return
    halo.style.display = 'none'
    if (!lastHover) { cancelAnimationFrame(drawing); return }
    cancelAnimationFrame(drawing); lastHover = ''
    overlay.style.display = 'none'
    parent.postMessage({ type: 'atlas-dom-hover', route: route(), id: '' }, '*')
  }, true)
  for (const type of ['click', 'dblclick']) addEventListener(type, event => {
    const e = event as MouseEvent, node = candidate(e.target, e.altKey)
    if (!node || !e.isTrusted) return
    const control = event.target instanceof Element ? event.target.closest('button,a,input,textarea,select,[role="button"]') : null
    parent.postMessage({ type: 'atlas-dom-activity', route: route(), id: key(control && root.contains(control) ? control : node),
      action: type === 'dblclick' ? 'double-click' : control ? 'activate' : 'click',
      ...(e.detail > 0 ? { x: e.clientX, y: e.clientY } : {}) }, '*')
  }, true)
  for (const type of ['pointerdown', 'pointerup', 'click', 'dblclick']) addEventListener(type, event => {
    if (!enabled) return
    const e = event as MouseEvent, node = candidate(e.target, e.altKey)
    if (!node) return
    e.preventDefault(); e.stopImmediatePropagation()
    if (type === 'click') parent.postMessage({ type: 'atlas-dom-select', route: route(), id: key(node), multiple: e.shiftKey }, '*')
  }, true)
  addEventListener('keydown', e => {
    if (!enabled || (e.target as Element | null)?.matches?.('input,textarea,[contenteditable]')) return
    if (e.key === 'Escape' || e.key.toLowerCase() === 'v') {
      e.preventDefault(); parent.postMessage({ type: 'atlas-dom-clear', selectTool: e.key !== 'Escape' }, '*')
    }
  }, true)
  let liveHover = true
  addEventListener('message', async event => {
    if (event.source !== parent || !event.data || typeof event.data !== 'object') return
    const m = event.data
    if (m.type === 'atlas-dom-mode') { enabled = m.enabled === true; liveHover = m.hover !== false; lastHover = ''; overlay.style.display = selection.style.display = 'none'; if (enabled) publish(); return }
    if (m.type === 'atlas-dom-hover-mode') {
      liveHover = m.hover === true; showHalo = m.cursor === true
      if (!liveHover) overlay.style.display = 'none'
      if (!showHalo) halo.style.display = 'none'
      return
    }
    if (m.type === 'atlas-dom-point') {
      selectionId = typeof m.id === 'string' ? m.id : undefined
      paintSelection()
      return
    }
    if (m.type !== 'atlas-dom-capture' || typeof m.request !== 'string') return
    const respond = (fields: object) => parent.postMessage({ type: 'atlas-dom-image', request: m.request, ...fields }, '*')
    try {
      if (!enabled || m.route !== route()) throw Error('The DOM sample is not active. Open Element Selector in the corresponding live prototype.')
      const capture = (window as unknown as { htmlToImage?: { toCanvas: (el: HTMLElement, options: object) => Promise<HTMLCanvasElement> } }).htmlToImage?.toCanvas
      if (!capture) throw Error('The live DOM renderer is unavailable.')
      const node = m.id ? index.get(m.id) : root
      if (!node) throw Error('The selected DOM element was replaced.')
      const s = Math.max(.05, Math.min(4, Number(m.scale) || 1))
      // Clone in the same sandbox document, not a nested iframe (which would have a different opaque origin).
      // Only the inert, redacted clone is serialized and rasterized.
      const shell = root.parentElement!.cloneNode(true) as HTMLElement
      Object.assign(shell.style, { position: 'fixed', left: '-5000px', top: '0', zoom: '1', pointerEvents: 'none' })
      shell.inert = true
      const clone = shell.querySelector<HTMLElement>('.scr')!
      const target = node === root ? clone : clone.querySelectorAll('*')[Array.from(root.querySelectorAll('*')).indexOf(node)]
      if (!target) throw Error('The selected DOM element was replaced.')
      for (const el of shell.querySelectorAll('*')) for (const attr of [...el.attributes]) if (/^on/i.test(attr.name)) el.removeAttribute(attr.name)
      // A fresh clone restarts entrance animations at zero opacity. Render their settled state.
      shell.setAttribute('data-atlas-capture', '')
      const style = document.createElement('style')
      style.textContent = '[data-atlas-capture], [data-atlas-capture] * { animation: none !important; transition: none !important }'
      shell.prepend(style)
      for (const el of clone.querySelectorAll<HTMLInputElement | HTMLTextAreaElement>('input,textarea')) {
        el.value = ''; el.removeAttribute('value'); el.textContent = ''
        if (el instanceof HTMLInputElement) { el.checked = false; el.removeAttribute('checked') }
      }
      for (const el of clone.querySelectorAll<HTMLSelectElement>('select')) {
        el.selectedIndex = -1
        for (const option of el.options) option.removeAttribute('selected')
      }
      for (const el of clone.querySelectorAll('[contenteditable]')) el.textContent = '[redacted]'
      const scroll = root.querySelector('.view')?.scrollTop ?? 0
      const inner = clone.querySelector<HTMLElement>('.view .pg')
      if (scroll && inner) inner.style.marginTop = `${-scroll}px`
      document.body.append(shell)
      let rendered: HTMLCanvasElement
      let x: number, y: number, w: number, h: number
      try {
        const a = clone.getBoundingClientRect(), b = target.getBoundingClientRect()
        const left = Math.max(a.left, b.left), top = Math.max(a.top, b.top)
        x = left - a.left; y = top - a.top
        w = Math.min(a.right, b.right) - left; h = Math.min(a.bottom, b.bottom) - top
        if (w < 1 || h < 1) throw Error('The selected element is outside the live prototype viewport.')
        if (w * s > 2400 || h * s > 2400 || w * h * s * s > 4000000) throw Error('Live capture is too large. Reduce the scale.')
        rendered = await capture(clone, { width: root.offsetWidth, height: root.offsetHeight,
          pixelRatio: s, skipFonts: true, skipAutoScale: true, backgroundColor: '#f3f8f6' })
      } finally { shell.remove() }
      const canvas = document.createElement('canvas'); canvas.width = Math.ceil(w * s); canvas.height = Math.ceil(h * s)
      const ctx = canvas.getContext('2d')
      if (!ctx) throw Error('Could not allocate the live capture surface.')
      ctx.drawImage(rendered, x * s, y * s, w * s, h * s, 0, 0, w * s, h * s)
      rendered.width = rendered.height = 0
      const data = canvas.toDataURL('image/png').split(',')[1]
      if (!data || data.length > 3_000_000) throw Error('Live PNG payload is too large. Reduce the scale.')
      respond({ data, width: canvas.width, height: canvas.height }); canvas.width = canvas.height = 0
    } catch (error) { respond({ error: error instanceof Error ? error.message : 'DOM rendering failed.' }) }
  })
}
