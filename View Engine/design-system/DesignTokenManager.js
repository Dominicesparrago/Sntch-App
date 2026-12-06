/**
 * DesignTokenManager — Centralized design token management
 * Implements the DESIGN.md specification as CSS custom properties
 */

export class DesignTokenManager {
  constructor() {
    this.currentVariant = 'default';
    this.variants = {
      default: this.getDefaultTokens(),
      refined: this.getRefinedTokens(),
      modern: this.getModernTokens(),
      reimagined: this.getReimaginedTokens()
    };
    this.customTokens = {};
    this.listeners = new Set();
    this.applyTokens(this.variants.default);
  }

  getDefaultTokens() {
    return {
      // Colors - from DESIGN.md
      colors: {
        primary: '#14532D',
        primaryStrong: '#10281D',
        primarySoft: '#34D399',
        accent: '#059669',
        surface: '#F2F8F4',
        surfaceMuted: '#E4F1EA',
        text: '#14291E',
        border: '#DCE9E0',
        success: '#059669',
        warning: '#B45309',
        danger: '#B91C1C',
        // Extended
        emerald: '#059669',
        mint: '#34D399',
        pale: '#E2F2E8',
        bandSub: '#B7D5C4',
        successBg: '#ECFDF5',
        warningBg: '#FEF3C7',
        dangerBg: '#FEE2E2',
        scrim: 'rgba(16, 40, 29, 0.4)',
        scrimStrong: 'rgba(16, 40, 29, 0.6)',
        glassBg: 'rgba(242, 248, 244, 0.85)',
        glassBorder: 'rgba(220, 233, 224, 0.6)',
        glassHighlight: 'rgba(255, 255, 255, 0.4)',
        glassShadow: 'rgba(16, 40, 29, 0.15)'
      },
      // Typography
      typography: {
        family: "'Roboto Condensed', 'Arial Narrow', sans-serif",
        displayFamily: "'Roboto Condensed', 'Arial Narrow', sans-serif",
        monoFamily: "ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace",
        weights: { light: 300, normal: 400, medium: 500, bold: 700 },
        defaultWeight: 500,
        sizes: {
          xs: '11px', sm: '12px', base: '13px', md: '14px', lg: '15px',
          xl: '16px', '2xl': '18px', '3xl': '22px', '4xl': '26px',
          '5xl': '30px', '6xl': '34px'
        },
        lineHeights: { tight: '1.15', normal: '1.45', relaxed: '1.5' },
        letterSpacing: { tight: '-0.6px', normal: '0', wide: '0.5px' }
      },
      // Spacing
      spacing: {
        xs: '4px', sm: '8px', md: '12px', lg: '16px', xl: '24px',
        xxl: '32px', section: '48px',
        cardPad: '16px', cardGap: '12px', bandPad: '18px',
        side: '16px', touchTarget: '44px',
        buttonHeight: '50px', buttonHeightSm: '44px',
        topBar: '46px', tabBar: '84px', bottomTabs: '112px'
      },
      // Radius
      radius: {
        sm: '4px', md: '8px', lg: '12px', xl: '14px', '2xl': '16px',
        '3xl': '18px', '4xl': '24px', '5xl': '34px', '6xl': '48px',
        full: '9999px',
        card: '14px', band: '18px', control: '12px',
        segmented: '10px', sheet: '24px', toast: '14px',
        avatar: '10px', avatarLg: '14px', avatarXl: '22px', pill: '9999px'
      },
      // Motion
      motion: {
        fast: '120ms', normal: '180ms', slow: '260ms',
        transition: '340ms', progress: '900ms',
        sheetRise: '400ms', scrimFade: '220ms', pressScale: '150ms',
        easeStandard: 'cubic-bezier(0.16, 1, 0.3, 1)',
        easeOut: 'cubic-bezier(0.16, 1, 0.3, 1)',
        easeIn: 'cubic-bezier(0.4, 0, 1, 1)',
        easeSpring: 'cubic-bezier(0.34, 1.56, 0.64, 1)'
      },
      // Shadows
      shadows: {
        xs: '0 1px 2px rgba(16, 40, 29, 0.05)',
        sm: '0 1px 3px rgba(16, 40, 29, 0.08), 0 1px 2px rgba(16, 40, 29, 0.06)',
        md: '0 4px 6px rgba(16, 40, 29, 0.07), 0 2px 4px rgba(16, 40, 29, 0.06)',
        lg: '0 10px 15px rgba(16, 40, 29, 0.1), 0 4px 6px rgba(16, 40, 29, 0.05)',
        xl: '0 20px 25px rgba(16, 40, 29, 0.15), 0 10px 10px rgba(16, 40, 29, 0.04)',
        '2xl': '0 25px 50px rgba(16, 40, 29, 0.25)',
        inner: 'inset 0 2px 4px rgba(16, 40, 29, 0.06)',
        glass: 'inset 0 1px 0 rgba(255, 255, 255, 0.15), inset 0 -4px 0 rgba(0, 0, 0, 0.15), 0 24px 44px rgba(16, 40, 29, 0.35)',
        glassCard: '0 1px 2px rgba(16, 40, 29, 0.06), 0 8px 24px rgba(16, 40, 29, 0.08)',
        glassHover: '0 4px 12px rgba(16, 40, 29, 0.12), 0 16px 32px rgba(16, 40, 29, 0.1)'
      },
      // Z-index
      zIndex: {
        base: 0, dropdown: 100, sticky: 200, modalBackdrop: 1000,
        modal: 1100, popover: 1200, tooltip: 1300, toast: 1400,
        desktopTaskbar: 2000, phoneFrame: 2100, window: 3000, windowActive: 3100
      },
      // Breakpoints
      breakpoints: {
        sm: '640px', md: '768px', lg: '1024px', xl: '1280px', '2xl': '1536px'
      },
      // Glassmorphism recipes
      glass: {
        base: { bg: 'rgba(242, 248, 244, 0.85)', border: 'rgba(220, 233, 224, 0.6)', blur: 'blur(20px)', shadow: 'inset 0 1px 0 rgba(255, 255, 255, 0.15), inset 0 -4px 0 rgba(0, 0, 0, 0.15), 0 24px 44px rgba(16, 40, 29, 0.35)' },
        strong: { bg: 'rgba(242, 248, 244, 0.95)', border: 'rgba(220, 233, 224, 0.8)', blur: 'blur(30px)', shadow: 'inset 0 1px 0 rgba(255, 255, 255, 0.15), inset 0 -4px 0 rgba(0, 0, 0, 0.15), 0 24px 44px rgba(16, 40, 29, 0.35)' },
        card: { bg: 'rgba(255, 255, 255, 0.9)', border: '#DCE9E0', blur: 'blur(16px)', shadow: '0 1px 2px rgba(16, 40, 29, 0.06), 0 8px 24px rgba(16, 40, 29, 0.08)' },
        nav: { bg: 'rgba(16, 40, 29, 0.85)', border: 'rgba(52, 211, 153, 0.3)', blur: 'blur(24px)', shadow: '0 4px 24px rgba(16, 40, 29, 0.3)' }
      },
      // Component specifics
      components: {
        desktop: { bg: '#DCEBE2', taskbarBg: 'rgba(16, 40, 29, 0.9)', taskbarBorder: 'rgba(52, 211, 153, 0.2)', taskbarBlur: 'blur(24px)', iconSize: '48px', iconGap: '8px' },
        phone: { frameWidth: '372px', frameHeight: '790px', frameRadius: '48px', framePadding: '10px', screenRadius: '38px', statusBar: '36px', navBar: '80px' },
        hardware: { tftWidth: '160px', tftHeight: '128px', tftScale: '2', bezelRadius: '16px', bezelBg: '#050B14', unitBg: '#2B3B33', unitRadius: '34px', buttonSize: '52px', ledSize: '8px' }
      },
      // Focus & accessibility
      accessibility: {
        focusRing: '2px solid #059669',
        focusRingOffset: '2px',
        focusRingInset: 'inset 0 0 0 2px #059669',
        selectionBg: '#34D399',
        selectionText: '#14291E',
        selectionShadow: '0 1px 14px #F2F8F4'
      }
    };
  }

