import { parseProject, type Project } from './model'
import { discoverSntch } from './catalog'

export function restoreProject(saved: unknown) {
  const parsed = parseProject(saved)
  return saved && typeof saved === 'object' && !('flow' in saved) ? discoverSntch(parsed) : parsed
}

const db = () => new Promise<IDBDatabase>((resolve, reject) => {
  const request = indexedDB.open('frame-atlas', 1)
  request.onupgradeneeded = () => request.result.createObjectStore('projects')
  request.onsuccess = () => resolve(request.result)
  request.onerror = () => reject(request.error)
})
async function transaction<T>(mode: IDBTransactionMode, fn: (store: IDBObjectStore) => IDBRequest<T>) {
  const database = await db()
  try {
    return await new Promise<T>((resolve, reject) => {
      const tx = database.transaction('projects', mode)
      const request = fn(tx.objectStore('projects'))
      tx.oncomplete = () => resolve(request.result)
      tx.onabort = () => reject(tx.error ?? request.error ?? Error('Storage transaction aborted.'))
    })
  } finally { database.close() }
}
export async function load() {
  const saved = await transaction('readonly', store => store.get('current'))
  return saved ? restoreProject(saved) : null
}
export const save = (project: Project) => transaction('readwrite', store => store.put(project, 'current'))
