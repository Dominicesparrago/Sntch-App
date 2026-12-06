#pragma once

#include <functional>
#include <string>

#include "sntch/api.hpp"
#include "sntch/storage.hpp"

namespace sntch {

// The transport must authenticate the controller and encrypt all requests.
class HardwareAuth {
 public:
  using Random = std::function<std::string()>;
  using Digest = std::function<std::string(const std::string&)>;

  HardwareAuth(Storage& storage, std::string pin, Random random, Digest digest);
  void setPairingPin(const std::string& pin);
  bool load();
  // Returns true once when a teacher session expires from inactivity.
  bool tick(Ms now);
  Response pair(const Request& request);
  bool authorize(const Request& request);
  void revoke();
  void requireFreshInvitation() { revoke(); needsInvitation_ = true; }
  // A boot-local bearer session, independent of Wi-Fi associations and TLS sockets.
  bool connected(Ms now) const;
  bool invitationAvailable(Ms now) const;
  const std::string& owner() const { return profile_; }
  const std::string& invitation() const { return invitation_; }

 private:
  Storage& storage_;
  std::string pin_;
  Random random_;
  Digest digest_;
  std::string profile_, installation_, verifier_;
  std::string invitation_, token_;
  Ms inviteUntil_ = 0, tokenUntil_ = 0, lockedUntil_ = 0;
  unsigned failures_ = 0;
  bool loaded_ = false, needsInvitation_ = false;
};

bool hardwareIdValid(const std::string& id);
bool hardwarePairingPinValid(const std::string& pin);
Response hardwareReply(int status, Json body);
Response hardwareError(int status, const char* error, const char* message);

}  // namespace sntch
