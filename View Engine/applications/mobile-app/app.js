/**
 * SNTCH Mobile Preview — DESIGN.md Glassmorphism Redesign
 * 
 * This is a PREVIEW/DESIGN TOOL only — does not modify production Android/Kotlin code.
 * Preserves all original content, routes, behavior from prototype.
 * Implements DESIGN.md: Existing Colors, Condensed UI, Glassmorphism style.
 */

// ============================================================================
// DESIGN TOKENS (mirroring DESIGN.md exactly)
// ============================================================================
const Tokens = {
  colors: {
    // Brand - Forest Green family (from prototype)
    primary: '#14532D',        // forest
    primaryStrong: '#10281D',  // deep
    primarySoft: '#34D399',    // mint
    accent: '#059669',         // emerald

    // Surfaces
    surface: '#F2F8F4',        // bg
    surfaceMuted: '#E4F1EA',   // pale
    card: '#FFFFFF',
    line: '#DCE9E0',

    // Text
    text: '#14291E',           // tx
    textMuted: '#60766A',      // mu

    // Feedback
    success: '#059669',
    successBg: '#ECFDF5',
    warning: '#B45309',
    warningBg: '#FEF3C7',
    danger: '#B91C1C',
    dangerBg: '#FEE2E2',

    // Scrims
    scrim: 'rgba(16, 40, 29, 0.4)',
    scrimStrong: 'rgba(16, 40, 29, 0.6)',

    // Glassmorphism
    glassBg: 'rgba(242, 248, 244, 0.85)',
    glassBorder: 'rgba(220, 233, 224, 0.6)',
    glassHighlight: 'rgba(255, 255, 255, 0.4)',
    glassBlur: 'blur(20px)',
  },
  spacing: {
    xs: 4, sm: 8, md: 12, lg: 16, xl: 24, xxl: 32, section: 48,
    side: 16, cardPad: 16, cardGap: 12, bandPad: 18,
    touchTarget: 44, buttonHeight: 50, buttonHeightSm: 44,
    topBar: 46, tabBar: 84, bottomTabs: 112,
  },
  radius: {
    sm: 4, md: 8, lg: 12, xl: 14, '2xl': 16, '3xl': 18, '4xl': 24,
    card: 14, band: 18, control: 12, segmented: 10, sheet: 24,
    toast: 14, avatar: 10, avatarLg: 14, avatarXl: 22, pill: 9999,
  },
  motion: {
    fast: 120, normal: 180, slow: 260, transition: 340,
    progress: 900, sheetRise: 400, scrimFade: 220, pressScale: 150,
    ease: 'cubic-bezier(0.16, 1, 0.3, 1)',
  },
  typography: {
    family: "'Roboto Condensed', 'Arial Narrow', sans-serif",
    mono: "ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace",
    weights: { light: 300, normal: 400, medium: 500, bold: 700 },
    defaultWeight: 500,
  }
};

// ============================================================================
// UTILITY FUNCTIONS
// ============================================================================
const $ = id => document.getElementById(id);
const ini = name => name.split(' ').map(w => w[0]).join('');
const fmtTime = () => new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });

function stat(value, label, numeric = null) {
  return `<div class="stat"><b${numeric !== null ? ` data-count="${numeric}"` : ''}>${value}</b><span>${label}</span></div>`;
}

function prow(index, text, cls = '') {
  const s = ST[index];
  return `<div class="row"><div class="av">${ini(s[0])}</div><div class="grow"><b>${s[0]}</b><div class="rs">${s[1]}</div></div><span class="pill ${cls}">${text}</span></div>`;
}

function topBar(title) {
  return `<div class="top"><button class="icon-btn" onclick="back()" aria-label="Back"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M19 12H5M12 5l-7 7 7 7"/></svg></button><b>${title}</b><span style="width:36px"></span></div>`;
}

function ask(title, msg, action, label) {
  $('overlay').innerHTML = `<div class="sheet"><h2>${title}</h2><p class="sub">${msg}</p><button class="btn" onclick="A.${action}();closeOverlay()">${label}</button><button class="btn ghost" onclick="closeOverlay()">Cancel</button></div>`;
  $('overlay').classList.add('show');
}

function closeOverlay() { $('overlay').classList.remove('show'); }

function toast(msg) {
  const t = $('toast');
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(t._timer);
  t._timer = setTimeout(() => t.classList.remove('show'), 1900);
}

function setSection(sec) { S.sec = sec; render(0); }

function go(screen, animate = true) {
  S.hist.push(S.cur);
  S.cur = screen;
  S.dir = 'fwd';
  render(animate);
}

function root(screen, animate = true) {
  S.hist = [];
  S.cur = screen;
  S.dir = 'fade';
  render(animate);
}

function back() {
  const prev = S.hist.pop();
  S.cur = prev || (S.role === 'student' ? 'sdash' : S.role === 'teacher' ? 'tdash' : 'access');
  S.dir = 'back';
  render(true);
}

function start(idx) { S.act = idx; S.prev = 0; S.qi = 0; go('quiz'); }
function preview() { S.prev = 1; S.qi = 0; go('quiz'); }

function importPreview() {
  ask('Import roster', 'Six rows read: five new students and one duplicate student number, 2024-0103. The duplicate is skipped.', 'importOk', 'Confirm import');
}

function tlogin() {
  if (!$('email').value.trim()) { $('err').textContent = 'Enter your school email.'; return; }
  S.role = 'teacher';
  root(S.conn ? 'tdash' : 'scan');
}

function slogin() {
  const num = $('studentNum').value.trim();
  const i = ST.findIndex(s => s[1] === num);
  if (!num) { $('err').textContent = 'Enter your student number.'; return; }
  if (i < 0) { $('err').textContent = 'This student number is not registered. Ask your teacher.'; return; }
  S.me = i; S.role = 'student'; root('sdash');
}

