/**
 * Small inline SVG icon set for toolbars. Icons use `currentColor` so they follow
 * the active theme, and are drawn as recognisable pictograms (instead of ambiguous
 * unicode glyphs). Schematic symbols follow the usual IEC/ANSI-style drawings.
 */
import type { ReactNode } from 'react';

interface IconProps {
  /** Pixel size of the (square) icon. Defaults to 16. */
  size?: number;
}

function Svg({ size = 16, children, wide = false }: IconProps & { children: ReactNode; wide?: boolean }) {
  const w = wide ? Math.round(size * 1.5) : size;
  return (
    <svg
      width={w}
      height={size}
      viewBox={wide ? '0 0 24 16' : '0 0 16 16'}
      fill="none"
      stroke="currentColor"
      strokeWidth={1.4}
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
      className="gk-icon"
    >
      {children}
    </svg>
  );
}

/* ---------------------------- action icons ---------------------------- */

/** Curved arrow left. */
export const IconUndo = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5.5 3L2.5 6l3 3" />
    <path d="M2.5 6h6a4 4 0 0 1 0 8H6" />
  </Svg>
);

/** Curved arrow right. */
export const IconRedo = (p: IconProps) => (
  <Svg {...p}>
    <path d="M10.5 3l3 3-3 3" />
    <path d="M13.5 6h-6a4 4 0 0 0 0 8H10" />
  </Svg>
);

/** Circular arrow clockwise. */
export const IconRotateCw = (p: IconProps) => (
  <Svg {...p}>
    <path d="M13 8a5 5 0 1 1-1.8-3.8" />
    <path d="M13 2.5v3h-3" />
  </Svg>
);

/** Circular arrow counter-clockwise. */
export const IconRotateCcw = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 8a5 5 0 1 0 1.8-3.8" />
    <path d="M3 2.5v3h3" />
  </Svg>
);

/** Two overlapping squares: duplicate. */
export const IconCopy = (p: IconProps) => (
  <Svg {...p}>
    <rect x="5.5" y="5.5" width="8" height="8" rx="1" />
    <path d="M10.5 5.5v-3h-8v8h3" />
  </Svg>
);

/** Trash can. */
export const IconTrash = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 4h11M6 4V2.5h4V4M4 4l.7 9.5h6.6L12 4M6.5 7v4M9.5 7v4" />
  </Svg>
);

/* -------------------------- schematic symbols -------------------------- */

/** Ground symbol. */
export const SymGnd = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M12 1v6M5 7h14M8 10.5h8M10.5 14h3" />
  </Svg>
);

/** Resistor (box). */
export const SymResistor = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M1 8h4M19 8h4" />
    <rect x="5" y="5" width="14" height="6" />
  </Svg>
);

/** Inductor (coil). */
export const SymInductor = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M1 10h3a2.5 3.5 0 0 1 5 0a2.5 3.5 0 0 1 5 0a2.5 3.5 0 0 1 5 0h4" />
  </Svg>
);

/** Capacitor (two plates). */
export const SymCapacitor = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M1 8h9M14 8h9M10 2.5v11M14 2.5v11" />
  </Svg>
);

/** Diode (triangle + bar). */
export const SymDiode = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M1 8h6M17 8h6M17 3v10" />
    <path d="M7 3v10l10-5z" />
  </Svg>
);

/** MOSFET (gate, channel, drain, source). */
export const SymMosfet = (p: IconProps) => (
  <Svg {...p} wide>
    <path d="M2 8h6M8 3v10M11 3v3M11 6.5v3M11 10v3M11 4h9v-3M11 12h9v3M11 8h5" />
  </Svg>
);

/** Voltage source (circle with + and -). */
export const SymVoltageSource = (p: IconProps) => (
  <Svg {...p} wide>
    <circle cx="12" cy="8" r="5.5" />
    <path d="M1 8h5.5M17.5 8H23M10 6.2h2.4M11.2 5v2.4M12.5 10.5h2.4" />
  </Svg>
);

/** Text note. */
export const SymNote = (p: IconProps) => (
  <Svg {...p} wide>
    <rect x="3" y="1.5" width="18" height="13" rx="1.5" />
    <path d="M6 5.5h12M6 8.5h12M6 11.5h7" />
  </Svg>
);

/** Six-dot drag grip for movable toolbars. */
export const IconGrip = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="6" cy="4" r="0.9" fill="currentColor" />
    <circle cx="10" cy="4" r="0.9" fill="currentColor" />
    <circle cx="6" cy="8" r="0.9" fill="currentColor" />
    <circle cx="10" cy="8" r="0.9" fill="currentColor" />
    <circle cx="6" cy="12" r="0.9" fill="currentColor" />
    <circle cx="10" cy="12" r="0.9" fill="currentColor" />
  </Svg>
);

/* ---------------------------- chrome & scope icons ---------------------------- */