  getRefinedTokens() {
    const base = this.getDefaultTokens();
    return {
      ...base,
      colors: {
        ...base.colors,
        // Slightly refined colors
        primary: '#166534',
        primarySoft: '#22C55E',
        glassBg: 'rgba(242, 248, 244, 0.9)',
        glassBorder: 'rgba(220, 233, 224, 0.7)'
      },
      radius: {
        ...base.radius,
        card: '16px',
        band: '20px',
        control: '14px'
      },
      spacing: {
        ...base.spacing,
        cardPad: '18px',
        cardGap: '14px'
      }
    };
  }

  getModernTokens() {
    const base = this.getDefaultTokens();
    return {
      ...base,
      colors: {
        ...base.colors,
        // Modern adjustments
        primary: '#059669',
        primaryStrong: '#065F46',
        primarySoft: '#34D399',
        surface: '#F0FDF4',
        surfaceMuted: '#DCFCE7',
        text: '#14532D',
        border: '#A7F3D0',
        glassBg: 'rgba(240, 253, 244, 0.85)',
        glassBorder: 'rgba(167, 243, 208, 0.6)',
        glassHighlight: 'rgba(255, 255, 255, 0.6)'
      },
      typography: {
        ...base.typography,
        family: "'Inter', 'Roboto Condensed', sans-serif",
        displayFamily: "'Inter', 'Roboto Condensed', sans-serif",
        sizes: {
          ...base.typography.sizes,
          '5xl': '32px', '6xl': '36px'
        }
      },
      radius: {
        ...base.radius,
        card: '16px',
        band: '24px',
        control: '12px',
        xl: '16px', '2xl': '20px', '3xl': '28px', '4xl': '32px'
      },
      spacing: {
        ...base.spacing,
        cardPad: '20px',
        cardGap: '16px',
        bandPad: '24px'
      },
      motion: {
        ...base.motion,
        transition: '280ms',
        easeStandard: 'cubic-bezier(0.2, 0.8, 0.2, 1)'
      },
      glass: {
        ...base.glass,
        base: { ...base.glass.base, blur: 'blur(24px)' },
        strong: { ...base.glass.strong, blur: 'blur(40px)' },
        card: { ...base.glass.card, blur: 'blur(20px)' }
      }
    };
  }

