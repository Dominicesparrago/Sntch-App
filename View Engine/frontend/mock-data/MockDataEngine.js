/**
 * MockDataEngine — Generates realistic mock data for simulation
 */

export class MockDataEngine {
  constructor() {
    this.students = this.generateStudents();
    this.activities = this.generateActivities();
    this.exams = this.generateExams();
    this.sessions = this.generateSessions();
    this.attendance = this.generateAttendance();
    this.submissions = this.generateSubmissions();
    this.deviceState = this.generateDeviceState();
  }

  generateStudents() {
    const sections = ['Narra', 'Molave', 'Yakal', 'Acacia'];
    const firstNames = ['Ana', 'Miguel', 'Liza', 'Paolo', 'Jasmine', 'Carlo', 'Sofia', 'Rafael', 'Isabel', 'Diego', 'Maria', 'Juan', 'Elena', 'Pedro', 'Lucia'];
    const lastNames = ['Reyes', 'Santos', 'Cruz', 'Dizon', 'Tan', 'Mendoza', 'Garcia', 'Lopez', 'Martinez', 'Gonzalez', 'Rodriguez', 'Perez', 'Sanchez', 'Ramirez', 'Torres'];
    const students = [];

    for (let i = 1; i <= 50; i++) {
      const section = sections[Math.floor(Math.random() * sections.length)];
      const firstName = firstNames[Math.floor(Math.random() * firstNames.length)];
      const lastName = lastNames[Math.floor(Math.random() * lastNames.length)];
      const year = 2024;
      const num = String(i).padStart(4, '0');

      students.push({
        id: i,
        number: `${year}-${num}`,
        name: `${firstName} ${lastName}`,
        section,
        email: `${firstName.toLowerCase()}.${lastName.toLowerCase()}${i}@school.edu`,
        enrolled: true,
        attendanceRate: Math.floor(Math.random() * 30) + 70,
        averageScore: Math.floor(Math.random() * 30) + 70
      });
    }

    return students;
  }

  generateActivities() {
    return [
      { id: 1, title: 'Quiz 3: Fractions', description: 'Practice fractions', instructions: 'Solve all problems', target: 'Narra', status: 'published', publishedAt: '2026-11-15T08:00:00Z', points: 10, questions: 4 },
      { id: 2, title: 'Unit Exam: Algebra', description: 'Algebra fundamentals', instructions: 'Show all work', target: 'Narra', status: 'published', publishedAt: '2026-11-10T08:00:00Z', points: 50, questions: 20 },
      { id: 3, title: 'Reading Check: Ecosystems', description: 'Chapter 5 review', instructions: 'Answer in complete sentences', target: 'Molave', status: 'draft', publishedAt: null, points: 5, questions: 3 },
      { id: 4, title: 'Essay: My Community', description: 'Describe your community', instructions: '300-500 words', target: 'Yakal', status: 'archived', publishedAt: '2026-10-01T08:00:00Z', points: 20, questions: 1 }
    ];
  }

  generateExams() {
    return [
      {
        id: 1,
        title: 'Quiz 3: Fractions',
        instructions: 'Choose the correct answer',
        target: 'Narra',
        durationMin: 30,
        passingPct: 60,
        status: 'published',
        questions: [
          { id: 1, type: 'mc', prompt: 'Which fraction is equivalent to 2/4?', options: ['1/2', '2/3', '3/8', '4/5'], correct: 0 },
          { id: 2, type: 'tf', prompt: 'A fraction with a numerator larger than its denominator is always greater than 1.', options: ['True', 'False'], correct: 1 },
          { id: 3, type: 'id', prompt: 'What is the name of the top number of a fraction?', correct: 'Numerator' },
          { id: 4, type: 'es', prompt: 'Explain why 1/2 and 2/4 represent the same amount.' }
        ]
      },
      {
        id: 2,
        title: 'Unit Exam: Algebra',
        instructions: 'Solve for x. Show your work.',
        target: 'Narra',
        durationMin: 60,
        passingPct: 70,
        status: 'published',
        questions: [
          { id: 1, type: 'mc', prompt: 'Solve: 2x + 5 = 15', options: ['x=3', 'x=5', 'x=10', 'x=7'], correct: 1 },
          { id: 2, type: 'tf', prompt: 'The equation x² = 16 has only one solution.', options: ['True', 'False'], correct: 1 },
          { id: 3, type: 'id', prompt: 'What is the slope of y = 3x + 2?', correct: '3' },
          { id: 4, type: 'es', prompt: 'Explain the difference between linear and quadratic equations.' }
        ]
      }
    ];
  }

