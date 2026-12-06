#include <Arduino.h>
#include <SD.h>
#include <algorithm>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <utility>

#include "hardware_panel_status.h"
#include "phone_admin_panel.h"
#include "../../phone_admin/runtime_state.h"
#include "sd_storage.h"
#include "sntch/api.hpp"

using namespace panel;
using namespace sntch;
using namespace sntch_fw;
namespace fs = std::filesystem;

static_assert(Width==160 && Height==128 && Rotation==1);

uint32_t fakeNow = 1000;
std::array<uint8_t, 40> pinLevels{}, pinModes{};
bool fakeTftInit = false;
SPIClass SPI;
FakeSerial Serial;
FakeSd SD;

static Json parse(const char* text) {
  Json doc;
  assert(parseJson(text, doc));
  return doc;
}

static unsigned liveActivity(Classroom& room) {
  unsigned item = 0, session = 0;
  assert(room.createActivity(parse(R"({"title":"Activity","target":"9-A"})"), item).ok);
  assert(room.publishItem("activity", item).ok);
  Json request = parse(R"({"refType":"activity"})");
  request.set("refId", Json(static_cast<int>(item)));
  assert(room.createSession(request, fakeNow, session).ok);
  assert(room.sessionAction(session, "start", fakeNow).ok);
  return session;
}

static void activityOfferUsesTypedPayload(Classroom& room) {
  room.setSeed(0x12345678);
  liveActivity(room);
  unsigned session=0, joined=0;
  std::string code;
  assert(room.liveActivityQr(fakeNow,false,session,code,joined).ok);

  PanelOffers offers;
  offers.seed(0x87654321);
  assert(offers.refresh(room,fakeNow,true,"192.168.4.1",1,false,0,0)==0);

  const std::string payload="SNTCHA|"+code;
  uint8_t scratch[qrcodegen_BUFFER_LEN_FOR_VERSION(5)], expected[sizeof scratch];
  assert(qrcodegen_encodeText(payload.c_str(),scratch,expected,
      qrcodegen_Ecc_MEDIUM,1,5,qrcodegen_Mask_AUTO,true));
  const uint8_t side=qrcodegen_getSize(expected);
  assert(offers.size==side);
  for(uint16_t i=0;i<uint16_t(side)*side;++i) {
    const bool expectedDark=qrcodegen_getModule(expected,i%side,i/side);
    const bool actualDark=offers.matrix[i/8]&(0x80>>(i%8));
    assert(actualDark==expectedDark);
  }
}

static void authorizationGatesOperationalState() {
  RuntimeFacts facts;
  facts.hasClassroom=true;
  facts.enrollmentOpen=true;
  facts.activityQrAvailable=true;
  facts.runPhase=RuntimeRunPhase::Answering;
  assert(runtimeState(facts)==RuntimeState::CONTROLLER_PAIRING);
  facts.authenticated=true;
  assert(runtimeState(facts)==RuntimeState::SESSION_QR);
  facts.runRevisionValid=true;
  assert(runtimeState(facts)==RuntimeState::ACTIVITY_QR);
  facts.activityQrAvailable=false;
  assert(runtimeState(facts)==RuntimeState::SESSION_QR);
  facts.authenticated=false;
  assert(runtimeState(facts)==RuntimeState::CONTROLLER_PAIRING);
}