// ============================================================================
// APP STATE & DATA (preserved from prototype - DO NOT MODIFY CONTENT)
// ============================================================================
const ST = [
  ['Ana Reyes', '2024-0101', 'Narra'], ['Miguel Santos', '2024-0102', 'Narra'],
  ['Liza Cruz', '2024-0103', 'Narra'], ['Paolo Dizon', '2024-0104', 'Molave'],
  ['Jasmine Tan', '2024-0105', 'Narra'], ['Carlo Mendoza', '2024-0106', 'Molave']
];
const PCT = [92, 88, 100, 76, 84, 95];
const SUBS = { 0: 'Pending review', 1: 'Graded 8 / 10', 2: 'Pending review', 4: 'Not submitted' };
const NAR = [0, 1, 2, 4];
const ACT = [
  ['Quiz 3: Fractions', 'Due tomorrow, 5:00 PM', 'Published'],
  ['Unit Exam: Algebra', 'Opens Nov 20', 'Published'],
  ['Reading Check: Ecosystems', 'Due Nov 14', 'Draft'],
  ['Essay: My Community', 'Due Nov 12', 'Archived']
];
const WK = [
  ['Quiz 3: Fractions', 'Due tomorrow, 5:00 PM', 'In Progress'],
  ['Unit Exam: Algebra', 'Opens Nov 20', 'Available'],
  ['Essay: My Community', 'Due Nov 12', 'Overdue'],
  ['Reading Check: Ecosystems', 'Submitted Nov 14', 'Submitted']
];
const IP = [
  ['Set up once, work offline', 'SNTCH runs on the classroom controller, so attendance and activities keep working without internet.'],
  ['Everything in one place', 'Manage sections and students, take attendance, publish activities and grade submissions.'],
  ['Students join in seconds', 'Start a session and share the code. Students sign in with their student number and join.']
];
const QS = [
  { t: 'MC', p: 2, q: 'Which fraction is equivalent to 2/4?', o: ['1/2', '2/3', '3/8', '4/5'], k: 0 },
  { t: 'TF', p: 1, q: 'A fraction with a numerator larger than its denominator is always greater than 1.', o: ['True', 'False'], k: 1 },
  { t: 'ID', p: 2, q: 'What is the name of the top number of a fraction?', k: 'Numerator' },
  { t: 'ES', p: 5, q: 'Explain why 1/2 and 2/4 represent the same amount.' }
];
const TN = { MC: 'Multiple choice', TF: 'True or false', ID: 'Identification', ES: 'Essay' };
const SVG = p => `<svg viewBox="0 0 24 24" aria-hidden="true">${p}</svg>`;
const IC = {
  home: SVG('<path d="M3 11l9-7 9 7"/><path d="M5 10v10h14V10"/><path d="M10 20v-6h4v6"/>'),
  classes: SVG('<circle cx="9" cy="8" r="3.5"/><path d="M2.5 20c.6-3.6 3.2-5.5 6.5-5.5s5.9 1.9 6.5 5.5"/><path d="M16 4.6a3.5 3.5 0 0 1 0 6.8"/><path d="M18 14.6c2 .9 3.2 2.7 3.5 5.4"/>'),
  learn: SVG('<path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v15H6.5A2.5 2.5 0 0 0 4 20.5z"/><path d="M4 20.5A2.5 2.5 0 0 0 6.5 23H20v-5"/>'),
  session: SVG('<path d="M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 14h2v6h-6v-2"/>'),
  records: SVG('<path d="M4 20V10M10 20V4M16 20v-7M2 20h20"/>'),
  work: SVG('<rect x="5" y="4" width="14" height="17" rx="2"/><path d="M9 4V3h6v1M9 12l2 2 4-4M9 17h6"/>'),
  results: SVG('<circle cx="12" cy="9" r="6"/><path d="M8.5 14L7 21l5-2.5L17 21l-1.5-7"/>'),
  profile: SVG('<circle cx="12" cy="8" r="4"/><path d="M4 21c.8-4 4-6 8-6s7.2 2 8 6"/>')
};
const TAB = {
  teacher: [[IC.home, 'Home', 'tdash'], [IC.classes, 'Classroom', 'classroom'], [IC.learn, 'Learning', 'learning'], [IC.session, 'Sessions', 'sessions'], [IC.records, 'Records', 'records']],
  student: [[IC.home, 'Home', 'sdash'], [IC.work, 'My Work', 'work'], [IC.results, 'Results', 'results'], [IC.profile, 'Profile', 'sprofile']]
};

let S = {
  cur: 'splash', hist: [], role: '', sel: 0, act: 0, ip: 0, sec: 'Narra',
  q: '', att: {}, attH: [], saved: 0, sess: 'live', qi: 0, ans: {},
  sub: { 3: 1 }, prev: 0, me: 0, lost: 0, rec: '', conn: 0
};

const A = {
  pick(j) { S.ans[S.qi] = j; render(0); },
  next() { if (S.qi < QS.length - 1) { S.qi++; render(0); } else go('review'); },
  mark(i, c) { S.attH.push(JSON.stringify(S.att)); S.att[i] = c; render(0); },
  markAll() { S.attH.push(JSON.stringify(S.att)); ST.forEach((s, i) => { if (s[2] === S.sec) S.att[i] = 'P'; }); render(0); },
  undo() { if (S.attH.length) S.att = JSON.parse(S.attH.pop()); render(0); },
  saveAtt() { S.saved = 1; toast('Attendance saved. Demo data only.'); render(0); },
  toggle() { S.sess = S.sess === 'live' ? 'paused' : 'live'; render(0); },
  endSess() { S.sess = 'ended'; render(0); },
  newSess() { S.sess = 'live'; render(0); },
  submit() { S.sub[S.act] = 1; S.rec = 'SNT-' + (1000 + Math.floor(Math.random() * 9000)); root('receipt'); },
  release() { toast('Results released to students. Demo only.'); },
  restart() { toast('Restart requested. Demo only.'); },
  archive() { toast('Student archived. Demo only.'); },
  backup() { toast('Snapshot created. Demo only.'); },
  importOk() { toast('Roster import simulated. Demo only.'); },
  signout() { S.role = ''; root('access'); }
};

