# Robotics Systems Overview: Student Guide for Panel Discussion

> **Audience:** Undergraduate & graduate students in robotics, CS, ME, EE  
> **Format:** Panel discussion with 4–5 expert panelists  
> **Duration:** 60–90 minutes (including Q&A)  
> **Goal:** Give students a mental map of robotics sub-systems, how they connect, and what it's like to work in each area

---

## 1. Why This Panel Exists

Robotics is **inherently multidisciplinary**. No single person masters every layer—but every roboticist needs to understand how the layers talk to each other. This panel brings together practitioners who live in different layers so you can:

- See the **full stack** from sensors to behavior
- Hear **real trade-offs** (not textbook ideals)
- Learn **what skills actually matter** for each path
- Ask **career and research questions** to people doing the work

---

## 2. The Robotics Stack — A Mental Model

```
┌─────────────────────────────────────────────────────────────┐
│                    MISSION / TASK                            │
│  (What the robot is *for*: delivery, inspection, surgery...) │
└─────────────────────────┬───────────────────────────────────┘
                          ▼
┌─────────────────────────────────────────────────────────────┐
│                    BEHAVIOR / DECISION MAKING                │
│  Task planning • State machines • Behavior trees • RL policies │
└─────────────────────────┬───────────────────────────────────┘
                          ▼
┌─────────────────────────────────────────────────────────────┐
│                    MOTION PLANNING & CONTROL                 │
│  Trajectory optimization • MPC • Whole-body control • IK     │
└─────────────────────────┬───────────────────────────────────┘
                          ▼
┌─────────────────────────────────────────────────────────────┐
│                    STATE ESTIMATION & PERCEPTION             │
│  SLAM • Object detection • Pose estimation • Sensor fusion  │
└─────────────────────────┬───────────────────────────────────┘
                          ▼
┌─────────────────────────────────────────────────────────────┐
│                    HARDWARE & LOW-LEVEL                      │
│  Actuators • Drivers • Real-time comms • Embedded firmware  │
└─────────────────────────────────────────────────────────────┘
```

**Key insight:** Information flows **both ways**. Perception feeds planning; planning requests specific perceptions; control executes and reports back; hardware constraints shape every layer above.

---

## 3. Layer-by-Layer Cheat Sheet for Students

### 3.1 Hardware & Low-Level (The "Metal" Layer)

| What You'll Touch | Core Skills | Typical Background |
|-------------------|-------------|-------------------|
| Motor drivers, CAN/FD, EtherCAT, ROS 2 Control | Embedded C/C++, RTOS, PCB bring-up, safety circuits | EE, Mechatronics, Embedded Systems |
| Actuator selection, gearboxes, thermal management | Mechanical design, FEA, dyno testing | ME, Robotics HW |
| Real-time loops (1–10 kHz), determinism | Linux PREEMPT_RT, Xenomai, bare-metal | CS (Systems), EE |

**Panelist archetype:** "The person who wakes up at 3 AM because a motor driver browned out."

**Questions to ask:**
- "How do you debug a timing issue that only happens 1 in 10,000 cycles?"
- "What's the hardest part of moving from simulation to real hardware?"
- "How do you design for safety when software can crash?"

---

### 3.2 State Estimation & Perception (The "Eyes" Layer)

| What You'll Touch | Core Skills | Typical Background |
|-------------------|-------------|-------------------|
| LiDAR, cameras, IMU, radar, tactile | Sensor physics, calibration, noise modeling | EE, Physics, CS |
| SLAM (lidar/visual), factor graphs, loop closure | Optimization (Ceres, GTSAM), geometry, Lie groups | CS, Applied Math |
| Object detection, segmentation, 6-DoF pose | Deep learning (PyTorch), sim2real, dataset curation | CS, ML |
| Sensor fusion (EKF/UKF, particle filters, factor graphs) | Probabilistic robotics, linear algebra | CS, EE, Math |

**Panelist archetype:** "The person arguing about whether to trust the IMU or the wheel odometry right now."

**Questions to ask:**
- "When does learning-based perception beat classical geometry—and when does it fail?"
- "How do you evaluate perception *in the loop* with planning, not just on a dataset?"
- "What's your sim-to-real gap strategy?"

---

### 3.3 Motion Planning & Control (The "Brain→Body" Layer)

