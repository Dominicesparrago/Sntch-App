/* Geometry and netlist. Controller pin numbers come from config.js. */
const SNTCH_WIRING = (() => {
  const {uno,esp}=SNTCH_CONFIG;
  const boards=SNTCH_BREADBOARDS.dual;
  const colors={ground:['#c5cdd3','Gray'],p5:['#f27778','Red'],p3:['#fbab59','Orange'],
    clock:['#36cf9c','Mint'],data:['#f2d379','Yellow'],cs:['#d394f0','Lilac'],
    dc:['#64e1db','Teal'],rst:['#f994bc','Pink'],tx:['#6cb6f2','Blue'],rx:['#e1abff','Violet'],
    button:['#a9dc72','Lime'],boot:['#93adcb','Slate']};
  const parts={}, pins={}, wires=[];
  function part(id,title,x,y,w,h,role,power) {
    parts[id]={id,title,x,y,w,h,role,power};
  }
  function pin(c,id,label,x,y,kind='passive',v=0,align='start',dy=4,allowed=true) {
    pins[`${c}.${id}`]={key:`${c}.${id}`,c,id,label,x,y,kind,v,align,dy,allowed};
  }
  function wire(id,from,to,signal,volts,color,step,groups,notes,via=[],option='',local=false) {
    if(!pins[from]||!pins[to]) throw Error(`Unknown endpoint: ${from} → ${to}`);
    wires.push({id,from,to,signal,volts,color,step,groups,notes,via,option,local});
  }
  part('uno','Arduino Board Model UNO R3',59,137,337,271,'TFT, mascot, menus, button debounce and holds; UART requester.','Power through USB-B. Its 5V header feeds only U2 VCCB in this design; never feed ESP32 from UNO 3.3V.');
  part('lvc','U1 · SN74LVC244A',507,133,184,200,'Converts UNO SPI/control and UART TX to 3.3 V. Both active-low OE pins grounded.','3.3 V at VCC. Use an SOIC/TSSOP adapter matching the purchased package; 100 nF at VCC/GND.');
  part('tft','1.8 TFT SPI 128x160 v1.1',770,119,212,223,'128×160 panel used at 160×128 in landscape. The firmware is set to ST7735 BLACKTAB; confirm your driver and init tab. Pins show signal names and common aliases, not a verified header order.','Check the actual VCC rating and LED pin before connecting. An LED power pin is not the optional BL_EN logic input.');
  part('esp','ESP-32U',1083,125,179,285,'On-hand marking: ESP-32U. The drawing is for a bare ESP32-WROOM-32U on an interposer, not a confirmed development-board header layout. GPIO16/RX2 and GPIO17/TX2 are usable only if exposed on your board.','For the bare WROOM-32U: 3.3 V nominal, ≥500 mA available to the module, and a compatible external 2.4 GHz antenna before running Wi-Fi. A bare module has no USB or regulator.');
  part('upshift','U2 · SN74LVC1T45',742,365,204,119,'Up-shifts ESP32 TX2. DIR = VCCA selects A→B. A receives 3.3 V; B drives UNO RX at 5 V.','VCCA 3.3 V; VCCB 5 V from UNO. Use adapter for matching package; 100 nF at each rail.');
  part('support','Carrier boot network',1068,491,253,136,'For the bare reference module only. EN: 10 kΩ to 3.3 V, 1 µF to ground, plus momentary RESET to ground. GPIO0: 10 kΩ to 3.3 V, momentary BOOT to ground.','100 nF and ≥10 µF close to module. Carrier bonds pads 1, 15, 38, 39 to GND. Use the antenna placement guidance for the external antenna.');
  part('program','3.3 V USB–UART',1124,657,197,105,'For ESP32 flashing only: TX to pad 34 (RXD0), RX to pad 35 (TXD0). Hold BOOT, pulse RESET, release BOOT; reset normally after upload.','Verified 3.3 V TX/RX levels, shared GND; do not connect adapter VCC or feed a powered-off module.');
  part('reg','Dedicated 3.3 V supply',915,685,166,110,'Use a regulated bench output or a qualified regulator module with input/output capacitors per its manufacturer.','Set and measure 3.3 V before connecting loads. Budget ≥500 mA to the ESP32 plus the display and translators.');
  const partBoard=(id,title,b,role,power)=>part(id,title,b.x,b.y,b.w,b.h,role,power);
  partBoard('bread','Half-size breadboard',boards.half,
    'UP and DOWN sit across the center trench if their legs fit; otherwise use jumpers. Upper and lower groups are isolated. Verify continuity on the power rails; bridge any intended split section.',
    'One regulated 3.3 V rail and one common GND rail. The mini board only receives GND. Keep the ESP32 supply path short and check it under load.');
  partBoard('mini','Mini breadboard',boards.mini,
    'MENU and SELECT use separate inputs. Bring both switch returns and the half-board GND jumper to three different holes in the same shaded lower five-hole strip (illustrated column 8).',
    'No power rail assumed. No positive supply jumper is needed for these switches.');
  const ds={};
  for(const [i,n] of [13,12,11,10,9,8,7,6,5,4,3,2,1,0].entries()) {
    ds[n]=127+i*17;
    const key=({[uno.TFT_SCK]:'SCK',[uno.TFT_MOSI]:'MOSI',[uno.TFT_CS]:'CS',[uno.TFT_DC]:'D/C',[uno.TFT_RESET]:'RST'})[n];
    pin('uno',`D${n}`,`D${n}${key?' '+key:''}`,ds[n],151,key||n===uno.BACKLIGHT?'out':'io',5,'vertical',0,
      ![0,1,7,12].includes(n));
  }
  for(let i=0;i<6;i++) pin('uno',`A${i}`,`A${i}${`A${i}`===uno.UART_RX?' RX':`A${i}`===uno.UART_TX?' TX':''}`,
    282+i*17,390,`A${i}`===uno.UART_TX?'tx':`A${i}`===uno.UART_RX?'rx':'io',5,'vertical-bottom',0,i<2);
  pin('uno','5V','5V out',178,390,'supply',5,'middle',-10);
  pin('uno','GND','GND',222,390,'ground',0,'middle',-10);
  const spi=[
    ['sck',uno.TFT_SCK,'SCK',2,18,'clock'],['mosi',uno.TFT_MOSI,'MOSI',4,16,'data'],
    ['cs',uno.TFT_CS,'CS',6,14,'cs'],['dc',uno.TFT_DC,'DC',8,12,'dc'],
    ['reset',uno.TFT_RESET,'RST',11,9,'rst'],['uart',uno.UART_TX,'RX2',13,7,'tx'],
    ['bl',uno.BACKLIGHT,'BL_EN',15,5,'rst']];
  spi.forEach(([id,n,label,a,b,color],i)=>{
    pin('lvc',`A${i}`,`A · ${a}`,510,168+i*20,'in',5);
    pin('lvc',`Y${i}`,`Y · ${b}`,688,168+i*20,'out',3.3,'end');
    const opt=id==='bl'?'bl':'', isUart=id==='uart', group=isUart?['uart']:['tft'], step=isUart?5:3;
    const lead=typeof n==='number'?`D${n}`:n;
    wire(`${id}a`,`uno.${lead}`,`lvc.A${i}`,isUart?'UNO TX → U1':label,5,color,step,group,
      opt?'Optional logic EN only; hard-tie U1 pad 15 low instead if unused.':'Use 5 V-tolerant U1 input; never bypass the buffer.',
      isUart?[[424,441],[478,441],[478,168+i*20]]:[[ds[n],54+i*8],[459+i*6,54+i*8],[459+i*6,168+i*20]],opt);
    const py=168+i*20;
    if (!isUart) {
      const ty=147+(i===6?5:i)*22;
      const legend={SCK:'SCK/SCL',MOSI:'MOSI/SDA',DC:'DC/RS',BL_EN:'BL_EN?'};
      pin('tft',label,legend[label]??label,772,ty,'in',3.3);
      wire(`${id}b`,`lvc.Y${i}`,`tft.${label}`,label,3.3,color,step,group,
        opt?'Only an active-high logic input. Do not drive LED+/LED− here.':'Keep short. Verify the breakout pin marked MOSI (sometimes SDA) is SPI data in.',[[714+i*5,py],[714+i*5,ty]],opt);
    }
  });
  pin('lvc','VCC','VCC · 20',546,332,'power',3.3,'middle',-9);
  pin('lvc','GND','GND · 10',608,332,'ground',0,'middle',-9);
  pin('lvc','OE1','/OE1 · 1',648,332,'in',3.3,'middle',14);
  pin('lvc','OE2','/OE2 · 19',690,332,'in',3.3,'middle',14);
  pin('lvc','UNUSED','A8 · 17',511,319,'in',3.3,'start',-6);
  pin('tft','VCC','VCC ?',772,290,'power',3.3);
  pin('tft','GND','GND',772,316,'ground');
  const left=['GND','3V3','EN','SENSOR_VP','SENSOR_VN','IO34','IO35','IO32','IO33','IO25','IO26','IO27','IO14','IO12'];
  const right=['GND','IO23','IO22','U0TXD','U0RXD','IO21','NC','IO19','IO18','IO5','IO17','IO16','IO4','IO0'];
  for(const [side, list] of [[0,left],[1,right]]) list.forEach((label,i)=>{
    const n=side?38-i:i+1;
    const kind=label==='GND'?'ground':label==='3V3'?'power':
      label===`IO${esp.UART_RX}`||label==='U0RXD'?'rx':label===`IO${esp.UART_TX}`||label==='U0TXD'?'tx':
      label==='EN'||label==='IO0'?'in':'io';
    pin('esp',String(n),`${n} ${label}`,side?1261:1084,176+i*15.3,kind,kind==='ground'?0:3.3,side?'end':'start',3,
      [1,2,3,15,25,27,28,34,35,38].includes(n));
  });
  ['GND','IO13','SD2','SD3','CMD','CLK','SD0','SD1','IO15','IO2'].forEach((label,i)=>
    pin('esp',String(15+i),`${i+15} ${label}`,1094+i*17,407,i===0?'ground':'io',i===0?0:3.3,'vertical-bottom',0,i===0));
  pin('esp','39','39 GND EP',1174,318,'ground',0,'middle',-9);
  const espPad=n=>Object.values(pins).find(p=>p.c==='esp'&&p.label.endsWith(` IO${n}`)).key;
  wire('uartb','lvc.Y5',espPad(esp.UART_RX),'UNO TX → ESP RX2',3.3,'tx',5,['uart'],
    'UART2 receive. The wire leaves U1 at 3.3 V.',[[723,268],[723,82],[1329,82],[1329,pins[espPad(esp.UART_RX)].y]]);
  pin('upshift','A','A',944,392,'in',3.3,'end');
  pin('upshift','B','B',743,392,'out',5);
  pin('upshift','GND','GND',777,482,'ground',0,'middle',-10);
  pin('upshift','VCCA','VCCA',830,482,'power',3.3,'middle',-10);
  pin('upshift','DIR','DIR',884,482,'in',3.3,'middle',-10);
  pin('upshift','VCCB','VCCB',743,444,'power',5);
  wire('uartrxa',espPad(esp.UART_TX),'upshift.A','ESP TX2 → U2 A',3.3,'rx',5,['uart'],
    'Do not rely on a borderline 3.3 V high into the UNO. DIR tied to VCCA.',[[1305,pins[espPad(esp.UART_TX)].y],[1305,434],[986,434],[986,392]]);
  wire('uartrxb','upshift.B',`uno.${uno.UART_RX}`,'U2 B → UNO RX',5,'rx',5,['uart'],
    'Use A0 SoftwareSerial RX; leave UNO D0/D1 free for USB.',[[710,392],[710,423],[282+17*Number(uno.UART_RX.slice(1)),423]]);
  const half=boards.half, mini=boards.mini;
  const g=(id,i)=>pin('bread',id,`GND rail hole ${i+1}`,half.railCol(i),half.gnd,'ground',0,'middle',0);
  const v=(id,i)=>pin('bread',id,`3V3 rail hole ${i+1}`,half.railCol(i),half.vcc,'supply',3.3,'middle',0);
  const gx=id=>pins[`bread.${id}`].x;
  for(const [id,i] of [['HUB_MENU',1],['HUB_SELECT',2],['HUB_FEED',3]]) {
    pin('mini',id,`Lower strip ${mini.groundStrip+1} · hole ${i+1}`,mini.col(mini.groundStrip),mini.bottom[i],'ground',0);
  }
  g('GMINI',23);
  wire('gmini','bread.GMINI','mini.HUB_FEED','Half-size GND → mini ground strip',0,'ground',1,['buttons','power'],
    'Only a GND link. Use the same five-hole lower strip as the MENU and SELECT returns, not the top bank or a neighboring numbered strip.',
    [[gx('GMINI'),761],[mini.col(mini.groundStrip),752]]);
  for (const [i,key] of ['UP','DOWN','MENU','SELECT'].entries()) {
    const onMini=i>=2, b=onMini?mini:half, col=[7,19,2,11][i];
    const x=b.col(col),y=b.top[2],id=key.toLowerCase(),pinName=`D${uno[key]}`;
    part(id,key,x-23,y+5,58,69,`${key} · active-low INPUT_PULLUP on UNO ${pinName}. Use opposite switch sides; verify continuity when unpressed and pressed.`,'Dry contacts only; no separate 5 V jumper.');
    pin(id,'IN','input leg',x,y,'passive',5,'middle',-13);
    pin(id,'RET','return leg',b.col(col+1),b.bottom[1],'passive',0,'middle',16);
    if(!onMini) g(`G${i}`,i===0?7:18);
    wire(`button${i}`,`uno.${pinName}`,`${id}.IN`,key,5,'button',4,['buttons'],
      'Wire to the input-side column; internal pullup, switch closes to ground.',[[ds[uno[key]],107+6*i],[404+14*i,107+6*i],[404+14*i,525+8*i],[x,525+8*i]]);
    const dest=onMini?`mini.HUB_${key}`:`bread.G${i}`;
    wire(`buttonG${i}`,`${id}.RET`,dest,`${key} return`,0,'ground',4,['buttons','power'],
      onMini?'Other switch side → shaded lower GND strip.':'Other switch side → half-size board GND rail.',
      onMini?[[b.col(col+1),mini.bottom[i-1]]]:[[b.col(col+1),752],[gx(`G${i}`),752]]);
  }
  g('GUNO',0); g('GU1',12); g('GOE1',13); g('GOE2',14); g('GA8',15); g('GU2',19); g('GTFT',20); g('GESP',24); g('GSUP',22);
  v('PU1',13); v('PU2',17); v('PDIR',18); v('PTFT',20); v('PESP',24); v('PSUP',23);
  pin('reg','OUT','3V3 OUT',916,724,'supply',3.3);
  pin('reg','GND','GND',916,750,'ground');
  const pg=['power'], gp='Shared ground; make with power off.';
  wire('guno','uno.GND','bread.GUNO','UNO ground',0,'ground',1,pg,gp,[[222,476],[104,476],[104,769]]);
  wire('gsource','reg.GND','bread.GESP','Supply return',0,'ground',1,pg,gp,[[899,750],[899,769]]);
  wire('gu1','lvc.GND','bread.GU1','U1 ground',0,'ground',1,['power','tft','uart'],gp,[[608,452],[482,452],[482,541],[gx('GU1'),541]]);
  wire('oe1','lvc.OE1','bread.GOE1','Enable U1 bank 1',0,'ground',1,['power','tft','uart'],'Active-low; tie to GND.',[[648,461],[497,461],[497,547],[gx('GOE1'),547]]);
  wire('oe2','lvc.OE2','bread.GOE2','Enable U1 bank 2',0,'ground',1,['power','tft','uart'],'Active-low; tie to GND.',[[690,470],[511,470],[511,553],[gx('GOE2'),553]]);
  wire('ua8','lvc.UNUSED','bread.GA8','Unused U1 input',0,'ground',1,['power','tft'],'Tie pad 17 to ground; pad 3 output open. Also tie input pad 15 low if BL not used.',[[478,319],[478,435],[524,435],[524,559],[gx('GA8'),559]]);
  wire('gu2','upshift.GND','bread.GU2','U2 ground',0,'ground',1,['power','uart'],gp,[[777,506],[gx('GU2'),506]]);
  wire('gtft','tft.GND','bread.GTFT','TFT ground',0,'ground',1,['power','tft'],gp,[[751,316],[751,348],[719,348],[719,516],[gx('GTFT'),516]]);
  wire('gesp','esp.1','bread.GSUP','Carrier ground',0,'ground',1,['power','uart'],gp+' Bond pads 15, 38 and exposed pad 39 at carrier.',[[1038,176],[1038,570],[901,570],[901,775],[gx('GSUP'),775]]);
  for (const n of [15,38,39]) wire(`bond${n}`,`esp.${n}`,'esp.1',`Carrier GND pad ${n}`,0,'ground',1,pg,'Local interposer copper, not a dangling jumper. Solder all ground pads.',n===38?[[1275,158],[1072,158],[1072,176]]:n===39?[[1059,318],[1059,176]]:[[1064,pins['esp.15'].y],[1064,176]],'',true);
  wire('p3source','reg.OUT','bread.PESP','Regulated 3.3 V',3.3,'p3',2,pg,'Measure before loading; budget for ESP32 transmit bursts.',[[907,724],[907,787]]);
  wire('p3esp','bread.PSUP','esp.2','ESP32 3V3',3.3,'p3',2,['power','uart'],'Use short, low-resistance supply construction; diagram routes are schematic.',[[896,787],[896,562],[1028,562],[1028,pins['esp.2'].y]]);
  wire('p3u1','bread.PU1','lvc.VCC','U1 VCC',3.3,'p3',2,['power','tft','uart'],'100 nF from VCC to GND at U1.',[[gx('PU1'),579],[534,579],[534,484],[546,484]]);
  wire('p3u2','bread.PU2','upshift.VCCA','U2 VCCA',3.3,'p3',2,['power','uart'],'100 nF near U2 VCCA.',[[gx('PU2'),528],[830,528]]);
  wire('dir','bread.PDIR','upshift.DIR','DIR = A → B',3.3,'p3',2,['power','uart'],'Tie high to VCCA, not 5 V.',[[gx('PDIR'),512],[884,512]]);
  wire('p5u2','uno.5V','upshift.VCCB','U2 VCCB',5,'p5',2,['power','uart'],'5 V from USB-powered UNO, only to U2 VCCB; 100 nF local.',[[178,415],[699,415],[699,444]]);
  wire('p3tft','bread.PTFT','tft.VCC','TFT VCC (conditional)',3.3,'p3',2,['power','tft'],'Do not connect until breakout VCC range has been verified.',[[gx('PTFT'),538],[728,538],[728,290]],'tft');
  pin('support','V','3V3',1071,524,'power',3.3);
  pin('support','G','GND',1071,591,'ground');
  pin('support','EN','EN RC',1318,524,'passive',3.3,'end');
  pin('support','BOOT','BOOT',1318,594,'passive',3.3,'end');
  wire('supv','bread.PESP','support.V','Boot pull-up rail',3.3,'p3',2,pg,'EN and IO0 each use 10 kΩ to this rail.',[[911,787],[911,524]],'',true);
  wire('supg','bread.GESP','support.G','Boot / decoupling return',0,'ground',1,pg,gp,[[889,769],[889,591]],'',true);
  wire('en','support.EN','esp.3','EN / RESET',3.3,'boot',2,pg,'10 kΩ up + 1 µF to GND. Momentary reset shorts EN to GND.',[[1340,524],[1340,103],[1066,103],[1066,pins['esp.3'].y]],'',true);
  wire('boot','support.BOOT','esp.25','GPIO0 / BOOT',3.3,'boot',2,pg,'10 kΩ up; hold low during reset to upload.',[[1352,594],[1352,pins['esp.25'].y]],'',true);
  pin('program','TX','TX',1141,659,'tx',3.3,'middle',17);
  pin('program','RX','RX',1184,659,'rx',3.3,'middle',17);
  pin('program','G','GND',1231,659,'ground',0,'middle',17);
  wire('progtx','program.TX','esp.34','Adapter TX → ESP RX0',3.3,'boot',7,['power'],'Connect during flash only; never use 5 V TTL.',[[1141,641],[1364,641],[1364,pins['esp.34'].y]],'program');
  wire('progrx','esp.35','program.RX','ESP TX0 → adapter RX',3.3,'boot',7,['power'],'Adapter VCC stays disconnected.',[[1376,pins['esp.35'].y],[1376,648],[1184,648]],'program');
  wire('progg','program.G','bread.GESP','Programming return',0,'ground',7,['power'],gp,[[1231,637],[1000,637],[1000,797],[gx('GESP'),797]],'program');
  return {parts,pins,wires,colors,boards};
})();
