#include "hardware_bench.h"

#include <SPI.h>
#include <openssl/evp.h>
#include <openssl/hmac.h>
#include <openssl/rand.h>
#include <chrono>
#include <fstream>

uint32_t fakeNow = 0;
std::array<uint8_t,40> pinLevels{}, pinModes{};
bool fakeTftInit = false;
SPIClass SPI;
FakeSerial Serial;

namespace sntch_sim {
using namespace sntch;
using namespace sntch_fw;

namespace {
constexpr Ms StartupMs=1500;
constexpr const char* MockPin="48372659";
constexpr const char* HardwareId="sntch-host";
constexpr const char* FaceNames[]={"Boot","Idle","Searching","Ready","Active","Working",
    "Attention","Teacher","Saved","Complete","Lost","Recovery"};
constexpr const char* PhaseNames[]={"Power on","Booting","Initializing","Hardware check",
    "Mounting microSD","Teacher pairing","Teacher authentication","Teacher connected",
    "Classroom ready","Enrollment open","Student connecting","Connection queue",
    "Sending activity","Activity in progress","Receiving submissions","Session complete",
    "Session recovery","Storage disabled (clean TFT preview)","microSD unavailable",
    "Wi-Fi unavailable","Services stopped","Standby"};
constexpr const char* FaceTriggers[]={
    "Power and startup", "Shutdown and standby", "Pairing or enrollment, often shown as a QR",
    "Classroom standby", "Connection queue or answering", "Self-check, storage mount, or activity distribution",
    "Renderer only in Option C", "Teacher connected", "Submission phase", "Session complete",
    "Storage or network fault", "Pending session recovery"
};
static_assert(std::size(FaceNames)==std::size(art::faces));
static_assert(std::size(FaceNames)==std::size(FaceTriggers));
static_assert(std::size(PhaseNames)==static_cast<unsigned>(PanelPhase::IdleStandby)+1);
constexpr uint32_t PreviewSettle = 1000;

std::string hex(const uint8_t* data, size_t count) {
  constexpr char alphabet[]="0123456789abcdef";
  std::string value;
  value.reserve(count*2);
  for (size_t i=0;i<count;++i) {
    value+=alphabet[data[i]>>4];
    value+=alphabet[data[i]&15];
  }
  return value;
}

std::string randomToken() {
  uint8_t key[32];
  return RAND_bytes(key,sizeof key)==1?hex(key,sizeof key):std::string();
}

void append(std::string& bytes, uint32_t value, unsigned size) {
  for (unsigned n=0;n<size;++n) bytes.push_back(char(value>>(8*n)));
}
}  // namespace

HardwareBench::HardwareBench(Storage& storage, Storage& trust, std::filesystem::path page)
    : storage_(storage), trust_(trust), page_(std::move(page)) {
  digestKey_=trust_.read("/mock-digest-key");
  if (digestKey_.empty() && !trust_.exists("/mock-digest-key")) {
    digestKey_=randomToken();
    if (!trust_.writeAtomic("/mock-digest-key",digestKey_)) digestKey_.clear();
  }
  display_.begin();
  boot(0,1);
}

uint64_t HardwareBench::clock() const {
  // Simulated teacher-side epoch clock. Offset changes only via local controls.
  return 1700000000000ULL + launched_ + offset_;
}

void HardwareBench::boot(Ms now, uint32_t reason) {
  hardware_.reset();
  booted_=now;
  resetReason_=reason;
  powered_=true;
  stopped_=false;
}

void HardwareBench::tick(Ms now) {
  launched_=now;
  if (!powered_ || !card_ || stopped_ || now-booted_<StartupMs || digestKey_.size()!=64) return;
  if (!hardware_) {
    hardware_=std::make_unique<Hardware>(storage_,trust_,HardwareId,MockPin,randomToken,
      [this](const std::string& data) {
        uint8_t digest[32];
        unsigned length=0;
        const auto ok=HMAC(EVP_sha256(),digestKey_.data(),int(digestKey_.size()),
          reinterpret_cast<const uint8_t*>(data.data()),data.size(),digest,&length);
        return ok && length==sizeof digest ? hex(digest,length) : std::string();
      });
    hardware_->load(resetReason_);
  }
  hardware_->tick(now-booted_+offset_);
}

PanelStatus HardwareBench::panelStatus() const {
  if (cleanDisplayPreview_) return {PanelPhase::StorageDisabled};
  if (stopped_) return {PanelPhase::SafeShutdown};
  if (!card_ || digestKey_.size()!=64 || (hardware_ && !hardware_->healthy()))
    return {PanelPhase::StorageError};
  if (!hardware_) {
    const auto age=launched_-booted_;
    if (age<250) return {PanelPhase::PoweredOn};
    if (age<550) return {PanelPhase::Booting};
    if (age<800) return {PanelPhase::Initializing};
    if (age<1200) return {PanelPhase::StorageInit};
    return {PanelPhase::SelfCheck};
  }
  return {};
}

Response HardwareBench::frame(Ms now) {
  constexpr unsigned pixels=panel::Width*panel::Height*3;
  constexpr unsigned header=54;
  Response out;
  out.contentType="image/bmp";
  out.body.reserve(header+pixels);
  out.body="BM";
  for(const auto number:{header+pixels,0U,header,40U,unsigned(panel::Width),unsigned(panel::Height)})
    append(out.body,number,4);
  append(out.body,1,2);
  append(out.body,24,2);
  for(const auto number:{0U,pixels,0U,0U,0U,0U}) append(out.body,number,4);
  if (!powered_ && !expression_ && !cleanDisplayPreview_) {
    out.body.append(pixels,'\0');
    return out;
  }
  auto status=panelStatus();
  if (!cleanDisplayPreview_ && hardware_ && card_ && !stopped_ && hardware_->healthy())
    status=hardwarePanelStatus(*hardware_,now-booted_+offset_,qr_,code_);
  displayedPhase_=status.phase;
  fakeNow=uint32_t(now+offset_);
  const auto& tft=expression_?expression_->display:display_.hostDisplay();
  const auto before=tft.completedFrames;
  const auto renderStart=std::chrono::steady_clock::now();
  if (expression_) {
    const auto clock=PreviewSettle+uint32_t(now-expression_->requestedAt);
    for (unsigned row=0;row<panel::Height && tft.completedFrames==before;++row)
      expression_->renderer.tick(clock);
  } else {
    for (unsigned pass=0;pass<(panel::Height+7)/8 && tft.completedFrames==before;++pass)
      display_.poll(status);
  }
  if (tft.completedFrames!=before) {
    const auto elapsed=static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::microseconds>(
      std::chrono::steady_clock::now()-renderStart).count());
    if (!completed_) firstFrameMs_=now;
    lastFrameMs_=now;
    ++completed_;
    elapsedUs_+=elapsed;
    maxUs_=std::max(maxUs_,elapsed);
  }
  for (int row=panel::Height-1;row>=0;--row) {
    for (const auto pixel:tft.pixels[row]) {
      out.body+=char((pixel&31)*255/31);
      out.body+=char(((pixel>>5)&63)*255/63);
      out.body+=char((pixel>>11)*255/31);
    }
  }
  return out;
}