// ============================================================================
// VIEW RENDERERS (Glassmorphism redesign preserving ALL original content)
// ============================================================================
const V = {};

V.splash = () => `
  <div class="center" style="cursor:pointer" onclick="root('intro')">
    <img data-m class="mascot big" alt="SNTCH mascot" src="${MASCOT}">
    <div class="wm">SNTCH</div>
    <p class="sub c" style="margin-top:8px">School Network for Teaching and Classroom Hub</p>
    <p class="foot">Prototype with demonstration data only</p>
  </div>`;

V.intro = () => {
  const p = IP[S.ip];
  return `<div class="center">
    <img data-m class="mascot" alt="">
    <h2 class="h1">${p[0]}</h2>
    <p class="sub c" style="max-width:280px">${p[1]}</p>
    <div class="dots">${IP.map((_, i) => `<i class="${i === S.ip ? 'on' : ''}"></i>`).join('')}</div>
    <button class="btn" style="width:280px" onclick="${S.ip < 2 ? `S.ip++;render()` : `root('access')`}">${S.ip < 2 ? 'Next' : 'Get started'}</button>
    <button class="link" onclick="root('access')">Skip</button>
  </div>`;
};

V.access = () => `
  <div class="center">
    <img data-m class="mascot sm" alt="">
    <h2 class="h1">Who are you?</h2>
    <p class="sub c" style="margin-bottom:22px">Choose how you will use SNTCH on this device.</p>
    <button class="role" onclick="S.role='teacher';go('tlogin')"><b>I'm a Teacher</b><span>Connect to the classroom controller and manage your class</span></button>
    <button class="role" onclick="S.role='student';go('slogin')"><b>I'm a Student</b><span>Sign in with your student number and join the session</span></button>
  </div>`;

V.scan = () => `
  ${topBar('Classroom QR')}
  <p class="sub">Point the camera at the QR code on the classroom controller.</p>
  <div class="vf">${qr()}</div>
  ${S.conn
    ? `<div class="card"><div class="rowc left"><span class="dot"></span><div><b>Connected to Room 204</b><div class="rs">ESP32 controller, 38 ms, storage OK</div></div></div></div><button class="btn" onclick="root('tdash')">Continue to dashboard</button>`
    : `<button class="btn" onclick="S.conn=1;render(0)">Simulate QR scan</button>`}`;

V.tlogin = () => `
  ${topBar('Teacher login')}
  <h1 class="h1">Welcome back</h1>
  <p class="sub">Sign in with your school email.</p>
  <label>School email</label>
  <input id="email" type="email" value="m.reyes@school.edu">
  <p class="err" id="err"></p>
  <button class="btn" onclick="tlogin()">Sign in</button>
  <div class="links"><a onclick="S.reg='teacher';go('register')">Register</a><a onclick="go('thelp')">Account help</a></div>`;

V.register = () => {
  const isTeacher = S.reg !== 'student';
  return `${topBar('Register')}
    <h1 class="h1">Create account</h1>
    <p class="sub">${isTeacher ? 'Teachers register with their school email.' : 'Students register with the student number your teacher added to the roster.'}</p>
    <div class="chips">
      <button class="chip${isTeacher ? ' on' : ''}" onclick="S.reg='teacher';render(0)">Teacher</button>
      <button class="chip${isTeacher ? '' : ' on'}" onclick="S.reg='student';render(0)">Student</button>
    </div>
    <label>Full name</label>
    <input value="${isTeacher ? 'Maria Reyes' : 'Ana Reyes'}">
    ${isTeacher ? '<label>School email</label><input value="m.reyes@school.edu">' : '<label>Student number</label><input value="2024-0101">'}
    <button class="btn" onclick="toast(\'Account created. Demo only.\');back()">Create account</button>
    <div class="links"><a onclick="back()">I already have an account</a></div>`;
};

V.thelp = () => `
  ${topBar('Account help')}
  <h1 class="h1">Trouble signing in?</h1>
  <div class="card"><b>Check your email</b><p class="rs">Use the school email your administrator registered.</p></div>
  <div class="card"><b>Reset your password</b><p class="rs">Password resets are handled by your school IT office.</p></div>
  <button class="btn ghost" onclick="toast('Request sent to school IT. Demo only.')">Contact school IT</button>`;

V.slogin = () => `
  ${topBar('Student login')}
  <h1 class="h1">Student sign in</h1>
  <p class="sub">Enter your student number to open your classes.</p>
  <label>Student number</label>
  <input id="studentNum" value="2024-0101" placeholder="For example, 2024-0101">
  <p class="err" id="err"></p>
  <button class="btn" onclick="slogin()">Sign in</button>
  <div class="links"><a onclick="S.reg='student';go('register')">Register</a><a onclick="go('thelp')">Account help</a></div>
  <p class="rs c" style="margin-top:14px">Your student number is printed on your school ID.</p>`;