/** Schematic sheet tab icon. */
export const IconSchematic = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2" y="2.5" width="12" height="11" rx="1.2" />
    <path d="M4.5 6.5h2l1-2 1.5 4 1-2h1.5M4.5 10.5h7" />
  </Svg>
);

/** Waveform / oscilloscope tab icon. */
export const IconScope = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2" y="2.5" width="12" height="11" rx="1.5" />
    <path d="M3.5 9.5l2-3.5 2 5 2-6 1.5 4.5h1.5" />
  </Svg>
);

/** Script IDE tab icon. */
export const IconScript = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5.5 4.5L2.5 8l3 3.5M10.5 4.5l3 3.5-3 3.5M9 3.5L7 12.5" />
  </Svg>
);

/** Waveform curves view icon. */
export const IconCurves = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2 12.5h12M2.5 10.5c1.5-5 3-5 4.5 0s3 5 4.5-4.5c.7-2 1.3-2 2 1" />
  </Svg>
);

/** Metrics table view icon. */
export const IconMetrics = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="2.5" width="11" height="11" rx="1.2" />
    <path d="M2.5 6h11M6.5 6v7.5M2.5 9.8h11" />
  </Svg>
);

/** FFT spectrum bars icon. */
export const IconFft = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2 13h12M4 13V8M7 13V4M10 13V7M13 13V10" />
  </Svg>
);

/** Power & losses bolt icon. */
export const IconLosses = (p: IconProps) => (
  <Svg {...p}>
    <path d="M9 1.5L4 9h4l-1 5.5L12 7H8z" />
  </Svg>
);

/** Single overlay graph layout icon. */
export const IconGrid1 = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="3" width="11" height="10" rx="1.2" />
    <path d="M4 9.5l2.5-3 2.5 2 3-3.5" />
  </Svg>
);

/** Two-subplot vertical layout icon. */
export const IconGrid2 = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="2.5" width="11" height="4.5" rx="1" />
    <rect x="2.5" y="9" width="11" height="4.5" rx="1" />
  </Svg>
);

/** Three-subplot vertical layout icon. */
export const IconGrid3 = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="2" width="11" height="3" rx="0.8" />
    <rect x="2.5" y="6.5" width="11" height="3" rx="0.8" />
    <rect x="2.5" y="11" width="11" height="3" rx="0.8" />
  </Svg>
);

/** Stacked individual lanes icon. */
export const IconStacked = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 4h11M2.5 8h11M2.5 12h11" />
  </Svg>
);

/** Measurement cursors icon. */
export const IconCursors = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5 2.5v11M11 2.5v11M3.5 5h3M9.5 11h3" />
  </Svg>
);

/** Fit-to-view reset zoom icon. */
export const IconFit = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 6V2.5H6M10 2.5h3.5V6M13.5 10v3.5H10M6 13.5H2.5V10" />
  </Svg>
);

/** Auto-group / auto-calculate icon. */
export const IconAutoGroup = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 4.5h4.5M3 8h6.5M3 11.5h4.5M10.5 5.5l2.5 2.5-2.5 2.5" />
  </Svg>
);

/** Channels / layers list icon. */
export const IconChannels = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5.5 4.5h8M5.5 8h8M5.5 11.5h8" />
    <circle cx="3" cy="4.5" r="0.8" fill="currentColor" />
    <circle cx="3" cy="8" r="0.8" fill="currentColor" />
    <circle cx="3" cy="11.5" r="0.8" fill="currentColor" />
  </Svg>
);

/** Play / Run triangle icon. */
export const IconPlay = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4.5 3l8 5-8 5z" fill="currentColor" />
  </Svg>
);

/** Pause bars icon. */
export const IconPause = (p: IconProps) => (
  <Svg {...p}>
    <path d="M5 3.5v9M11 3.5v9" strokeWidth={1.8} />
  </Svg>
);

/** Stop square icon. */
export const IconStop = (p: IconProps) => (
  <Svg {...p}>
    <rect x="4" y="4" width="8" height="8" rx="1" fill="currentColor" />
  </Svg>
);

/** Focus / expand pane icon. */
export const IconFocus = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="3" width="11" height="10" rx="1.2" />
    <path d="M9.5 3v10M5 8h3M6.8 6.5L8.3 8l-1.5 1.5" />
  </Svg>
);

/** Restore sidebar icon. */
export const IconSidebar = (p: IconProps) => (
  <Svg {...p}>
    <rect x="2.5" y="3" width="11" height="10" rx="1.2" />
    <path d="M9.5 3v10M8 8H5M6.5 6.5L5 8l1.5 1.5" />
  </Svg>
);

/** Sun icon for switching to light theme. */
export const IconThemeLight = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="8" r="3" />
    <path d="M8 1.8v1.4M8 12.8v1.4M1.8 8h1.4M12.8 8h1.4M3.6 3.6l1 1M11.4 11.4l1 1M12.4 3.6l-1 1M4.6 11.4l-1 1" />
  </Svg>
);

