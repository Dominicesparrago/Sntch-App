#include "sntch/hardware_auth.hpp"

#include <utility>

namespace sntch {
namespace {
constexpr const char* OwnerPath = "/hardware_owner.json";
constexpr Ms InviteMs = 120000;
constexpr Ms TokenMs = 15 * 60000;

bool equal(const std::string& a, const std::string& b) {
  if (a.size() != b.size()) return false;
  unsigned diff = 0;
  for (size_t i = 0; i < a.size(); ++i)
    diff |= static_cast<unsigned char>(a[i] ^ b[i]);
  return diff == 0;
}

bool hexKey(const std::string& key) {
  if (key.size() != 64) return false;
  for (const char c : key)
    if (!(c >= '0' && c <= '9') && !(c >= 'a' && c <= 'f')) return false;
  return true;
}
}  // namespace

bool hardwareIdValid(const std::string& id) {
  if (id.empty() || id.size() > 32) return false;
  for (const char c : id) {
    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
        (c >= '0' && c <= '9') || c == '-' || c == '_') continue;
    return false;
  }
  return true;
}

bool hardwarePairingPinValid(const std::string& pin) {
  constexpr char Alphabet[] = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  return pin.size() == 8 && pin.find_first_not_of(Alphabet) == std::string::npos;
}

Response hardwareReply(int status, Json body) {
  Response out;
  out.status = status;
  body.set("ok", Json(status >= 200 && status < 300));
  out.body = body.dump();
  return out;
}

Response hardwareError(int status, const char* error, const char* message) {
  Json body = Json::object();
  Json detail = Json::object();
  detail.set("code", Json::makeString(error));
  detail.set("message", Json::makeString(message));
  body.set("error", detail);
  return hardwareReply(status, std::move(body));
}

HardwareAuth::HardwareAuth(Storage& storage, std::string pin, Random random, Digest digest)
    : storage_(storage), pin_(std::move(pin)), random_(std::move(random)),
      digest_(std::move(digest)) {}

void HardwareAuth::setPairingPin(const std::string& pin) {
  pin_ = hardwarePairingPinValid(pin) ? pin : std::string();
}

bool HardwareAuth::load() {
  revoke();
  profile_.clear();
  installation_.clear();
  verifier_.clear();
  loaded_ = false;
  if (storage_.exists(OwnerPath)) {
    Json record;
    if (!parseJson(storage_.read(OwnerPath), record) || record.integer("version") != 1 ||
        !hardwareIdValid(record.str("profileId")) || !hardwareIdValid(record.str("installationId")) ||
        !hexKey(record.str("verifier"))) return false;
    profile_ = record.str("profileId");
    installation_ = record.str("installationId");
    verifier_ = record.str("verifier");
  }
  loaded_ = true;
  return true;
}

bool HardwareAuth::tick(Ms now) {
  if (!loaded_ || connected(now)) return false;
  const bool expired = !token_.empty();
  if (expired) revoke();
  if (now >= inviteUntil_) {
    // Locator visible on the TFT. Possession does not authorize pairing.
    const auto random = random_();
    invitation_ = random.size() >= 16 ? random.substr(0, 16) : std::string();
    inviteUntil_ = now + InviteMs;
  }
  return expired;
}

bool HardwareAuth::connected(Ms now) const {
  return loaded_ && !token_.empty() && now < tokenUntil_;
}

bool HardwareAuth::invitationAvailable(Ms now) const {
  return loaded_ && !connected(now) && !invitation_.empty() && now < inviteUntil_;
}

bool HardwareAuth::authorize(const Request& request) {
  if (!connected(request.nowMs) || !equal(request.auth, "Bearer " + token_)) return false;
  tokenUntil_ = request.nowMs + TokenMs;
  return true;
}

void HardwareAuth::revoke() {
  token_.clear();
  tokenUntil_ = 0;
  invitation_.clear();
  inviteUntil_ = 0;
}

Response HardwareAuth::pair(const Request& request) {
  if (!loaded_) return hardwareError(503, "STORAGE_UNAVAILABLE", "Pairing storage is unavailable.");
  if (request.nowMs < lockedUntil_)
    return hardwareError(429, "PAIR_RATE_LIMITED", "Retry pairing in one minute.");
  Json body;
  if (request.body.size() > 1024 || !parseJson(request.body, body) || !body.isObject())
    return hardwareError(400, "BAD_REQUEST", "Expected a pairing object.");
  const auto profile = body.str("profileId");
  const auto installation = body.str("installationId");
  const auto key = body.str("installationKey");
  if (!hardwareIdValid(profile) || !hardwareIdValid(installation) || !hexKey(key))
    return hardwareError(400, "BAD_REQUEST", "Invalid installation credentials.");

  tick(request.nowMs);
  const bool first = profile_.empty();
  const auto verifier = digest_(key);
  if (!hexKey(verifier))
    return hardwareError(503, "CRYPTO_UNAVAILABLE", "Installation verification is unavailable.");
  const bool currentInvite = invitationAvailable(request.nowMs) &&
                             equal(body.str("invitation"), invitation_);
  const bool valid = first
      ? currentInvite && !pin_.empty() && equal(body.str("pin"), pin_)
      : (!needsInvitation_ || currentInvite) && equal(profile, profile_) &&
            equal(installation, installation_) && equal(verifier, verifier_);
  if (!valid) {
    if (++failures_ >= 5) {
      failures_ = 0;
      lockedUntil_ = request.nowMs + 60000;
    }
    return hardwareError(401, "PAIR_DENIED", "Pairing credentials were not accepted.");
  }

  auto token = random_();
  if (token.size() < 32) return hardwareError(503, "ENTROPY_UNAVAILABLE", "Try pairing again.");
  if (first) {
    Json record = Json::object();
    record.set("version", Json(1));
    record.set("profileId", Json::makeString(profile));
    record.set("installationId", Json::makeString(installation));
    record.set("verifier", Json::makeString(verifier));
    if (!storage_.writeAtomic(OwnerPath, record.dump()))
      return hardwareError(507, "STORAGE_WRITE", "Teacher binding could not be saved.");
    profile_ = profile;
    installation_ = installation;
    verifier_ = verifier;
  }
  failures_ = 0;
  needsInvitation_ = false;
  token_ = std::move(token);
  tokenUntil_ = request.nowMs + TokenMs;
  invitation_.clear();
  inviteUntil_ = 0;
  Json out = Json::object();
  out.set("teacherToken", Json::makeString(token_));
  out.set("expiresInMs", Json(int(TokenMs)));
  out.set("profileId", Json::makeString(profile_));
  return hardwareReply(200, std::move(out));
}
}  // namespace sntch