V.tdash = () => `
  <div class="band"><img data-m class="bmascot" alt=""><div class="rowc"><div class="bsub">Good morning, Ms. Reyes</div><button class="av" style="background:#fff;color:var(--color-primary);border:0;cursor:pointer;font-family:inherit;font-size:13px" onclick="go('taccount')" aria-label="Account">MR</button></div><div class="btitle">Grade 8, ${S.sec}</div><div class="bsub">Room 204, Monday, November 16</div></div>
  <div class="card"><div class="rowc left"><span class="dot"></span><div><b>Connected to Room 204</b><div class="rs">Offline mode ready. Classroom data stays on the controller.</div></div></div></div>
  <div class="stats">${stat(6, 'Registered students')}${stat(1, 'Active session')}${stat(1, 'Pending submissions')}${stat(2, 'Pending grading')}</div>
  <div class="card"><div><b>Attendance this week</b><div class="rs">Average 90%. Bars start at 70%.</div></div><div class="bars"><i style="height:60%"></i><i style="height:83%"></i><i style="height:67%"></i><i style="height:47%"></i><i style="height:73%"></i></div><div class="days"><span>Mon</span><span>Tue</span><span>Wed</span><span>Thu</span><span>Fri</span></div></div>
  <h3>Quick actions</h3><div class="qa"><button onclick="go('attend')">Take attendance</button><button onclick="go('learning')">Create activity</button><button onclick="go('sessions')">Start session</button><button onclick="go('subs')">Grade submissions</button></div>
  <h3>Recent activity</h3>
  <div class="row"><div class="av">AR</div><div class="grow"><b>Ana Reyes submitted Quiz 3</b><div class="rs">9:12 AM</div></div></div>
  <div class="row"><div class="av">LC</div><div class="grow"><b>Liza Cruz joined the session</b><div class="rs">8:02 AM</div></div></div>
  <div class="row"><div class="av">✓</div><div class="grow"><b>Attendance saved for Narra</b><div class="rs">Yesterday, 3:40 PM</div></div></div>`;

V.classroom = () => `
  <h1 class="h1">Classroom</h1><p class="sub">Sections, students and roster tools</p>
  <div class="chips">${['Narra', 'Molave'].map(x => `<button class="chip${x === S.sec ? ' on' : ''}" onclick="setSection('${x}')">Grade 8, ${x}</button>`).join('')}</div>
  <input id="srch" placeholder="Search students" value="${S.q}" oninput="S.q=this.value;render(0,'srch')">
  ${ST.map((s, i) => [s, i]).filter(([s]) => s[2] === S.sec && s[0].toLowerCase().includes(S.q.toLowerCase())).map(([s, i]) => `<div class="row" onclick="S.sel=${i};go('tstud')"><div class="av">${ini(s[0])}</div><div class="grow"><b>${s[0]}</b><div class="rs">${s[1]}</div></div><span class="pill">Active</span></div>`).join('')}
  <div class="btns" style="margin-top:14px"><button class="btn sm ghost" onclick="importPreview()">Import roster</button><button class="btn sm ghost" onclick="toast('Add student form. Demo only.')">Add student</button><button class="btn sm ghost" onclick="toast('CSV exported. Demo only.')">Export CSV</button></div>`;

V.tstud = () => {
  const s = ST[S.sel];
  return `${topBar('Student profile')}
    <div class="hero"><div class="av big">${ini(s[0])}</div><h2 class="h1">${s[0]}</h2><div class="rs">${s[1]}, ${s[2]} section</div></div>
    <div class="stats">${stat(PCT[S.sel] + '%', 'Attendance')}${stat(84, 'Average score')}</div>
    <h3>Recent records</h3>
    <div class="row"><div class="grow"><b>Quiz 2: Decimals</b><div class="rs">8 of 10 points</div></div><span class="pill">Released</span></div>
    <div class="row"><div class="grow"><b>Reading check: Ecosystems</b><div class="rs">Waiting for your review</div></div><span class="pill warn">Pending</span></div>
    <div class="btns"><button class="btn ghost" onclick="toast('Edit student form. Demo only.')">Edit</button><button class="btn ghost" onclick="ask('Archive student', '${s[0]} leaves active lists. Records are kept.', 'archive', 'Archive')">Archive</button></div>`;
};

V.attend = () => {
  const L = ST.map((s, i) => i).filter(i => ST[i][2] === S.sec);
  const done = L.filter(i => S.att[i]).length;
  return `${topBar('Attendance')}
    <p class="sub">Grade 8, ${S.sec} section, Monday, November 16</p>
    <div class="chips">${['Narra', 'Molave'].map(x => `<button class="chip${x === S.sec ? ' on' : ''}" onclick="setSection('${x}')">${x}</button>`).join('')}</div>
    <div class="prog"><span>${done} of ${L.length} marked</span><span>${done === L.length ? 'Complete' : 'In progress'}</span></div><div class="bar"><i style="width:${done / L.length * 100}%"></i></div>
    <div class="btns"><button class="btn sm ghost" onclick="A.markAll()">Mark all present</button><button class="btn sm ghost" onclick="A.undo()">Undo</button></div>
    ${L.map(i => `<div class="row"><div class="grow"><b>${ST[i][0]}</b>${S.att[i] ? '' : '<div class="rs" style="color:var(--color-warning)">Not marked</div>'}</div><div class="seg">${['P', 'A', 'L', 'E'].map(c => `<button class="${S.att[i] === c ? 'on' : ''}" onclick="A.mark(${i},'${c}')">${c}</button>`).join('')}</div></div>`).join('')}
    <p class="legend">P present, A absent, L late, E excused</p>
    <button class="btn" onclick="A.saveAtt()">${S.saved ? 'Update attendance' : 'Save attendance'}</button>`;
};

V.learning = () => `
  <h1 class="h1">Learning</h1><p class="sub">Activities and examinations for your sections</p>
  <button class="btn" onclick="toast('New activity form. Demo only.')">Create activity</button>
  <h3>Activities</h3>${ACT.map((a, i) => `<div class="card rowc" style="cursor:pointer" onclick="S.sel=${i};go('qedit')"><div class="grow"><b>${a[0]}</b><div class="rs">${a[1]}</div></div><span class="pill ${a[2] === 'Draft' ? 'warn' : ''}">${a[2]}</span></div>`).join('')}
  <button class="btn ghost" onclick="go('subs')">Review submissions</button>`;

