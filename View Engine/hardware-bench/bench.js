const $ = (id) => document.getElementById(id);
const buttons = [...document.querySelectorAll('button[data-action]')];
const classroomId = 'mock-classroom';
const students = new Map();
const storageKey = 'sntch.hardware-bench.mock-teacher';
const bytesToHex = (bytes) => Array.from(bytes, (n) => n.toString(16).padStart(2, '0')).join('');
const newKey = () => bytesToHex(crypto.getRandomValues(new Uint8Array(32)));
const teacherKey = localStorage.getItem(storageKey) || newKey();
localStorage.setItem(storageKey, teacherKey);

let teacherToken = '';
let bench = {};
let state = {};
let busy = false;
let interrupt = false;
let previousEvent = '';
let frame = '';
let firmwareEvents = new Set();

for (let n = 1; n <= 15; n++) {
  const option = new Option('Student ' + n, n);
  $('participant').add(option);
}

function log(id, text) {
  const list = $(id);
  const item = document.createElement('li');
  item.textContent = new Date().toLocaleTimeString() + ' ' + text;
  list.prepend(item);
  if (list.children.length > 36) list.lastChild.remove();
  list.start = list.children.length;
}

async function request(path, method = 'GET', body, token = '', quiet = false) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = 'Bearer ' + token;
  const reply = await fetch(path, {method, headers, body: body === undefined ? undefined : JSON.stringify(body)});
  const result = await reply.json();
  if (!quiet) log('requests-log', method + ' ' + path + ' → ' + reply.status);
  if (!reply.ok) {
    const error = new Error(result.error?.message || 'Request failed.');
    error.code = result.error?.code;
    throw error;
  }
  return result;
}

const api = (path, method, body, token = teacherToken, quiet = false) =>
  request('/api/v2/' + path, method, body, token, quiet);
const selected = () => Number($('participant').value);
const student = () => {
  const record = students.get(selected());
  if (!record) throw new Error('Enroll this mock student first.');
  return record;
};

function progress(percent) {
  $('transfer').value = percent;
  $('transfer').textContent = percent + '%';
}

function checksum(bytes) {
  let crc = -1;
  for (const byte of bytes) {
    crc ^= byte;
    for (let bit = 0; bit < 8; bit++) crc = (crc >>> 1) ^ (-(crc & 1) & 0xedb88320);
  }
  return ((crc ^ -1) >>> 0).toString(16).padStart(8, '0');
}

function decode(hex) {
  if (!/^(?:[0-9a-f]{2})+$/.test(hex)) throw new Error('Chunk is not valid hexadecimal.');
  const result = new Uint8Array(hex.length / 2);
  for (let n = 0; n < result.length; n++) result[n] = Number.parseInt(hex.slice(n * 2, n * 2 + 2), 16);
  return result;
}

async function upload(base, value, token, forStudents = false) {
  const bytes = new TextEncoder().encode(JSON.stringify(value));
  const crc32 = checksum(bytes);
  const scope = forStudents ? {audience: 'student'} : {runId: value.runId};
  const manifest = await api(base + '/manifest', 'PUT',
    {bytes: bytes.length, version: 1, crc32, ...scope}, token);
  for (let index = manifest.nextChunk; index < manifest.chunks; index++) {
    const start = index * manifest.chunkBytes;
    await api(base + '/chunk/' + index, 'PUT',
      {data: bytesToHex(bytes.subarray(start, start + manifest.chunkBytes))}, token);
    progress(Math.floor(100 * (index + 1) / (manifest.chunks + 1)));
    if (interrupt) {
      interrupt = false;
      throw new Error('Mock transfer interrupted. Repeat the request to resume.');
    }
  }
  for (let attempt = 0; attempt <= manifest.chunks; attempt++) {
    const committed = await api(base + '/commit', 'POST', {}, token);
    if (['persisted', 'delivered', 'acknowledged'].includes(committed.state)) {
      progress(100);
      return committed;
    }
  }
  throw new Error('The package did not finish verification.');
}

async function download(base, token) {
  const manifest = await api(base + '/manifest', 'GET', undefined, token);
  const bytes = new Uint8Array(manifest.bytes);
  for (let index = 0; index < manifest.chunks; index++) {
    const chunk = await api(base + '/chunk/' + index, 'GET', undefined, token);
    const data = decode(chunk.data);
    if (checksum(data) !== chunk.crc32) throw new Error('Chunk integrity check failed.');
    bytes.set(data, index * manifest.chunkBytes);
    progress(Math.floor(100 * (index + 1) / (manifest.chunks + 1)));
    if (interrupt) {
      interrupt = false;
      throw new Error('Mock download interrupted before acknowledgment.');
    }
  }
  if (checksum(bytes) !== manifest.crc32) throw new Error('Package integrity check failed.');
  progress(100);
  return manifest.crc32;
}