static void authenticationChangesLivePanel(PhoneAdminPanel& panel) {
  MemoryStorage storage, trust;
  constexpr auto fixturePin = "SNTCH928";
  unsigned randomCalls = 0;
  Hardware hardware(storage, trust, "PANEL-HOST", fixturePin,
                    [&] { return std::string(64, 'a' + randomCalls++); },
                    [](const std::string&) { return std::string(64, 'b'); });
  assert(hardware.load(1));
  hardware.tick(fakeNow);

  std::string qr, code;
  auto shown = hardwarePanelStatus(hardware, fakeNow, qr, code, fixturePin);
  panel.poll(shown);
  assert(panel.phase() == PanelPhase::TeacherPairing && panel.displayState().pairingInvitation);
  const auto firstQr = qr;

  Request pair;
  pair.method = "POST";
  pair.path = "/api/v2/pair";
  pair.nowMs = fakeNow;
  pair.body = Json::object().set("profileId", Json::makeString("teacher"))
      .set("installationId", Json::makeString("phone"))
      .set("installationKey", Json::makeString(std::string(64, 'c')))
      .set("pin", Json::makeString(fixturePin))
      .set("invitation", Json::makeString(hardware.invitation())).dump();
  const auto paired = hardware.handle(pair);
  assert(paired.status == 200);
  const auto expiry = parse(paired.body.c_str()).num("expiresInMs");
  assert(expiry > 0);
  shown = hardwarePanelStatus(hardware, fakeNow, qr, code, fixturePin);
  panel.poll(shown);
  assert(panel.phase() == PanelPhase::TeacherConnected && qr.empty() &&
         !panel.displayState().pairingInvitation);

  fakeNow += expiry;
  hardware.tick(fakeNow);
  shown = hardwarePanelStatus(hardware, fakeNow, qr, code, fixturePin);
  panel.poll(shown);
  assert(panel.phase() == PanelPhase::TeacherPairing && !qr.empty() && qr != firstQr &&
         panel.displayState().pairingInvitation && qrSide(panel.displayState().side));
}

static void display(PhoneAdminPanel& panel, Classroom& room) {
  const auto& data = panel.displayState();
  auto tick = [&](bool wifi, bool storage) {
    fakeNow += 300;
    panel.poll(room, wifi, wifi, storage, 1, 0, "192.168.4.1", "SNTCH-EXAM");
  };
  tick(true, true);
  assert(data.kind == 0 && qrSide(data.side));
  const auto session = liveActivity(room);
  tick(true, true);
  assert(data.kind == 1 && qrSide(data.side) && data.code == room.sessions()[0].code);
  const auto second = liveActivity(room);
  tick(true, true);
  assert(data.kind == 0 && qrSide(data.side));
  assert(room.sessionAction(second, "end", fakeNow).ok);
  tick(true, true);
  assert(data.kind == 1 && data.code == room.sessions()[0].code);
  assert(room.sessionAction(session, "pause", fakeNow).ok);
  tick(true, true);
  assert(data.kind == 0 && qrSide(data.side));
  tick(false, true);
  assert(!data.side && data.fault == Offline);
  tick(true, false);
  assert(!data.side && data.fault == panel_ui::StorageUnavailable);
}

using TftFrame = std::array<uint16_t,Width*Height>;

static TftFrame snapshot(const Adafruit_ST7735& tft) {
  TftFrame result{};
  for (unsigned row=0; row<Height; ++row)
    std::copy_n(tft.pixels[row],Width,result.begin()+row*Width);
  return result;
}

static void render(panel_ui::Ui& ui, uint32_t now) {
  for (unsigned row=0; row<Height; ++row) ui.tick(now);
}

static uint16_t midpoint(uint16_t a, uint16_t b) {
  const auto mean=[](unsigned left, unsigned right) { return (left+right+1)/2; };
  return mean(a>>11,b>>11)<<11 |
         mean((a>>5)&63,(b>>5)&63)<<5 |
         mean(a&31,b&31);
}

static void writePreview(const char* path, const std::array<TftFrame,4>& frames) {
  std::ofstream preview(path,std::ios::binary);
  preview << "P6\n" << Width*4 << " " << int(Height) << "\n255\n";
  for (unsigned y=0; y<Height; ++y) {
    for (const auto& frame:frames) {
      for (unsigned x=0; x<Width; ++x) {
        const uint16_t p=frame[y*Width+x];
        preview.put((p>>11)*255/31);
        preview.put(((p>>5)&63)*255/63);
        preview.put((p&31)*255/31);
      }
    }
  }
  assert(preview.good());
}