V.qedit = () => `
  ${topBar('Activity')}
  <h2 class="h1">${ACT[S.sel][0]}</h2>
  <p class="sub">${ACT[S.sel][1]}, ${S.sec} section, 10 points</p>
  <div class="btns"><button class="btn sm ghost" onclick="toast('Edit activity. Demo only.')">Edit</button><button class="btn sm ghost" onclick="toast('Duplicated as a draft. Demo only.')">Duplicate</button></div>
  <h3>Questions</h3>${QS.map((x, i) => `<div class="card"><div class="rowc"><span class="tag">${TN[x.t]}</span><span class="rs">${x.p} pts</span></div><p class="qt" contenteditable="true">${i + 1}. ${x.q}</p><div class="rs">${x.o ? 'Answer: ' + x.o[x.k] : x.k ? 'Key: ' + x.k : 'Manually graded, up to ' + x.p + ' pts'}</div></div>`).join('')}
  <button class="btn ghost" onclick="preview()">Preview student view</button>`;

V.subs = () => `
  ${topBar('Submissions')}
  <h2 class="h1">Quiz 3: Fractions</h2>
  <p class="sub">Narra section. 3 submitted, 1 not submitted, 2 pending review.</p>
  ${NAR.map(i => { const st = SUBS[i]; const ok = st !== 'Not submitted'; return `<div class="row"${ok ? ` onclick="S.sel=${i};go('grade')"` : ''}><div class="av">${ini(ST[i][0])}</div><div class="grow"><b>${ST[i][0]}</b><div class="rs">${ok ? 'Submitted Nov 15, 4:12 PM' : 'Due tomorrow, 5:00 PM'}</div></div><span class="pill ${st === 'Not submitted' ? 'bad' : st === 'Pending review' ? 'warn' : ''}">${st}</span></div>`; }).join('')}`;

V.grade = () => {
  const s = ST[S.sel];
  return `${topBar('Grade answers')}
    <div class="rowc left" style="margin-bottom:12px"><div class="av">${ini(s[0])}</div><div><b>${s[0]}</b><div class="rs">Quiz 3, submitted Nov 15, 4:12 PM</div></div></div>
    <div class="card"><div class="rowc"><span class="tag">Essay</span><span class="rs">Manual grading</span></div><p class="qt">Explain why 1/2 and 2/4 represent the same amount.</p><div class="ans">Cutting a bar into four equal parts and taking two gives the same amount as cutting it into two parts and taking one. Both cover half of the whole.</div></div>
    <label>Score, out of 5</label><input type="number" min="0" max="5" value="4"><label>Feedback to student</label><textarea rows="3">Clear reasoning. Add a drawing next time.</textarea>
    <div class="btns"><button class="btn ghost" onclick="toast('Grade saved. Demo only.')">Save grade</button><button class="btn" onclick="ask('Release results', '${s[0]} will see the score and feedback.', 'release', 'Release')">Release</button></div>`;
};

V.sessions = () => {
  const ended = S.sess === 'ended', paused = S.sess === 'paused';
  const st = ended ? ['Ended', 'bad'] : paused ? ['Paused', 'warn'] : ['Live', ''];
  return `<h1 class="h1">Sessions</h1><p class="sub">Narra section, Quiz 3: Fractions</p>
    <div class="card"><div class="rowc"><b>Current session</b><span class="pill ${st[1]}">${st[0]}</span></div>${ended
      ? `<div class="kv"><span>Joined</span><b>3 of 4</b></div><div class="kv"><span>Duration</span><b>42 minutes</b></div><div class="kv" style="border:0"><span>Joined late</span><b>0</b></div>`
      : `<div class="vf" style="margin:12px 0 0">${qr()}</div><div class="code">SNTCH-4821</div><p class="rs c">Students enter their student number and this code on the student login.</p>`}</div>
    <div class="stats">${stat(3, 'Joined')}${stat(1, 'Not joined')}</div>
    <div class="bar"><i style="width:75%"></i></div><h3>Participants</h3>${prow(0, 'Connected')}${prow(1, 'Connected')}${prow(2, 'Connected')}${prow(4, 'Not joined', 'warn')}
    <div class="btns" style="margin-top:14px">${ended
      ? `<button class="btn" onclick="A.newSess()">Start new session</button>`
      : `<button class="btn ghost" onclick="A.toggle()">${paused ? 'Resume' : 'Pause'}</button><button class="btn" style="background:var(--color-danger)" onclick="ask('End session', 'Connected students are disconnected. Results are kept.', 'endSess', 'End session')">End session</button>`}</div>`;
};

V.records = () => `
  <h1 class="h1">Records</h1><p class="sub">Class performance and student records</p>
  <div class="chips">${['Narra', 'Molave'].map(x => `<button class="chip${x === S.sec ? ' on' : ''}" onclick="setSection('${x}')">${x}</button>`).join('')}</div>
  <div class="stats">${stat('84%', 'Class average')}${stat('86%', 'Completion')}</div>
  <h3>Students</h3>${ST.map((s, i) => [s, i]).filter(([s]) => s[2] === S.sec).map(([s, i]) => `<div class="row"><div class="av">${ini(s[0])}</div><div class="grow"><b>${s[0]}</b><div class="rs">Attendance ${PCT[i]}%</div></div><span class="pill ${PCT[i] >= 90 ? '' : 'warn'}">${PCT[i] >= 90 ? 'On track' : 'Follow up'}</span></div>`).join('')}
  <div class="btns" style="margin-top:14px"><button class="btn ghost" onclick="toast('CSV exported. Demo only.')">Export CSV</button><button class="btn ghost" onclick="toast('Print preview opened. Demo only.')">Print report</button></div>`;