async function queue(record, purpose) {
  return api('admission/queue', 'POST', {purpose}, record.token);
}

async function enroll(n, changed = false) {
  let record = students.get(n);
  if (!record || changed) {
    const profileId = 'mock-student-' + n;
    const installationId = profileId + (changed ? '-replacement' : '-phone');
    const grant = await api('classroom/grant', 'POST', {profileId, installationId, studentNumber: 'S' + n});
    record = {profileId, installationId, token: grant.grant};
    students.set(n, record);
  }
  const {profileId, installationId} = record;
  const result = await api('admission/join', 'POST', {classroomId, profileId, installationId}, record.token);
  log('events-log', 'Student ' + n + ' ' + result.admission + (result.reason ? ' (' + result.reason + ')' : ''));
  if (result.admission === 'authorized') await queue(record, 'download');
}

async function timeAnchor() {
  const {teacherTimeMs} = await request('/sim/state', 'GET', undefined, '', true);
  return {teacherTimeMs, timeVerified: true};
}

const controls = ['power', 'powerLoss', 'insertStorage', 'storageFailure', 'advance',
  'cleanDisplayPreview', 'automaticDisplay'];
const actions = {
  async pair() {
    const {invitation} = await request('/sim/state', 'GET', undefined, '', true);
    const result = await api('pair', 'POST', {
      profileId: 'mock-teacher', installationId: 'mock-teacher-phone',
      installationKey: teacherKey, invitation, pin: '48372659',
    }, '');
    teacherToken = result.teacherToken;
  },
  async open() {
    await api('classroom', 'POST', {classroomId, name: 'Mock classroom'});
    await api('classroom/open', 'POST', {classroomId});
    await api('classroom/policy', 'POST', {enrollmentOpen: true});
    await actions.heartbeat();
  },
  async policy() {
    const admission = await api('classroom');
    await api('classroom/policy', 'POST', {autoApprove: !admission.autoApprove});
  },
  async review() {
    const {reviews} = await api('classroom');
    for (const {profileId, installationId} of reviews) {
      await api('classroom/review', 'POST', {profileId, installationId, approve: true});
    }
  },
  async heartbeat() { await api('heartbeat', 'POST', await timeAnchor()); },
  async activity() {
    const {run} = await api('state');
    let activityId = run.activityId;
    if (!activityId || run.complete) {
      const {teacherTimeMs} = await timeAnchor();
      const runId = 'run-' + teacherTimeMs;
      activityId = 'sample-' + teacherTimeMs;
      await api('run', 'PUT', {runId, activityId, rulesVersion: 1,
        startAtMs: teacherTimeMs + 120000, deadlineAtMs: teacherTimeMs + 300000});
    }
    progress(0);
    await upload('packages/activity/' + activityId, {
      title: 'Fictional sample activity',
      items: [{type: 'essay', prompt: 'Describe the SNTCH mascot.'}],
      sampleMediaBytes: 'A'.repeat(2600),
    }, teacherToken, true);
  },
  async complete() { await api('run/complete', 'POST', {}); },
  async receipts() {
    const {submissions} = await api('packages/submission');
    for (const item of submissions) {
      if (item.state === 'acknowledged') continue;
      const base = 'packages/submission/' + item.id;
      const crc32 = await download(base, teacherToken);
      await api(base + '/delivery', 'POST', {crc32});
      await api(base + '/ack', 'POST', {crc32});
    }
  },
  async logout() { await api('logout', 'POST', {}); teacherToken = ''; },
  async recover() { await api('recover', 'POST', await timeAnchor()); },
  async restart() { await api('restart', 'POST', {}); teacherToken = ''; },
  async shutdown() { await api('shutdown', 'POST', {}); teacherToken = ''; },
  async enroll() { await enroll(selected()); },
  async enrollAll() { for (let n = 1; n <= 15; n++) await enroll(n); },
  async duplicate() { await enroll(selected()); },
  async changed() { await enroll(selected(), true); },
  async cancel() { await api('admission/cancel', 'POST', {}, student().token); },
  async failTransfer() { interrupt = true; },
  async download() {
    const record = student();
    progress(0);
    const lease = await queue(record, 'download');
    if (lease.queueState === 'waiting') throw new Error('Waiting for slot ' + lease.position + '.');
    const schedule = await api('run', 'GET', undefined, record.token);
    const base = 'packages/activity/' + schedule.activityId;
    const crc32 = await download(base, record.token);
    await api(base + '/ack', 'POST', {crc32}, record.token);
    const {runId, rulesVersion, startAtMs, deadlineAtMs} = schedule;
    await api('run/ready', 'POST',
      {runId, rulesVersion, startAtMs, deadlineAtMs, rulesAccepted: true, compatible: true}, record.token);
  },
  async upload() {
    const record = student();
    const schedule = await api('run', 'GET', undefined, record.token);
    const base = 'packages/submission/answer-' + selected();
    try {
      const receipt = await api(base + '/receipt', 'GET', undefined, record.token);
      if (['persisted', 'delivered', 'acknowledged'].includes(receipt.state)) {
        progress(100);
        log('events-log', 'Existing submission receipt: ' + receipt.state);
        return;
      }
    } catch (error) {
      if (error.code !== 'PACKAGE_NOT_FOUND') throw error;
    }
    const lease = await queue(record, 'upload');
    if (lease.queueState === 'waiting') throw new Error('Waiting for upload slot ' + lease.position + '.');
    progress(0);
    await upload(base, {runId: schedule.runId, answers: ['Detective mascot, charcoal hat.']}, record.token);
  },
};

