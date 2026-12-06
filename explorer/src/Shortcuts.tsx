import { useEffect, useRef } from 'react'
import { Keyboard, X } from 'lucide-react'

const mac = typeof navigator !== 'undefined' && /mac|iphone|ipad/i.test(navigator.platform)
export const primaryModifier = mac ? '⌘' : 'Ctrl'
export const isPrimary = (event: KeyboardEvent) => mac ? event.metaKey : event.ctrlKey
export const typing = (e: Event) => e.composedPath().some(part => part instanceof HTMLElement &&
  (part.matches('input, textarea, select, dialog, [role="textbox"]') || part.isContentEditable))

const shortcutGroups = {
  Navigation: [['V / H', 'Select / hand tool'], ['Space + drag / middle drag', 'Pan'], ['Scroll / Ctrl + scroll', 'Zoom at pointer'],
    ['+ / −', 'Zoom in / out'], ['0 / 1', 'Fit all / 100%'], ['Shift + 1 / F', 'Fit selection / center the selected screen']],
  Selection: [['Shift + click', 'Multi-select frames'], [`${primaryModifier} + A`, 'Select all visible frames'], ['Escape', 'Cancel gesture or clear selection']],
  'Frame Manipulation': [['↑ ↓ ← →', 'Nudge by 1 canvas pixel'], ['Shift + arrow', 'Nudge by 10 canvas pixels'],
    ['Shift + drag', 'Constrain movement to one axis'], ['Alt / Option + drag', 'Duplicate and move'],
    [`${primaryModifier} + D`, 'Duplicate selection'], ['Delete / Backspace', 'Delete frames or selected connection']],
  'Page Flow': [['P', 'Activate the Page Flow tool'], ['Click a control → name it', 'Mark a source element in the canvas'],
    ['Drag a flow handle', 'Connect to another frame'], ['Click a line / arrow', 'Inspect connection / focus destination']],
  'Notes & Prompts': [['T / C / R', 'Text / comment / region tool'], ['Double-click', 'Edit text or comment'],
    [`${primaryModifier} + Enter`, 'Save an edit'], [`${primaryModifier} + Shift + P`, 'Open prompt generator']],
  Elements: [['E', 'Element Selector'], [`${primaryModifier} + Shift + I`, 'Open Element Inspector'],
    ['Shift / Alt + click', 'Multi-select / select parent']],
  Screenshots: [[`${primaryModifier} + Shift + S`, 'Open Screenshot Manager'],
    [`${primaryModifier} + Shift + E`, 'Export selected screens'], ['Enter', 'Export the active capture'],
    ['Shift + click', 'Add a frame to the capture selection'], ['Escape', 'Exit screenshot selection']],
  Editing: [[`${primaryModifier} + C / V`, 'Copy / paste frames or notes'], [`${primaryModifier} + Z`, 'Undo'],
    [`${primaryModifier} + Shift + Z`, 'Redo'], [`${primaryModifier} + S`, 'Save project']],
  'View Controls': [['G', 'Toggle grid'], ['Shift + G', 'Toggle snap to grid'], ['?', 'Show shortcuts']],
}
export function ShortcutHelp({ singleKeys, onChange, onClose }: { singleKeys: boolean; onChange: (value: boolean) => void; onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => { ref.current?.showModal() }, [])
  return <dialog ref={ref} className="source-dialog shortcut-dialog" aria-label="Keyboard shortcuts" onCancel={e => { e.preventDefault(); onClose() }}>
    <div className="dialog-title"><div><span className="eyebrow"><Keyboard size={14} /> WORKSPACE</span><h2>Keyboard shortcuts</h2></div>
      <button className="icon" aria-label="Close shortcuts" onClick={onClose}><X size={18} /></button></div>
    <label className="flow-check"><input type="checkbox" checked={singleKeys} onChange={e => onChange(e.target.checked)} />
      Enable letter and number shortcuts</label>
    <div className="shortcut-groups">{Object.entries(shortcutGroups).map(([group, rows]) => <section key={group}>
      <h3>{group}</h3>{rows.map(([keys, label]) => <div key={keys}><kbd>{keys}</kbd><span>{label}</span></div>)}
    </section>)}</div>
  </dialog>
}