Response HardwareBench::animation() const {
  Json result=Json::object(), faces=Json::array();
  for (unsigned i=0;i<std::size(FaceNames);++i) {
    art::FaceArt face{};
    memcpy_P(&face,art::faces+i,sizeof face);
    faces.push(Json::object().set("id",Json(int(i))).set("name",Json::makeString(FaceNames[i]))
      .set("trigger",Json::makeString(FaceTriggers[i])).set("blink",Json(bool(face.blink)))
      .set("gazes",Json(int(face.gazes))).set("effectFrames",Json(int(face.count)))
      .set("effectFrameMs",Json(int(face.period))));
  }
  const auto frameInfo=expression_?expression_->renderer.hostFrame():display_.hostFrame();
  result.set("expressions",faces).set("manual",Json(bool(expression_)))
    .set("hardwareState",Json::makeString(!powered_?"Power off":PhaseNames[static_cast<unsigned>(displayedPhase_)]))
    .set("source",Json(int(frameInfo.source))).set("current",Json(int(frameInfo.scene.face)))
    .set("target",Json(int(frameInfo.target))).set("faceVisible",Json((powered_||expression_)&&frameInfo.scene.view==panel_ui::FaceView))
    .set("transitionMs",Json(int(art::MorphMs))).set("transitionElapsedMs",Json::makeNumber(frameInfo.faceElapsedMs))
    .set("slideMs",Json(int(art::SlideMs))).set("slideElapsedMs",Json::makeNumber(frameInfo.slideElapsedMs))
    .set("frames",Json::makeNumber(completed_)).set("maxHostRenderUs",completed_?Json::makeNumber(maxUs_):Json())
    .set("averageHostRenderUs",completed_?Json::makeNumber(double(elapsedUs_)/completed_):Json())
    .set("observedHostFps",completed_>1&&lastFrameMs_>firstFrameMs_
      ?Json::makeNumber(1000.0*(completed_-1)/(lastFrameMs_-firstFrameMs_)):Json());
  return hardwareReply(200,result);
}

