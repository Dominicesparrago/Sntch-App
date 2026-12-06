/**
 * DesignComparison — Interactive design variant comparison tool
 */

export class DesignComparison {
  constructor(state, eventBus, designTokens) {
    this.state = state;
    this.eventBus = eventBus;
    this.designTokens = designTokens;
    this.windowRef = null;
    this.currentVariant = 'original';
    this.variants = ['original', 'refined', 'modern', 'reimagined'];
    this.variantLabels = {
      original: 'Original UI/UX',
      refined: 'Refined Original',
      modern: 'Modern Redesign',
      reimagined: 'Complete Reimagination'
    };
    this.variantDescriptions = {
      original: 'The current production design as implemented in the Android app and prototypes.',
      refined: 'Improvements to the existing design while retaining visual identity and structure. Corrects inconsistencies with DESIGN.md.',
      modern: 'Restructured layouts, navigation, and components for improved usability and visual consistency. Modern design patterns.',
      reimagined: 'Entirely new interface structure and user experience while preserving purpose, features, branding, and constraints.'
    };
    this.comparisonViews = ['mobile', 'desktop', 'hardware'];
    this.activeView = 'mobile';
    this.syncNavigation = true;
    this.phoneFrameRef = null;
  }

  createWindow() {
    const windowEl = document.createElement('div');
    windowEl.className = 'window';
    windowEl.dataset.appId = 'design-compare';
    windowEl.style.width = '1200px';
    windowEl.style.height = '800px';
    windowEl.style.left = '50px';
    windowEl.style.top = '50px';

    windowEl.innerHTML = `
      <div class="window-header">
        <div class="window-title">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/></svg>
          Design Comparison
        </div>
        <div class="window-controls">
          <button class="window-control minimize" title="Minimize"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M5 12h14"/></svg></button>
          <button class="window-control close" title="Close"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><path d="M18 6L6 18"/><path d="M6 6l12 12"/></svg></button>
        </div>
      </div>
      <div class="window-content" style="display: flex; flex-direction: column; height: 100%; padding: 0;">
        <!-- Design Switcher -->
        <div class="design-switcher" id="designSwitcher">
          ${this.variants.map(v => `
            <button class="design-btn ${v === this.currentVariant ? 'active' : ''}" data-variant="${v}" title="${this.variantDescriptions[v]}">
              ${this.variantLabels[v]}
            </button>
          `).join('')}
          <div style="flex: 1;"></div>
          <label style="display: flex; align-items: center; gap: 4px; font-size: 11px; color: var(--color-text-muted);">
            <input type="checkbox" id="syncNav" ${this.syncNavigation ? 'checked' : ''}> Sync Navigation
          </label>
        </div>

        <!-- View Tabs -->
        <div style="display: flex; gap: 4px; padding: 8px 12px; background: var(--color-surface); border-bottom: 1px solid var(--color-line);">
          ${this.comparisonViews.map(v => `
            <button class="design-btn ${v === this.activeView ? 'active' : ''}" data-view="${v}" style="padding: 6px 12px; font-size: 12px;">
              ${v.charAt(0).toUpperCase() + v.slice(1)}
            </button>
          `).join('')}
          <div style="flex: 1;"></div>
          <button class="btn btn-sm" id="btnCaptureAll">Capture All</button>
          <button class="btn btn-sm" id="btnSideBySide">Side by Side</button>
        </div>

        <!-- Comparison Grid -->
        <div class="comparison-grid" id="comparisonGrid"></div>
      </div>
    `;

    this.windowRef = windowEl;
    this.setupEvents();
    this.renderComparison();
    return windowEl;
  }

  setupEvents() {
    const w = this.windowRef;

    // Variant switcher
    w.querySelectorAll('.design-btn[data-variant]').forEach(btn => {
      btn.addEventListener('click', () => this.switchVariant(btn.dataset.variant));
    });

    // View tabs
    w.querySelectorAll('.design-btn[data-view]').forEach(btn => {
      btn.addEventListener('click', () => this.switchView(btn.dataset.view));
    });

    // Sync navigation
    w.querySelector('#syncNav').addEventListener('change', (e) => {
      this.syncNavigation = e.target.checked;
    });

    // Actions
    w.querySelector('#btnCaptureAll').addEventListener('click', () => this.captureAll());
    w.querySelector('#btnSideBySide').addEventListener('click', () => this.openSideBySide());
  }