  generateSessions() {
    return [
      { id: 1, refType: 'activity', refId: 1, code: 'SNT-4F7Q', target: 'Narra', state: 'live', createdAt: '2026-11-16T08:00:00Z', expiresAt: '2026-11-16T08:30:00Z', joined: [1, 2, 3, 4], submissions: [1, 2] },
      { id: 2, refType: 'exam', refId: 1, code: 'SNT-8K2M', target: 'Narra', state: 'ready', createdAt: '2026-11-16T09:00:00Z', expiresAt: '2026-11-16T09:30:00Z', joined: [], submissions: [] },
      { id: 3, refType: 'activity', refId: 3, code: 'SNT-9P3R', target: 'Molave', state: 'ended', createdAt: '2026-11-15T10:00:00Z', expiresAt: '2026-11-15T10:30:00Z', joined: [5, 6, 7], submissions: [5, 6, 7] }
    ];
  }

  generateAttendance() {
    const records = [];
    const dates = ['2026-11-11', '2026-11-12', '2026-11-13', '2026-11-14', '2026-11-15', '2026-11-16'];
    const statuses = ['present', 'late', 'absent', 'unmarked'];

    this.students.forEach(student => {
      dates.forEach(date => {
        if (Math.random() > 0.1) { // 90% chance of having a record
          records.push({
            date,
            section: student.section,
            studentId: student.id,
            status: statuses[Math.floor(Math.random() * statuses.length)]
          });
        }
      });
    });

    return records;
  }

  generateSubmissions() {
    const submissions = [];

    this.sessions.forEach(session => {
      if (session.state === 'live' || session.state === 'ended') {
        session.joined.forEach(studentId => {
          const student = this.students.find(s => s.id === studentId);
          if (!student) return;

          const isExam = session.refType === 'exam';
          const score = isExam ? Math.floor(Math.random() * 40) + 60 : Math.floor(Math.random() * 10) + 1;

          submissions.push({
            id: submissions.length + 1,
            sessionId: session.id,
            studentId,
            studentName: student.name,
            studentNumber: student.number,
            refType: session.refType,
            refId: session.refId,
            score,
            maxScore: isExam ? 100 : 10,
            submittedAt: new Date(Date.now() - Math.random() * 3600000).toISOString(),
            status: 'graded',
            answers: isExam ? { '1': 'B', '2': 'False', '3': '3', '4': 'Linear equations have constant rate of change...' } : { text: 'Sample answer text' },
            graded: true,
            gradedBy: 1,
            gradedAt: new Date().toISOString()
          });
        });
      }
    });

    return submissions;
  }

  generateDeviceState() {
    return {
      controller: {
        status: 'Running',
        wifi: 'Connected, -54 dBm',
        clients: 6,
        firmware: 'v0.1.0',
        uptime: '3 days, 4 hours',
        api: 'Healthy',
        storage: '42% used',
        sdcard: '1.2 GB free',
        lastSnapshot: '2026-11-16T06:00:00Z'
      },
      peripherals: {
        uno: { connected: true, buttons: 'OK' },
        tft: { online: true, expressions: 'Active' }
      }
    };
  }

  // Data access methods
  getStudents(section = null) {
    if (section) return this.students.filter(s => s.section === section);
    return this.students;
  }