  getReimaginedTokens() {
    const base = this.getDefaultTokens();
    return {
      ...base,
      colors: {
        ...base.colors,
        // Complete reimagining - darker, more atmospheric
        primary: '#064E3B',
        primaryStrong: '#022C22',
        primarySoft: '#10B981',
        accent: '#34D399',
        surface: '#0D1F17',
        surfaceMuted: '#14291E',
        text: '#E2F2E8',
        border: '#1A3A2E',
        glassBg: 'rgba(13, 31, 23, 0.9)',
        glassBorder: 'rgba(52, 211, 153, 0.2)',
        glassHighlight: 'rgba(52, 211, 153, 0.1)',
        glassShadow: 'rgba(0, 0, 0, 0.4)',
        success: '#10B981',
        warning: '#F59E0B',
        danger: '#EF4444',
        desktop: { bg: '#0A1A12', taskbarBg: 'rgba(226, 242, 232, 0.1)', taskbarBorder: 'rgba(52, 211, 153, 0.15)', taskbarBlur: 'blur(24px)' }
      },
      typography: {
        ...base.typography,
        family: "'Space Grotesk', 'Roboto Condensed', sans-serif",
        displayFamily: "'Space Grotesk', 'Roboto Condensed', sans-serif",
        defaultWeight: 400
      },
      radius: {
        ...base.radius,
        card: '12px',
        band: '16px',
        control: '8px',
        xl: '12px', '2xl': '16px', '3xl': '20px'
      },
      motion: {
        ...base.motion,
        transition: '320ms',
        easeStandard: 'cubic-bezier(0.25, 0.46, 0.45, 0.94)'
      },
      glass: {
        base: { bg: 'rgba(13, 31, 23, 0.9)', border: 'rgba(52, 211, 153, 0.2)', blur: 'blur(16px)', shadow: '0 8px 32px rgba(0, 0, 0, 0.3)' },
        strong: { bg: 'rgba(13, 31, 23, 0.95)', border: 'rgba(52, 211, 153, 0.3)', blur: 'blur(24px)', shadow: '0 12px 40px rgba(0, 0, 0, 0.4)' },
        card: { bg: 'rgba(20, 41, 30, 0.9)', border: 'rgba(52, 211, 153, 0.15)', blur: 'blur(12px)', shadow: '0 4px 16px rgba(0, 0, 0, 0.2)' },
        nav: { bg: 'rgba(13, 31, 23, 0.95)', border: 'rgba(52, 211, 153, 0.25)', blur: 'blur(20px)', shadow: '0 4px 24px rgba(0, 0, 0, 0.4)' }
      }
    };
  }