  switchVariant(variant) {
    if (!this.variants.includes(variant)) return;

    this.currentVariant = variant;
    this.designTokens.setVariant(variant === 'original' ? 'default' : variant);

    this.windowRef.querySelectorAll('.design-btn[data-variant]').forEach(btn => {
      btn.classList.toggle('active', btn.dataset.variant === variant);
    });

    this.renderComparison();

    // Update phone frame if visible
    if (window.phoneFrame && window.phoneFrame.isVisible()) {
      window.phoneFrame.applyDesignVariant(variant);
    }

    // Update hardware simulator
    if (window.hardwareSim && window.hardwareSim.windowRef) {
      window.hardwareSim.applyDesignVariant(variant);
    }

    this.eventBus.emit('design:variant-changed', { variant });
    this.eventBus.emit('console:log', { message: `Switched to ${this.variantLabels[variant]}`, level: 'info' });
  }

  switchView(view) {
    if (!this.comparisonViews.includes(view)) return;

    this.activeView = view;
    this.windowRef.querySelectorAll('.design-btn[data-view]').forEach(btn => {
      btn.classList.toggle('active', btn.dataset.view === view);
    });

    this.renderComparison();
  }

  renderComparison() {
    const grid = this.windowRef.querySelector('#comparisonGrid');
    if (!grid) return;

    const screens = this.getScreensForView(this.activeView);

    grid.innerHTML = this.variants.map(variant => `
      <div class="comparison-panel" data-variant="${variant}">
        <div class="comparison-panel-header">
          <span class="comparison-panel-title">${this.variantLabels[variant]}</span>
          <span class="comparison-panel-badge badge badge-${variant === 'original' ? 'neutral' : variant === 'refined' ? 'success' : variant === 'modern' ? 'success' : 'warning'}">${variant}</span>
        </div>
        <div class="comparison-panel-content">
          ${screens.map(screen => this.renderScreenPreview(screen, variant)).join('')}
        </div>
      </div>
    `).join('');
  }

  getScreensForView(view) {
    const screens = {
      mobile: [
        { id: 'splash', name: 'Splash', component: 'SplashScreen' },
        { id: 'access', name: 'Access/Role Select', component: 'AccessScreen' },
        { id: 'tlogin', name: 'Teacher Login', component: 'TeacherLoginScreen' },
        { id: 'slogin', name: 'Student Login', component: 'StudentLoginScreen' },
        { id: 'tdash', name: 'Teacher Dashboard', component: 'TeacherDashboardScreen' },
        { id: 'sdash', name: 'Student Dashboard', component: 'StudentDashboardScreen' },
        { id: 'classroom', name: 'Classroom/Roster', component: 'ClassroomScreen' },
        { id: 'attend', name: 'Attendance', component: 'AttendanceScreen' },
        { id: 'learning', name: 'Learning/Activities', component: 'LearningScreen' },
        { id: 'sessions', name: 'Sessions', component: 'SessionsScreen' },
        { id: 'subs', name: 'Submissions/Grading', component: 'SubmissionsScreen' },
        { id: 'work', name: 'Student Work', component: 'WorkScreen' },
        { id: 'q', name: 'Exam/Quiz', component: 'QuizScreen' },
        { id: 'results', name: 'Results', component: 'ResultsScreen' },
        { id: 'records', name: 'Records', component: 'RecordsScreen' }
      ],
      desktop: [
        { id: 'desktop-dash', name: 'Desktop Dashboard', component: 'DesktopDashboardScreen' },
        { id: 'desktop-classroom', name: 'Classroom Management', component: 'DesktopClassroomScreen' },
        { id: 'desktop-sessions', name: 'Session Control', component: 'DesktopSessionsScreen' },
        { id: 'desktop-grading', name: 'Grading Interface', component: 'DesktopGradingScreen' },
        { id: 'desktop-records', name: 'Records & Reports', component: 'DesktopRecordsScreen' },
        { id: 'desktop-settings', name: 'Settings', component: 'DesktopSettingsScreen' }
      ],
      hardware: [
        { id: 'hw-face', name: 'Expressions', component: 'HardwareFaceScreen' },
        { id: 'hw-menu', name: 'Device Menu', component: 'HardwareMenuScreen' },
        { id: 'hw-qr-controller', name: 'Controller QR', component: 'HardwareControllerQRScreen' },
        { id: 'hw-qr-activity', name: 'Activity QR', component: 'HardwareActivityQRScreen' },
        { id: 'hw-detail', name: 'Menu Details', component: 'HardwareDetailScreen' }
      ]
    };
    return screens[view] || screens.mobile;
  }