  getStudentByNumber(number) {
    return this.students.find(s => s.number === number);
  }

  getActivities(status = null) {
    if (status) return this.activities.filter(a => a.status === status);
    return this.activities;
  }

  getExams(status = null) {
    if (status) return this.exams.filter(e => e.status === status);
    return this.exams;
  }

  getSessions(state = null) {
    if (state) return this.sessions.filter(s => s.state === state);
    return this.sessions;
  }

  getSessionByCode(code) {
    return this.sessions.find(s => s.code === code);
  }

  getAttendance(date, section) {
    return this.attendance.filter(a => a.date === date && a.section === section);
  }

  getSubmissions(sessionId = null) {
    if (sessionId) return this.submissions.filter(s => s.sessionId === sessionId);
    return this.submissions;
  }

  getDeviceState() {
    return this.deviceState;
  }

  // Simulation helpers
  simulateTeacherState() {
    return {
      students: this.students,
      activities: this.activities,
      exams: this.exams,
      sessions: this.sessions,
      attendance: this.attendance,
      submissions: this.submissions,
      events: [],
      device: this.deviceState
    };
  }

  simulateStudentState(studentNumber) {
    const student = this.getStudentByNumber(studentNumber);
    if (!student) return null;

    const mySessions = this.sessions.filter(s => s.target === student.section && (s.state === 'ready' || s.state === 'live' || s.state === 'paused'));
    const mySubmissions = this.submissions.filter(s => s.studentId === student.id);

    return {
      session: mySessions[0] || null,
      availableWork: this.activities.filter(a => a.target === student.section && a.status === 'published').map(a => ({
        id: a.id,
        title: a.title,
        description: a.description,
        target: a.target,
        status: a.status
      })),
      mySubmissions,
      activeAttempt: null,
      resultsPolicy: { showCorrect: true }
    };
  }

  simulateJoinSession(code, studentNumber) {
    const session = this.getSessionByCode(code);
    const student = this.getStudentByNumber(studentNumber);

    if (!session || !student) return { ok: false, error: { code: 'NOT_FOUND', message: 'Session or student not found' } };
    if (session.target !== student.section) return { ok: false, error: { code: 'FORBIDDEN', message: 'Wrong section' } };
    if (session.state === 'ended' || session.state === 'expired') return { ok: false, error: { code: 'CONFLICT', message: 'Session not open' } };

    if (!session.joined.includes(student.id)) {
      session.joined.push(student.id);
    }

    return {
      ok: true,
      token: 'student-token-' + Math.random().toString(36).substr(2, 16),
      session: { code: session.code, title: session.refType === 'activity' ? this.activities.find(a => a.id === session.refId)?.title : this.exams.find(e => e.id === session.refId)?.title }
    };
  }

  simulateSubmitExam(sessionId, studentId, answers) {
    const session = this.sessions.find(s => s.id === sessionId);
    const exam = this.exams.find(e => e.id === session?.refId);
    if (!session || !exam) return { ok: false, error: { code: 'NOT_FOUND', message: 'Exam not found' } };

    let score = 0;
    exam.questions.forEach(q => {
      if (answers[q.id] !== undefined) {
        if (q.type === 'mc' || q.type === 'tf') {
          if (answers[q.id] === q.correct) score += 1;
        } else if (q.type === 'id') {
          if (String(answers[q.id]).toLowerCase().trim() === String(q.correct).toLowerCase().trim()) score += 1;
        }
        // Essay not auto-graded
      }
    });

    const percentage = Math.round((score / exam.questions.length) * 100);
    const passed = percentage >= exam.passingPct;

    return {
      ok: true,
      submission: {
        id: this.submissions.length + 1,
        sessionId,
        studentId,
        score: percentage,
        maxScore: 100,
        passed,
        timeout: false,
        duplicate: false
      }
    };
  }
}

// Singleton instance
export const mockData = new MockDataEngine();