| What You'll Touch | Core Skills | Typical Background |
|-------------------|-------------|-------------------|
| Sampling-based (RRT*, PRM), optimization-based (CHOMP, TrajOpt) | Nonlinear optimization, convex relaxations, sampling theory | CS, Applied Math |
| Model Predictive Control (MPC), whole-body control (QP hierarchies) | Optimal control, contact dynamics, real-time QP solvers (OSQP, qpOASES) | ME, EE, CS |
| Inverse kinematics, operational space control | Screw theory, Lie groups, redundancy resolution | ME, CS |
| Legged locomotion, manipulation, aerial | Hybrid systems, contact-implicit optimization | ME, CS |

**Panelist archetype:** "The person whose robot fell over because the QP solver took 2 ms too long."

**Questions to ask:**
- "How do you handle model mismatch between your planner's model and reality?"
- "What's the role of learning in control now—residual policies, learned dynamics, end-to-end?"
- "How do you verify safety for a learning-based controller?"

---

### 3.4 Behavior & Decision Making (The "Why" Layer)

| What You'll Touch | Core Skills | Typical Background |
|-------------------|-------------|-------------------|
| Task planning (PDDL, STRIPS), behavior trees, SMACH | Symbolic planning, logic, search | CS, AI |
| Reinforcement learning, imitation learning, LfD | RL theory, policy gradients, sim2real, reward design | CS, ML |
| Human-robot interaction, shared autonomy | HRI studies, intention inference, safety | CS, Psychology, Design |
| Multi-robot coordination, swarms | Distributed algorithms, consensus, game theory | CS, EE |

**Panelist archetype:** "The person explaining to a PI why the robot *decided* to do that."

**Questions to ask:**
- "How do you handle long-horizon tasks with sparse rewards?"
- "Where does classical planning end and learning begin in your stack?"
- "How do you design for *explainability* and *trust*?"

---

### 3.5 Cross-Cutting Concerns (Everyone Deals With These)

| Concern | Why It Matters | Where It Lives |
|---------|----------------|----------------|
| **Simulation fidelity** | Train/test in sim, deploy to real | Perception, Control, Behavior |
| **Real-time & determinism** | Missed deadlines = instability | Low-level, Control |
| **Software architecture** | ROS 2, middleware, component isolation | All layers |
| **Testing & CI/CD** | Hardware-in-loop, regression, fleet | All layers |
| **Safety & certification** | ISO 13849, ISO 26262, UL 4600 | System level |
| **Data & logging** | rosbag, MCAP, visualization (Foxglove, RViz) | All layers |

---

## 4. Panel Discussion Flow (Suggested Agenda)

| Time | Segment | Purpose |
|------|---------|---------|
| 0:00–0:10 | **Moderator intro + panelist lightning intros** (1 min each) | Name, role, "one sentence on what you work on" |
| 0:10–0:35 | **Layer walkthrough** (5 min per layer, bottom-up or top-down) | Each panelist owns their layer; others chime in on interfaces |
| 0:35–0:50 | **Cross-cutting theme: "Sim to Real"** | All panelists: what breaks, what works, tooling |
| 0:50–1:05 | **Cross-cutting theme: "Software Architecture at Scale"** | Monorepo vs multi-repo, ROS 2 vs custom, testing |
| 1:05–1:20 | **Career & Research Q&A** (pre-collected + live) | Students ask; panelists give honest answers |
| 1:20–1:30 | **Closing: "One thing I wish I'd known as a student"** | Personal, actionable takeaways |

---

## 5. Pre-Submitted Student Questions (Curated)

> *Collect these via Google Form 1 week before. Share with panelists 48h prior.*

### Technical
- "How do you decide between buying vs building a perception stack?"
- "What's your debugging workflow when the robot behaves weirdly but logs look fine?"
- "How much sim-to-real gap is acceptable before you invest in domain randomization?"
- "When do you use ROS 2 Control vs writing your own hardware interface?"
- "How do you handle coordinate frame chaos across teams?"

### Career
- "What's the difference between a robotics software engineer and a 'regular' backend engineer?"
- "How do you pick a research advisor / first industry role?"
- "What non-technical skills have mattered most in your career?"
- "How do you stay current without burning out?"
- "Academia vs industry: what's the real day-to-day difference?"

### Project/Research
- "How do you scope a robotics project so it's actually finishable?"
- "What's a 'good enough' demo vs a 'publishable' result?"
- "How do you get hardware access if your lab doesn't have it?"
- "What's the most underrated skill for robotics researchers?"

---

## 6. Key Terms Glossary (Handout for Students)

