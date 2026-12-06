import { homedir } from 'node:os'
import { join } from 'node:path'

export const credentialPath = () => process.env.FRAME_ATLAS_BRIDGE_FILE || join(homedir(), '.frame-atlas', 'bridge.json')
export const bridgePort = () => {
  const n = Number(process.env.FRAME_ATLAS_BRIDGE_PORT || 7345)
  if (!Number.isInteger(n) || n < 1024 || n > 65535) throw Error('Invalid Frame Atlas bridge port.')
  return n
}
