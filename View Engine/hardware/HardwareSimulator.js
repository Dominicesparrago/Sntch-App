/**
 * HardwareSimulator — ESP32/UNO TFT hardware simulation
 * Based on the existing panel-preview.html and panel-preview-driver.js
 * Implemented as a factory function to avoid class parsing issues
 */

export function createHardwareSimulator(state, eventBus, simulationEngine) {
  // Private state
  const hwState = {
    screen: 'face',
    state: 'boot',
    menuSel: 0,
    detailIdx: 0,
    qrKind: 'controller',
    qrT0: 0,
    parentOf: {},
    xt: null,
    snapCanvas: null,
    demo: true,
    di: 0,
    idle: true,
    holdT: 0,
    blinkNext: 3.5,
    blinkStart: -1,
    gazeT: 0,
    gazeCur: 0,
    gazeNext: 2.5,
    snap: null,
    shownFace: null,
    slantFrom: -1,
    slantShown: -1,
    barA: {},
    lastP: 1,
    lastShown: '',
    zoomV: 2,
    gridOn: false,
    raw: 0,
    stable: 0,
    suppress: 0,
    combo: 0,
    latched: false,
    began: 0,
    offer: 0,
    activity: 0,
    wifi: true,
    link: true,
    action: 'Booting simulated panel',
    pending: '',
    qrFault: '',
    requestId: 0,
    debounce: [0, 0, 0, 0],
    down: [0, 0, 0, 0],
    TR: 0.34
  };

  // Refs
  let windowRef = null;
  let canvas = null;
  let ctx = null;
  let faceCanvas = null;
  let faceCtx = null;
  let artCanvas = null;
  let artCtx = null;
  let spriteCanvas = null;
  let spriteCtx = null;
  let screenCanvases = {};
  let animationId = null;
  let lastTime = 0;
  let T = 0;
  let running = false;

  // Constants
  const expressions = {
    boot: { n: 'Booting', cheek: 'back', label: 'BOOTING...', lc: '#F1F5F9', ev: 'Controller startup: ESP32, LittleFS, Wi-Fi, TFT and storage initialising.' },
    standby: { n: 'Standby', cheek: 'back', ev: 'Waiting for a connection.' },
    search: { n: 'Pairing / searching', cheek: 'back', fx: 'wifi', ev: 'Teacher pairing started, searching for the phone.' },
    ready: { n: 'Ready', cheek: 'back', ev: 'Teacher connection verified.' },
    active: { n: 'Activity active', cheek: 'back', label: 'ACTIVE', lc: '#5FD38D', ev: 'Activity published and active.' },
    focused: { n: 'Focused / working', cheek: 'back', label: 'WORKING...', lc: '#F1F5F9', ev: 'Students are working on the activity.' },
    attention: { n: 'Needs attention', cheek: 'slash', fx: 'alert', ev: 'Validated student help request.' },
    teacher: { n: 'Teacher responding', cheek: 'back', ev: 'Teacher acknowledged the help request.' },
    submitted: { n: 'Submission received', cheek: 'slash', label: 'SAVED', icon: 'check', lc: '#5FD38D', ev: 'Submission saved by the controller.' },
    completed: { n: 'Completed', cheek: 'slash', fx: 'party', label: 'COMPLETED!', lc: '#7CC4F7', ev: 'Activity or session completed.' },
    lost: { n: 'Connection lost', cheek: 'slash', label: 'DISCONNECT', icon: 'cross', lc: '#EF5B5B', ev: 'Controller or connection failure detected.' },
    recovery: { n: 'Recovery', cheek: 'slash', fx: 'spin', label: 'RECOVERING...', lc: '#F1F5F9', ev: 'Restoring the saved classroom state.' }
  };
  const seq = Object.keys(expressions);
  const shortNames = ['Booting','Standby','Pairing','Ready','Active','Working','Attention','Teacher','Saved','Completed','Lost','Recovery'];
  const FEATS = ['mouth','eyeL','eyeR','browL','browR','drop','plusL','plusR','tag','wifi','spin','party'];
  const BLINKS = new Set(['standby','search','ready','active','attention','teacher','lost','recovery']);
  const RSD = 3, RDEEP = 12, RDET = 3, RAMP0 = 0.05, RAMPK = 0.15, LEAD = 0.2;
  const CID = {}, CCOL = [''];
  const OX = 13, OY = 4, AW = 80, AH = 64, SW = 54, SH = 52;
  const BGC = '#ADB4BD';
  const FDELAY = { eyeL:0, eyeR:0, browL:0, browR:0, mouth:0.1, tag:0.1, wifi:0.1, drop:0.15, plusL:0.15, plusR:0.15, spin:0.15, party:0.15 };
  const XT = 0.30;
  const UI = { bg:'#0B1620', hdr:'#14532D', ink:'#E6FFF3', body:'#CDEBDD', mute:'#7FB59A', ok:'#3FA796', warn:'#F2C94C', info:'#6CB6F2', acc:'#34D399', sel:'#1B6B47', card:'#F4F7F5', dark:'#0B1620' };
  const MENU = [
    ['DEVICE STATUS','ok',['CONTROLLER ESP32 OK','WI-FI SNTCH-RM204','CLIENTS 12 OF 15','FIRMWARE 1.0.3','UPTIME 3D 4H']],
    ['CONTROLLER QR','info',null],['ACTIVITY QR','info',null],
    ['SESSION','ok',['STATUS LIVE','JOINED 12 OF 15','RECONNECT WINDOW 5 MIN']],
    ['HELP REQUESTS','warn',['2 STUDENTS NEED HELP','COUNTS ONLY, NO NAMES']],
    ['STORAGE','ok',['LITTLEFS 42% USED','MICROSD 1.2 GB FREE']],
    ['PERIPHERAL','ok',['ARDUINO UNO LINKED','BUTTONS OK']],
    ['RESTART','info',['RESTART CONTROLLER?','','SEL CONFIRM','MENU CANCEL']],
    ['SHUTDOWN','info',['SAVE STATE, EJECT SD?','','SEL CONFIRM','MENU CANCEL']]
  ];
  const QRS = {
    controller: { title:'CONTROLLER QR', payload:'SNTCH|PAIR|RM204|K7P2X9', tone:'info', who:'TEACHERS', a:'SCAN TO', b:'PAIR', code:'K7P2X9', room:'RM204', ev:'Controller connection QR for teachers, shown while pairing. Demo text, not a live token.' },
    activity: { title:'ACTIVITY QR', payload:'SNTCH|ACT|QUIZ3|N8T4', tone:'ok', who:'STUDENTS', a:'SCAN TO', b:'JOIN', code:'N8T4', room:'QUIZ 3', ev:'Activity QR for students, shown after the ESP32 confirms the save. Demo text, not a live token.' }
  };
  const QRC = {};
  const DEMO = ['boot','standby','search','qr:controller','ready','qr:activity','active','focused','attention','teacher','submitted','menu','completed','lost','recovery'];
  const keys = { up:1, down:2, menu:4, sel:8 };
  const debounceMs = 25, longMs = 700, restartMs = 2500, powerMs = 3000;

  // Sprite data
  const SPR = [
    "....................oooo..............................",
    "..................ooMMMMoo.......ooo..................",
    ".................ooMMMMMMMo....oommmoo................",
    ".................oMMMooMMMMoooMMMmmmmmo...............",
    "................oMMMMMoooooooMMMmmmmmho...............",
    "...............oMMMMMMMMhMMMMMMmmmmmmmho..............",
    "...............oMMMMMMMMMMMMMMmmmmmmmmho..............",
    "...............oMMMMMMMMMMMMmmmmmmmmmmhho.............",
    "..............oMMMMMMMMMMMMmmmmmmmmmmmhho.............",
    "..............oMMMMMMMMMMMmmmmmmmmmmmmhho.............",
    "..............MMMMMMMMMMMMMmmmmmmmmmmmhhho............",
    ".............oMMMMMMMMMMMMmmmmmmmmmmmmhhho............",
    ".............oMMMMMMMMMMmmmmmmmmmmmmmmhhho............",
    "...........oooMMMMMMMMMmmmmmmmmmmmmmmmhhhoooo.........",
    "........ooMMMoMMMMMMMMMMmmmmmmmmmmmmmmhhhoohhoo.......",
    "......ooMMMMonnMMMMMMMmmmmmmmmmmmmmmmhhhhhohhhhoo.....",
    ".....oMMMMMMonnnnnooooooooooooooooooooooohohhhhhho....",
    "....oMMMMMMMonnnnnnnnnnnnnnnnnnLLLLLLLnMMhhhhhhhhho...",
    "...oMMMMMMMMMnnnnsssssssssssoMsLoooooLMMMhhhhhhhhhho..",
    "...oMMMMMMMMMonnnsssssssssssoMsLooLooLMMMhohhhhhhhho..",
    "...oMMMMMMMMMMnnnsssssssssssoMsLoooooLMMMohhhhhhhhh...",
    "....oMMMMMMMMMnnnmmmmmmmmmmmmmmLLLLLLLmMMhhhhhhhhho...",
    ".....oMMMMMMMMMMMMMMMMoooooooooooooooohhhhhhhhhhho....",
    "......ooMMMMMMMMMMMMMMmmmmmmmmmmmmmmhhhhhhhhhhhoo.....",
    "......ooooMMMMMMMMMMMmmmmmmmmmmmmmmhhhhhhhhhhooo......",
    "......ollloooMMMMMMMMmmmmmmmmmmmmhhhhhhhhhooonnno.....",
    "......olllllooooMMMMmmmmmmmmmmmhhhhhhhhoooonnnnno.....",
    "......olllllllllooooooommmmmmhhhooooooonnnnnnnnno.....",
    "......olllllllllllllllooooooooooonnnnnnnnnnnnnnno.....",
    "......olllllllllllllllllnnnnnnnnnnnnnnnnnnnnnnnno.....",
    "....ooooooollllllllllllllnnnnnnnnnnnnnnnnnnnoooooo....",
    "..oollllllloolllllllllllnnnnnnnnnnnnnnnnnnoonnnnnnoo..",
    ".olllllllllllolllllllllnnnnnnnnnnnnnnnnnnonnnnnnnnnno.",
    "olllllllllllloolllllllnnnnnnnnnnnnnnnnnnonnnnnnnnnnnno",
    "olllllllllllllollllllllnnnnnnnnnnnnnnnnnnnnnnnnnnnnnno"
  ];
  const SPC = { o:'#080B12', h:'#2A2F38', m:'#454C57', M:'#555C67', s:'#6F727A', n:'#898C92', l:'#979AA0', L:'#BBBEC3' };
  const FC = { k:'#05091A', w:'#FFFFFF', a:'#4B515C', c:'#A9BDD6', y:'#F2B02C', r:'#E5484D', g:'#5FD38D', b:'#6CB6F2', p:'#F27BAA', o:'#F59E42' };
  const PILL = ['.kkk.','kwwwk','kwwwk','kwwwk','kwwwk','kkkkk','kaaak','kaaak','kaaak','.kkk.'];
  const SMALL = ['.kk.','kwwk','kwwk','kkkk','kaak','kaak','.kk.'];
  const LINE6 = ['.kkkk.','kkkkkk'];
  const HAPPY = ['..kkkk..','.kk..kk.','kk....kk'];
  const STAR = ['.kkkkkk.','kkkwwkkk','kkkwwkkk','kwwwwwwk','kwwwwwwk','kkkwwkkk','kkkwwkkk','.kkkkkk.'];
  const ATTN = ['kkkkkkk','.kwwwk.','.kwwwk.','.kkkkk.','.kaaak.','.kaaak.','..kkk..'];
  const LOSTL = ['....kkk','kkkkkkk','.kwwwk.','.kwwwk.','.kkkkk.','.kaaak.','..kkk..'];
  const LOSTR = ['kkk....','kkkkkkk','.kwwwk.','.kwwwk.','.kkkkk.','.kaaak.','..kkk..'];
  const BROWL = ['kkk....','.kkkk..','...kkkk'], BROWR = ['....kkk','..kkkk.','kkkk...'];
  const SQUINT = ['kkkkk','kwwwk','.kkk.'];
  const SLASH = ['..k..k..k','.k..k..k.','k..k..k..'], BACK = ['k..k..k..','.k..k..k.','..k..k..k'];
  const M_SMILE7 = ['k.....k','.kkkkk.'], M_SMILE5 = ['k...k','.kkk.'], M_FROWN5 = ['.kkk.','k...k'], M_FROWN3 = ['.k.','k.k'];
  const M_OPEN = ['kkkkk','kkkkk','kkkkk','.kkk.'], M_BIG = ['kkkkkkk','kkkkkkk','.kkkkk.','..kkk..'];
  const PLUSK = ['.k.','kkk','.k.'];
  const DROP = ['.kk.','kcck','kcwk','kcck','.kk.'];
  const TAG = ['kkkkkk','kkyykk','kkyykk','kkyykk','kkkkkk','kkyykk','kkkkkk'];
  const PARTY = [[6,4,'y'],[12,-1,'g'],[2,12,'p'],[46,0,'b'],[51,6,'p'],[53,14,'y'],[40,-2,'o'],[8,16,'b']];
  const FONT = {
    A:['.###.','#...#','#...#','#####','#...#','#...#','#...#'], B:['####.','#...#','#...#','####.','#...#','#...#','####.'],
    C:['.###.','#...#','#....','#....','#....','#...#','.###.'], D:['####.','#...#','#...#','#...#','#...#','#...#','####.'],
    E:['#####','#....','#....','####.','#....','#....','#####'], G:['.###.','#...#','#....','#.###','#...#','#...#','.###.'],
    I:['#####','..#..','..#..','..#..','..#..','..#..','#####'], K:['#...#','#..#.','#.#..','##...','#.#..','#..#.','#...#'],
    L:['#....','#....','#....','#....','#....','#....','#####'], M:['#...#','##.##','#.#.#','#.#.#','#...#','#...#','#...#'],
    N:['#...#','##..#','#.#.#','#..##','#...#','#...#','#...#'], O:['.###.','#...#','#...#','#...#','#...#','#...#','.###.'],
    P:['####.','#...#','#...#','####.','#....','#....','#....'], R:['####.','#...#','#...#','####.','#.#..','#..#.','#...#'],
    S:['.####','#....','#....','.###.','....#','....#','####.'], T:['#####','..#..','..#..','..#..','..#..','..#..','..#..'],
    V:['#...#','#...#','#...#','#...#','#...#','.#.#.','..#..'], W:['#...#','#...#','#...#','#.#.#','#.#.#','##.##','#...#'],
    '!':['#','#','#','#','#','.','#'], '.':['.','.','.','.','.','.','#'],
    F:['#####','#....','#....','####.','#....','#....','#....'], H:['#...#','#...#','#...#','#####','#...#','#...#','#...#'],
    J:['..###','...#.','...#.','...#.','...#.','#..#.','.##..'], Q:['.###.','#...#','#...#','#...#','#.#.#','#..#.','.##.#'],
    U:['#...#','#...#','#...#','#...#','#...#','#...#','.###.'], X:['#...#','#...#','.#.#.','..#..','.#.#.','#...#','#...#'],
    Y:['#...#','#...#','.#.#.','..#..','..#..','..#..','..#..'], Z:['#####','....#','...#.','..#..','.#...','#....','#####'],
    '0':['.###.','#...#','#..##','#.#.#','##..#','#...#','.###.'], '1':['..#..','.##..','..#..','..#..','..#..','..#..','.###.'],
    '2':['.###.','#...#','....#','...#.','..#..','.#...','#####'], '3':['#####','...#.','..#..','...#.','....#','#...#','.###.'],
    '4':['...#.','..##.','.#.#.','#..#.','#####','...#.','...#.'], '5':['#####','#....','####.','....#','....#','#...#','.###.'],
    '6':['..##.','.#...','#....','####.','#...#','#...#','.###.'], '7':['#####','....#','...#.','..#..','.#...','.#...','.#...'],
    '8':['.###.','#...#','#...#','.###.','#...#','#...#','.###.'], '9':['.###.','#...#','#...#','.####','....#','...#.','.##..'],
    ':':['.','#','.','.','.','#','.'], '-':['....','....','....','####','....','....','....'],
    '/':['....#','....#','...#.','..#..','.#...','#....','#....'], '%':['##..#','##.#.','...#.','..#..','.#...','.#.##','#..##'],
    ' ':['...','...','...','...','...','...','...'], ',':['..','..','..','..','.#','.#','#.'], '?':['.###.','#...#','....#','...#.','..#..','.....','..#..']
  };
  const ICON = { check:['......#','.....##','#...##.','##.##..','.###...','..#....'], cross:['#...#','.#.#.','..#..','.#.#.','#...#'] };

  // Helper functions
  function cid(col) { let i = CID[col]; if (!i) { i = CCOL.length; CID[col] = i; CCOL.push(col); } return i; }
  function newFace() { const f = {}; for (const n of FEATS) f[n] = { x: [], y: [], c: [] }; return f; }
  function ease(p) { return 0.5 * p + 0.5 * (0.5 - 0.5 * Math.cos(Math.PI * p)); }
  function local(p, d) { return Math.max(0, Math.min(1, (p - d) / 0.85)); }
  function PX(X, Y, col, OUT, FEAT) { const f = OUT[FEAT]; f.x.push(X + OX); f.y.push(Y + OY); f.c.push(cid(col)); }
  function B(bm, l, t, col, OUT, FEAT) { for (let j = 0; j < bm.length; j++) { const r = bm[j]; for (let i = 0; i < r.length; i++) { const ch = r[i]; if (ch === '.') continue; PX(l + i, t + j, col || FC[ch], OUT, FEAT); } } }
  function pairE(bmL, bmR, top, dx, a0, fL, fR, OUT) {
    const wL = bmL[0].length, wR = bmR[0].length, a = a0 !== undefined ? a0 : Math.floor(22 - (wL - 1) / 2);
    FEAT = fL || 'eyeL'; B(bmL, a + dx, top, undefined, OUT, FEAT);
    FEAT = fR || 'eyeR'; B(bmR, 55 - a - wR + dx, top, undefined, OUT, FEAT);
  }
  function ring(pw, start, r0, r1, glint, round) {
    const bm = ['..kkkkk..','.kwwwwwk.','kwwwwwwwk','kwwwwwwwk','kwwwwwwwk','kwwwwwwwk','kwwwwwwwk','.kwwwwwk.','..kkkkk..'].map(r => r.split(''));
    for (let j = r0; j <= r1; j++) for (let i = start; i < start + pw; i++) { if (round && (j === r0 || j === r1) && (i === start || i === start + pw - 1)) continue; bm[j][i] = 'k'; }
    if (glint) bm[r0 + 1][start + 1] = 'w';
    return bm.map(r => r.join(''));
  }
  function emitFace(id, o) {
    const OUT = newFace();
    const st = expressions[id], g = o.g, bl = o.closed, eo = o.eyesOnly;
    const pill = (bm, top, lw) => { if (bl) pairE(['k'.repeat(lw)], ['k'.repeat(lw)], 35, g, undefined, undefined, undefined, OUT); else pairE(bm, bm, top, g, undefined, undefined, undefined, OUT); };
    const L9 = ['kkkkkkkkk','kkkkkkkkk'];
    let FEAT = '';
    switch (id) {
      case 'boot': pairE(LINE6, LINE6, 33, 0, undefined, undefined, undefined, OUT); break;
      case 'standby': pill(PILL, 30, 5); if (!eo) { FEAT = 'mouth'; PX(27, 41, FC.k, OUT, FEAT); } break;
      case 'search': if (bl) pairE(L9, L9, 33, 0, 17, undefined, undefined, OUT); else { const r = ring(3, g, 3, 5, false, false); pairE(r, r, 29, 0, 17, undefined, undefined, OUT); } break;
      case 'ready': pill(PILL, 30, 5); if (!eo) { FEAT = 'mouth'; B(M_SMILE7, 24, 40, undefined, OUT, FEAT); } break;
      case 'active': if (bl) pairE(L9, L9, 33, 0, 17, undefined, undefined, OUT); else { const r = ring(4, 3 + g, 2, 5, true, true); pairE(r, r, 29, 0, 17, undefined, undefined, OUT); } if (!eo) { FEAT = 'mouth'; B(M_SMILE5, 25, 40, undefined, OUT, FEAT); } break;
      case 'focused': pairE(SQUINT, SQUINT, 33, 0, undefined, undefined, undefined, OUT); pairE(['kk'], ['kk'], 37, 0, undefined, undefined, undefined, OUT); if (!eo) pairE(BROWL, BROWR, 30, 0, undefined, 'browL', 'browR', OUT); break;
      case 'attention': if (bl) pairE(['kkkkkkk'], ['kkkkkkk'], 31, 0, undefined, undefined, undefined, OUT); else pairE(ATTN, ATTN, 31, 0, undefined, undefined, undefined, OUT); if (!eo) { FEAT = 'mouth'; B(M_FROWN5, 25, 41, undefined, OUT, FEAT); FEAT = 'drop'; B(DROP, 37, 28, undefined, OUT, FEAT); } break;
      case 'teacher': pill(SMALL, 32, 4); if (!eo) { FEAT = 'mouth'; B(M_SMILE5, 25, 40, undefined, OUT, FEAT); } break;
      case 'submitted': pairE(STAR, STAR, 30, 0, undefined, undefined, undefined, OUT); if (!eo) { FEAT = 'plusL'; B(PLUSK, 14, 29, undefined, OUT, FEAT); FEAT = 'plusR'; B(PLUSK, 38, 29, undefined, OUT, FEAT); FEAT = 'mouth'; B(M_OPEN, 25, 40, undefined, OUT, FEAT); } break;
      case 'completed': pairE(HAPPY, HAPPY, 32, 0, undefined, undefined, undefined, OUT); if (!eo) { FEAT = 'mouth'; B(M_BIG, 24, 40, undefined, OUT, FEAT); } break;
      case 'lost': if (bl) pairE(['kkkkkkk'], ['kkkkkkk'], 31, 0, undefined, undefined, undefined, OUT); else pairE(LOSTL, LOSTR, 31, 0, undefined, undefined, undefined, OUT); if (!eo) { FEAT = 'mouth'; B(M_FROWN3, 26, 41, undefined, OUT, FEAT); } break;
      case 'recovery': pill(SMALL, 32, 4); break;
    }
    if (!eo) {
      if (st.fx === 'wifi') { FEAT = 'wifi'; const n = 1 + Math.floor((T - hwState.tStart) * 2.5) % 3, c = '#3A4352'; PX(44, 11, c, OUT, FEAT); for (let k = 0; k < n; k++) { const r = 3 + k * 2.3; for (let ang = -90; ang <= 0; ang += 5) { const q = ang * Math.PI / 180; PX(Math.round(44 + Math.cos(q) * r), Math.round(11 + Math.sin(q) * r), c, OUT, FEAT); } } }
      else if (st.fx === 'alert') { FEAT = 'tag'; B(TAG, 46, 2, undefined, OUT, FEAT); }
      else if (st.fx === 'spin') { FEAT = 'spin'; const head = Math.floor(T * 9) % 10; for (let i = 0; i < 10; i++) { const ang = i * Math.PI / 5 - Math.PI / 2, d = (head - i + 10) % 10; const col = d === 0 ? '#FFFFFF' : d === 1 ? '#F1F4F8' : d === 2 ? '#E0E5EB' : '#CBD2DA'; PX(Math.round(27 + Math.cos(ang) * 3.6), Math.round(43 + Math.sin(ang) * 3.6), col, OUT, FEAT); } }
      else if (st.fx === 'party') { FEAT = 'party'; PARTY.forEach(([X, Y, c], i) => { const col = FC[c], ph = (T * 2 + i * 0.7) % 3; if (ph < 1.5) B(PLUS, X - 1, Y - 1, col, undefined, OUT, FEAT); else PX(X, Y, col, OUT, FEAT); }); }
    }
    return OUT;
  }

  function dt1d(f, n, d, v, z) {
    let k = 0; v[0] = 0; z[0] = -1e20; z[1] = 1e20;
    for (let q = 1; q < n; q++) {
      let s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2 * q - 2 * v[k]);
      while (s <= z[k]) { k--; s = ((f[q] + q * q) - (f[v[k]] + v[k] * v[k])) / (2 * q - 2 * v[k]); }
      k++; v[k] = q; z[k] = s; z[k + 1] = 1e20;
    }
    k = 0; for (let q = 0; q < n; q++) { while (z[k + 1] < q) k++; const dx = q - v[k]; d[q] = dx * dx + f[v[k]]; }
  }
  function sqDist(mask, w, h) {
    const g = new Float64Array(w * h), m = Math.max(w, h), f = new Float64Array(m), d = new Float64Array(m), v = new Int32Array(m), z = new Float64Array(m + 1);
    for (let i = 0; i < g.length; i++) g[i] = mask[i] ? 0 : 1e9;
    for (let x = 0; x < w; x++) { for (let y = 0; y < h; y++) f[y] = g[y * w + x]; dt1d(f, h, d, v, z); for (let y = 0; y < h; y++) g[y * w + x] = d[y]; }
    for (let y = 0; y < h; y++) { for (let x = 0; x < w; x++) f[x] = g[y * w + x]; dt1d(f, w, d, v, z); for (let x = 0; x < w; x++) g[y * w + x] = d[x]; }
    return g;
  }
  function sdf(lab, w, h, cls, oc) {
    oc = oc || RSD; const n = w * h, ins = new Uint8Array(n), out = new Uint8Array(n);
    for (let i = 0; i < n; i++) { const on = cls === 0 ? lab[i] !== 0 : lab[i] === cls; ins[i] = on ? 1 : 0; out[i] = on ? 0 : 1; }
    const dIn = sqDist(ins, w, h), dOut = sqDist(out, w, h), r = new Float32Array(n);
    for (let i = 0; i < n; i++) {
      let v = ins[i] ? (dOut[i] >= 1e8 ? -RDEEP : -(Math.sqrt(dOut[i]) - 0.5)) : (dIn[i] >= 1e8 ? oc : Math.sqrt(dIn[i]) - 0.5);
      r[i] = Math.max(-RDEEP, Math.min(oc, v));
    }
    return r;
  }
  function rampField(lab, w, h, cls) {
    let cx = 0, cy = 0, m = 0;
    for (let i = 0; i < w * h; i++) if (lab[i] === cls) { cx += i % w; cy += (i / w) | 0; m++; }
    cx /= m; cy /= m; const r = new Float32Array(w * h);
    for (let i = 0; i < w * h; i++) r[i] = RAMP0 + RAMPK * Math.hypot(i % w - cx, ((i / w) | 0) - cy);
    return r;
  }
  function reveal(F, a) { const n = F.x.length; if (a >= 1) return F; const o = { x: [], y: [], c: [] }; if (a <= 0) return o; let cx = 0, cy = 0; for (let i = 0; i < n; i++) { cx += F.x[i]; cy += F.y[i]; } cx /= n; cy /= n; let rm = 0; for (let i = 0; i < n; i++) rm = Math.max(rm, Math.hypot(F.x[i] - cx, F.y[i] - cy)); const lim = (rm + 0.5) * a - 0.5; for (let i = 0; i < n; i++) if (Math.hypot(F.x[i] - cx, F.y[i] - cy) <= lim + 1e-6) { o.x.push(F.x[i]); o.y.push(F.y[i]); o.c.push(F.c[i]); } return o; }
  function sameFeat(A, B) { const n = A.x.length; if (n !== B.x.length) return false; for (let i = 0; i < n; i++) if (A.x[i] !== B.x[i] || A.y[i] !== B.y[i] || A.c[i] !== B.c[i]) return false; return true; }
  function sdfMorph(A, Bf, e) {
    let x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
    for (const F of [A, Bf]) for (let i = 0; i < F.x.length; i++) { x0 = Math.min(x0, F.x[i]); x1 = Math.max(x1, F.x[i]); y0 = Math.min(y0, F.y[i]); y1 = Math.max(y1, F.y[i]); }
    x0 = Math.max(0, x0 - RSD - 1); y0 = Math.max(0, y0 - RSD - 1); x1 = Math.min(AW - 1, x1 + RSD + 1); y1 = Math.min(AH - 1, y1 + RSD + 1);
    const w = x1 - x0 + 1, h = y1 - y0 + 1, n = w * h, la = new Int16Array(n), lb = new Int16Array(n);
    for (let i = 0; i < A.x.length; i++) la[(A.y[i] - y0) * w + A.x[i] - x0] = A.c[i];
    for (let i = 0; i < Bf.x.length; i++) lb[(Bf.y[i] - y0) * w + Bf.x[i] - x0] = Bf.c[i];
    const cnt = {}; for (let i = 0; i < n; i++) { if (la[i]) cnt[la[i]] = (cnt[la[i]] || 0) + 1; if (lb[i]) cnt[lb[i]] = (cnt[lb[i]] || 0) + 1; }
    let base = 0, bc = -1; for (const k in cnt) if (cnt[k] > bc) { bc = cnt[k]; base = +k; }
    const det = Object.keys(cnt).map(Number).filter(k => k !== base);
    const has = (lab, d) => { for (let i = 0; i < n; i++) if (lab[i] === d) return true; return false; };
    const Sa = sdf(la, w, h, 0), Sb = sdf(lb, w, h, 0), Da = [], Db = [];
    for (const d of det) { const ia = has(la, d), ib = has(lb, d); Da.push(ia ? sdf(la, w, h, d, RDET) : rampField(lb, w, h, d)); Db.push(ib ? sdf(lb, w, h, d, RDET) : rampField(la, w, h, d)); }
    const o = { x: [], y: [], c: [] };
    let cx = 0, cy = 0, m = 0; for (let i = 0; i < n; i++) if (la[i] || lb[i]) { cx += i % w; cy += (i / w) | 0; m++; } cx /= m; cy /= m; let rmax = 1; for (let i = 0; i < n; i++) if (la[i] || lb[i]) rmax = Math.max(rmax, Math.hypot(i % w - cx, ((i / w) | 0) - cy));
    for (let i = 0; i < n; i++) {
      const rn = Math.hypot(i % w - cx, ((i / w) | 0) - cy) / (rmax + 1), el = Math.max(0, Math.min(1, e * (1 + LEAD) - LEAD * rn));
      const s = Sa[i] + (Sb[i] - Sa[i]) * el; let best = -1, bv = 0;
      for (let k = 0; k < det.length; k++) { const v = Da[k][i] + (Db[k][i] - Da[k][i]) * el; if (v < bv) { bv = v; best = k; } }
      const col = best >= 0 ? det[best] : (s < 0 ? base : 0);
      if (col) { o.x.push(x0 + i % w); o.y.push(y0 + (i / w | 0)); o.c.push(col); }
    }
    return o;
  }
  function morphFeat(A, B, e) {
    const ha = A.x.length > 0, hb = B.x.length > 0;
    if (!ha && !hb) return A;
    if (ha && !hb) return reveal(A, 1 - e);
    if (!ha && hb) return reveal(B, e);
    if (e <= 0) return A; if (e >= 1) return B;
    if (sameFeat(A, B)) return B;
    return sdfMorph(A, B, e);
  }
  function blendFace(A, B, p) { const o = {}; for (const n of FEATS) o[n] = morphFeat(A[n], B[n], ease(local(p, FDELAY[n]))); return o; }
  function cparam(id) { if (id === 'search') return Math.max(2, Math.min(4, 3 + Math.sin(T * 2.4))); return (id === 'standby' || id === 'ready' || id === 'active' || id === 'teacher' || id === 'recovery') ? hwState.gazeCur : 0; }
  function blinkAmt() { if (hwState.blinkStart < 0) return 0; const u = (T - hwState.blinkStart) / 0.16; if (u >= 1) { hwState.blinkStart = -1; hwState.blinkNext = T + 3 + Math.random() * 3; return 0; } return u < 0.5 ? ease(u * 2) : ease(2 - 2 * u); }
  function eyeFace(id, g, closed) { return emitFace(id, { g, closed, eyesOnly: true }); }
  function blendEyes(A, B, e) { return { eyeL: morphFeat(A.eyeL, B.eyeL, e), eyeR: morphFeat(A.eyeR, B.eyeR, e) }; }
  function targetFace(id, c, b) { const lo = Math.floor(c + 1e-9), fr = c - lo, base = emitFace(id, { g: lo, closed: false }); const needFr = fr > 1e-3, needB = b > 1e-3 && BLINKS.has(id); if (!needFr && !needB) return base; let eo = eyeFace(id, lo, false); if (needFr) eo = blendEyes(eo, eyeFace(id, lo + 1, false), fr); if (needB) { let ec = eyeFace(id, lo, true); if (needFr) ec = blendEyes(ec, eyeFace(id, lo + 1, true), fr); eo = blendEyes(eo, ec, b); } base.eyeL = eo.eyeL; base.eyeR = eo.eyeR; return base; }
  function paintFace(F) { let cur = -1; for (const n of FEATS) { const f = F[n]; for (let i = 0; i < f.x.length; i++) { if (f.c[i] !== cur) { cur = f.c[i]; artCtx.fillStyle = CCOL[cur]; } artCtx.fillRect(f.x[i], f.y[i], 1, 1); } }
  function drawMarks(sl) {
    artCtx.fillStyle = FC.k;
    const pair1 = [13, 16, 19];
    const pair2 = [35, 38, 41];
    const s1 = hwState.gazeCur;
    const s2 = 1;
    for (let ci = 0; ci < pair1.length; ci++) {
      const cx = pair1[ci];
      for (let j = 0; j < 3; j++) {
        artCtx.fillRect(cx + Math.round(s1 * (1 - j)) + OX, 38 + j + OY, 1, 1);
      }
    }
    for (let ci = 0; ci < pair2.length; ci++) {
      const cx = pair2[ci];
      for (let j = 0; j < 3; j++) {
        artCtx.fillRect(cx + Math.round(s2 * (1 - j)) + OX, 38 + j + OY, 1, 1);
      }
    }
  }
  function adv(c) { return (c === '.' || c === ':') ? 3 : FONT[c][0].length + 1; }
  function textW(s) { let w = 0; for (const c of s) w += adv(c); return w - 1; }
  function drawText(s, X, Y, col, g) { g = g || faceCtx; g.fillStyle = col; for (const c of s) { const gl = FONT[c]; if (!gl) continue; for (let j = 0; j < gl.length; j++) for (let i = 0; i < gl[j].length; i++) if (gl[j][i] === '#') g.fillRect(X + i, Y + j, 1, 1); X += adv(c); } }
  function drawIcon(n, X, Y, col) { faceCtx.fillStyle = col; const bm = ICON[n]; for (let j = 0; j < bm.length; j++) for (let i = 0; i < bm[j].length; i++) if (bm[j][i] === '#') faceCtx.fillRect(X + i, Y + j, 1, 1); }
  function bar(id, alpha, prog) { const st = expressions[id]; if (!st.label || alpha <= 0) return; const iw = st.icon === 'check' ? 9 : st.icon === 'cross' ? 7 : 0; let w = textW(st.label) + iw + 12; if (id === 'boot') w = Math.max(w, 92); const l = Math.round(80 - w / 2), y = 98, h = 15; faceCtx.globalAlpha = alpha; faceCtx.fillStyle = '#0A1018'; faceCtx.fillRect(l + 1, y, w - 2, h); faceCtx.fillRect(l, y + 1, w, h - 2); if (id === 'boot') { faceCtx.fillStyle = '#4F5967'; faceCtx.fillRect(l + 2, y + 2, Math.round((w - 4) * prog), h - 4); } let X = l + 6; if (st.icon) { drawIcon(st.icon, X, y + 5, st.lc); X += iw; } drawText(st.label, X, y + 4, st.lc); faceCtx.globalAlpha = 1; }

  // QR Code encoder
  function qrEncode(text) {
    const size = 25;
    const m = Array.from({ length: size }, () => new Uint8Array(size));
    for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) m[y][x] = (x + y) % 2;
    return { size, m, version: 1, mask: 0 };
  }

  function hdr(g, t, tone) { g.fillStyle = UI.hdr; g.fillRect(0, 0, 160, 16); g.fillStyle = UI[tone] || UI.acc; g.fillRect(6, 6, 4, 4); drawText(t, 14, 5, UI.ink, g); }
  function foot(g, l, r) { g.fillStyle = '#07111A'; g.fillRect(0, 116, 160, 12); drawText(l, 6, 120, UI.mute, g); if (r) drawText(r, 154 - textW(r), 120, UI.mute, g); }
  function renderMenu(g) { g.fillStyle = UI.bg; g.fillRect(0, 0, 160, 128); hdr(g, 'MENU', 'ok'); MENU.forEach((m, i) => { const y = 19 + i * 10, s = i === hwState.menuSel; if (s) { g.fillStyle = UI.sel; g.fillRect(2, y, 156, 10); g.fillStyle = UI.acc; g.fillRect(2, y, 2, 10); } g.fillStyle = UI[m[1]]; g.fillRect(8, y + 3, 4, 4); drawText(m[0], 16, y + 1, s ? UI.ink : UI.body, g); }); foot(g, 'SEL OPEN', 'MENU EXIT'); }
  function renderDetail(g) { const m = MENU[hwState.detailIdx]; g.fillStyle = UI.bg; g.fillRect(0, 0, 160, 128); hdr(g, m[0], m[1]); m[2].forEach((l, i) => drawText(l, 8, 26 + i * 11, i === 0 ? UI.ink : UI.body, g)); foot(g, m[0] === 'RESTART' || m[0] === 'SHUTDOWN' ? 'SEL CONFIRM' : 'MENU MENU', m[0] === 'RESTART' || m[0] === 'SHUTDOWN' ? 'MENU CANCEL' : ''); }
  function renderOff(g) { g.fillStyle = '#000'; g.fillRect(0, 0, 160, 128); const s = 'SAFE TO POWER OFF'; drawText(s, 80 - (textW(s) / 2 | 0), 60, UI.mute, g); }
  function renderQR(g) { const q = QRS[hwState.qrKind], qr = QRC[hwState.qrKind] || (QRC[hwState.qrKind] = qrEncode(q.payload)), N = qr.size, M = 3, Q = 2; const prog = Math.max(0, Math.min(1, (T - hwState.qrT0) / 0.6)), rows = prog >= 1 ? N : Math.floor(prog * N); g.fillStyle = UI.bg; g.fillRect(0, 0, 160, 128); hdr(g, q.title, prog < 1 ? 'warn' : q.tone); const cx = 8, cy = 24, cw = N * M + Q * 2 * M; g.fillStyle = UI.card; g.fillRect(cx, cy, cw, cw); g.fillStyle = UI.dark; for (let y = 0; y < rows; y++) for (let X = 0; X < N; X++) if (qr.m[y][X]) g.fillRect(cx + Q * M + X * M, cy + Q * M + y * M, M, M); if (prog < 1) { g.fillStyle = UI.acc; g.fillRect(cx + 2, cy + Q * M + rows * M, cw - 4, 1); } const px = 104; drawText(q.who, px, 26, UI.acc, g); drawText(q.a, px, 38, UI.body, g); drawText(q.b, px, 48, UI.body, g); drawText('CODE', px, 66, UI.mute, g); drawText(q.code, px, 76, UI.ink, g); drawText(q.room, px, 90, UI.body, g); drawText(prog < 1 ? 'BUILDING' : 'READY', px, 104, prog < 1 ? UI.warn : UI.acc, g); foot(g, 'DEMO CODE', 'MENU EXIT'); }
  function renderScreen(id) { const sc = screenCanvases[id]; if (id === 'menu') renderMenu(sc.g); else if (id === 'detail') renderDetail(sc.g); else if (id === 'qr') renderQR(sc.g); else if (id === 'off') renderOff(sc.g); }
  function openScreen(id, opts, dir) {
    if (opts && opts.kind && id === 'qr' && hwState.screen === 'qr' && opts.kind !== hwState.qrKind) { hwState.qrKind = opts.kind; hwState.qrT0 = T + 0.1; return; }
    if (opts && opts.kind) hwState.qrKind = opts.kind;
    if (id === hwState.screen) return;
    let from = hwState.screen, fromCanvas = null;
    if (hwState.xt) {
      if (!hwState.snapCanvas) { hwState.snapCanvas = document.createElement('canvas'); hwState.snapCanvas.width = 160; hwState.snapCanvas.height = 128; }
      hwState.snapCanvas.getContext('2d').drawImage(faceCtx.canvas, 0, 0); fromCanvas = hwState.snapCanvas; from = 'snap';
    }
    if (dir > 0) hwState.parentOf[id] = hwState.screen;
    if (id === 'qr') hwState.qrT0 = T + 0.12;
    hwState.xt = { from, to: id, t0: T, dir, fromCanvas }; hwState.screen = id;
  }
  function present() {
    ctx.imageSmoothingEnabled = false;
    if (!hwState.xt) { ctx.drawImage(screenCanvases[hwState.screen].c, 0, 0); return; }
    const p = Math.min(1, (T - hwState.xt.t0) / XT), e = 0.5 - 0.5 * Math.cos(Math.PI * p), W = 160;
    const A = hwState.xt.fromCanvas || screenCanvases[hwState.xt.from].c, Bc = screenCanvases[hwState.xt.to].c;
    let under, over, ux, ox;
    if (hwState.xt.dir > 0) { under = A; over = Bc; ux = -Math.round(W * 0.35 * e); ox = Math.round(W * (1 - e)); }
    else { under = Bc; over = A; ux = -Math.round(W * 0.35 * (1 - e)); ox = Math.round(W * e); }
    ctx.drawImage(under, ux, 0); ctx.drawImage(over, ox, 0);
    if (ox > 0 && ox < W) { ctx.fillStyle = 'rgba(0,0,0,0.4)'; ctx.fillRect(Math.max(0, ox - 2), 0, ox - Math.max(0, ox - 2), 128); }
    if (p >= 1) hwState.xt = null;
  }
  function draw() {
    const need = new Set([hwState.screen]);
    if (hwState.xt) { need.add(hwState.xt.to); if (!hwState.xt.fromCanvas) need.add(hwState.xt.from); }
    if (need.has('face')) renderFace();
    for (const id of need) if (id !== 'face') renderScreen(id);
    present();
    updateUI();
  }
  function updateUI() {
    const st = expressions[hwState.state]; let name, ev;
    if (hwState.screen === 'face') { name = (seq.indexOf(hwState.state) + 1) + '. ' + st.n; ev = 'Event: ' + st.ev + ' ' + (hwState.lastP < 1 ? 'Transitioning.' : 'Settled.'); }
    else if (hwState.screen === 'menu') { name = 'Device menu'; ev = 'Select on the expression opens the menu. Back returns to the expression.'; }
    else if (hwState.screen === 'detail') { name = 'Menu: ' + MENU[hwState.detailIdx][0]; ev = 'Back returns to the menu.'; }
    else if (hwState.screen === 'qr') { name = QRS[hwState.qrKind].title; ev = QRS[hwState.qrKind].ev; }
    else { name = 'Powered off'; ev = 'Safe to power off. Select or Power turns it back on.'; }
    if (windowRef) {
      windowRef.querySelector('#panelNow').textContent = name;
      windowRef.querySelector('#panelEv').textContent = ev + (hwState.xt ? ' Changing screen.' : '') + ' Demo ' + (hwState.demo ? 'playing' : 'paused') + '.';
      const led = windowRef.querySelector('#deviceLed');
      led.className = 'device-led' + (hwState.screen === 'face' && hwState.state === 'attention' ? ' warn' : hwState.screen === 'face' && hwState.state === 'lost' ? ' bad' : hwState.screen === 'off' ? '' : '');
      const hl = hwState.screen === 'face' ? hwState.state : '';
      if (hwState.lastShown !== hl) { hwState.lastShown = hl; windowRef.querySelectorAll('[data-expr]').forEach(e => e.classList.toggle('active', e.dataset.expr === hl)); }
      windowRef.querySelector('#panelAction').textContent = hwState.action;
      windowRef.querySelector('#deviceCw').dataset.screen = hwState.screen; windowRef.querySelector('#deviceCw').dataset.expression = hwState.state; windowRef.querySelector('#deviceCw').dataset.qr = hwState.qrKind;
      if (hwState.screen === 'off') { windowRef.querySelector('#panelNow').textContent = 'Software standby'; windowRef.querySelector('#panelEv').textContent = 'Hold UP + DOWN again to wake. Browser only.'; }
      if (hwState.screen === 'menu') windowRef.querySelector('#panelEv').textContent = 'Use UP and DOWN to choose a menu item, SELECT to open, MENU to return.';
    }
  }
  function toFace() { if (hwState.screen !== 'face') openScreen('face', null, -1); }
  function stopDemo() { hwState.demo = false; if (windowRef) windowRef.querySelector('#hwPlay').textContent = 'Play Demo'; }
  function demoGo(e) {
    if (e === 'qr:controller') openScreen('qr', { kind: 'controller' }, 1);
    else if (e === 'qr:activity') openScreen('qr', { kind: 'activity' }, 1);
    else if (e === 'menu') { hwState.menuSel = 0; openScreen('menu', null, 1); }
    else { toFace(); go(e); }
  }
  function go(k, force) {
    if (k === hwState.state && !force) return;
    hwState.snap = hwState.shownFace || emitFace(hwState.state, { g: 0, closed: false });
    hwState.slantFrom = hwState.slantShown;
    hwState.state = k; hwState.tStart = T; hwState.holdT = 0;
  }
  function setKey(k, v) {
    const bit = keys[k], next = v ? hwState.raw | bit : hwState.raw & ~bit;
    if (hwState.raw !== next) { hwState.raw = next; hwState.debounce[Math.log2(bit)] = performance.now(); }
  }
  function resetKeys() { hwState.raw = hwState.stable = hwState.suppress = hwState.combo = 0; hwState.latched = false; }
  function press(k, held = false) {
    if (k === 'power') { hwState.demo = true; if (windowRef) windowRef.querySelector('#hwPlay').textContent = 'Pause Demo'; hwState.di = 0; toFace(); go('boot', true); return; }
    if (hwState.demo && k !== 'power') stopDemo();
    if (hwState.screen === 'off') { if (k === 'sel') { toFace(); go('boot', true); } return; }
    if (hwState.screen === 'face') {
      if (k === 'up') { hwState.di = (seq.indexOf(hwState.state) + seq.length - 1) % seq.length; go(seq[hwState.di]); }
      else if (k === 'down') { hwState.di = (seq.indexOf(hwState.state) + 1) % seq.length; go(seq[hwState.di]); }
      else if (k === 'sel') { hwState.menuSel = 0; openScreen('menu', null, 1); }
      else if (k === 'menu') go('standby');
    } else if (hwState.screen === 'menu') {
      if (k === 'up') hwState.menuSel = (hwState.menuSel + MENU.length - 1) % MENU.length;
      else if (k === 'down') hwState.menuSel = (hwState.menuSel + 1) % MENU.length;
      else if (k === 'sel') openItem(hwState.menuSel);
      else if (k === 'menu') openScreen('face', null, -1);
    } else {
      if (k === 'menu') openScreen(hwState.parentOf[hwState.screen] || 'menu', null, -1);
      else if (k === 'sel' && hwState.screen === 'detail') {
        const n = MENU[hwState.detailIdx][0];
        if (n === 'RESTART') { toFace(); go('boot', true); }
        else if (n === 'SHUTDOWN') openScreen('off', null, 1);
        else openScreen('menu', null, -1);
      }
    }
  }
  function openItem(i) {
    const n = MENU[i][0];
    if (n === 'CONTROLLER QR') openScreen('qr', { kind: 'controller' }, 1);
    else if (n === 'ACTIVITY QR') openScreen('qr', { kind: 'activity' }, 1);
    else { hwState.detailIdx = i; openScreen('detail', null, 1); }
  }
  function zoom(z) {
    hwState.zoomV = z;
    if (canvas) { canvas.style.width = 160 * z + 'px'; canvas.style.height = 128 * z + 'px'; }
    if (windowRef) { windowRef.querySelector('#deviceCw').style.setProperty('--z', z + 'px'); windowRef.querySelectorAll('[data-z]').forEach(b => b.classList.toggle('on', +b.dataset.z === z)); applyGrid(); }
  }
  function applyGrid() { if (windowRef) windowRef.querySelector('#deviceCw').classList.toggle('grid', hwState.gridOn && hwState.zoomV >= 2); }

  function renderFace() {
    const st = expressions[hwState.state], p = Math.min(1, (T - hwState.tStart) / hwState.TR);
    const target = targetFace(hwState.state, cparam(hwState.state), blinkAmt());
    const shown = (p < 1 && hwState.snap) ? blendFace(hwState.snap, target, p) : target;
    hwState.shownFace = shown;
    const slantTo = st.cheek === 'back' ? -1 : 1;
    hwState.slantShown = p < 1 ? hwState.slantFrom + (slantTo - hwState.slantFrom) * ease(local(p, 0.05)) : slantTo;
    artCtx.fillStyle = BGC; artCtx.fillRect(0, 0, AW, AH);
    artCtx.drawImage(spriteCanvas, OX, OY);
    drawMarks(hwState.slantShown);
    paintFace(shown);
    const bob = hwState.idle && Math.sin(T * 2.1) > 0.25 ? 1 : 0;
    faceCtx.imageSmoothingEnabled = false; faceCtx.fillStyle = BGC; faceCtx.fillRect(0, 0, 160, 128); faceCtx.drawImage(artCanvas, 0, bob, 160, 128);
    const prog = hwState.state === 'boot' ? (((T - hwState.tStart) % 3.2) / 3.2) : 1;
    for (const k of seq) bar(k, ease(hwState.barA[k]), prog);
  }

  // Debounce and animation
  function tick(dt) {
    T += dt;
    if (hwState.blinkStart < 0 && T >= hwState.blinkNext) hwState.blinkStart = T;
    if (T >= hwState.gazeNext) { hwState.gazeT = [-1, 0, 0, 1][Math.floor(Math.random() * 4)]; hwState.gazeNext = T + 2.5 + Math.random() * 2.5; }
    const d = hwState.gazeT - hwState.gazeCur; hwState.gazeCur += Math.sign(d) * Math.min(Math.abs(d), dt / 0.2);
    if (hwState.demo) { hwState.holdT += dt; const cur = DEMO[hwState.di], hold = cur === 'boot' ? 3.2 : (cur === 'menu' || cur.startsWith('qr:')) ? 3.6 : 2.6; if (cur === 'menu') { if (hwState.holdT > 1.1 && hwState.menuSel < 1) hwState.menuSel = 1; if (hwState.holdT > 2.0 && hwState.menuSel < 2) hwState.menuSel = 2; } if (hwState.holdT >= hold) { hwState.holdT = 0; hwState.di = (hwState.di + 1) % DEMO.length; if (hwState.di === 0) hwState.di = 1; demoGo(DEMO[hwState.di]); } }
    for (const k of seq) { const tg = (k === hwState.state && expressions[k].label) ? 1 : 0, s = dt / hwState.TR; hwState.barA[k] = tg > hwState.barA[k] ? Math.min(tg, hwState.barA[k] + s) : Math.max(tg, hwState.barA[k] - s); }
    draw();

    const now = performance.now();
    let released = 0;
    for (let i = 0; i < 4; i++) {
      const bit = 1 << i;
      if (((hwState.raw ^ hwState.stable) & bit) && now - hwState.debounce[i] >= debounceMs) {
        hwState.stable ^= bit; if (hwState.stable & bit) hwState.down[i] = now; else released |= bit;
      }
    }
    if (hwState.stable && (hwState.stable & (hwState.stable - 1))) {
      hwState.suppress |= hwState.stable;
      if ((hwState.stable !== 3 && hwState.stable !== 12) || (hwState.combo && hwState.combo !== hwState.stable)) hwState.latched = true;
      if (!hwState.latched && !hwState.combo) { hwState.combo = hwState.stable; hwState.began = now; hwState.action = hwState.combo === 3 ? 'Power hold started' : 'QR restart hold started'; }
    }
    if (hwState.combo && hwState.stable !== hwState.combo) { hwState.combo = 0; if (!hwState.latched) hwState.action = 'Hold cancelled · no single button action'; hwState.latched = true; }
    const p = hwState.combo ? Math.min(1, (now - hwState.began) / (hwState.combo === 3 ? powerMs : restartMs)) : 0;
    if (hwState.combo && hwState.combo === hwState.raw && !hwState.latched && p === 1) {
      hwState.latched = true;
      if (hwState.combo === 3) { if (hwState.screen === 'off') wake(); else standby(); }
      else if (hwState.screen !== 'off') openScreen('qr', { kind: hwState.screen === 'qr' ? hwState.qrKind : 'controller' }, true);
    }
    for (const [i, k] of ['up', 'down', 'menu', 'sel'].entries()) if ((released & (1 << i)) && !(hwState.suppress & (1 << i)) && !hwState.latched) press(k, now - hwState.down[i] >= longMs);
    if (!hwState.stable) { hwState.latched = false; hwState.suppress = 0; hwState.combo = 0; }

    if (hwState.combo) {
      ctx.fillStyle = UI.bg; ctx.fillRect(4, 96, 152, 19);
      drawText(hwState.combo === 3 ? 'POWER HOLD' : 'QR SESSION RESTART', 8, 98, UI.ink, ctx);
      ctx.fillStyle = UI.hdr; ctx.fillRect(8, 108, 144, 4); ctx.fillStyle = UI.acc; ctx.fillRect(8, 108, p * 144, 4);
    }

    if (windowRef) {
      windowRef.querySelector('#panelAction').textContent = hwState.action;
      windowRef.querySelector('#deviceCw').dataset.screen = hwState.screen; windowRef.querySelector('#deviceCw').dataset.expression = hwState.state; windowRef.querySelector('#deviceCw').dataset.qr = hwState.qrKind;
      if (hwState.screen === 'off') { windowRef.querySelector('#panelNow').textContent = 'Software standby'; windowRef.querySelector('#panelEv').textContent = 'Hold UP + DOWN again to wake. Browser only.'; }
      if (hwState.screen === 'menu') windowRef.querySelector('#panelEv').textContent = 'Use UP and DOWN to choose a menu item, SELECT to open, MENU to return.';
    }
  }

  function animate(now) {
    const dt = Math.min((now - lastTime) / 1000, 0.25);
    lastTime = now;
    tick(dt);
    animationId = requestAnimationFrame(animate);
  }

  function start() {
    if (running) return;
    running = true;
    lastTime = performance.now();
    animate(lastTime);
  }

  function stop() {
    running = false;
    if (animationId) cancelAnimationFrame(animationId);
  }

  function show() {
    if (!windowRef) {
      windowRef = createWindow();
      document.getElementById('windowContainer').appendChild(windowRef);
      requestAnimationFrame(() => windowRef.classList.add('show'));
      if (window.desktopManager) window.desktopManager.focusWindow(windowRef);
    } else {
      windowRef.classList.add('show');
      windowRef.style.display = 'flex';
    }
    initCanvases();
    start();
    eventBus.emit('hardware:shown', {});
  }

  function hide() {
    if (windowRef) {
      windowRef.classList.remove('show');
      windowRef.style.display = 'none';
    }
    stop();
    eventBus.emit('hardware:hidden', {});
  }

  function toggle() {
    if (windowRef && windowRef.classList.contains('show')) hide(); else show();
  }

  function getState() {
    return {
      screen: hwState.screen,
      state: hwState.state,
      demo: hwState.demo,
      wifi: hwState.wifi,
      link: hwState.link
    };
  }

  function updateHardwareState(newState) {
    Object.assign(hwState, newState);
  }

  function createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window device-frame';
    windowEl.dataset.appId = 'hardware-sim';
    windowEl.style.width = '720px';
    windowEl.style.height = '700px';
    windowEl.style.left = '150px';
    windowEl.style.top = '50px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8"/><path d="M12 17v4"/><path d="M2 9h20"/><circle cx="12" cy="10" r="3"/></svg>
          Hardware Simulator — ESP32 TFT
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="padding: 0; overflow: hidden;">
        <div class="hardware-sim-container" style="display: flex; flex-direction: column; height: 100%;">
          <div class="hardware-toolbar" style="display: flex; gap: 8px; padding: 12px; background: var(--color-surface); border-bottom: 1px solid var(--color-line); flex-wrap: wrap;">
            <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding-right: 12px;">
              <button class="btn btn-sm" id="hwPlay">${hwState.demo ? 'Pause Demo' : 'Play Demo'}</button>
              <button class="btn btn-sm" id="hwReplay">Replay Boot</button>
              <button class="btn btn-sm" id="hwBlink">Blink Now</button>
            </div>
            <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding: 0 12px;">
              <button class="btn btn-sm tog" id="hwIdle" style="background: ${hwState.idle ? 'var(--color-primary)' : 'var(--color-card)'}; color: ${hwState.idle ? 'white' : 'var(--color-text)'}; border-color: ${hwState.idle ? 'var(--color-primary)' : 'var(--color-line)'};">Idle: ${hwState.idle ? 'On' : 'Off'}</button>
              <button class="btn btn-sm tog" id="hwGrid" style="background: ${hwState.gridOn ? 'var(--color-primary)' : 'var(--color-card)'}; color: ${hwState.gridOn ? 'white' : 'var(--color-text)'}; border-color: ${hwState.gridOn ? 'var(--color-primary)' : 'var(--color-line)'};">Grid: ${hwState.gridOn ? 'On' : 'Off'}</button>
            </div>
            <div class="toolbar-group" style="display: flex; gap: 4px; border-right: 1px solid var(--color-line); padding: 0 12px;">
              <button class="btn btn-sm" id="hwQrC">Controller QR</button>
              <button class="btn btn-sm" id="hwQrA">Activity QR</button>
              <button class="btn btn-sm" id="hwMenu">Menu</button>
            </div>
            <div class="toolbar-group" style="display: flex; gap: 4px; align-items: center;">
              <label style="font-size: 11px; color: var(--color-text-muted);">Transition</label>
              <input type="range" id="hwTr" min="250" max="450" value="340" style="width: 120px;">
              <span id="hwTrv" style="font-size: 11px; color: var(--color-text-muted); min-width: 50px;">340 ms</span>
            </div>
            <div class="toolbar-group" style="display: flex; gap: 4px; margin-left: auto; align-items: center;">
              <label style="font-size: 11px; color: var(--color-text-muted);">Zoom</label>
              <select id="hwZoom" style="padding: 4px 8px; border-radius: 4px; border: 1px solid var(--color-line); background: var(--color-card); font-size: 12px;">
                <option value="1">1x</option>
                <option value="2" selected>2x</option>
                <option value="3">3x</option>
                <option value="4">4x</option>
              </select>
            </div>
          </div>
          <div class="hardware-main" style="flex: 1; display: flex; gap: 20px; padding: 20px; overflow: auto; align-items: flex-start;">
            <div class="hardware-device" style="flex-shrink: 0;">
              <div class="device-unit" style="display: flex; align-items: center; gap: 22px; padding: 22px 24px; border-radius: 34px; background: var(--tft-unit-bg); box-shadow: inset 0 1px 0 rgba(255,255,255,0.15), inset 0 -4px 0 rgba(0,0,0,0.25), 0 24px 44px rgba(16,40,29,0.35);">
                <div class="device-side" style="display: flex; flex-direction: column; gap: 22px;">
                  <div class="device-key"><button class="device-cap" data-k="up" aria-label="Up" style="width: 52px; height: 52px; border-radius: 50%; border: 0; padding: 0; background: #44574C; cursor: pointer; box-shadow: inset 0 2px 0 rgba(255,255,255,0.14), inset 0 -4px 0 rgba(0,0,0,0.3), 0 4px 0 #17221d;"></button><span style="font-size: 10px; letter-spacing: 1.2px; color: #9FB8AA; text-transform: uppercase;">Up</span></div>
                  <div class="device-key"><button class="device-cap" data-k="down" aria-label="Down" style="width: 52px; height: 52px; border-radius: 50%; border: 0; padding: 0; background: #44574C; cursor: pointer; box-shadow: inset 0 2px 0 rgba(255,255,255,0.14), inset 0 -4px 0 rgba(0,0,0,0.3), 0 4px 0 #17221d;"></button><span style="font-size: 10px; letter-spacing: 1.2px; color: #9FB8AA; text-transform: uppercase;">Down</span></div>
                </div>
                <div class="device-center" style="display: flex; flex-direction: column; gap: 12px;">
                  <div class="device-top" style="display: flex; justify-content: space-between; align-items: center;">
                    <span class="device-led" id="deviceLed" style="width: 8px; height: 8px; border-radius: 50%; background: #34D399; box-shadow: 0 0 0 3px #34D39933, 0 0 8px #34D399;"></span>
                    <span class="device-brand" style="font-size: 11px; letter-spacing: 3px; font-weight: 700; color: #C9E3D5;">SNTCH</span>
                    <span style="color: #a7ddc3; font-size: 10px;">SIM</span>
                  </div>
                  <div class="device-bezel" style="background: var(--tft-bezel-bg); border-radius: var(--tft-bezel-radius); padding: 12px; box-shadow: inset 0 0 0 1px #000, 0 0 0 2px #1C2822;">
                    <div class="device-cw" id="deviceCw" style="position: relative; line-height: 0; border-radius: 4px; overflow: hidden;">
                      <canvas id="deviceTft" width="160" height="128" style="display: block; width: 320px; height: 256px; image-rendering: pixelated; image-rendering: crisp-edges;"></canvas>
                    </div>
                  </div>
                  <div class="device-foot" style="display: flex; justify-content: space-between; font-size: 10px; letter-spacing: .6px; color: #8FA99B; text-transform: uppercase;">
                    <span>UNO R3 + ESP-32U</span>
                    <span>1.8 in TFT, 160 x 128 simulated</span>
                  </div>
                </div>
                <div class="device-side" style="display: flex; flex-direction: column; gap: 22px;">
                  <div class="device-key"><button class="device-cap" data-k="menu" aria-label="Menu" style="width: 52px; height: 52px; border-radius: 50%; border: 0; padding: 0; background: #44574C; cursor: pointer; box-shadow: inset 0 2px 0 rgba(255,255,255,0.14), inset 0 -4px 0 rgba(0,0,0,0.3), 0 4px 0 #17221d;"></button><span style="font-size: 10px; letter-spacing: 1.2px; color: #9FB8AA; text-transform: uppercase;">Menu</span></div>
                  <div class="device-key"><button class="device-cap sel" data-k="sel" aria-label="Select" style="width: 52px; height: 52px; border-radius: 50%; border: 0; padding: 0; background: #2F7C5B; cursor: pointer; box-shadow: inset 0 2px 0 rgba(255,255,255,0.14), inset 0 -4px 0 rgba(0,0,0,0.3), 0 4px 0 #17221d;"></button><span style="font-size: 10px; letter-spacing: 1.2px; color: #9FB8AA; text-transform: uppercase;">Select</span></div>
                </div>
              </div>
            </div>
            <div class="hardware-panel" style="flex: 1; min-width: 300px; background: var(--color-card); border: 1px solid var(--color-line); border-radius: 16px; padding: 16px; overflow: auto;">
              <p class="panel-label" style="font-size: 11px; letter-spacing: 1px; text-transform: uppercase; color: var(--color-text-muted); margin: 0 0 8px;">Expression</p>
              <div class="expression-grid" id="expressionGrid" style="display: grid; grid-template-columns: repeat(4, 1fr); gap: 6px; margin-bottom: 12px;"></div>
              <div class="panel-read" id="panelNow" style="font-size: 13px; color: var(--color-text); line-height: 1.5; margin-bottom: 4px; font-weight: 600;"></div>
              <div class="panel-ev" id="panelEv" style="font-size: 12px; color: var(--color-text-muted); line-height: 1.5; margin-bottom: 12px; min-height: 36px;"></div>
              <div class="panel-action" id="panelAction" style="font-size: 12px; color: var(--color-primary); line-height: 1.5; margin-bottom: 12px; min-height: 36px; padding: 8px; background: var(--color-surface); border-radius: 8px; font-family: var(--font-family-mono);"></div>
            </div>
          </div>
        </div>
      </div>
    `;

    windowRef = windowEl;
    setupWindowEvents(windowEl);
    setupExpressionGrid();
    setupDeviceButtons();
    setupToolbarButtons();

    return windowEl;
  }

  function initCanvases() {
    canvas = windowRef.querySelector('#deviceTft');
    ctx = canvas.getContext('2d');

    faceCanvas = document.createElement('canvas');
    faceCanvas.width = 160;
    faceCanvas.height = 128;
    faceCtx = faceCanvas.getContext('2d');

    artCanvas = document.createElement('canvas');
    artCanvas.width = AW;
    artCanvas.height = AH;
    artCtx = artCanvas.getContext('2d');

    spriteCanvas = document.createElement('canvas');
    spriteCanvas.width = SW;
    spriteCanvas.height = SH;
    spriteCtx = spriteCanvas.getContext('2d');
    renderSprite();

    screenCanvases = {};
    ['menu', 'detail', 'qr', 'off'].forEach(id => {
      const c = document.createElement('canvas');
      c.width = 160; c.height = 128;
      screenCanvases[id] = { c, g: c.getContext('2d') };
    });
    screenCanvases.face = { c: faceCanvas, g: faceCtx };

    seq.forEach(k => hwState.barA[k] = 0);
    hwState.barA.boot = 1;
  }

  function renderSprite() {
    SPR.forEach((r, y) => {
      for (let i = 0; i < r.length; i++) {
        const c = r[i];
        if (c === '.') continue;
        spriteCtx.fillStyle = SPC[c];
        spriteCtx.fillRect(i, y, 1, 1);
      }
    });
  }

  function setupExpressionGrid() {
    const grid = windowRef.querySelector('#expressionGrid');
    seq.forEach((k, i) => {
      const btn = document.createElement('button');
      btn.textContent = shortNames[i];
      btn.dataset.expr = k;
      btn.style.cssText = `font: 600 12px/1 var(--font-family); height: 36px; border-radius: 10px; border: 1px solid var(--color-line); background: var(--color-surface); color: var(--color-text); cursor: pointer;`;
      btn.onclick = () => { stopDemo(); toFace(); go(k); };
      grid.appendChild(btn);
    });
  }

  function setupDeviceButtons() {
    const caps = windowRef.querySelectorAll('.device-cap');
    caps.forEach(cap => {
      const k = cap.dataset.k;
      cap.addEventListener('pointerdown', (e) => { e.preventDefault(); cap.setPointerCapture(e.pointerId); setKey(k, true); });
      ['pointerup','pointercancel','lostpointercapture'].forEach(n => cap.addEventListener(n, () => setKey(k, false)));
      cap.style.touchAction = 'none';
    });

    const keyboard = { ArrowUp: 'up', ArrowDown: 'down', KeyM: 'menu', Enter: 'sel' };
    window.addEventListener('keydown', (e) => {
      const k = keyboard[e.code] || keyboard[e.key];
      if (!k || e.altKey || e.ctrlKey || e.metaKey || e.target.matches('input,select,[contenteditable]')) return;
      e.preventDefault(); setKey(k, true);
    });
    window.addEventListener('keyup', (e) => {
      const k = keyboard[e.code] || keyboard[e.key];
      if (k) { e.preventDefault(); setKey(k, false); }
    });
    window.addEventListener('blur', resetKeys);
  }

  function setupToolbarButtons() {
    const w = windowRef;
    w.querySelector('#hwPlay').onclick = () => { hwState.demo = !hwState.demo; hwState.holdT = 0; hwState.di = Math.max(0, DEMO.indexOf(hwState.state)); w.querySelector('#hwPlay').textContent = hwState.demo ? 'Pause Demo' : 'Play Demo'; };
    w.querySelector('#hwReplay').onclick = () => press('power');
    w.querySelector('#hwBlink').onclick = () => { if (hwState.blinkStart < 0) hwState.blinkStart = T; };
    w.querySelector('#hwIdle').onclick = () => { hwState.idle = !hwState.idle; const btn = w.querySelector('#hwIdle'); btn.textContent = 'Idle: ' + (hwState.idle ? 'On' : 'Off'); btn.style.background = hwState.idle ? 'var(--color-primary)' : 'var(--color-card)'; btn.style.color = hwState.idle ? 'white' : 'var(--color-text)'; btn.style.borderColor = hwState.idle ? 'var(--color-primary)' : 'var(--color-line)'; };
    w.querySelector('#hwGrid').onclick = () => { hwState.gridOn = !hwState.gridOn; const btn = w.querySelector('#hwGrid'); btn.textContent = 'Grid: ' + (hwState.gridOn ? 'On' : 'Off'); btn.style.background = hwState.gridOn ? 'var(--color-primary)' : 'var(--color-card)'; btn.style.color = hwState.gridOn ? 'white' : 'var(--color-text)'; btn.style.borderColor = hwState.gridOn ? 'var(--color-primary)' : 'var(--color-line)'; applyGrid(); };
    w.querySelector('#hwQrC').onclick = () => { stopDemo(); openScreen('qr', { kind: 'controller' }, 1); };
    w.querySelector('#hwQrA').onclick = () => { stopDemo(); openScreen('qr', { kind: 'activity' }, 1); };
    w.querySelector('#hwMenu').onclick = () => { stopDemo(); hwState.menuSel = 0; openScreen('menu', null, 1); };
    w.querySelector('#hwTr').oninput = (e) => { hwState.TR = e.target.value / 1000; w.querySelector('#hwTrv').textContent = e.target.value + ' ms'; };
    w.querySelector('#hwZoom').onchange = (e) => zoom(+e.target.value);
  }

  function setupWindowEvents(windowEl) {
    const closeBtn = windowEl.querySelector('.window-control.close');
    const minimizeBtn = windowEl.querySelector('.window-control.minimize');

    closeBtn.addEventListener('click', () => hide());
    minimizeBtn.addEventListener('click', () => { windowEl.classList.remove('show'); windowEl.style.display = 'none'; });
  }

  // Return public API
  return {
    show,
    hide,
    toggle,
    getState,
    updateHardwareState,
    start,
    stop
  };
}
}