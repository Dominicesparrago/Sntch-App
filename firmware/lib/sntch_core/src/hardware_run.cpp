#include "sntch/hardware_run.hpp"

#include <algorithm>
#include <cmath>

namespace sntch {
namespace {
constexpr const char* RunPath = "/hardware_run.json";
constexpr uint64_t MaxScheduleMs = 24 * 60 * 60 * 1000;
constexpr size_t MaxArchivedRuns = 32;

std::string archivePath(const std::string& classroom, const std::string& id) {
  // FAT filenames are case insensitive. Encode opaque IDs without changing them.
  constexpr char digits[] = "0123456789abcdef";
  std::string path = "/runs/";
  for (const unsigned char c : classroom + "/" + id) {
    path += digits[c >> 4];
    path += digits[c & 15];
  }
  return path + ".json";
}
}

uint64_t hardwareWallMs(const Json& body, const char* field) {
  const double value = body.num(field, -1);
  // Millisecond UTC timestamps through 2100, exactly representable as JS numbers.
  return std::isfinite(value) && value >= 1 && value <= 4102444800000.0 &&
             std::floor(value) == value ? static_cast<uint64_t>(value) : 0;
}

const char* HardwareRun::phase(uint64_t now) const {
  if (!scheduled()) return "none";
  if (complete_) return "complete";
  if (!now || now < start_) return "distribution";
  if (now >= deadline_) return "submission";
  return "answering";
}

Json HardwareRun::status() const {
  return statusRecord(true);
}

Json HardwareRun::statusRecord(bool includeRevision) const {
  Json out = Json::object();
  out.set("version", Json(1));
  if (includeRevision) out.set("revision", Json(static_cast<double>(revision_)));
  out.set("classroomId", Json::makeString(classroom_));
  out.set("runId", Json::makeString(id_));
  out.set("activityId", Json::makeString(activity_));
  out.set("startAtMs", Json::makeNumber(start_));
  out.set("deadlineAtMs", Json::makeNumber(deadline_));
  out.set("rulesVersion", Json(rulesVersion_));
  out.set("complete", Json(complete_));
  Json ready = Json::array();
  for (const auto& profile : ready_) ready.push(Json::makeString(profile));
  out.set("ready", ready);
  return out;
}

void HardwareRun::advanceRevision() {
  if (revision_ < 0xFFFFFFFFu) ++revision_;
}

bool HardwareRun::save() const {
  // This ordering token is process-local; only run state survives reboot.
  return storage_.writeAtomic(RunPath, statusRecord(false).dump());
}

bool HardwareRun::load() {
  if (!storage_.exists(RunPath)) return true;
  Json data;
  if (!parseJson(storage_.read(RunPath), data) || data.integer("version") != 1)
    return false;
  const auto* list = data.find("ready");
  classroom_ = data.str("classroomId");
  id_ = data.str("runId");
  activity_ = data.str("activityId");
  start_ = hardwareWallMs(data, "startAtMs");
  deadline_ = hardwareWallMs(data, "deadlineAtMs");
  rulesVersion_ = data.integer("rulesVersion");
  complete_ = data.flag("complete");
  if (!hardwareIdValid(classroom_) || !hardwareIdValid(id_) || !hardwareIdValid(activity_) ||
      !start_ || deadline_ <= start_ || rulesVersion_ <= 0 || !list ||
      !list->isArray() || list->items.size() > 15) return false;
  ready_.clear();
  for (const auto& entry : list->items) {
    if (!entry.isString() || !hardwareIdValid(entry.text) ||
        std::find(ready_.begin(), ready_.end(), entry.text) != ready_.end()) return false;
    ready_.push_back(entry.text);
  }
  // A persisted run establishes the first revision in this process.
  advanceRevision();
  return true;
}

Response HardwareRun::configure(const std::string& classroom, const Json& body, uint64_t now) {
  const auto id = body.str("runId");
  const auto activity = body.str("activityId");
  const auto start = hardwareWallMs(body, "startAtMs");
  const auto deadline = hardwareWallMs(body, "deadlineAtMs");
  const int rules = body.integer("rulesVersion");
  if (scheduled() && classroom == classroom_ && id == id_) {
    if (activity == activity_ && start == start_ && deadline == deadline_ && rules == rulesVersion_)
      return hardwareReply(200, status());
    return hardwareError(409, "RUN_IMMUTABLE", "Use a new run ID for new activity settings.");
  }
  if (scheduled() && !complete_)
    return hardwareError(409, "RUN_ACTIVE", "Complete the current run before replacing it.");
  if (!hardwareIdValid(classroom) || !hardwareIdValid(id) || !hardwareIdValid(activity) ||
      !now || start <= now || start - now > MaxScheduleMs ||
      deadline <= start || deadline - start > MaxScheduleMs || rules <= 0)
    return hardwareError(400, "BAD_SCHEDULE", "Supply a future start, deadline and rules version.");
  if (archived(classroom, id))
    return hardwareError(409, "RUN_ID_USED", "Create a run with a new identifier.");
  if (scheduled()) {
    const auto previousPath = archivePath(classroom_, id_);
    if (!storage_.exists(previousPath) && storage_.list("/runs").size() >= MaxArchivedRuns)
      return hardwareError(507, "ARCHIVE_FULL", "The controller has reached its archive limit.");
    if (!storage_.writeAtomic(previousPath, statusRecord(false).dump()))
      return hardwareError(507, "STORAGE_WRITE", "Could not archive the previous run.");
  }
  const auto previous = *this;
  classroom_ = classroom;
  id_ = id;
  activity_ = activity;
  rulesVersion_ = rules;
  start_ = start;
  deadline_ = deadline;
  ready_.clear();
  complete_ = false;
  if (!save()) {
    classroom_ = previous.classroom_;
    id_ = previous.id_;
    activity_ = previous.activity_;
    rulesVersion_ = previous.rulesVersion_;
    start_ = previous.start_;
    deadline_ = previous.deadline_;
    ready_ = previous.ready_;
    complete_ = previous.complete_;
    return hardwareError(507, "STORAGE_WRITE", "Could not save the run.");
  }
  advanceRevision();
  return hardwareReply(201, status());
}

bool HardwareRun::archived(const std::string& classroom, const std::string& run) const {
  return hardwareIdValid(classroom) && hardwareIdValid(run) &&
         storage_.exists(archivePath(classroom, run));
}

Json HardwareRun::archive() const {
  Json records = Json::array();
  for (const auto& path : storage_.list("/runs")) {
    Json record;
    if (records.items.size() == MaxArchivedRuns) break;
    if (parseJson(storage_.read(path), record) && record.integer("version") == 1 &&
        record.flag("complete") && hardwareIdValid(record.str("classroomId")) &&
        hardwareIdValid(record.str("runId"))) {
      record.set("ready", Json());
      records.push(record);
    }
  }
  return records;
}

Response HardwareRun::ready(const std::string& participant, const Json& body) {
  if (body.str("runId") != id_ || body.integer("rulesVersion") != rulesVersion_ ||
      hardwareWallMs(body, "startAtMs") != start_ || hardwareWallMs(body, "deadlineAtMs") != deadline_ ||
      !body.flag("rulesAccepted") || !body.flag("compatible"))
    return hardwareError(409, "SCHEDULE_ACK_REQUIRED", "Acknowledge the exact schedule and rules.");
  const auto found = std::find(ready_.begin(), ready_.end(), participant);
  if (found == ready_.end()) {
    if (complete_)
      return hardwareError(410, "RUN_COMPLETE", "The run has already ended.");
    if (ready_.size() >= 15) return hardwareError(409, "ROSTER_FULL", "Readiness roster is full.");
    ready_.push_back(participant);
    if (!save()) {
      ready_.pop_back();
      return hardwareError(507, "STORAGE_WRITE", "Could not save readiness.");
    }
    advanceRevision();
  }
  Json out = Json::object();
  out.set("runId", Json::makeString(id_));
  out.set("ready", Json(true));
  return hardwareReply(200, out);
}

Response HardwareRun::complete() {
  if (!scheduled()) return hardwareError(404, "NO_RUN", "No activity run to complete.");
  if (!complete_) {
    complete_ = true;
    if (!save()) {
      complete_ = false;
      return hardwareError(507, "STORAGE_WRITE", "Could not save run completion.");
    }
    advanceRevision();
  }
  return hardwareReply(200, status());
}
}  // namespace sntch
