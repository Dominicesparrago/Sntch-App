import links from 'virtual:sntch-flow'
import { arrange, blank, makeConnection, makeFrame, type Frame, type Project } from './model'

// Inventory follows ScreenshotTest.kt fixture filenames. Routes are separate demo entry points.
const sections: [string, [string, string, string?][]][] = [
  ['Get started', [
    ['01-splash', 'Splash', 'splash'], ['02-intro', 'Onboarding', 'intro'], ['03-access', 'Choose a role', 'access'],
    ['03a-teacher-profile-login', 'Teacher profile sign in'], ['03b-student-profile-login', 'Student profile sign in'],
    ['04-teacher-login', 'Teacher sign in', 'tlogin'], ['05-student-login', 'Student sign in', 'slogin'],
    ['06-student-login-offline', 'Offline sign in'], ['07-register', 'Create account', 'register'],
    ['07a-registration-wizard', 'Create profile · personal details'],
    ['07b-registration-academic', 'Create profile · academic details'],
    ['07c-registration-account', 'Create profile · account'],
    ['07d-registration-review', 'Create profile · review'],
    ['08-account-help', 'Account help', 'thelp'], ['09-pairing', 'Controller pairing', 'scan'], ['10-offline-banner', 'Offline banner'],
  ]],
  ['Teacher workspace', [
    ['11-teacher-home', 'Teacher home', 'tdash'], ['12-classroom', 'Classroom', 'classroom'],
    ['13-student-profile', 'Roster student profile', 'tstud'], ['14-import-roster', 'Import roster'], ['15-add-student', 'Add student'],
    ['16-attendance', 'Attendance', 'attend'], ['17-learning', 'Learning', 'learning'], ['18-create-activity', 'Create activity'],
    ['19-create-exam', 'Create exam'], ['20-item-detail', 'Activity detail', 'qedit'], ['21-question-editor', 'Question editor'],
    ['22-question-preview', 'Question preview'], ['23-submissions', 'Submissions', 'subs'], ['24-grade', 'Grade answers', 'grade'],
    ['25-sessions', 'Sessions', 'sessions'], ['26-create-session', 'Create session'], ['27-records', 'Records', 'records'],
    ['28-device', 'Classroom controller', 'device'], ['29-teacher-account', 'Teacher account', 'taccount'],
    ['38-controller-trust', 'Secure controller setup'], ['46-ai-assistant', 'AI activity assistant'],
  ]],
  ['Student workspace', [
    ['30-student-home', 'Student home', 'sdash'], ['31-my-work', 'My work', 'work'], ['32-question', 'Question', 'q'],
    ['33-review', 'Review answers', 'review'], ['34-receipt', 'Submission receipt', 'receipt'],
    ['35-results', 'Results', 'results'], ['36-student-profile', 'My profile', 'sprofile'], ['37-student-result', 'Result detail'],
    ['41-student-join', 'Join classroom'], ['42-student-instructions', 'Activity instructions'],
    ['43-student-classroom', 'Student classroom'],
  ]],
  ['Administrator & updates', [
    ['39-admin-login', 'Administrator sign in'],
    ['39-hardware-admin-login', 'Hardware administrator sign in'],
    ['40-hardware-admin-dashboard', 'Hardware administrator dashboard'],
    ['44-notifications', 'Notifications'], ['45-notifications-empty', 'Notifications · empty'],
  ]],
]

export function discoverSntch(project: Project): Project {
  const owners = new Map<string, Frame>()
  for (const f of project.frames) {
    if (!f.route || !f.image.startsWith('sntch:')) continue
    if (!owners.has(f.route) || f.id === f.image.slice(6)) owners.set(f.route, f)
  }
  return { ...project, frames: project.frames.map(f => {
    if (!f.route || owners.get(f.route) !== f) return f
    const found = links.filter(l => l.from === f.route && (!l.to || owners.has(l.to))).map(l =>
      makeConnection(l.label, l.to ? owners.get(l.to)?.id : undefined, { id: `source:${f.id}:${l.key}`, action: l.action, status: 'verified',
        category: l.action === 'switch-tab' ? 'Tab bar' : l.action === 'open-modal' ? 'Dialogs' : 'Demo routes',
        sourceElement: l.element, sourceElementId: `demo:${f.id}:${l.element}`, evidence: l.evidence }))
    const ids = new Set(f.connections.map(c => c.id))
    const existing = f.connections.filter(c => !c.id.startsWith('legacy:') || c.status !== 'inferred' || !found.some(l => l.to === c.to))
    return { ...f, connections: [...existing, ...found.filter(l => !ids.has(l.id))] }
  }) }
}
export function sntch() {
  const frames: Frame[] = sections.flatMap(([category, rows]) => rows.map(([slug, name, route]) =>
    makeFrame(name, `sntch:${slug}`, `Android Compose · ScreenshotTest · ${slug}.png`,
      { w: 300, h: 650 }, { id: slug, category, route, status: 'verified' })))
  return discoverSntch({ ...blank('SNTCH'), frames: arrange(frames, 5), view: { x: 45, y: 112, z: .55 } })
}
export const isSntch = (name: string) => /^sntch(?:[\s-]+app)?$/i.test(name.trim())