static void directedTransitions() {
  using namespace panel_ui;
  constexpr unsigned count=sizeof art::faces/sizeof art::faces[0];
  constexpr uint32_t blendStart=2000, interval=55;
  const auto stablePose=[](uint8_t pose,uint32_t time) {
    Data data;
    data.heading="CLASSROOM READY";
    Adafruit_ST7735 display;
    Ui ui(display,data);
    ui.set({FaceView,0,pose},time-art::MorphMs);
    render(ui,time);
    return snapshot(display);
  };
  unsigned transitions=0;
  for(uint8_t source=0;source<count;++source) {
    for(uint8_t target=0;target<count;++target) {
      if(source==target) continue;
      Data data;
      data.heading="CLASSROOM READY";
      Adafruit_ST7735 display;
      Ui ui(display,data);
      ui.set({FaceView,0,source},blendStart-2*art::MorphMs);
      render(ui,blendStart-interval);
      ui.set({FaceView,0,target},blendStart);
      render(ui,blendStart);
      const auto start=ui.hostFrame();
      assert(start.scene.face==target && start.source==source && start.target==target);
      assert(start.faceElapsedMs==0 && snapshot(display)==stablePose(source,blendStart));
      const auto rows=display.rows;
      render(ui,blendStart+interval-1);
      assert(display.rows==rows);
      render(ui,blendStart+interval);
      assert(display.rows==rows+Height);
      assert(ui.hostFrame().faceElapsedMs==interval);
      render(ui,blendStart+art::MorphMs/2);
      assert(ui.hostFrame().faceElapsedMs==art::MorphMs/2);
      render(ui,blendStart+art::MorphMs);
      assert(ui.hostFrame().faceElapsedMs==art::MorphMs);
      assert(snapshot(display)==stablePose(target,blendStart+art::MorphMs));
      ++transitions;
    }
  }
  assert(transitions==132);
  std::puts("All 132 directed expression endpoints and 55 ms idle cadence passed");
}

