import { memo, useMemo } from 'react'
import { connector, type Point } from './flow'
import { overlaps, type Edge, type Rect } from './model'

const FlowPath = memo(function FlowPath({ edge, a, b, lane, zoom, selected, labels, obstacles, onSelect, onFocus, live, animateLive, onlyVisual }: {
  edge: Edge; a: Rect; b?: Rect; lane: number; zoom: number; selected: boolean; labels: boolean;
  obstacles?: Rect[];
  onSelect: (id: string) => void; onFocus: (id: string, edgeId: string) => void;
  live: boolean; animateLive: boolean; onlyVisual: boolean;
}) {
  const { path, start, end, endAngle, label } = connector(edge, a, b, lane, zoom, obstacles)
  const pixel = 1 / zoom
  const title = edge.label
  const caption = title.length > 34 ? `${title.slice(0, 33)}…` : title
  const captionW = Math.min(204, caption.length * 6.1 + 12) * pixel
  return <g data-connection={edge.id} data-source={edge.from} data-target={edge.to} data-status={edge.status}
    className={`flow-path ${edge.status}${selected ? ' chosen' : ''}${live ? ' live-flow' : ''}`}>
    <title>{title}</title>
    <path className="flow-stroke" d={path} vectorEffect="non-scaling-stroke" />
    {live && animateLive && <circle className="live-flow-dot" r={3 * pixel} aria-hidden="true">
      <animateMotion path={path} dur="950ms" repeatCount="1" fill="freeze" />
    </circle>}
    {!onlyVisual && <path className="flow-hit" d={path} vectorEffect="non-scaling-stroke" role="button" tabIndex={0}
      aria-label={`Inspect connection: ${title}`}
      onPointerDown={e => { if (e.button === 0) e.stopPropagation() }}
      onClick={() => onSelect(edge.id)} onKeyDown={e => {
        if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.stopPropagation(); onSelect(edge.id) }
      }} />}
    <circle className="flow-port" cx={start.x} cy={start.y} r={2.5 * pixel} />
    <g transform={`translate(${end.x} ${end.y}) rotate(${endAngle}) scale(${pixel})`}>
      <path className="flow-arrow" d="M 0 0 L -8 -4 L -7 0 L -8 4 Z" />
      {!onlyVisual && edge.to && <circle className="flow-end" cx="-3" cy="0" r="9" role="button" tabIndex={0}
        aria-label={`Focus destination of ${title}`}
        onPointerDown={e => { if (e.button === 0) e.stopPropagation() }} onClick={() => onFocus(edge.to!, edge.id)}
        onKeyDown={e => {
          if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); e.stopPropagation(); onFocus(edge.to!, edge.id) }
        }} />}
    </g>
    {!onlyVisual && labels && (zoom >= .23 || selected) && <g className="flow-label" transform={`translate(${label.x},${label.y - 10 * pixel})`}
      onPointerDown={e => { if (e.button === 0) e.stopPropagation() }} onClick={() => onSelect(edge.id)}>
      <rect x={-captionW / 2} y={-8 * pixel} width={captionW} height={16 * pixel} rx={4 * pixel} />
      <text textAnchor="middle" dominantBaseline="central" fontSize={10 * pixel}>{caption}</text>
    </g>}
  </g>
})

export function FlowLayer({ edges, frames, changes, selected, labels, area, zoom, draft, offsets, onSelect, onFocus, liveEdge, animateLive, visualEdge }: {
  edges: Edge[]; frames: Map<string, Rect>; changes?: Map<string, Rect>; selected?: string; labels: boolean;
  area: Rect; zoom: number; draft?: { start: Point; end: Point };
  offsets: Map<string, number>;
  onSelect: (id: string) => void; onFocus: (id: string, edgeId: string) => void;
  liveEdge?: string; animateLive: boolean; visualEdge?: string;
}) {
  // At large scales the shared screen transform and culling take priority over per-edge detours.
  const obstacles = useMemo(() => frames.size <= 120 ? [...frames].map(([id, f]) => changes?.get(id) ?? f) : undefined, [frames, changes])
  return <svg className="flow-layer" width="1" height="1" aria-label="Navigation flow connectors">
    {edges.map(edge => {
      const a = changes?.get(edge.from) ?? frames.get(edge.from)
      const b = edge.to ? changes?.get(edge.to) ?? frames.get(edge.to) : undefined
      if (!a || edge.to && !b) return null
      const extra = 75 / zoom
      const x = Math.min(a.x, b?.x ?? a.x) - extra, y = Math.min(a.y, b?.y ?? a.y) - extra
      const right = Math.max(a.x + a.w, b ? b.x + b.w : a.x + a.w) + extra
      const bottom = Math.max(a.y + a.h, b ? b.y + b.h : a.y + a.h) + extra
      if (!overlaps(area, { x, y, w: right - x, h: bottom - y })) return null
      return <FlowPath key={edge.id} edge={edge} a={a} b={b} lane={offsets.get(edge.id) ?? 0}
        zoom={zoom} selected={edge.id === selected} labels={labels} obstacles={obstacles} onSelect={onSelect} onFocus={onFocus}
        live={edge.id === liveEdge} animateLive={animateLive} onlyVisual={edge.id === visualEdge} />
    })}
    {draft && <path className="flow-draft" vectorEffect="non-scaling-stroke"
      d={`M ${draft.start.x} ${draft.start.y} C ${draft.start.x + 38} ${draft.start.y}, ${draft.end.x - 38} ${draft.end.y}, ${draft.end.x} ${draft.end.y}`} />}
  </svg>
}