async function showQueue() {
  const queue = [];
  if (bench.online && bench.recovery !== 'pending' && state.admission?.classroomId) {
    for (const [number, record] of students) {
      try {
        const entry = await api('admission', 'GET', undefined, record.token, true);
        if (entry.queueState === 'waiting') queue.push({number, ...entry});
      } catch (error) {
        if (error.code !== 'AUTH_REQUIRED' && error.code !== 'ADMISSION_REQUIRED' &&
            error.code !== 'AUTHORIZATION_REVOKED') throw error;
      }
    }
  }
  queue.sort((a, b) => a.position - b.position);
  $('waiting').replaceChildren(...queue.map((entry) => {
    const row = document.createElement('li');
    row.textContent = 'Student ' + entry.number + ' — ' + entry.purpose;
    return row;
  }));
}

function showState() {
  const admission = state.admission || {};
  const data = {
    Power: bench.powered ? 'On' : 'Off',
    Services: bench.online ? 'Online' : bench.servicesStopped ? 'Stopped' : 'Unavailable',
    Storage: bench.storageInserted ? 'Inserted' : 'Missing',
    Teacher: bench.teacherConnected ? 'Authorized' : 'Disconnected',
    Classroom: admission.classroomCode || 'None open',
    Participants: admission.participants ?? '—',
    'Active transfer slots': admission.active ?? '—',
    Waiting: admission.waiting ?? '—',
    'Auto-Approve': admission.autoApprove === undefined ? '—' : admission.autoApprove ? 'On' : 'Off',
    'Pending approval': admission.pending ?? '—',
    Ready: state.run?.ready?.length ?? '—',
    'Firmware transfer': state.transferProgress >= 0 ? state.transferProgress + '%' : '—',
    Activity: bench.phase || '—',
    Recovery: bench.recovery || '—',
    Display: bench.cleanDisplayPreview ? 'Cleaned TFT preview (software simulation)' : 'Simulated controller display',
  };
  const elements = [];
  for (const [label, value] of Object.entries(data)) {
    const term = document.createElement('dt');
    const description = document.createElement('dd');
    term.textContent = label;
    description.textContent = value;
    elements.push(term, description);
  }
  $('state').replaceChildren(...elements);
}

async function refresh() {
  const startingToken = teacherToken;
  const response = await request('/sim/state', 'GET', undefined, '', true);
  if (startingToken !== teacherToken) return;
  bench = response;
  if (!bench.teacherConnected) teacherToken = '';
  state = bench.online && teacherToken ? await api('state', 'GET', undefined, teacherToken, true) : {};
  if (bench.online && teacherToken) {
    const {events} = await api('events', 'GET', undefined, teacherToken, true);
    const current = new Set();
    for (const entry of events) {
      const label = entry.event + ' at ' + entry.uptimeMs + ' ms → ' + entry.status;
      current.add(label);
      if (!firmwareEvents.has(label)) log('events-log', 'Firmware: ' + label);
    }
    firmwareEvents = current;
  } else firmwareEvents.clear();
  const event = [bench.online ? 'Online' : bench.powered ? 'Powered without service' : 'Power off',
    bench.phase, bench.recovery].filter(Boolean).join(' · ');
  if (event !== previousEvent) log('events-log', event);
  previousEvent = event;
  showState();
}

