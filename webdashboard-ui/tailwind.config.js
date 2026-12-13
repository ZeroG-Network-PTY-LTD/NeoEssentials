/**
 * Tailwind v3, bridged to the ZeroG "Ground Station" tokens in src/theme.css.
 *
 * Colour utilities read the CSS variables, so they follow html[data-theme] (Night console /
 * Daylight chart) with no `dark:` variant: bg-panel, text-ink-2, border-rule, text-st-online...
 * Because the colours are var() references, opacity modifiers (bg-panel/50) do not apply,
 * which is intended: surfaces are opaque.
 *
 * The radius, shadow, blur, drop-shadow and background-image scales are replaced, not
 * extended, so a leftover rounded-lg / rounded-full / shadow-lg / blur-2xl / bg-gradient-to-r
 * cannot reintroduce the old look: every radius step is 2px, every shadow step is none.
 *
 * @type {import('tailwindcss').Config}
 */
const v = (name) => `var(--${name})`;

const radius2 = {
  none: '0',
  xs: '2px',
  sm: '2px',
  DEFAULT: '2px',
  md: '2px',
  lg: '2px',
  xl: '2px',
  '2xl': '2px',
  '3xl': '2px',
  full: '2px',
};

const noBlur = { none: '0', sm: '0', DEFAULT: '0', md: '0', lg: '0', xl: '0', '2xl': '0', '3xl': '0' };
const noDropShadow = {
  none: '0 0 #0000',
  sm: '0 0 #0000',
  DEFAULT: '0 0 #0000',
  md: '0 0 #0000',
  lg: '0 0 #0000',
  xl: '0 0 #0000',
  '2xl': '0 0 #0000',
};

export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    borderRadius: radius2,
    boxShadow: {
      none: 'none',
      sm: 'none',
      DEFAULT: 'none',
      md: 'none',
      lg: 'none',
      xl: 'none',
      '2xl': 'none',
      inner: 'none',
      // The only elevation in the system: the primary button's key edge.
      key: 'var(--key-edge)',
      // 3px inset state bars.
      'bar-accent': 'inset 3px 0 0 var(--accent)',
      'bar-status': 'inset 3px 0 0 var(--st)',
      'bar-danger': 'inset 3px 0 0 var(--danger)',
    },
    blur: noBlur,
    backdropBlur: noBlur,
    dropShadow: noDropShadow,
    backgroundImage: { none: 'none' },
    extend: {
      colors: {
        bg: v('bg'),
        'bg-deep': v('bg-deep'),
        panel: v('panel'),
        'panel-2': v('panel-2'),
        rule: v('rule'),
        'rule-strong': v('rule-strong'),
        ink: v('ink'),
        'ink-2': v('ink-2'),
        'ink-3': v('ink-3'),
        accent: v('accent'),
        'accent-hover': v('accent-hover'),
        'accent-press': v('accent-press'),
        'on-accent': v('on-accent'),
        link: v('link'),
        ring: v('ring'),
        danger: v('danger'),
        warning: v('warning'),
        ok: v('ok'),
        'st-new': v('st-new'),
        'st-triaged': v('st-triaged'),
        'st-progress': v('st-progress'),
        'st-waiting': v('st-waiting'),
        'st-testing': v('st-testing'),
        'st-fixed': v('st-fixed'),
        'st-closed': v('st-closed'),
        'st-online': v('st-online'),
        'st-offline': v('st-offline'),
        'st-pending': v('st-pending'),
        'st-reviewed': v('st-reviewed'),
        'st-dismissed': v('st-dismissed'),
        'st-banned': v('st-banned'),
        'st-muted': v('st-muted'),
        'st-jailed': v('st-jailed'),
        'st-frozen': v('st-frozen'),
        st: v('st'),
      },
      borderColor: {
        DEFAULT: v('rule'),
      },
      ringColor: {
        DEFAULT: v('ring'),
      },
      ringOffsetColor: {
        DEFAULT: v('bg'),
      },
      fontFamily: {
        sans: [v('ff-text')],
        text: [v('ff-text')],
        display: [v('ff-display')],
        mono: [v('ff-mono')],
      },
      transitionDuration: {
        DEFAULT: '120ms',
      },
      maxWidth: {
        wrap: '1200px',
      },
    },
  },
  plugins: [],
};