V.device = () => `
  ${topBar('Device')}
  <h2 class="h1">SNTCH controller</h2>
  <p class="sub">ESP32-WROOM-32D main controller</p>
  ${[['Controller status', 'Running'], ['Wi-Fi', 'Connected, -54 dBm'], ['Connected devices', '6'], ['Firmware', 'v1.0.3'], ['Uptime', '3 days, 4 hours'], ['API status', 'Healthy'], ['Arduino Uno peripheral', 'Connected, buttons OK'], ['1.8-inch display', 'Online'], ['LittleFS, primary', '42% used'], ['MicroSD, backup', 'Detected, 1.2 GB free'], ['Last snapshot', 'Nov 16, 6:00 AM']].map(r => `<div class="row"><div class="grow"><b>${r[0]}</b></div><span class="rs" style="margin:0;text-align:right">${r[1]}</span></div>`).join('')}
  <div class="btns"><button class="btn ghost" onclick="A.backup()">Back up now</button><button class="btn" style="background:var(--color-danger)" onclick="ask('Restart controller', 'Students reconnect automatically. Pending changes are saved first.', 'restart', 'Restart')">Restart</button></div>`;

V.sdash = () => {
  const s = ST[S.me];
  return `<div class="band"><img data-m class="bmascot" alt=""><div class="bsub">Hi, ${s[0].split(' ')[0]}</div><div class="btitle">Grade 8, ${s[2]}</div><div class="bsub">Student number ${s[1]}</div></div>
    <div class="card"><div class="rowc left"><span class="dot"></span><div><b>Connected</b><div class="rs">Room 204, session is live</div></div></div></div>
    <div class="card"><h3 style="margin:6px 0 4px">Quiz 3: Fractions</h3><p class="rs">Due tomorrow, 5:00 PM. 4 questions, 10 points.</p><button class="btn" onclick="start(0)">Continue</button></div>
    <div class="stats">${stat(3, 'Open work')}${stat(1, 'Results pending')}</div>`;
};

V.work = () => `
  <h1 class="h1">My work</h1><p class="sub">Activities and examinations from your teacher</p>
  ${WK.map((w, i) => { const sub = S.sub[i] || w[2] === 'Submitted'; const st = sub ? 'Submitted' : w[2]; return `<div class="card"><div class="rowc"><b>${w[0]}</b><span class="pill ${st === 'Overdue' ? 'bad' : st === 'In Progress' ? 'warn' : ''}">${st}</span></div><div class="rs" style="margin:4px 0 6px">${sub ? 'Your answers were received' : w[1]}</div>${sub ? '<button class="btn sm" disabled style="width:100%">Submitted</button>' : `<button class="btn sm" style="width:100%" onclick="start(${i})">${st === 'In Progress' ? 'Continue' : 'Start'}</button>`}</div>`; }).join('')}`;

V.quiz = () => {
  const x = QS[S.qi], n = QS.length;
  const answered = S.ans[S.qi] !== undefined && S.ans[S.qi] !== '';
  return `${topBar(S.prev ? 'Preview' : 'Quiz 3: Fractions')}${S.prev ? '<div class="note">Preview only. Answers are not saved.</div>' : ''}
    <div class="prog"><span>Question ${S.qi + 1} of ${n}</span><span>${answered ? 'Answered' : 'Not answered yet'}</span></div><div class="bar"><i style="width:${(S.qi + 1) / n * 100}%"></i></div>
    <div class="card"><span class="tag">${TN[x.t]}, ${x.p} pts</span><p class="qt">${x.q}</p>${x.o
      ? x.o.map((o, j) => `<button class="opt${S.ans[S.qi] === j ? ' on' : ''}" onclick="A.pick(${j})">${o}</button>`).join('')
      : x.t === 'ID'
        ? `<input value="${S.ans[S.qi] || ''}" placeholder="Type your answer" oninput="S.ans[${S.qi}] = this.value">`
        : `<textarea rows="6" placeholder="Write your answer" oninput="S.ans[${S.qi}] = this.value">${S.ans[S.qi] || ''}</textarea><div class="rs">${(S.ans[S.qi] || '').trim().split(/\s+/).filter(Boolean).length} words</div>`}</div>
    <div class="btns"><button class="btn ghost" ${S.qi ? '' : 'disabled'} onclick="S.qi--;render(0)">Previous</button><button class="btn" onclick="A.next()">${S.qi < n - 1 ? 'Next' : 'Review answers'}</button></div>
    ${S.prev ? '' : `<p class="rs c" style="margin-top:12px">Draft saved on this device. ${QS.filter((_, i) => S.ans[i] !== undefined && S.ans[i] !== '').length} of ${n} answered.</p>`}`};

V.review = () => {
  const miss = QS.filter((_, i) => S.ans[i] === undefined || S.ans[i] === '').length;
  return `${topBar('Review answers')}<h2 class="h1">Check before you submit</h2><p class="sub">${miss ? miss + ' question' + (miss > 1 ? 's' : '') + ' not answered yet. You can still submit.' : 'All questions are answered.'}</p>
    ${QS.map((x, i) => `<div class="row" style="cursor:pointer" onclick="S.qi=${i};go('quiz')"><div class="av">${i + 1}</div><div class="grow"><b>${TN[x.t]}</b><div class="rs">${x.p} pts</div></div><span class="pill ${S.ans[i] !== undefined && S.ans[i] !== '' ? '' : 'warn'}">${S.ans[i] !== undefined && S.ans[i] !== '' ? 'Answered' : 'Unanswered'}</span></div>`).join('')}
    ${S.prev ? '<button class="btn" onclick="root(\'learning\')">Exit preview</button>' : '<button class="btn" onclick="ask(\'Submit Quiz 3\', \'You cannot change your answers after you submit.\', \'submit\', \'Submit quiz\')">Submit quiz</button>'}`};