  /**
   * Apply tokens to CSS custom properties
   * @param {Object} tokens - Token object
   */
  applyTokens(tokens) {
    const root = document.documentElement;
    this.flattenTokens(tokens, '').forEach((value, key) => {
      root.style.setProperty(`--${key}`, value);
    });
    this.notifyListeners();
  }

  flattenTokens(obj, prefix = '') {
    const result = new Map();
    for (const [key, value] of Object.entries(obj)) {
      const newKey = prefix ? `${prefix}-${key}` : key;
      if (value && typeof value === 'object' && !Array.isArray(value)) {
        this.flattenTokens(value, newKey).forEach((v, k) => result.set(k, v));
      } else {
        result.set(newKey, value);
      }
    }
    return result;
  }

  /**
   * Get all current tokens as flat object
   * @returns {Object}
   */
  getAllTokens() {
    const root = document.documentElement;
    const tokens = {};
    const style = getComputedStyle(root);
    for (let i = 0; i < style.length; i++) {
      const prop = style[i];
      if (prop.startsWith('--')) {
        tokens[prop.substring(2)] = style.getPropertyValue(prop).trim();
      }
    }
    return tokens;
  }

  /**
   * Switch design variant
   * @param {string} variant - Variant name
   */
  setVariant(variant) {
    if (!this.variants[variant]) {
      console.warn(`Unknown variant: ${variant}`);
      return;
    }
    this.currentVariant = variant;
    this.applyTokens(this.variants[variant]);
    this.notifyListeners({ variant });
  }

  /**
   * Get current variant name
   * @returns {string}
   */
  getCurrentVariant() {
    return this.currentVariant;
  }

  /**
   * Get available variants
   * @returns {string[]}
   */
  getVariants() {
    return Object.keys(this.variants);
  }

  /**
   * Set a custom token value
   * @param {string} key - Token key (e.g., 'color-primary')
   * @param {string} value - Token value
   */
  setToken(key, value) {
    this.customTokens[key] = value;
    document.documentElement.style.setProperty(`--${key}`, value);
    this.notifyListeners({ key, value });
  }

  /**
   * Get a token value
   * @param {string} key - Token key
   * @returns {string}
   */
  getToken(key) {
    return getComputedStyle(document.documentElement).getPropertyValue(`--${key}`).trim();
  }

  /**
   * Reset to default variant
   */
  reset() {
    this.customTokens = {};
    this.setVariant('default');
  }

  /**
   * Subscribe to token changes
   * @param {Function} callback
   * @returns {Function} Unsubscribe
   */
  subscribe(callback) {
    this.listeners.add(callback);
    return () => this.listeners.delete(callback);
  }

  notifyListeners(data = {}) {
    this.listeners.forEach(cb => {
      try {
        cb({ ...data, variant: this.currentVariant, tokens: this.getAllTokens() });
      } catch (e) {
        console.error('DesignTokenManager listener error:', e);
      }
    });
  }

  /**
   * Export current tokens as JSON
   * @returns {string}
   */
  exportTokens() {
    return JSON.stringify(this.getAllTokens(), null, 2);
  }

  /**
   * Import tokens from JSON
   * @param {string} json
   */
  importTokens(json) {
    try {
      const tokens = JSON.parse(json);
      this.customTokens = { ...tokens };
      this.applyTokens({ ...this.variants[this.currentVariant], ...tokens });
    } catch (e) {
      console.error('Failed to import tokens:', e);
    }
  }
}