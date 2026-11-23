// Alternate architecture: a logical GPIO map, never a claim about the user's carrier.
(() => {
  'use strict';
  const $=id=>document.getElementById(id), svg=$('solo-diagram'), cfg=SNTCH_CONFIG.solo;
  const {half}=SNTCH_BREADBOARDS.solo;
  const palette={spi:'#36cf9c',data:'#e8ce75',cs:'#d394f0',reset:'#f994bc',button:'#a9dc72',power:'#fbab59',ground:'#c5cdd3'};
  const modes={all:'Full wiring',power:'Power & ground',tft:'TFT',buttons:'Four buttons'};
  const steps=[
    ['power','Verify board and power','Use one half-size board’s verified 3.3 V and GND rails. Bridge a split rail only if needed. USB development board: verify the available 3.3 V current. Bare module: use the external supply and support parts in Version A. Never drive a USB-powered board’s 3V3 pin from another supply.'],
    ['tft','Connect TFT first','Use 3.3 V SPI only after checking VCC, signals and the backlight requirements. Do not connect a pin marked LED to a GPIO. The TFT uses write-only SPI and its own CS.'],
    ['buttons','Connect four buttons','Put all four on the one half-size board. Select the layout that matches your switch pin spacing in Exact breadboard holes. On the same side of the gap, signal and return need different numbered columns; test that they only join when pressed.'],
    ['tft','Upload and test esp32_solo','Use the integrated esp32_solo target. Connect to its Wi-Fi with your phone, open Controller QR, then start a classroom session in the app.']
  ];
  const parts={
    source:{title:'Power source',x:48,y:52,w:275,h:82,fill:'#393b30'},
    esp:{title:'ESP-32U',x:68,y:163,w:260,h:305,fill:'#174d44',
      info:'GPIO numbers are logical, not header positions. Verify your development board exposes these pins. A bare module needs a carrier, EN/BOOT network, external 2.4 GHz antenna and regulated 3.3 V.'},
    tft:{title:'1.8 TFT SPI 128x160 v1.1',x:704,y:126,w:250,h:165,fill:'#2a624d',
      info:'Verify actual 3.3 V VCC and 3.3 V SPI, header labels and LED requirements. SCL/SDA may mean SPI SCK/MOSI on this breakout. LED is not a GPIO signal. Don’t assume its pin order.'},
    rail:{title:'Half-size breadboard',...half,
      info:'This is the only breadboard. UP, DOWN, MENU and SELECT all return to the − GND rail. Use the + 3.3 V rail only for verified peripherals. Measure continuity first: some half-size boards have split rails.'}
  };
  function element(tag,text) {const n=document.createElement(tag);if(text!==undefined)n.textContent=text;return n;}
  function make(tag,attrs,parent,text) {
    const n=document.createElementNS('http://www.w3.org/2000/svg',tag);
    for(const [k,v] of Object.entries(attrs)) n.setAttribute(k,v);
    if(text!==undefined)n.textContent=text;
    parent.append(n);return n;
  }
  const rectangle=(g,x,y,w,h,fill,stroke='none',cls='')=>make('rect',{x,y,width:w,height:h,rx:8,fill,stroke,class:cls},g);
  const text=(g,x,y,str,size=11,color='#e3f4ed',anchor='start')=>make('text',{
    x,y,fill:color,'text-anchor':anchor,'font-size':size,'font-family':'ui-monospace,monospace'},g,str);
  const circle=(g,x,y,r,fill,stroke)=>make('circle',{cx:x,cy:y,r,fill,stroke},g);
  function action(node,label,fn) {
    node.setAttribute('role','button');node.setAttribute('tabindex','0');node.setAttribute('aria-label',label);
    node.onclick=fn;
    node.addEventListener('keydown',e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();fn();}});
  }
  function label(c,id,x,y,name,mark='right') {
    const p={c,x,y,name,mark}; pins[`${c}.${id}`]=p;return `${c}.${id}`;
  }
  function wire(id,from,to,group,color,signal,info,via=[],form=null) {
    wires.push({id,from,to,group,color,signal,info,via,form,optional:form==='led'||form==='split',
      level:color==='ground'?'GND':'3.3 V'});
  }
  const pins={}, wires=[], keyPlacements=[];
  const buttonColumns=[4,10,16,21];
  const buttonReturns=[6,12,18,22];
  const footprints={compact2:2,compact1:1,across:0};
  const footprint=()=>$('solo-footprint').value;
  const hostKeys=['SCK','MOSI','TFT_CS','TFT_DC','TFT_RESET','UP','DOWN','MENU','SELECT'];
  hostKeys.forEach((k,i)=>label('esp',k,327,187+i*25,`GPIO${cfg[k]} · ${k.replaceAll('_',' ')}`,'left'));
  label('esp','GND',112,468,'GND','above');
  label('esp','VCC',234,468,'3V3','above');
  label('source','V',49,101,'3V3 OUT','right');
  label('source','G',49,123,'GND','right');
  const rail=(id,i,gnd)=>label('rail',id,half.railCol(i),gnd?half.gnd:half.vcc,
    `${gnd?'−':'+'}${i+1} (${gnd?'GND':'3V3'})`,'none');
  const host3V3=rail('host-power',4,false);
  wire('esp-gnd','esp.GND',rail('esp-gnd',1,true),'power','ground','ESP32 ground',
    'Join the ESP32 ground to the half-size board ground rail.',[[112,half.gnd]]);
  wire('dev-power','esp.VCC',host3V3,'power','power','3V3 output → rail',
    'USB development board only: use a documented 3.3 V output if its regulator can supply all attached peripherals. USB feeds the board; do not feed this pin from another supply.',[[234,half.vcc]],'dev');
  wire('bare-power',host3V3,'esp.VCC','power','power','Rail → bare ESP-32U',
    'Use a separate regulated 3.3 V supply able to deliver ≥500 mA to the ESP32 plus peripherals. Bare module or verified 3.3 V-input carrier only.',[[234,half.vcc]],'bare');
  wire('reg-3v3','source.V',rail('external-power',3,false),'power','power','External 3V3 output',
    'Bare-module profile only. Measure the regulated 3.3 V rail and check it under load.',
    [[24,101],[24,750],[half.railCol(3),750]],'bare');
  wire('reg-gnd','source.G',rail('external-gnd',0,true),'power','ground','External supply ground',
    'Ground reference for the bare-module profile.',[[38,123],[38,half.gnd-12],[half.railCol(0),half.gnd-12]],'bare');
  for(const gnd of [false,true]) {
    const kind=gnd?'ground':'power', y=gnd?half.gnd:half.vcc, sign=gnd?'−':'+';
    wire(`bridge-${kind}`,rail(`bridge-${kind}-left`,8,gnd),rail(`bridge-${kind}-right`,16,gnd),
      'power',kind,`${sign} rail midpoint bridge`, 'Use only after verifying the two halves of this rail are isolated.',
      [[half.railCol(8),y+7],[half.railCol(16),y+7]],'split');
  }
  for(const [i,[key,signal,color,info]] of [
    ['SCK','SCK / SCL','spi','GPIO drives SPI clock.'],
    ['MOSI','MOSI / SDA','data','GPIO drives TFT data in. Verify the TFT pin is SPI MOSI, not I²C SDA.'],
    ['TFT_CS','CS','cs','Active-low TFT chip select. The firmware sets it high before starting SPI.'],
    ['TFT_DC','DC / RS','spi','Data/command selection.'],
    ['TFT_RESET','RST / RESET','reset','Active-low TFT reset.']
  ].entries()) {
    const y=153+23*i, from=`esp.${key}`, to=label('tft',key,704,y,signal), col=477+i*28;
    wire(`tft-${key}`,from,to,'tft',color,signal,info,[[col,pins[from].y],[col,y]]);
  }
  const panelVcc=label('tft','VCC',869,291,'VCC','above'),panelGnd=label('tft','GND',834,291,'GND','above');
  const pv=rail('tft-pv',18,false),pg=rail('tft-pg',19,true);
  wire('tft-vcc',pv,panelVcc,'tft','power','VCC (conditional)',
    'Regulated 3.3 V only after verifying the breakout accepts it. Never assume VCC is 5 V tolerant.',
    [[pins[pv].x,729],[1033,729],[1033,304],[869,304]]);
  wire('tft-gnd',panelGnd,pg,'tft','ground','Ground','Use the half-size board’s common GND rail.',
    [[834,299],[1017,299],[1017,754],[pins[pg].x,754]]);
  const ledPin=label('tft','LED',922,291,'LED?','above'), ledPower=rail('led-feed',21,false);
  wire('tft-led',ledPower,ledPin,'tft','power','Backlight 3.3 V (conditional)',
    'Only for a separate LED/BL supply pin explicitly rated for direct 3.3 V with current limiting on the breakout. Otherwise omit and follow the module’s backlight specification. This is not connected to a GPIO.',
    [[pins[ledPower].x,716],[1062,716],[1062,312],[922,312]],'led');
  for(const [i,key] of ['UP','DOWN','MENU','SELECT'].entries()) {
    const col=buttonColumns[i], x=half.col(col-1), host=`esp.${key}`;
    const feed=rail(`${key}-return`,buttonReturns[i]-1,true);
    for(const [layout,delta] of Object.entries(footprints)) {
      const id=key.toLowerCase()+(layout==='compact2'?'':`-${layout}`);
      const acc=col+delta, rx=half.col(acc-1), y1=half.top[4], y2=delta?y1:half.bottom[0];
      const w=28,h=26, cx=(x+rx)/2, y=delta?y1-33:(y1+y2-h)/2;
      const first=`E${col}`,second=delta?`E${acc}`:`F${col}`, retHole=delta?`A${acc}`:`J${col}`;
      parts[id]={title:key,x:cx-w/2,y,w,h,fill:'#395d4d',contacts:[[x,y1],[rx,y2]],first,second,
        info:`GPIO${cfg[key]} → A${col}. Place the normally open contacts in ${first} and ${second}, then jumper ${retHole} to −${buttonReturns[i]}. Never land both contacts in the same connected strip.`};
      const input=label(id,'IN',x,half.top[0],`Half-size A${col}`,'none');
      const ret=label(id,'GND',rx,delta?half.top[0]:half.bottom[4],`Half-size ${retHole}`,'none');
      const laneX=341+10*i, laneY=414+8*i;
      wire(`key-${id}`,host,input,'buttons','button',key,parts[id].info,
        [[laneX,pins[host].y],[laneX,laneY],[x,laneY]],layout);
      const low=half.bottom[4]+10, bendX=delta?rx+8:rx;
      wire(`return-${id}`,ret,feed,'buttons','ground',`${key} return`,
        `Jumper the return strip ${retHole} to common GND at −${buttonReturns[i]}.`,
        [[bendX,pins[ret].y],[bendX,low],[pins[feed].x,low]],layout);
      keyPlacements.push({id,key,gpio:cfg[key],col,first,second,retHole,railHole:buttonReturns[i],layout});
    }
  }

  let mode='all', chosen='', part='', hover='';
  const body=$('solo-connections'), boardNodes={}, pinNodes={}, wireNodes={}, rows={};
  const defs=make('defs',{},svg), grid=make('pattern',{id:'solo-grid',width:20,height:20,patternUnits:'userSpaceOnUse'},defs);
  make('path',{d:'M20 0H0V20',fill:'none',stroke:'#293d47','stroke-width':.7},grid);
  make('rect',{width:1080,height:779,fill:'url(#solo-grid)'},svg);
  text(svg,29,25,'VERSION B · LOGICAL GPIO MAP · NOT CARRIER HEADER ORDER',12,'#9cbcaf');
  const boardLayer=make('g',{},svg), wireLayer=make('g',{},svg), pinLayer=make('g',{},svg);
  let sourceCopy;
  for(const [id,p] of Object.entries(parts)) {
    const {x,y,w,h,fill}=p, g=make('g',{class:'component','data-solo-part':id},boardLayer);
    boardNodes[id]=g;
    action(g,p.title,()=>{part=part===id?'':id;chosen=hover='';focus();});
    if(id==='rail') {
      SNTCH_BREADBOARDS.draw(g,half,[],buttonColumns.flatMap(col=>[col-1,col,col+1]));
      continue;
    }
    if(p.contacts) {
      const [[a,e],[b,f]]=p.contacts, cx=x+w/2, same=e===f;
      make('path',{d:`M${a},${e}V${same?y+h:y}H${same?cx-9:cx} M${b},${f}V${y+h}H${same?cx+9:cx}`,
        fill:'none',stroke:'#567d63','stroke-width':2},g);
      circle(g,a,e,3,'#abc995','#335747'); circle(g,b,f,3,'#b5c4c8','#335747');
      make('title',{},g,`Small ${p.title} pushbutton · contacts ${p.first} and ${p.second} · verify pin spacing`);
    }
    rectangle(g,x,y,w,h,fill,'#71978b','outline');
    if(id==='source') {
      text(g,x+12,y+21,p.title,15);
      sourceCopy=text(g,x+111,y+49,'SELECT BOARD FORM →',11,'#ffdb9e');
    } else if(id==='esp') {
      rectangle(g,x+23,y+32,111,154,'#708488','#c1d2ce');
      text(g,x+78,y+65,'ESP-32U',17,'#111d20','middle');
      text(g,x+78,y+92,'3.3 V GPIO',10,'#111d20','middle');
      circle(g,x+77,y+123,8,'#263d3c','#d9b575');
      text(g,x+78,y+151,'RF PORT',9,'#142a25','middle');
      text(g,x+21,y+222,'WIFI + TFT + BUTTONS',10);
    } else if(id==='tft') {
      text(g,x+125,y+17,p.title,13,'#edf6f3','middle');
      rectangle(g,x+122,y+38,112,98,'#111921','#78a394');
      make('image',{href:'mascot.svg',x:x+147,y:y+51,width:63,height:65},g);
    } else {
      circle(g,x+w/2,y+h/2,8,p.title==='SELECT'?'#378969':'#203b31','#a1c4b1');
      if(p.contacts[0][1]===p.contacts[1][1])
        text(g,x+w/2,half.y+121,p.title,9,'#253d33','middle');
      else text(g,x+w+5,y+h/2+4,p.title,9,'#253d33');
    }
  }
  const endpoint=id=>`${parts[pins[id].c].title} / ${pins[id].name}`;
  const statusBadge=s=>{
    const el=element('span',s);el.className=`badge ${s}`;return el;
  };
  for(const w of wires) {
    const g=make('g',{class:'wire','data-solo-wire':w.id},wireLayer);
    wireNodes[w.id]=g;
    const a=pins[w.from],b=pins[w.to];
    const d=`M${a.x},${a.y}`+[...w.via,[b.x,b.y]].map(([x,y])=>`L${x},${y}`).join('');
    make('path',{class:'lead',d,stroke:palette[w.color],'stroke-dasharray':w.optional?'6 5':'none'},g);
    make('path',{class:'hit',d},g);
    make('title',{},g,`${endpoint(w.from)} → ${endpoint(w.to)}`);
    action(g,w.signal,()=>pick(w.id));
    g.addEventListener('mouseenter',()=>{hover=w.id;focus();});
    g.addEventListener('mouseleave',()=>{hover='';focus();});
  }
  for(const [id,p] of Object.entries(pins)) {
    const n=make('g',{class:'pin'},pinLayer);
    pinNodes[id]=n;
    circle(n,p.x,p.y,4,'#17252b','#d6e5dc');
    if(p.mark!=='none') {
      const dx=p.mark==='left'?-9:p.mark==='right'?9:0;
      const dy=p.mark==='above'?-7:p.mark==='below'?12:4;
      text(n,p.x+dx,p.y+dy,p.name,p.c==='esp'?10:9,'#e3f4ed',dx<0?'end':dx?'start':'middle');
    }
    n.onclick=()=>{
      const ws=visible().filter(w=>w.from===id||w.to===id);
      if(ws.length===1) pick(ws[0].id);
      else {part=p.c;chosen=hover='';focus();}
    };
  }

  const form=()=>$('solo-form').value, tft=()=>$('solo-tft').value;
  const verifiedRail=()=>$('solo-rail').checked;
  function status(w) {
    if(form()==='blocked' || (w.group==='tft'&&tft()==='blocked')) return 'invalid';
    if(!form() || (w.group==='tft'&&tft()!=='ok') ||
       (w.color==='power'&&!verifiedRail())) return 'unverified';
    return 'proposed';
  }
  function visible() {
    const optionOn={split:$('solo-split').checked,led:$('solo-led').checked,
      compact2:footprint()==='compact2',compact1:footprint()==='compact1',across:footprint()==='across'};
    return wires.filter(w=>(!w.form||(w.form in optionOn?optionOn[w.form]:w.form===form()))&&(mode==='all'||mode===w.group||
      (mode==='buttons'&&w.id==='esp-gnd')||
      (mode==='power'&&['power','ground'].includes(w.color))));
  }
  function focus() {
    const list=visible(), active=hover||chosen, ids=new Set(list.map(w=>w.id));
    const boardIds=new Set(list.flatMap(w=>[pins[w.from].c,pins[w.to].c]));
    if(mode==='all'||mode==='power')boardIds.add('source');
    const ps=new Set(list.flatMap(w=>[w.from,w.to]));
    const selected=list.find(w=>w.id===active);
    const hits=list.filter(w=>active?w.id===active:part&&(pins[w.from].c===part||pins[w.to].c===part));
    const highlighted=new Set(hits.flatMap(w=>[w.from,w.to]));
    for(const [id,n] of Object.entries(boardNodes)) n.classList.toggle('hidden',!boardIds.has(id));
    for(const [id,n] of Object.entries(pinNodes)) {
      n.style.display=ps.has(id)?'':'none';
      n.classList.toggle('active',highlighted.has(id));
    }
    for(const w of wires) {
      const n=wireNodes[w.id], hit=hits.includes(w);
      n.classList.toggle('hidden',!ids.has(w.id));
      n.classList.toggle('quiet',!!(active||part)&&!hit);
      n.classList.toggle('active',hit);
      n.classList.toggle('blocked',status(w)==='invalid');
      rows[w.id]?.classList.toggle('active',w.id===active);
    }
    const p=parts[part];
    $('solo-inspect-title').textContent=selected?.signal || p?.title || 'Pick a part or wire';
    $('solo-inspect-info').textContent=selected?
      `${endpoint(selected.from)} → ${endpoint(selected.to)} · ${selected.level} · ${status(selected)}. ${selected.info}`:
      part==='source'?steps[0][2]:
      p?.info || 'The ESP32 pin positions are schematic. Match GPIO numbers against the documentation for your board.';
  }
  function pick(id) {chosen=chosen===id?'':id;part=hover='';focus();}
  function refresh() {
    svg.classList.toggle('split-rails',$('solo-split').checked);
    const items=[
      [form(), 'Identify the ESP-32U carrier and check that all shown GPIOs are exposed.',
        'Carrier matches the selected power arrangement; physical wiring still needs measurement.',
        'Do not wire this reference: unsupported carrier or missing GPIOs.'],
      [tft(),'TFT supply, SPI and LED requirements still need verification.',
        'TFT requirements marked verified. No 5 V TFT signals in this design.',
        'The selected TFT cannot use the 3.3 V reference wiring.'],
      [verifiedRail()?'ok':'','Check regulator capacity with all intended loads; verify 3.3 V under load.',
        'Supply capacity marked verified. Never tie together two powered 3.3 V sources.','']
    ];
    $('solo-checks').replaceChildren(...items.map(([v,unknown,good,bad])=>{
      const li=element('li');
      li.append(statusBadge(v==='blocked'?'invalid':v?'confirmed':'unverified'),
        document.createTextNode(` ${v==='blocked'?bad:v?good:unknown}`));
      return li;
    }));
    sourceCopy.textContent=form()==='bare'?'EXTERNAL REGULATED 3.3 V':form()==='dev'?'USB → ONBOARD REGULATOR':'SELECT BOARD FORM →';
    const list=visible();
    $('solo-wire-count').textContent=`· ${list.length} segments`;
    for(const id of Object.keys(rows)) delete rows[id];
    body.replaceChildren(...list.map(w=>{
      const row=element('tr');row.dataset.soloWire=w.id;rows[w.id]=row;
      const pinSelect=element('button',endpoint(w.from));
      pinSelect.onclick=e=>{e.stopPropagation();pick(w.id);};
      for(const cell of [pinSelect,endpoint(w.to),w.signal,w.level,statusBadge(status(w))]) {
        const td=element('td');td.append(cell);row.append(td);
      }
      row.onclick=()=>pick(w.id);
      return row;
    }));
    focus();
  }
  function view(key,step=-1) {
    mode=key;part=chosen=hover='';
    for(const n of $('solo-modes').children)n.setAttribute('aria-pressed',n.dataset.mode===key);
    $('solo-steps').querySelectorAll('button').forEach((n,i)=>n.setAttribute('aria-pressed',step===i));
    $('solo-step-info').textContent=steps[step]?.[2]||'Start with power and ground, then connect the TFT and four buttons.';
    refresh();
  }
  for(const [k,name] of Object.entries(modes)) {
    const b=element('button',name);b.dataset.mode=k;b.onclick=()=>view(k);$('solo-modes').append(b);
  }
  steps.forEach(([k,name],i)=>{
    const li=element('li'),b=element('button',name);
    b.onclick=()=>view(k,i);li.append(b);$('solo-steps').append(li);
  });
  function showKeyPlacements() {
    $('solo-placement-keys').replaceChildren(...keyPlacements.filter(k=>k.layout===footprint()).map(k=>{
      const {id,key,gpio,col,first,second,retHole,railHole}=k, row=element('tr'), b=element('button',`${key} · Half-size`);
      b.onclick=()=>{view('buttons');part=id;focus();$('solo-diagram').scrollIntoView({block:'nearest'});};
      for(const item of [b,`GPIO${gpio} → A${col}`,`${first} and ${second}`,`${retHole} → −${railHole}`]) {
        const td=element('td');td.append(item);row.append(td);
      }
      return row;
    }));
  }
  $('solo-footprint').onchange=()=>{part=chosen=hover='';showKeyPlacements();refresh();};
  for(const [id,side,condition] of [
    ['reg-3v3','to','Bare profile only: dedicated regulator positive'],
    ['reg-gnd','to','Bare profile only: dedicated regulator return'],
    ['esp-gnd','to','Both profiles: ESP32 ground'],
    ['dev-power','to','USB board: documented 3V3 OUT, sufficient regulator capacity'],
    ['bare-power','from','Bare module: feed verified 3V3 IN; do not also use USB power'],
    ['tft-vcc','from','Only after verifying TFT VCC accepts 3.3 V'],
    ['tft-gnd','to','TFT ground'],
    ['tft-led','from','Optional: only for a separate LED/BL power input rated for direct 3.3 V with onboard current limiting']
  ]) {
    const w=wires.find(w=>w.id===id), row=element('tr');
    for(const item of [w.signal,pins[w[side]].name,condition])row.append(element('td',item));
    $('solo-placement-power').append(row);
  }
  for(const id of ['solo-form','solo-tft','solo-rail','solo-split','solo-led']) $(id).addEventListener('change',refresh);
  function architecture() {
    const solo=location.hash!=='#dual-controller';
    $('dual-build').hidden=solo; $('solo-build').hidden=!solo;
    $('choose-dual').setAttribute('aria-pressed',!solo);$('choose-solo').setAttribute('aria-pressed',solo);
  }
  $('choose-dual').onclick=()=>{location.hash='dual-controller';architecture();};
  $('choose-solo').onclick=()=>{location.hash='esp32-only';architecture();};
  window.addEventListener('hashchange',architecture);
  showKeyPlacements();view('all');architecture();
})();