V.receipt = () => `
  <div class="center"><div class="tick">✓</div><h2 class="h1">Submitted</h2><p class="sub c">Quiz 3: Fractions</p>
  <div class="card" style="width:100%"><div class="kv"><span>Receipt</span><b>${S.rec}</b></div><div class="kv"><span>Submitted</span><b>Nov 16, 9:41 AM</b></div><div class="kv" style="border:0"><span>Questions answered</span><b>${QS.filter((_, i) => S.ans[i] !== undefined && S.ans[i] !== '').length} of ${QS.length}</b></div></div>
  <p class="rs c" style="max-width:280px">Your teacher will review open answers. Results appear here after they are released.</p>
  <button class="btn" style="width:100%" onclick="root('work')">Back to my work</button></div>`;

V.results = () => `
  <h1 class="h1">Results</h1><p class="sub">Released scores and teacher feedback</p>
  ${[['Quiz 2: Decimals', '8 / 10', 'Released', 'Good work on place value. Review rounding before the exam.'], ['Unit test 1: Whole numbers', '16 / 20', 'Released', 'Strong on equations. Show more steps in word problems.'], ['Reading check: Ecosystems', 'Waiting', 'Pending evaluation', 'Your teacher is still reviewing your answer.']].map(r => `<div class="card"><div class="rowc"><b>${r[0]}</b><span class="pill ${r[2] === 'Released' ? '' : 'warn'}">${r[2]}</span></div><div class="score">${r[1]}</div><p class="rs">${r[3]}</p></div>`).join('')}`;

V.sprofile = () => {
  const s = ST[S.me];
  return `<h1 class="h1">Profile</h1>
    <div class="hero"><div class="av big">${ini(s[0])}</div><b style="font-size:17px">${s[0]}</b><div class="rs">${s[1]}, ${s[2]} section</div></div>
    <h3>Connection status</h3>${S.lost ? `<div class="card warn"><b>Connection lost</b><p class="rs">Working offline. Answers stay on this device and sync when the controller returns.</p><button class="btn sm" style="margin-top:10px" onclick="S.lost=0;render(0)">Retry connection</button></div>` : `<div class="card"><div class="rowc left"><span class="dot"></span><div><b>Connected</b><div class="rs">Controller reachable, last sync 9:40 AM</div></div></div></div>`}
    <div class="card"><div class="kv"><span>Classroom</span><b>Room 204</b></div><div class="kv"><span>Section</span><b>${s[2]}</b></div><div class="kv"><span>Session</span><b>Quiz 3, live</b></div><div class="kv" style="border:0"><span>Account</span><b>Verified</b></div></div>
    <button class="btn ghost" onclick="S.lost=1;render(0)">Simulate connection drop</button>
    <button class="btn ghost" style="margin-top:10px" onclick="ask('Sign out', 'Answers you have not submitted stay saved on this device.', 'signout', 'Sign out')">Sign out</button>`;
};

V.taccount = () => `
  ${topBar('Account')}
  <div class="hero"><div class="av big">MR</div><b style="font-size:17px">Maria Reyes</b><div class="rs">Grade 8 teacher, Room 204</div></div>
  <h3>Account information</h3><div class="card"><div class="kv"><span>School email</span><b>m.reyes@school.edu</b></div><div class="kv"><span>Role</span><b>Teacher</b></div><div class="kv"><span>Sections</span><b>Narra, Molave</b></div><div class="kv" style="border:0"><span>Account</span><b>Verified</b></div></div>
  <h3>Classroom controller</h3><div class="card"><div class="rowc left"><span class="dot"></span><div><b>Connected</b><div class="rs">Room 204 controller, last sync 9:40 AM</div></div></div></div>
  <button class="btn ghost" onclick="go('device')">Device and controller</button><button class="btn ghost" onclick="toast('Profile editing. Demo only.')">Edit profile</button><button class="btn ghost" style="margin-top:10px" onclick="ask('Sign out', 'Attendance and records stay saved on the controller.', 'signout', 'Sign out')">Sign out</button>`;

// ============================================================================
// QR CODE GENERATOR (from prototype)
// ============================================================================
function qr() {
  let h = '';
  for (let i = 0; i < 441; i++) h += `<span class="${((Math.imul(i + 3, 2654435761) >>> 9) & 1) ? 'k' : ''}"></span>`;
  return `<div class="qr">${h}</div>`;
}