static void currentDisplay(PhoneAdminPanel& panel) {
  using namespace panel_ui;
  const auto& data=panel.displayState();
  panel.startup(PanelPhase::StorageDisabled);
  assert(panel.phase()==PanelPhase::StorageDisabled &&
         data.heading==nullptr && data.hint==nullptr && data.fault==0);
  panel.startup(PanelPhase::PairingPreview);
  assert(panel.phase()==PanelPhase::PairingPreview && data.preview &&
         qrSide(data.side) && data.fault==0);
  panel.startup(PanelPhase::StorageInit);
  assert(panel.phase()==PanelPhase::StorageInit && std::string(data.heading)=="MOUNTING MICROSD");
  assert(!data.preview);

  PanelStatus wifiSession{PanelPhase::WifiSessionSetup};
  wifiSession.wifiPin="SNTCH928";
  wifiSession.wifiSsid="SNTCH-EXAM";
  panel.poll(wifiSession);
  assert(data.kind==2 && !data.side && !data.fault && std::string(data.code)=="SNTCH928" &&
         std::string(data.wifiPin)=="SNTCH928" && std::string(data.ssid)=="SNTCH-EXAM");
  Adafruit_ST7735 sessionDisplay;
  Data sessionData=data;
  Ui sessionUi(sessionDisplay,sessionData);
  sessionUi.set({QrView,2,Searching},fakeNow-art::SlideMs-100);
  render(sessionUi,fakeNow);
  assert(sessionDisplay.rows > 0);

  PanelStatus status{PanelPhase::TeacherPairing};
  status.qrPayload="sntch:pair:LOCAL-INVITE";
  status.wifiPin="SNTCH928";
  status.wifiSsid="SNTCH-EXAM";
  panel.poll(status);
  assert(data.kind==0 && qrSide(data.side) && qrScale(data.side)>=2 && !*data.code &&
         !data.pairingOnly && data.pairingInvitation && std::string(data.wifiPin)=="SNTCH928" &&
         std::string(data.ssid)=="SNTCH-EXAM");
  const auto originalSide=data.side;
  const auto originalMatrixCrc=crc(data.matrix,qrBytes(data.side));
  for (int i=0; i<32; ++i) {
    fakeNow+=10;
    panel.poll(status);
  }
  assert(data.side==originalSide && crc(data.matrix,qrBytes(data.side))==originalMatrixCrc);
  assert(panel.hostFrame().scene.view==QrView);

  Adafruit_ST7735 qrDisplay;
  Data qrData=data;
  qrData.qrSince=fakeNow-400;
  Ui qrUi(qrDisplay,qrData);
  qrUi.set({QrView,0,Searching},fakeNow-art::SlideMs-100);
  render(qrUi,fakeNow);
  const auto qrFrame=snapshot(qrDisplay);
  assert(qrDisplay.rows==Height);
  const unsigned scale=qrScale(qrData.side);
  const unsigned box=(qrData.side+8U)*scale;
  const unsigned left=(Width-box)/2, top=12;
  assert(left>=4 && left+box<=Width && top>=4 && top+box<=Height);
  for (unsigned row=9;row<12;++row)
    for (unsigned col=0;col<Width;++col)
      assert(qrDisplay.pixels[row][col]==art::bg);
  bool brandInk=false;
  for (unsigned row=1;row<8;++row)
    for (unsigned col=0;col<Width;++col)
      brandInk|=qrDisplay.pixels[row][col]==art::ink;
  assert(brandInk);
  for (unsigned row=0; row<qrData.side+8U; ++row) {
    for (unsigned col=0; col<qrData.side+8U; ++col) {
      const bool quiet=row<4 || col<4 || row>=qrData.side+4U || col>=qrData.side+4U;
      const unsigned k=quiet?0:(row-4)*qrData.side+col-4;
      const bool dark=!quiet && (qrData.matrix[k/8] & (0x80>>(k%8)));
      for (unsigned dy=0;dy<scale;++dy)
        for (unsigned dx=0;dx<scale;++dx)
           assert(qrDisplay.pixels[top+row*scale+dy][left+col*scale+dx]==(dark?art::dark:0xffff));
    }
  }
  const unsigned credentialsTop=top+box+1;
  const auto textBounds=[&](unsigned y,uint16_t color) {
    unsigned minimum=Width,maximum=0;
    for (unsigned row=y;row<y+7;++row)
      for (unsigned col=0;col<Width;++col)
        if (qrDisplay.pixels[row][col]==color) {
          minimum=std::min(minimum,col); maximum=std::max(maximum,col);
        }
    return std::pair<unsigned,unsigned>{minimum,maximum};
  };
  const auto ssidBounds=textBounds(credentialsTop,art::ink);
  const auto labelBounds=textBounds(credentialsTop+8,art::acc);
  const auto pinBounds=textBounds(credentialsTop+16,art::ink);
  const auto [ssidMin,ssidMax]=ssidBounds;
  const auto [labelMin,labelMax]=labelBounds;
  const auto [pinMin,pinMax]=pinBounds;
  assert(pinMin<Width && pinMax<Width && labelMin<Width && labelMax<Width &&
         ssidMin<Width && ssidMax<Width);
  assert(pinMin>=4 && pinMax+4<Width && labelMin>=4 && labelMax+4<Width &&
         ssidMin>=4 && ssidMax+4<Width);
  assert(std::abs(int(pinMin+pinMax)-int(Width-1))<=4);
  assert(std::abs(int(labelMin+labelMax)-int(Width-1))<=4);
  assert(std::abs(int(ssidMin+ssidMax)-int(Width-1))<=4);
  assert(credentialsTop+23<=Height);
  const auto qrRows=qrDisplay.rows;
  render(qrUi,fakeNow+55);
  assert(qrDisplay.rows==qrRows);

  const std::string tooLong(150,'X');
  status.qrPayload=tooLong.c_str();
  panel.poll(status);
  assert(!data.side && data.fault==TooLarge);
  status.qrPayload=nullptr;
  panel.poll(status);
  assert(!data.side && !data.fault);
  PanelStatus pairingOnly{PanelPhase::PairingOnly};
  pairingOnly.qrPayload="sntch://pair/v2/SNTCH-DEMO/invitation";
  pairingOnly.wifiSsid="SNTCH-EXAM";
  pairingOnly.wifiPin="SNTCH928";
  panel.poll(pairingOnly);
  assert(panel.phase()==PanelPhase::PairingOnly && data.pairingOnly &&
         qrSide(data.side) && !data.fault && std::string(data.heading)=="PAIRING ONLY" &&
         std::string(data.ssid)=="SNTCH-EXAM" && std::string(data.wifiPin)=="SNTCH928");
  Adafruit_ST7735 pairingDisplay;
  Data pairingData=data;
  Ui pairingUi(pairingDisplay,pairingData);
  pairingUi.set({QrView,0,Searching},fakeNow-art::SlideMs-100);
  render(pairingUi,fakeNow);
  assert(pairingDisplay.rows>0);
  unsigned wifiPinPixels=0;
  for (unsigned row=67;row<82;++row)
    for (unsigned col=104;col<Width;++col)
      if (pairingDisplay.pixels[row][col]==art::ink) ++wifiPinPixels;
  assert(wifiPinPixels>0);

  status.phase=PanelPhase::TeacherConnected;
  status.qrPayload=nullptr;
  panel.poll(status);
  assert(!data.pairingInvitation && panel.phase()==PanelPhase::TeacherConnected &&
         panel.hostFrame().scene.view==FaceView);
  status.phase=PanelPhase::TeacherPairing;
  status.qrPayload="sntch:pair:NEXT-INVITE";
  panel.poll(status);
  assert(data.pairingInvitation && qrSide(data.side) &&
         std::string(data.wifiPin)=="SNTCH928" &&
         panel.hostFrame().scene.view==QrView);
  assert(data.side!=originalSide || crc(data.matrix,qrBytes(data.side))!=originalMatrixCrc);
  Ui reconnectUi(qrDisplay,data);
  reconnectUi.set({QrView,0,Searching},fakeNow-art::SlideMs-100);
  const auto rowsBeforeReconnect=qrDisplay.rows;
  render(reconnectUi,fakeNow);
  assert(reconnectUi.state().view==QrView && qrDisplay.rows==rowsBeforeReconnect+Height);

  panel.poll({PanelPhase::StudentEnrollment,15,5,10,80,"SNTCH:ENROLL:LOCATOR","SNT-7K29"});
  assert(data.kind==1 && data.side && std::string(data.code)=="SNT-7K29");
  panel.poll({PanelPhase::StudentEnrollment,15,5,10,80,"SNTCH:ENROLL:LOCATOR","1.2.3.4"});
  assert(!*data.code);
  panel.poll({PanelPhase::ActivityDistribution,15,5,10,80});
  assert(!data.side && data.active==5 && data.waiting==10 && data.progress==80 && data.showCounts);
  panel.poll({PanelPhase::StorageError});
  assert(panel.phase()==PanelPhase::StorageError && data.fault==StorageUnavailable &&
         std::string(data.heading)=="STORAGE UNAVAILABLE");
  panel.poll({PanelPhase::HardwareRecovery});
  assert(panel.phase()==PanelPhase::HardwareRecovery &&
         std::string(data.heading)=="SESSION RECOVERY" &&
         std::string(data.hint)=="WAITING FOR TEACHER");
  panel.poll({PanelPhase::SafeShutdown});
  assert(panel.phase()==PanelPhase::SafeShutdown && !data.fault);
  panel.startup(PanelPhase::PowerFault);
  assert(panel.phase()==PanelPhase::PowerFault && !data.side &&
         std::string(data.heading)=="POWER UNSTABLE" && std::string(data.hint)=="WI-FI PAUSED");

  Data artData;
  artData.heading="CLASSROOM READY";
  Adafruit_ST7735 faceDisplay;
  Ui faceUi(faceDisplay,artData);
  faceUi.set({FaceView,0,Idle},1600);
  render(faceUi,1960);
  const auto idle=snapshot(faceDisplay);
  faceUi.set({FaceView,0,Ready},2000);
  render(faceUi,2000);
  assert(snapshot(faceDisplay)==idle);
  render(faceUi,2170);
  const auto midway=snapshot(faceDisplay);
  render(faceUi,2340);
  const auto ready=snapshot(faceDisplay);
  assert(idle!=ready && midway!=idle && midway!=ready);
  for (size_t i=0; i<midway.size(); ++i) assert(midway[i]==midpoint(idle[i],ready[i]));
  faceUi.set({FaceView,0,Active},2400);
  faceUi.set({FaceView,0,panel::Recovery},2470);
  assert(faceUi.state().face==Active);
  render(faceUi,2740);
  assert(faceUi.state().face==panel::Recovery);
  render(faceUi,3400);
  assert(snapshot(faceDisplay)!=ready);
  PhoneAdminPanel rapidPanel;
  fakeNow=1000;
  rapidPanel.begin();
  const auto renderStatus=[&](uint32_t time,PanelPhase phase) {
    fakeNow=time;
    for (unsigned pass=0;pass<Height/8;++pass) rapidPanel.poll({phase});
  };
  renderStatus(1600,PanelPhase::TeacherConnected);
  renderStatus(1670,PanelPhase::ClassroomStandby);
  assert(rapidPanel.hostFrame().target==Ready);
  renderStatus(1700,PanelPhase::TeacherConnected);
  renderStatus(2050,PanelPhase::TeacherConnected);
  assert(rapidPanel.hostFrame().scene.face==Teacher);
  if(const auto path=std::getenv("SNTCH_PANEL_PPM")) writePreview(path,{idle,midway,ready,qrFrame});
}