Response HardwareBench::animationControl(const Request& request) {
  Json body;
  if (request.body.size()>128 || !parseJson(request.body,body) || !body.isObject())
    return hardwareError(400,"BAD_EXPRESSION","Expected a local animation control.");
  if (body.flag("automatic")) {
    expression_.reset();
  } else {
    const auto source=body.num("source",-1), target=body.num("target",-1);
    if (!(source>=0 && source<std::size(FaceNames) && target>=0 && target<std::size(FaceNames)) ||
        source!=int(source) || target!=int(target))
      return hardwareError(400,"BAD_EXPRESSION","Select valid source and target expressions.");
    expression_=std::make_unique<ExpressionPreview>();
    expression_->requestedAt=request.nowMs;
    auto& renderer=expression_->renderer;
    renderer.set({panel_ui::FaceView,0,uint8_t(source)},0);
    for (unsigned row=0;row<panel::Height;++row) renderer.tick(PreviewSettle-55);
    renderer.set({panel_ui::FaceView,0,uint8_t(target)},PreviewSettle);
    for (unsigned row=0;row<panel::Height;++row) renderer.tick(PreviewSettle);
  }
  completed_=elapsedUs_=maxUs_=0;
  firstFrameMs_=lastFrameMs_=0;
  return animation();
}

Response HardwareBench::view(const std::string& path) const {
  Response out;
  const char* name = path=="/" ? "index.html" : path=="/bench.js" ? "bench.js" : "bench.css";
  std::ifstream file(page_ / name,std::ios::binary);
  if (!file) return hardwareError(404,"VIEW_MISSING","Hardware development page is unavailable.");
  out.contentType=path=="/"?"text/html; charset=UTF-8":path=="/bench.js"?"text/javascript":"text/css";
  out.body.assign(std::istreambuf_iterator<char>(file),std::istreambuf_iterator<char>());
  return out;
}

Response HardwareBench::state() const {
  const bool online=powered_ && hardware_ && !stopped_ && card_ && hardware_->healthy();
  auto status=online?hardware_->status(launched_-booted_+offset_,false):Json::object();
  status.set("powered",Json(powered_));
  status.set("online",Json(online));
  status.set("storageInserted",Json(card_));
  status.set("servicesStopped",Json(stopped_));
  status.set("cleanDisplayPreview",Json(cleanDisplayPreview_));
  status.set("teacherTimeMs",Json::makeNumber(clock()));
  status.set("invitation",Json(online?hardware_->invitation():std::string()));
  return hardwareReply(200,std::move(status));
}

Response HardwareBench::control(const Request& request) {
  Json body;
  if (request.body.size()>512 || !parseJson(request.body,body) || !body.isObject())
    return hardwareError(400,"BAD_SIM_CONTROL","Expected a simulator control.");
  const auto action=body.str("action");
  if (action=="power") {
    if (!powered_ || stopped_) boot(request.nowMs,1);
  } else if (action=="powerLoss" || action=="storageFailure") {
    if (action=="storageFailure") card_=false;
    else powered_=false;
    hardware_.reset();
  } else if (action=="insertStorage") {
    card_=true;
    if (powered_ && !stopped_) boot(request.nowMs,1);
  } else if (action=="advance") {
    const auto seconds=body.integer("seconds");
    if (seconds<1 || seconds>3600)
      return hardwareError(400,"BAD_SIM_CLOCK","Advance by 1–3600 seconds.");
    offset_+=1000*seconds;
  } else if (action=="cleanDisplayPreview") {
    cleanDisplayPreview_=true;
    expression_.reset();
  } else if (action=="automaticDisplay") {
    cleanDisplayPreview_=false;
    expression_.reset();
  } else {
    return hardwareError(400,"BAD_SIM_CONTROL","Unknown simulator control.");
  }
  tick(request.nowMs);
  return state();
}

Response HardwareBench::handle(Request request) {
  if (request.method=="GET") {
    if (request.path=="/" || request.path=="/bench.js" || request.path=="/bench.css")
      return view(request.path);
    if (request.path=="/sim/state") return state();
    if (request.path=="/sim/frame.bmp") return frame(request.nowMs);
    if (request.path=="/sim/animation") return animation();
  }
  if (request.path=="/sim/animation" && request.method=="POST") return animationControl(request);
  if (request.path=="/sim/control" && request.method=="POST") return control(request);
  if (request.path.compare(0,8,"/api/v2/")!=0)
    return hardwareError(404,"ROUTE_NOT_FOUND","Unknown simulator route.");
  if (!powered_ || !card_ || stopped_ || !hardware_)
    return hardwareError(503,"SIM_OFFLINE","The simulated controller is unavailable.");
  request.nowMs=request.nowMs-booted_+offset_;
  hardware_->diagnostics(0,0,storage_.usedBytes(),storage_.totalBytes());
  auto reply=hardware_->handle(request);
  const auto action=hardware_->action();
  if (action==Hardware::Action::Restart) boot(launched_,3);
  if (action==Hardware::Action::Shutdown) stopped_=true;
  return reply;
}

}  // namespace sntch_sim