// ============================================================================
// MASCOT (base64 PNG from prototype)
// ============================================================================
const MASCOT = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAWgAAAFWCAYAAABElQcIAAEAAElEQVR42uz9d9SlZ3UejF/X3vdzzvu+M/NO06iMukBdAlSQEGBE74hmMB2DDZhAgiG2PxvHJjhfHGynOYlNjEvsOLZjDLYxXQKEwCqooYb6qI6m93nbOc+99/X9cZ/x+tb3+6U7iR3OtdBiltZoynPOs+99730VYIoppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYooppphiiimmmGKKKaaYYoop/suQRN2s7uab1Uni9IlMMcV/PaYvzBR/HUV45o3vfOfGvVt3bdx07FEX7ti1+wf6frRpfs38KmbOuZUhBCxnv6zaH44+DlrXbV87v+Y7u/Y9cevpZz/t4O/+2q/tJdlPn+YUU0wL9BR/DfjYxz522vXXfuclq9aufcH8/JpLNqzfeMzJp508WL9uI1bPr8aGtRvQdR1AQQLGStTlFRw+vIgDhw5i3+49eOiRBw7v231g5+Khw9cvrRz+9rOe9ZxvfeITv3BfrXX6gKeYFujpI5jiv6kov/NjM7tXHbziiSd2vPaU00542sknnnTWmWefhc2bN2PTUUdF6YpqTWYEolb0EDEOBXplFkZWDIZDMzdJwHh5ZPv278We3btx34MPxCMP3Pvwjm27vnvC8cd9epPqlz7+qU8tTZ/6FNMCPcUU/xlcddVVG//NJ3/r5WtXrf7ACcdvvvRZl1+Oiy+8CF1XtLC4qKXlBfSjPhOEam8BwAzIhGVmMqpCoIyIlYoEBUvNDgZWyoDuRavXrGYZDvjdW2/FN77xNe3ZueemPXv3/sYLX/iaq37yJ3/kcUnTD2KKaYGeYoojMHe8+13ve/Xuvfs+9MxnP/N5L3r+c3HCCScklNi9+xD6PgEFrQt1XSfKkZJVC9SVEQxGCamo7KNCFIZlJglDMWFEeB3XFKSsPZ0dhnMzhjLQwT17+N3v3qKrvnbVrV03+PV/8DM/8fsXX3zxdE49xbRATzHFBz/4kbP2Htj7j84+8/QrXvayVw5OfvLpytFIhw4ewsKhRRpNpRSYO/qs3H9wL3fs2J7bn3gCj2/dxn0H9mn54AJWVkYIJdasWoW1G+axaf1GHH3csdh83GaccMIpnF29GuN+BStLY43rGEYoElg1N8f5tXN2eP9BXP3Nb9b777vvWwuLB/7vP/7jP76GZE4/oSmmBXqK7zts37591Yd/4qfeMzu36v2vesXLz3jhC1+ClaUV7TqwF6pIEOxotjJa0LYntuPOu+7UnXfcjrvuusvufeCeWFlcImBsX69IgGzfNar9EwCNR208GhdedAnPOvNMnnbKSTrjvHPzqHVHcWW0xJAkFlLi7NxAmzZuwkNbHuTXv/61Aw/c/+BvP+m8E//lL3/8l7f+bXu2t91226qHHnpoZnl5mXv27OFS19UnLS+vvPHv//3l6TdvimmBnuI//WUg8cH3fuScPct7/tH55573uje/+e2Ym53J/fsPokalE3AvWB4v46EHH9KnP/3HuPZb38C+vXu1sDTZ5XUDMgQ3Au4gjCJASJQDJFIVjtS4r1RWAsCqNWt01IZj8YIXvEBXvOoVOOqoTZydncU4KmqtCollOIvZ4dC2P7oNn/3T/3jHyuLSP/j0Z//w8xF/85rpyy9/w+o7t1y/9hUvetGpa9evffbiwuGnLi/HMWZlw+zM7OzczADdYNZgoYMLi/1oafHgKLh/OLBtR8+v/eYN3735huuuvnoPgIPTb+a0QE/xfQ4zwzvf+e43lq77F6/5wddvvvSyy7B44FAuLCwpMzDjnclDt91xF/7o9/8Dvvmtb2r/vn00Nylh3nWhFNzg3XA2zUmJjASoFOkqxUE3qzFCHVWR... (truncated)";

// ============================================================================
// RENDER ENGINE
// ============================================================================
function count() {
  document.querySelectorAll('[data-count]').forEach(el => {
    const to = +el.dataset.count, t0 = performance.now();
    const tick = () => {
      const p = Math.min((performance.now() - t0) / 800, 1), e = 1 - Math.pow(1 - p, 3);
      el.textContent = Math.round(to * e);
      if (p < 1) requestAnimationFrame(tick);
    };
    el.textContent = '0'; tick();
  });
}

function render(animate = 1, focusId) {
  const view = $('view');
  const scrollY = view.scrollTop;
  view.innerHTML = '<div class="page ' + (animate ? (S.dir || 'fade') : 's') + '">' + V[S.cur]() + '</div>';
  view.scrollTop = animate ? 0 : scrollY;
  document.querySelectorAll('[data-m]').forEach(i => i.src = MASCOT);
  if (animate) count();

  // Navigation tabs
  const tabs = TAB[S.role] || [];
  const hasActive = tabs.some(t => t[2] === S.cur);
  $('navBar').innerHTML = hasActive
    ? '<div class="nav">' + tabs.map(t => `<button class="${t[2] === S.cur ? 'on' : ''}" onclick="root('${t[2]}')"><span class="nav-icon">${t[0]}</span>${t[1]}</button>`).join('') + '</div>'
    : '';

  if (focusId) {
    const el = $(focusId);
    if (el) { el.focus(); el.setSelectionRange(el.value.length, el.value.length); }
  }
}

// ============================================================================
// INITIALIZATION
// ============================================================================
function initClock() {
  const update = () => { $('statusTime').textContent = fmtTime(); };
  update(); setInterval(update, 1000);
}

function init() {
  initClock();
  render();
  setTimeout(() => { if (S.cur === 'splash') root('intro'); }, 2600);
  console.log('SNTCH Mobile Preview initialized — DESIGN.md Glassmorphism redesign');
}

document.addEventListener('DOMContentLoaded', init);

// ============================================================================
// VIEW ENGINE INTEGRATION
// ============================================================================
// Expose API for View Engine communication (preview only, no production changes)
window.SntchPreview = {
  getState: () => ({ ...S }),
  setState: (state) => { Object.assign(S, state); render(0); },
  navigate: (screen) => { root(screen); },
  showToast: toast,
  showSheet: (content, actions = []) => {
    const sheet = $('sheet');
    sheet.innerHTML = content;
    if (actions.length) {
      const btns = document.createElement('div');
      btns.className = 'btns';
      btns.style.marginTop = '18px';
      actions.forEach(a => {
        const btn = document.createElement('button');
        btn.className = `btn ${a.primary ? '' : 'ghost'} ${a.destructive ? 'destructive' : ''}`;
        btn.textContent = a.label;
        btn.onclick = () => { a.onClick?.(); closeOverlay(); };
        btns.appendChild(btn);
      });
      sheet.appendChild(btns);
    }
    $('overlay').classList.add('show');
  },
  closeSheet: closeOverlay,
  getRole: () => S.role,
  setRole: (role) => { S.role = role; render(0); }
};

// Notify View Engine if present
if (window.parent && window.parent !== window) {
  window.parent.postMessage({ type: 'sntch:ready', role: S.role }, '*');
}

export { S, A, V, render, go, root, back, toast, ask, closeOverlay };