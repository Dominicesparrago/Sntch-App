#pragma once

#include <functional>
#include <string>
#include <vector>

#include "sntch/api.hpp"
#include "sntch/storage.hpp"

namespace sntch {

// Persistent membership and logical transfer slots. Wi-Fi association is
// managed separately. The caller supplies monotonic time and verified teacher
// identity, and must keep credential endpoints behind protected transport.
class Admission {
 public:
  using RandomToken = std::function<std::string()>;
  using Digest = std::function<std::string(const std::string&)>;

  static constexpr size_t MaxClassrooms = 4;
  static constexpr size_t MaxParticipants = 15;
  static constexpr size_t ActiveSlots = 5;
  static constexpr size_t WaitingSlots = 10;
  static constexpr Ms LeaseMs = 45000;
  static constexpr Ms MaxLeaseMs = 180000;
  static constexpr Ms WaitingMs = 600000;
  static constexpr Ms GrantMs = 300000;

  Admission(Storage* storage, RandomToken randomToken, Digest digest);
  bool load();
  bool healthy() const { return healthy_; }
  Response handle(const Request& request, const std::string& teacherProfile);
  bool authorize(const Request& request, std::string& classroomId, std::string& profileId,
                 bool requireSlot = false, const std::string& purpose = "");
  bool release(const std::string& classroomId, const std::string& profileId, Ms now,
               const std::string& purpose = "");
  bool tick(Ms now);
  bool resetLeases();
  bool closeActive();
  bool isMember(const std::string& classroomId, const std::string& profileId) const;
  const std::string& activeClassroom() const { return active_; }
  Json status() const;

 private:
  struct Identity {
    std::string profile, device, number, digest;
  };
  struct Member {
    Identity id;
    bool revoked = false;
  };
  struct Review {
    Identity id;
  };
  struct QueueEntry {
    std::string profile, purpose;
    Ms deadline = 0;
    bool active = false;
    Ms hardDeadline = 0;
  };
  struct Room {
    std::string id, owner, name, code;
    bool enrollmentOpen = false;
    bool autoApprove = true;
    std::vector<Member> members;
    std::vector<Review> reviews;
    std::vector<QueueEntry> queue;
  };
  struct Grant {
    std::string classroom, secret;
    Identity id;
    Ms expires = 0;
  };

  Storage* storage_;
  RandomToken randomToken_;
  Digest digest_;
  std::vector<Room> rooms_;
  std::string active_;
  std::vector<Grant> grants_;
  bool healthy_ = false;

  bool save();
  bool loadState(const std::string& raw);
  bool validState() const;
  Room* findRoom(const std::string& id);
  const Room* findRoom(const std::string& id) const;
  static Member* member(Room& room, const std::string& profile);
  static const Member* member(const Room& room, const std::string& profile);
  static bool conflicts(const Room& room, const Identity& id, bool includePending = false);
  static bool hasSeat(const Room& room, const std::string& profile);
  static Json encodeIdentity(const Identity& id);
  static bool decodeIdentity(const Json& value, Identity& id);
  static const char* reviewReason(const Room& room, const Identity& id);
  static void refreshQueue(Room& room, Ms now);
  static void removeFromQueue(Room& room, const std::string& profile);
  static void approve(Room& room, const Identity& id);
  Json studentState(const Room& room, const Identity& id) const;
  Response teacher(const Request& request, const std::string& owner, const Json& body);
  Response student(const Request& request, const Json& body);
  Response join(const Json& body, const std::string& digest);
  std::string issueCode();
};

}  // namespace sntch