for (const button of buttons) {
  button.addEventListener('click', async () => {
    const action = button.dataset.action;
    if (busy) return;
    busy = true;
    buttons.forEach((item) => { item.disabled = true; });
    try {
      if (controls.includes(action)) {
        await request('/sim/control', 'POST', {action, seconds: Number(button.dataset.seconds || 0)});
      } else await actions[action]();
      await refresh();
      await showQueue();
      $('message').textContent = action === 'failTransfer'
        ? 'The next transfer stops after its first chunk. Repeat it to retry.'
        : button.textContent + ' completed.';
    } catch (error) {
      $('message').textContent = error.message;
      log('events-log', error.code || error.message);
    } finally {
      busy = false;
      buttons.forEach((item) => { item.disabled = false; });
    }
  });
}

let animationSamples = 0;
let animationBusy = false;

async function inspectAnimation() {
  const details = await request('/sim/animation', 'GET', undefined, '', true);
  const faces = details.expressions;
  if (!$('animation-source').options.length) {
    for (const face of faces) {
      $('animation-source').add(new Option(face.name, face.id));
      $('animation-target').add(new Option(face.name, face.id));
      const item = document.createElement('li');
      item.textContent = face.name + ' — ' + face.trigger;
      $('animation-triggers').append(item);
    }
    $('animation-source').value = '1';
    $('animation-target').value = '3';
  }
  const label = (id) => faces[id]?.name || '—';
  const progress = $('animation-progress');
  progress.max = details.transitionMs;
  progress.value = details.transitionElapsedMs;
  const timing = (value, unit) => value == null ? '—' : Number(value).toFixed(1) + ' ' + unit;
  const fields = {
    Mode: details.manual ? 'Expression inspection' : 'Automatic hardware states',
    'Hardware state': details.hardwareState,
    Source: details.faceVisible ? label(details.source) : 'Face hidden',
    'Current expression': details.faceVisible ? label(details.current) : 'Face hidden',
    Target: label(details.target),
    'Face blend': details.faceVisible ? `${details.transitionElapsedMs} / ${details.transitionMs} ms` : '—',
    'Screen slide': `${details.slideElapsedMs} / ${details.slideMs} ms`,
    'Completed host frames': details.frames,
    'Host FPS': timing(details.observedHostFps, 'fps'),
    'Mean host render': timing(details.averageHostRenderUs, 'µs'),
    'Max host render': timing(details.maxHostRenderUs, 'µs'),
  };
  $('animation-state').replaceChildren(...Object.entries(fields).flatMap(([name, value]) => {
    const term = document.createElement('dt');
    const description = document.createElement('dd');
    term.textContent = name;
    description.textContent = value;
    return [term, description];
  }));
}

async function animationControl(action) {
  if (animationBusy) return;
  animationBusy = true;
  $('animation-play').disabled = $('animation-auto').disabled = true;
  try {
    await request('/sim/animation', 'POST', action, '', true);
    await inspectAnimation();
    $('animation-message').textContent = action.automatic ? 'Automatic rendering restored.' : 'Transition started.';
  } catch (error) {
    $('animation-message').textContent = error.message;
  } finally {
    animationBusy = false;
    $('animation-play').disabled = $('animation-auto').disabled = false;
  }
}

$('animation-form').addEventListener('submit', (event) => {
  event.preventDefault();
  animationControl({source: Number($('animation-source').value), target: Number($('animation-target').value)});
});
$('animation-auto').addEventListener('click', () => animationControl({automatic: true}));
$('animation-inspector').addEventListener('toggle', () => {
  if ($('animation-inspector').open) {
    inspectAnimation().catch((error) => { $('animation-message').textContent = error.message; });
  }
});

async function nextFrame() {
  try {
    if (document.visibilityState === 'visible') {
      const reply = await fetch('/sim/frame.bmp');
      if (reply.ok) {
        const old = frame;
        frame = URL.createObjectURL(await reply.blob());
        $('tft').src = frame;
        if (old) URL.revokeObjectURL(old);
        if ($('animation-inspector').open && ++animationSamples % 2 === 0)
          await inspectAnimation();
      }
    }
  } catch {
    // Reconnection is handled by the next state and frame refresh.
  }
  setTimeout(nextFrame, $('animation-inspector').open ? 55 : 100);
}
async function nextState() {
  try {
    if (!busy) await refresh();
  } catch (error) {
    $('message').textContent = error.message;
  }
  setTimeout(nextState, 900);
}
nextFrame();
nextState();
