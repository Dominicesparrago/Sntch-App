// Capture the approved HTML without editing it. Fixtures are confined to this browser.
const { chromium } = require('../explorer/node_modules/playwright');
const { mkdir, readFile, writeFile } = require('node:fs/promises');
const path = require('node:path');
const { pathToFileURL } = require('node:url');

const root = path.resolve(__dirname, '..');
const data = path.join(root, 'View Engine/frontend/applications/mobile-app/native-renders');
const approved = path.join(root, 'user-resources/design-references/sntch-final-visual-design.html');

async function main() {
  const mapping = JSON.parse(await readFile(path.join(data, 'screen-map.json'), 'utf8'));
  const out = path.join(data, 'reference-final');
  await mkdir(out, { recursive: true });
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage({ viewport: { width: 390, height: 844 }, reducedMotion: 'reduce' });
    await page.goto(pathToFileURL(approved).href, { waitUntil: 'domcontentloaded' });
    const fontDir = path.join(root, 'android/app/src/main/res/font');
    let fontCss = '';
    for (const weight of [300, 400, 500, 700]) {
      const font = await readFile(path.join(fontDir, `roboto_condensed_${weight}.ttf`));
      fontCss += `@font-face {font-family:SNTCHCapture;font-weight:${weight};src:url(data:font/ttf;base64,${font.toString('base64')})}`;
    }
    await page.addStyleTag({ content: fontCss + `
      body{padding:0;display:block;background:#ecfdf5;font-family:SNTCHCapture,sans-serif}
      body .screen{font-family:SNTCHCapture,sans-serif}
      .ext,.status,.screen::after{display:none!important}
      .phone{width:370px;height:780px;transform:none;padding:0;border-radius:0;box-shadow:none}
      .screen{border-radius:0}
    ` });
    const measures = {};
    const mappedCaptures = new Set();
    for (const [id, entry] of Object.entries(mapping)) {
      if (!entry.reference) continue;
      try {
        measures[id] = await page.evaluate(async reference => {
          const [view, role = '', state = '', sheet = '', variant = ''] = reference.split('/');
          const teacher = { role:'teacher', name:'Ana Cruz', user:'anacruz', tid:'T-100', dept:'Science' };
          const student = { role:'student', name:'Ana Cruz', user:'anacruz', grade:'9', section:'A' };
          const empty = variant === 'empty';
          Object.assign(D, {
            profiles: state === 'empty' ? [] : [teacher,student],
            classes: empty ? [] : [{name:'Grade 9 Science', code:'254H',members:[{name:student.name,status:'approved'}],auto:false}],
            acts: empty ? [] : [{id:'fixture',title:'Photosynthesis check',subject:'Science',duration:10,assigned:'254H',
              qs:[{id:'one',text:'Which organelle performs photosynthesis?',type:'Multiple choice',opts:['Chloroplast','Nucleus'],key:['Chloroplast'],pts:1}]}],
            subs: [], notes: [],
          });
          Object.assign(S, {
            role: role || 'student', admin: role === 'admin', user: role === 'teacher' ? teacher : student,
            hw: !empty && ['hardware','device','config','logs','dash'].includes(view) && role !== 'student',
            tab: state || 'home', draft: {}, step: Number(state) || 0, err: state === 'error' ? 'Check your username and passcode.' : '',
            cls:'254H', edit:'fixture', qedit:null, qdraft:null, scan:{role:role || 'student',state:'idle'},
            run:{act:'fixture',i:0,ans:{one:'Chloroplast'}},
          });
          show(view, 'none');
          if (sheet) openSheet(sheet);
          await document.fonts.ready;
          await Promise.all([...document.images].map(image => image.decode().catch(() => {})));
          const origin = document.querySelector('.screen').getBoundingClientRect();
          const selectors = '.top,.h1,.h2,.glass,.btn,input,.row,.dock,.sheet,.mascot,.steps,.qa';
          return [...document.querySelectorAll(selectors)].slice(0, 40).map(element => {
            const r = element.getBoundingClientRect();
            const css = getComputedStyle(element);
            return {
              element: element.tagName.toLowerCase() + (element.className ? '.' + String(element.className).replaceAll(' ', '.') : ''),
              x: +(r.x-origin.x).toFixed(1), y: +(r.y-origin.y).toFixed(1), width: +r.width.toFixed(1), height: +r.height.toFixed(1),
              padding: css.padding, type: `${css.fontWeight} ${css.fontSize}/${css.lineHeight}`, color: css.color, background: css.backgroundColor,
            };
          });
        }, entry.reference);
        await page.locator('.screen').screenshot({ path: path.join(out, `${id}.png`) });
        mappedCaptures.add(id);
      } catch (error) {
        console.warn(id, String(error).split('\n')[0]);
      }
    }
    const previewStates = await page.evaluate(() => VS_ORDER.flatMap(([, ids]) => ids));
    const previewMeasures = {};
    for (const id of previewStates) {
      try {
        previewMeasures[id] = await page.evaluate(state => {
          S.vs = state;
          show('vs', 'none');
          const screen = document.querySelector('.screen');
          const origin = screen.getBoundingClientRect();
          const selectors = '.top,.h1,.h2,.vscard,.vs-h,.vs-t,.list,.row,.btn,input,.pics,.imgslot,.dock';
          return [...screen.querySelectorAll(selectors)].slice(0, 40).map(element => {
            const rect = element.getBoundingClientRect();
            const style = getComputedStyle(element);
            return {
              element: element.tagName.toLowerCase() + (element.className ? '.' + String(element.className).replaceAll(' ', '.') : ''),
              x: +(rect.x - origin.x).toFixed(1),
              y: +(rect.y - origin.y).toFixed(1),
              width: +rect.width.toFixed(1),
              height: +rect.height.toFixed(1),
              type: `${style.fontWeight} ${style.fontSize}/${style.lineHeight}`,
              color: style.color,
              background: style.backgroundColor,
              padding: style.padding,
            };
          });
        }, id);
        await page.locator('.screen').screenshot({ path: path.join(out, `${id}.png`) });
      } catch (error) {
        console.warn(id, String(error).split('\n')[0]);
      }
    }
    await writeFile(
      path.join(out, 'measurements.json'),
      JSON.stringify({ mappedScreens: measures, finalReferenceStates: previewMeasures }, null, 2),
    );
    console.log(
      `Captured ${mappedCaptures.size}/${Object.keys(mapping).filter(id => mapping[id].reference).length} mapped screens and ` +
      `${Object.keys(previewMeasures).length}/${previewStates.length} final-reference states`,
    );
  } finally {
    await browser.close();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