int main(int argc, char** argv) {
  assert(argc == 2);
  const fs::path mount = argv[1], root = mount / "sntch";
  PhoneAdminPanel panel;
  panel.begin();
  assert(SPI.began && fakeTftInit);
  for (auto pin : {SoloUp, SoloDown, SoloMenu, SoloSelect}) assert(pinModes[pin] == 0);
  currentDisplay(panel);
  authorizationGatesOperationalState();
  authenticationChangesLivePanel(panel);
  directedTransitions();

  SdStorage storage(argv[1]);
  SD.present = false;
  assert(!storage.begin() && !storage.healthy());
  SD.present = true;
  assert(!storage.begin() && !fs::exists(root));
  fs::create_directory(root);
  assert(storage.begin());
  Classroom blank(&storage, "58372649");
  assert(!blank.load() && !storage.exists("/state.json"));
  assert(storage.write("/sntch_pending_init.txt", "SNTCH-PENDING-INIT-V1"));
  Classroom room(&storage, "58372649");
  assert(room.load() && storage.exists("/state.json"));
  display(panel, room);
  activityOfferUsesTypedPayload(room);

  const auto state = root / "state.json";
  // Interruption after the old file was moved but before the replacement.
  fs::rename(state, root / "state.json.sntch-old");
  std::ofstream(root / "state.json.sntch-new") << "partial";
  assert(storage.begin() && !fs::exists(root / "state.json.sntch-new"));
  Classroom reloaded(&storage, "58372649");
  assert(reloaded.load() && reloaded.sessions().size() == 3);

  // Interruption after installing the replacement but before cleanup.
  fs::copy_file(state, root / "state.json.sntch-old");
  assert(storage.begin() && !fs::exists(root / "state.json.sntch-old"));
  assert(storage.writeAtomic("/sub/1.json", "first"));
  assert(storage.writeAtomic("/sub/1.json", "replacement"));
  assert(storage.read("/sub/1.json") == "replacement");

  DeviceInfo device{};
  device.storageTotal = storage.totalBytes();
  device.storageUsed = storage.usedBytes();
  Api api(&reloaded, device);
  Request health;
  health.method = "GET";
  health.path = "/api/health";
  const auto response = api.handle(health);
  const auto report = parse(response.body.c_str());
  assert(response.status == 200 && report.num("storageTotal") == (32ULL << 30));
  assert(report.num("storageUsed") == (3ULL << 30));

  // Failed staging must preserve the current state and stop further writes.
  fs::create_directory(root / "state.json.sntch-new");
  assert(!storage.writeAtomic("/state.json", "replacement") && !storage.healthy());
  assert(!storage.writeAtomic("/sub/1.json", "blocked") && fs::exists(state));
  std::puts("Option C display states, mascot transition, QR pixels, microSD recovery and capacity checks passed");
}