  renderScreenPreview(screen, variant) {
    // Generate a visual preview of the screen for the given variant
    // This creates a simplified representation since we can't render the full app in each panel
    const variantStyles = this.getVariantStyles(variant);

    return `
      <div class="screen-preview" data-screen="${screen.id}" style="margin-bottom: 16px; padding: 12px; background: ${variantStyles.surface}; border: 1px solid ${variantStyles.border}; border-radius: 8px;">
        <div style="display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px;">
          <span style="font-weight: 600; color: ${variantStyles.text}; font-size: 13px;">${screen.name}</span>
          <span style="font-size: 10px; color: ${variantStyles.muted}; text-transform: uppercase;">${screen.id}</span>
        </div>
        <div class="screen-mockup" style="width: 100%; aspect-ratio: 9/16; background: ${variantStyles.bg}; border-radius: 8px; border: 1px solid ${variantStyles.border}; position: relative; overflow: hidden;">
          ${this.renderScreenMockup(screen.id, variantStyles)}
        </div>
        <div style="margin-top: 8px; display: flex; gap: 4px; flex-wrap: wrap;">
          ${this.getScreenComponents(screen.id).map(comp => `
            <span class="badge badge-neutral" style="font-size: 10px; background: ${variantStyles.primary}20; color: ${variantStyles.primary}; border-color: ${variantStyles.primary}40;">${comp}</span>
          `).join('')}
        </div>
      </div>
    `;
  }

  getVariantStyles(variant) {
    const base = {
      primary: '#14532D',
      text: '#14291E',
      muted: '#60766A',
      bg: '#F2F8F4',
      surface: '#FFFFFF',
      border: '#DCE9E0'
    };

    const variants = {
      original: base,
      refined: { ...base, primary: '#166534', border: '#A7F3D0', surface: '#F0FDF4' },
      modern: { ...base, primary: '#059669', text: '#14532D', bg: '#F0FDF4', surface: '#FFFFFF', border: '#A7F3D0' },
      reimagined: { primary: '#064E3B', text: '#E2F2E8', muted: '#9FB8AA', bg: '#0D1F17', surface: '#14291E', border: '#1A3A2E' }
    };

    return variants[variant] || base;
  }

