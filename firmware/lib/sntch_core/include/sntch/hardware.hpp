#pragma once

#include <array>

#include "sntch/admission.hpp"
#include "sntch/hardware_auth.hpp"
#include "sntch/hardware_run.hpp"
#include "sntch/packages.hpp"
#include "sntch/recovery.hpp"
#include "sntch/relay_broker.hpp"

namespace sntch {

class Hardware {
 public:
  enum class Action { None, Restart, Shutdown };
  Hardware(Storage& storage, Storage& trust, std::string hardwareId, std::string pin,
           HardwareAuth::Random random, HardwareAuth::Digest digest, std::string adminKey = {});
  void setPairingPin(const std::string& pin) { auth_.setPairingPin(pin); }
  bool load(uint32_t resetReason);
  // Loads only the independently durable pairing identity. Classroom state,
  // recovery, packages, and receipts remain unavailable without SD storage.
  bool loadPairingOnly();
  void tick(Ms now);
  Response handle(const Request& request);
  Json status(Ms now, bool details = false) const;
  const std::string& invitation() const { return auth_.invitation(); }
  bool invitationAvailable(Ms now) const { return auth_.invitationAvailable(now); }
  bool teacherAuthenticated(Ms now) const { return auth_.connected(now); }
  const std::string& id() const { return id_; }
  bool pairingOnly() const { return pairingOnly_; }
  Action action() const { return action_; }
  bool healthy() const { return healthy_ && admission_.healthy(); }
  void diagnostics(unsigned stations, unsigned heap, uint64_t used, uint64_t total);

 private:
  std::string id_, adminKey_;
  Admission admission_;
  HardwareAuth auth_;
  HardwareRun run_;
  Packages packages_;
  Recovery recovery_;
  RelayBroker relay_;
  Action action_ = Action::None;
  uint64_t clockWall_ = 0, used_ = 0, total_ = 0;
  Ms clockUptime_ = 0;
  unsigned stations_ = 0, heap_ = 0;
  bool healthy_ = false, pairingOnly_ = false;

  struct Event {
    const char* name = nullptr;
    Ms time = 0;
    int status = 0;
  };
  std::array<Event, 24> events_{};
  size_t nextEvent_ = 0, eventCount_ = 0;
  int progress_ = -1;
  Ms progressUntil_ = 0;
  void record(const char* name, Ms now, int status);
  Json eventLog() const;
  Response dispatch(const Request& request);

  uint64_t wall(Ms now) const;
  Response recoveryRequest(const Request& request, const Json& body);
  Response packagesRequest(const Request& request, bool teacher);
  Response archiveRequest(const Request& request, const std::string& path);
  Response relayRequest(const Request& request, bool teacher,
                       const std::string& path);
};

}  // namespace sntch