/** Crescent moon icon for switching to dark theme. */
export const IconThemeDark = (p: IconProps) => (
  <Svg {...p}>
    <path d="M12.5 9.8A5 5 0 0 1 6.2 3.5a5.5 5.5 0 1 0 6.3 6.3z" />
  </Svg>
);

/** Clock / timebase icon. */
export const IconClock = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="8" r="5.5" />
    <path d="M8 5v3.2l2.2 1.3" />
  </Svg>
);

/** Search / inspect magnifier icon. */
export const IconSearch = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="7" cy="7" r="4.2" />
    <path d="M10.2 10.2L13.5 13.5" />
  </Svg>
);

/** New document icon. */
export const IconFileNew = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4 2.5h5.5l2.5 2.5v8.5H4z" />
    <path d="M9.5 2.5V5H12" />
  </Svg>
);

/** Open folder icon. */
export const IconFileOpen = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 4.5h4l1.2 1.5h5.8v6.5h-11z" />
  </Svg>
);

/** Save icon. */
export const IconFileSave = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 2.5h8.5l1.5 1.5v9.5H3z" />
    <path d="M5.5 2.5v3.5h4V2.5M5.5 13.5v-4h5v4" />
  </Svg>
);

/** Export / download icon. */
export const IconExport = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 2.5v7M5.5 7L8 9.5 10.5 7M3 12.5h10" />
  </Svg>
);

/** Examples library icon. */
export const IconExamples = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 3.5h4.2c.6 0 .8.4.8 1v8.5c-.7-.5-1.5-.8-2.5-.8H3z" />
    <path d="M13 3.5H8.8c-.6 0-.8.4-.8 1v8.5c.7-.5 1.5-.8 2.5-.8H13z" />
  </Svg>
);

/** Plus / add icon. */
export const IconPlus = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 3v10M3 8h10" />
  </Svg>
);

/** Settings gear icon. */
export const IconSettings = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="8" r="2.2" />
    <path d="M8 2.2v1.3M8 12.5v1.3M2.2 8h1.3M12.5 8h1.3M3.9 3.9l.9.9M11.2 11.2l.9.9M12.1 3.9l-.9.9M4.8 11.2l-.9.9" />
  </Svg>
);

/** Rename / edit pencil icon. */
export const IconEdit = (p: IconProps) => (
  <Svg {...p}>
    <path d="M10.5 3l2.5 2.5-7 7H3.5V10z" />
  </Svg>
);

/** Visible eye icon. */
export const IconEye = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2 8s2.4-4 6-4 6 4 6 4-2.4 4-6 4-6-4-6-4z" />
    <circle cx="8" cy="8" r="1.6" />
  </Svg>
);

/** Hidden / slashed eye icon. */
export const IconEyeOff = (p: IconProps) => (
  <Svg {...p}>
    <path d="M2.5 8s2.2-3.6 5.5-3.6c1 0 2 .3 2.8.8M13.5 8s-2.2 3.6-5.5 3.6c-1 0-2-.3-2.8-.8M3 3l10 10" />
  </Svg>
);

/** Warning triangle icon. */
export const IconWarning = (p: IconProps) => (
  <Svg {...p}>
    <path d="M8 2.5l5.5 10h-11z" />
    <path d="M8 6.2v3" />
    <circle cx="8" cy="10.8" r="0.6" fill="currentColor" />
  </Svg>
);

/** Crosshair / locate target icon. */
export const IconLocate = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="8" r="4.2" />
    <path d="M8 1.8v2.2M8 12v2.2M1.8 8H4M12 8h2.2" />
  </Svg>
);

/** Clear / reset lines icon. */
export const IconClear = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3 4.5h10M4.5 8h7M6 11.5h4" />
  </Svg>
);

/** Info circle icon. */
export const IconInfo = (p: IconProps) => (
  <Svg {...p}>
    <circle cx="8" cy="8" r="5.5" />
    <path d="M8 7.2v3.6" />
    <circle cx="8" cy="5.2" r="0.6" fill="currentColor" />
  </Svg>
);

/** Down chevron icon. */
export const IconChevronDown = (p: IconProps) => (
  <Svg {...p}>
    <path d="M4.5 6.2L8 9.8l3.5-3.6" />
  </Svg>
);

/** Right chevron icon. */
export const IconChevronRight = (p: IconProps) => (
  <Svg {...p}>
    <path d="M6.2 4.5L9.8 8l-3.6 3.5" />
  </Svg>
);

/** Checkmark icon for active menu options. */
export const IconCheck = (p: IconProps) => (
  <Svg {...p}>
    <path d="M3.2 8.4l3.1 3.1 6.5-6.8" />
  </Svg>
);