  renderScreenMockup(screenId, styles) {
    // Render a simplified mockup based on screen type
    const mockups = {
      'splash': `<div style="display: flex; flex-direction: column; align-items: center; justify-content: center; height: 100%; color: ${styles.primary};"><div style="width: 60px; height: 60px; border-radius: 50%; background: ${styles.primary}; margin-bottom: 12px;"></div><div style="font-weight: 700; font-size: 18px; letter-spacing: 4px;">SNTCH</div></div>`,
      'access': `<div style="display: flex; flex-direction: column; align-items: center; justify-content: center; height: 100%; padding: 20px; color: ${styles.text};"><div style="font-weight: 700; font-size: 18px; margin-bottom: 8px;">Who are you?</div><div style="display: flex; flex-direction: column; gap: 12px; width: 80%;"><div style="padding: 16px; background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 12px; text-align: center;"><strong>I'm a Teacher</strong></div><div style="padding: 16px; background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 12px; text-align: center;"><strong>I'm a Student</strong></div></div></div>`,
      'tlogin': `<div style="padding: 20px; color: ${styles.text};"><div style="font-weight: 700; font-size: 18px; margin-bottom: 4px;">Welcome back</div><div style="color: ${styles.muted}; margin-bottom: 20px;">Sign in with your school email.</div><div style="margin-bottom: 12px;"><label style="display: block; font-size: 12px; font-weight: 600; color: ${styles.muted}; margin-bottom: 6px;">School email</label><input type="email" style="width: 100%; padding: 12px; border: 1px solid ${styles.border}; border-radius: 8px; background: ${styles.surface};" value="m.reyes@school.edu"></div><button style="width: 100%; padding: 14px; background: ${styles.primary}; color: white; border: none; border-radius: 8px; font-weight: 600;">Sign in</button></div>`,
      'tdash': `<div style="padding: 16px; color: ${styles.text}; background: linear-gradient(135deg, ${styles.primary} 0%, ${styles.primary}dd 100%); border-radius: 12px 12px 0 0; position: relative;"><div style="position: absolute; right: -20px; bottom: -20px; width: 80px; height: 80px; background: ${styles.primary}20; border-radius: 50%;"></div><div style="font-size: 14px; color: ${styles.primary}cc;">Good morning, Ms. Reyes</div><div style="font-weight: 700; font-size: 22px; margin: 8px 0;">Grade 8, Narra</div><div style="font-size: 13px; color: ${styles.primary}cc;">Room 204, Monday</div></div><div style="padding: 16px;"><div style="display: grid; grid-template-columns: 1fr 1fr; gap: 12px; margin-bottom: 16px;">${[['6','Registered students'],['1','Active session'],['1','Pending submissions'],['2','Pending grading']].map(([v,l]) => `<div style="background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 8px; padding: 12px; text-align: center;"><div style="font-weight: 700; font-size: 20px; color: ${styles.primary};">${v}</div><div style="font-size: 11px; color: ${styles.muted};">${l}</div></div>`).join('')}</div></div>`,
      'sdash': `<div style="padding: 16px; color: ${styles.text}; background: linear-gradient(135deg, ${styles.primary} 0%, ${styles.primary}dd 100%); border-radius: 12px 12px 0 0;"><div style="font-size: 13px; color: ${styles.primary}cc;">Hi, Ana</div><div style="font-weight: 700; font-size: 22px; margin: 8px 0;">Grade 8, Narra</div><div style="font-size: 13px; color: ${styles.primary}cc;">Student 2024-0101</div></div><div style="padding: 16px;"><div style="background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 8px; padding: 16px; margin-bottom: 12px;"><div style="display: flex; align-items: center; gap: 12px;"><div style="width: 8px; height: 8px; border-radius: 50%; background: ${styles.primary};"></div><div><strong>Connected</strong><div style="font-size: 12px; color: ${styles.muted};">Room 204, session live</div></div></div></div><div style="background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 8px; padding: 16px;"><h4 style="margin-bottom: 8px;">Quiz 3: Fractions</h4><div style="font-size: 12px; color: ${styles.muted}; margin-bottom: 12px;">Due tomorrow, 5:00 PM. 4 questions, 10 pts.</div><button style="width: 100%; padding: 14px; background: ${styles.primary}; color: white; border: none; border-radius: 8px; font-weight: 600;">Continue</button></div></div>`,
      'q': `<div style="padding: 16px; color: ${styles.text};"><div style="display: flex; justify-content: space-between; margin-bottom: 8px;"><strong>Quiz 3: Fractions</strong></div><div style="height: 4px; background: ${styles.pale || styles.border}; border-radius: 2px; overflow: hidden; margin-bottom: 16px;"><div style="width: 25%; height: 100%; background: ${styles.primary}; border-radius: 2px;"></div></div><div style="background: ${styles.surface}; border: 1px solid ${styles.border}; border-radius: 8px; padding: 16px; margin-bottom: 16px;"><div style="font-size: 11px; font-weight: 600; color: ${styles.primary}; margin-bottom: 8px;">Multiple Choice, 2 pts</div><div style="font-weight: 600; margin-bottom: 12px;">Which fraction is equivalent to 2/4?</div><div style="display: flex; flex-direction: column; gap: 8px;">${['1/2','2/3','3/8','4/5'].map((opt,i) => `<button style="padding: 12px; border: 1px solid ${styles.border}; background: ${i===0?styles.pale:styles.surface}; border-radius: 8px; text-align: left; color: ${styles.text}; ${i===0?'border-color: '+styles.primary+'; background: '+styles.pale:''};">${opt}</button>`).join('')}</div></div><div style="display: flex; gap: 8px;"><button style="flex: 1; padding: 12px; border: 1px solid ${styles.border}; background: ${styles.surface}; border-radius: 8px; color: ${styles.text};">Previous</button><button style="flex: 1; padding: 12px; background: ${styles.primary}; color: white; border: none; border-radius: 8px;">Next</button></div></div>`,
      'hw-face': `<div style="display: flex; flex-direction: column; align-items: center; justify-content: center; height: 100%; padding: 20px;"><canvas width="160" height="128" style="width: 100%; max-width: 320px; height: auto; image-rendering: pixelated; border: 2px solid ${styles.border}; border-radius: 4px; background: #050B14;"></canvas><div style="margin-top: 12px; font-size: 12px; color: ${styles.muted};">TFT 160×128 Simulation</div></div>`,
      'hw-menu': `<div style="padding: 16px; background: ${styles.bg}; color: ${styles.text}; font-family: monospace; font-size: 12px; line-height: 1.8;">▶ DEVICE STATUS\n  CONTROLLER QR\n  ACTIVITY QR\n  SESSION\n  HELP REQUESTS\n  STORAGE\n  PERIPHERAL\n  RESTART\n  SHUTDOWN</div>`,
      'hw-qr-controller': `<div style="display: flex; flex-direction: column; align-items: center; justify-content: center; height: 100%; padding: 20px; background: ${styles.bg};"><div style="width: 120px; height: 120px; background: white; border: 2px solid ${styles.border}; margin-bottom: 12px; position: relative;"><div style="position: absolute; inset: 10px; background: ${styles.primary}; opacity: 0.1;"></div></div><div style="font-weight: 700; color: ${styles.primary}; font-family: monospace; letter-spacing: 4px;">K7P2X9</div><div style="font-size: 11px; color: ${styles.muted}; margin-top: 4px;">CONTROLLER QR</div></div>`,
      'default': `<div style="display: flex; align-items: center; justify-content: center; height: 100%; color: ${styles.muted};">Screen preview for ${screenId}</div>`
    };

    return mockups[screenId] || mockups.default;
  }

