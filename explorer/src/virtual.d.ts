declare module 'virtual:sntch-flow' {
  const links: Array<{
    key: string; from: string; to?: string; label: string; element: string; evidence: string
    action: 'navigate' | 'switch-tab' | 'go-back' | 'open-modal'
  }>
  export default links
}