| Term | One-Line Definition |
|------|---------------------|
| **SLAM** | Simultaneous Localization and Mapping — building a map while locating yourself in it |
| **MPC** | Model Predictive Control — solve an optimization at each timestep over a receding horizon |
| **IK / FK** | Inverse/Forward Kinematics — joint angles ↔ end-effector pose |
| **SE(3) / SO(3)** | Special Euclidean/Rotation groups — math for 3D poses and rotations |
| **Factor Graph** | Probabilistic model as a bipartite graph — variables + factors (measurements/priors) |
| **Sim2Real** | Training in simulation, deploying to reality — bridging the domain gap |
| **Domain Randomization** | Varying sim parameters (lighting, friction, noise) so policy generalizes |
| **HIL / SIL** | Hardware-in-the-Loop / Software-in-the-Loop — test with real or simulated hardware |
| **RTOS / PREEMPT_RT** | Real-time OS / Linux patch for deterministic scheduling |
| **CAN / EtherCAT** | Industrial fieldbuses for motor communication |
| **Behavior Tree** | Modular, reactive task representation — alternative to state machines |
| **Zero-Shot / Few-Shot** | Generalizing to unseen tasks with 0 or few examples |

---

## 7. Recommended Learning Path (If You're Starting Today)

```
Year 1–2 (Foundations)
├── Linear algebra, probability, calculus (rigorous)
├── C++ (modern: RAII, templates, concurrency) + Python (NumPy, PyTorch)
├── ROS 2 tutorials (official + Articulated Robotics YouTube)
├── Intro robotics course (Modern Robotics by Lynch & Park, or MIT 6.800/16.400)
└── Build something: TurtleBot, Arduino robot, or sim (Gazebo/Isaac Sim/MuJoCo)

Year 2–3 (Pick a Depth)
├── Perception: CV (CS231n), SLAM (ORB-SLAM, Cartographer), 3D deep learning
├── Planning/Control: TrajOpt, MPC (FORCES, acados), legged loco (RAI, OCRA)
├── Learning: RL (Spinning Up, CleanRL), IL (DAgger, BC), sim2real
└── Systems: ROS 2 internals, real-time Linux, embedded (Zephyr, FreeRTOS)

Year 3+ (Integration)
├── Full-stack project: perception → planning → control on hardware
├── Contribute to open source (MoveIt, Nav2, ROS 2 Control, Isaac ROS)
├── Read papers *with* code: reproduce, ablate, extend
└── Internship / research position: apply the stack end-to-end
```

**Pro tip:** The most valuable engineers/researchers can **speak two adjacent layers fluently**. Perception + Planning. Control + Hardware. Learning + Systems.

---

## 8. Resources Panelists Actually Use

| Category | Resources |
|----------|-----------|
| **Textbooks** | *Modern Robotics* (Lynch & Park), *Probabilistic Robotics* (Thrun), *Robotics, Vision & Control* (Corke), *Underactuated Robotics* (Tedrake) |
| **Courses (Free)** | MIT 6.800/16.400, Stanford CS223A, ETH Zurich Robotics, CMU 16-735 |
| **Video Channels** | Articulated Robotics, Robotics Back-End, Everyday Robotics, Ken Leung |
| **Conferences** | ICRA, IROS, RSS, CoRL, CASE, Humanoids |
| **Journals** | T-RO, RA-L, IJRR, Science Robotics |
| **Codebases to Read** | MoveIt 2, Nav2, ROS 2 Control, Drake, Pinocchio, Isaac ROS, MuJoCo |
| **Tools** | Foxglove, RViz2, PlotJuggler, MCAP, rosbag2, Docker/DevContainers |

---

## 9. After the Panel — Your Action Items

1. **Pick one layer** to go deep on this semester. Build a mini-project.
2. **Find a paper** from a panelist's lab/group. Read it. Try to reproduce one figure.
3. **Join a student team** (RoboCup, RoboMaster, FSAE, Mars Rover) or open-source project.
4. **Set up a dev environment** that matches what panelists described (Docker + ROS 2 + sim).
5. **Follow up** — email a panelist with a specific, thoughtful question. Reference something they said.

---

## 10. Panelist Bios Template (Fill In Before Event)

> **Name** — **Role/Title** — **Affiliation**  
> *One sentence on current focus.*  
> *One "war story" (30 sec max) — a bug, a deployment surprise, a lesson learned.*  
> *Best way for students to reach you:* [email / LinkedIn / GitHub / lab page]

---

*Document version 1.0 — adapt freely for your event.  
Contributions welcome: add your group's specific platforms, local resources, or alumni contacts.*