  getScreenComponents(screenId) {
    const components = {
      'splash': ['Mascot', 'Brand', 'Animation'],
      'access': ['Role Cards', 'Navigation'],
      'tlogin': ['Email Input', 'Primary Button', 'Links'],
      'tdash': ['Band', 'StatStrip', 'QuickActions', 'PersonRow'],
      'sdash': ['Band', 'ConnectionCard', 'Work Card', 'Stats'],
      'q': ['TopBar', 'Progress', 'AnswerOption', 'ButtonRow'],
      'hw-face': ['Canvas', 'Expressions', 'Transitions'],
      'hw-menu': ['Menu List', 'Navigation', 'Selection'],
      'hw-qr-controller': ['QR Canvas', 'Code Display', 'Labels']
    };
    return components[screenId] || ['Components'];
  }

  captureAll() {
    this.eventBus.emit('console:log', { message: 'Capturing screenshots for all variants...', level: 'info' });
    // Would integrate with screenshot capture
  }

  openSideBySide() {
    this.eventBus.emit('console:log', { message: 'Opening side-by-side comparison view...', level: 'info' });
    // Would open a dedicated side-by-side view
  }

  show() {
    if (!this.windowRef) {
      this.windowRef = this.createWindow();
      document.getElementById('windowContainer').appendChild(this.windowRef);
      requestAnimationFrame(() => this.windowRef.classList.add('show'));
      window.desktopManager.focusWindow(this.windowRef);
    } else {
      this.windowRef.classList.add('show');
      this.windowRef.style.display = 'flex';
    }
  }

  hide() {
    if (this.windowRef) {
      this.windowRef.classList.remove('show');
      this.windowRef.style.display = 'none';
    }
  }

  toggle() {
    if (this.windowRef && this.windowRef.classList.contains('show')) this.hide(); else this.show();
  }
}