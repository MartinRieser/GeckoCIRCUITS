/**
 * Component metadata, categorized groupings, parameter schemas,
 * physical units and engineering SI prefix notation parser/formatter.
 *
 * Mapped to GeckoCIRCUITS classic parameter indexing, types and units.
 */

import {
  CTRL_TYPE,
  ControlComponentType,
  LkComponentType,
  SpecialComponentType,
  SPECIAL_TYPE,
  SENTINEL_UNSET,
} from './constants';

export { CTRL_TYPE, SPECIAL_TYPE, SpecialComponentType };
/** Named parameter key `'enumOptions'` persisted for Constant enum selectors. */
export { ENUM_OPTIONS_PARAM_KEY, DEFAULT_CONSTANT_VALUE, isConstantBlock } from './constantEnum';

export interface ParameterOption {
  label: string;
  value: number;
  /** Short explanation shown under the select while this option is active
   *  (e.g. what a controlled source mode actually does in the engine). */
  hint?: string;
}

export interface ParameterDef {
  index: number;
  key: string;
  label: string;
  description: string;
  defaultValue: number | string;
  unit?: string;
  min?: number;
  max?: number;
  step?: number;
  options?: ParameterOption[];
  /** Show this field only when the referenced sibling parameter currently
   *  holds one of the listed values (e.g. AC fields only for Sinusoidal AC
   *  sources). Absent = always visible. */
  visibleWhen?: { key: string; values: (number | string)[] };
  /** Mode-dependent display override for one storage slot: when the sibling
   *  parameter `key` holds one of the numeric map keys, label/description
   *  replace the base ones. Classic behavior: source slot 1 is the DC value
   *  in DC mode and the peak amplitude in Sinusoidal mode. */
  labelByOption?: { key: string; labels: Record<number, { label: string; description?: string }> };
}

/**
 * Whether a parameter field should be rendered for the given component
 * parameter map, evaluating its {@link ParameterDef.visibleWhen} constraint.
 */
export function isParameterVisible(
  def: ParameterDef,
  parameters: Record<string, unknown> | undefined,
): boolean {
  if (!def.visibleWhen || !parameters) {
    return true;
  }
  if (parameters[def.visibleWhen.key] === undefined) {
    // Mode selector value unknown — show everything rather than hide fields.
    return true;
  }
  const current = Number(parameters[def.visibleWhen.key]);
  return def.visibleWhen.values.some((v) => Number(v) === current);
}

/**
 * Applies a parameter's {@link ParameterDef.labelByOption} override for the
 * currently selected mode, returning the def to render. Falls back to the
 * base label/description when the mode value has no override (or the mode
 * selector value is not stored yet).
 */
export function resolveParameterDef(
  def: ParameterDef,
  parameters: Record<string, unknown> | undefined,
): ParameterDef {
  if (!def.labelByOption || !parameters) {
    return def;
  }
  const mode = Number(parameters[def.labelByOption.key]);
  const override = def.labelByOption.labels[mode];
  if (!override) {
    return def;
  }
  return { ...def, label: override.label, description: override.description ?? def.description };
}

export interface ComponentMeta {
  type: number;
  family: string;
  name: string;
  displayName: string;
  category: 'passives' | 'sources' | 'semiconductors' | 'switches' | 'transformers' | 'machines' | 'thermal' | 'terminals' | 'sensors' | 'control' | 'logic' | 'documentation';
  description: string;
  /** Not simulated by the engine yet: shown greyed out in the palette and
   *  cannot be armed/placed until implemented. */
  disabled?: boolean;
  shortcut?: string;
  defaultPrefix: string;
  parameters: ParameterDef[];
  terminals: {
    input: { label: string; description: string; optional?: boolean }[];
    output: { label: string; description: string; optional?: boolean }[];
  };
}

export const CATEGORIES = [
  { id: 'all', label: 'All Components' },
  { id: 'documentation', label: 'Documentation & Notes' },
  { id: 'passives', label: 'Passives' },
  { id: 'sources', label: 'Sources' },
  { id: 'semiconductors', label: 'Semiconductors' },
  { id: 'switches', label: 'Switches' },
  { id: 'transformers', label: 'Transformers & Coupled' },
  { id: 'machines', label: 'Motors & OpAmps' },
  { id: 'sensors', label: 'Sensors (control feedback)' },
  { id: 'control', label: 'Control & Signal' },
  { id: 'logic', label: 'Logic Gates' },
  { id: 'thermal', label: 'Thermal Domain' },
  { id: 'terminals', label: 'Terminals & Net' },
] as const;

export type CategoryId = (typeof CATEGORIES)[number]['id'];

/**
 * Resolves the number of input and output terminals for a component, handling
 * dynamic multi-port components like function blocks (anzXIN, anzYOUT) and scopes.
 * Single source of truth shared between geometry calculations and symbol SVG rendering.
 */
export function resolveComponentPinCounts(component: {
  type?: number;
  family?: string;
  name?: string;
  parameters?: Record<string, unknown>;
  inputLabels?: string[];
  outputLabels?: string[];
  inputs?: unknown[];
}): { inputCount: number; outputCount: number } {
  const compParams = component.parameters ?? {};
  const rawIn = compParams.anzXIN;
  const rawOut = compParams.anzYOUT;

  // Resolve static terminal counts from component metadata if available
  const meta = component.type != null ? getComponentMeta(component.type, component.family, component.name) : null;
  const metaIn = meta?.terminals?.input?.length;
  const metaOut = meta?.terminals?.output?.length;

  const inCount =
    rawIn !== undefined && rawIn !== null && rawIn !== '' && !isNaN(Number(rawIn))
      ? Math.max(0, Number(rawIn))
      : (component.inputLabels && component.inputLabels.length > 0
          ? component.inputLabels.length
          : (component.inputs && component.inputs.length > 0
              ? component.inputs.length
              : (metaIn ?? 1)));

  let outCount =
    rawOut !== undefined && rawOut !== null && rawOut !== '' && !isNaN(Number(rawOut))
      ? Math.max(1, Number(rawOut))
      : (component.outputLabels && component.outputLabels.length > 0
          ? component.outputLabels.length
          : (metaOut ?? 1));

  // Dynamic output count for DEMUX (modern 1054 / legacy 85)
  if (
    component.type === ControlComponentType.DEMUX ||
    component.type === ControlComponentType.LEGACY_DEMUX ||
    component.type === 85 ||
    component.type === 1054
  ) {
    const demuxOut = compParams.param0 ?? compParams.num_outputs;
    if (demuxOut !== undefined && demuxOut !== null && !isNaN(Number(demuxOut))) {
      outCount = Math.max(1, Math.min(32, Math.round(Number(demuxOut))));
    }
  }

  return { inputCount: inCount, outputCount: outCount };
}


export const COMPONENT_METAS: Record<number, ComponentMeta> = {
  // Resistor
  1: {
    type: 1,
    family: 'LK',
    name: 'LK_R',
    displayName: 'Resistor',
    category: 'passives',
    description: 'Linear resistor obeying Ohm\'s Law (V = I · R)',
    shortcut: 'R',
    defaultPrefix: 'R',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Resistance (R)',
        description: 'Resistance in Ohms',
        defaultValue: 1000,
        unit: 'Ω',
        min: 1e-9,
        step: 1,
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Terminal 1' }],
      output: [{ label: '2', description: 'Terminal 2' }],
    },
  },

  // Inductor
  2: {
    type: 2,
    family: 'LK',
    name: 'LK_L',
    displayName: 'Inductor',
    category: 'passives',
    description: 'Linear ideal inductor (V = L · di/dt)',
    shortcut: 'L',
    defaultPrefix: 'L',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Inductance (L)',
        description: 'Inductance in Henrys',
        defaultValue: 3e-4,
        unit: 'H',
        min: 1e-12,
        step: 1e-4,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Initial Current (iL₀)',
        description: 'Initial inductor current at t=0',
        defaultValue: 0,
        unit: 'A',
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Terminal 1' }],
      output: [{ label: '2', description: 'Terminal 2' }],
    },
  },

  // Capacitor
  3: {
    type: 3,
    family: 'LK',
    name: 'LK_C',
    displayName: 'Capacitor',
    category: 'passives',
    description: 'Linear ideal capacitor (i = C · dv/dt)',
    shortcut: 'C',
    defaultPrefix: 'C',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Capacitance (C)',
        description: 'Capacitance in Farads',
        defaultValue: 100e-9,
        unit: 'F',
        min: 1e-15,
        step: 1e-6,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Initial Voltage (uC₀)',
        description: 'Initial capacitor voltage at t=0',
        defaultValue: 0,
        unit: 'V',
      },
    ],
    terminals: {
      input: [{ label: '+', description: 'Positive Terminal' }],
      output: [{ label: '−', description: 'Negative Terminal' }],
    },
  },

  // Voltage Source
  4: {
    type: 4,
    family: 'LK',
    name: 'LK_U',
    displayName: 'Voltage Source',
    category: 'sources',
    description: 'Independent DC or AC voltage source',
    shortcut: 'V',
    defaultPrefix: 'V',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Source Type',
        description: 'Waveform mode (DC, Sinusoidal, etc.)',
        defaultValue: 401,
        unit: '',
        options: [
          { label: 'DC Voltage', value: 401 },
          { label: 'Sinusoidal AC', value: 402 },
          {
            label: 'Signal Controlled',
            value: 400,
            hint: 'Value is meant to be driven by a control signal (classic Gecko). This engine currently outputs the constant value below.',
          },
          {
            label: 'Voltage Controlled',
            value: 399,
            hint: 'Advanced: follows the sensed voltage of a referenced element (used internally by the Ideal Transformer). A standalone source in this mode outputs 0 V.',
          },
        ],
      },
      {
        index: 1,
        key: 'param1',
        label: 'Voltage (Vdc)',
        description: 'Constant DC output voltage (fallback value in signal-controlled mode)',
        defaultValue: 10,
        unit: 'V',
        visibleWhen: { key: 'param0', values: [401, 400, 402] },
        labelByOption: {
          key: 'param0',
          labels: {
            402: { label: 'Amplitude (Vpk)', description: 'Sinusoidal peak amplitude in Volts' },
          },
        },
      },
      {
        index: 2,
        key: 'param2',
        label: 'Frequency (f)',
        description: 'AC frequency in Hertz',
        defaultValue: 50,
        unit: 'Hz',
        min: 0,
        visibleWhen: { key: 'param0', values: [402] },
      },
      {
        index: 3,
        key: 'param3',
        label: 'DC Offset (Voffset)',
        description: 'Constant DC offset added to the AC waveform',
        defaultValue: 0,
        unit: 'V',
        visibleWhen: { key: 'param0', values: [402] },
      },
      {
        index: 4,
        key: 'param4',
        label: 'Phase Shift (φ)',
        description: 'Phase shift in degrees',
        defaultValue: 0,
        unit: '°',
        visibleWhen: { key: 'param0', values: [402] },
      },
    ],
    terminals: {
      input: [{ label: '+', description: 'Positive Output' }],
      output: [{ label: '−', description: 'Negative Reference' }],
    },
  },

  // Current Source
  5: {
    type: 5,
    family: 'LK',
    name: 'LK_I',
    displayName: 'Current Source',
    category: 'sources',
    description: 'Independent DC or AC current source',
    shortcut: 'I',
    defaultPrefix: 'I',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Source Type',
        description: 'Current source waveform mode',
        defaultValue: 401,
        unit: '',
        options: [
          { label: 'DC Current', value: 401 },
          { label: 'Sinusoidal AC', value: 402 },
          {
            label: 'Signal Controlled',
            value: 400,
            hint: 'Value is meant to be driven by a control signal (classic Gecko). This engine currently outputs the constant value below.',
          },
        ],
      },
      {
        index: 1,
        key: 'param1',
        label: 'Current (Idc)',
        description: 'Constant DC output current (fallback value in signal-controlled mode)',
        defaultValue: 1,
        unit: 'A',
        labelByOption: {
          key: 'param0',
          labels: {
            402: { label: 'Amplitude (Apk)', description: 'Sinusoidal peak amplitude in Amperes' },
          },
        },
      },
      {
        index: 2,
        key: 'param2',
        label: 'Frequency (f)',
        description: 'AC frequency in Hertz',
        defaultValue: 50,
        unit: 'Hz',
        min: 0,
        visibleWhen: { key: 'param0', values: [402] },
      },
      {
        index: 3,
        key: 'param3',
        label: 'DC Offset (Ioffset)',
        description: 'Constant DC offset added to the AC waveform',
        defaultValue: 0,
        unit: 'A',
        visibleWhen: { key: 'param0', values: [402] },
      },
      {
        index: 4,
        key: 'param4',
        label: 'Phase Shift (φ)',
        description: 'Phase shift in degrees',
        defaultValue: 0,
        unit: '°',
        visibleWhen: { key: 'param0', values: [402] },
      },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Current Flow Entry' }],
      output: [{ label: 'out', description: 'Current Flow Exit' }],
    },
  },

  // Diode
  6: {
    type: 6,
    family: 'LK',
    name: 'LK_D',
    displayName: 'Diode',
    category: 'semiconductors',
    description: 'Piecewise linear diode model with forward drop & on/off resistances',
    shortcut: 'D',
    defaultPrefix: 'D',
    parameters: [
      {
        index: 1,
        key: 'param1',
        label: 'Forward Voltage Drop (uF)',
        description: 'Forward threshold voltage drop in Volts',
        defaultValue: 0.6,
        unit: 'V',
        min: 0,
      },
      {
        index: 2,
        key: 'param2',
        label: 'On-Resistance (rON)',
        description: 'Slope resistance in forward conducting state',
        defaultValue: 10e-3,
        unit: 'Ω',
        min: 1e-6,
      },
      {
        index: 3,
        key: 'param3',
        label: 'Off-Resistance (rOFF)',
        description: 'Leakage resistance in reverse blocking state',
        defaultValue: 1e7,
        unit: 'Ω',
        min: 100,
      },
    ],
    terminals: {
      input: [{ label: 'A', description: 'Anode (+)' }],
      output: [{ label: 'K', description: 'Cathode (−)' }],
    },
  },

  // Ideal Switch
  7: {
    type: 7,
    family: 'LK',
    name: 'LK_S',
    displayName: 'Ideal Switch',
    category: 'switches',
    description: 'Ideal voltage/signal-controlled bilateral switch',
    shortcut: 'S',
    defaultPrefix: 'S',
    parameters: [
      // param0 is the solver's dynamic resistance state — not user-editable,
      // matching the classic IdealSwitch parameter layout
      {
        index: 1,
        key: 'param1',
        label: 'On-Resistance (rON)',
        description: 'Resistance when closed / conducting',
        defaultValue: 10e-3,
        unit: 'Ω',
        min: 1e-6,
      },
      {
        index: 2,
        key: 'param2',
        label: 'Off-Resistance (rOFF)',
        description: 'Resistance when open / blocking',
        defaultValue: 1e7,
        unit: 'Ω',
        min: 100,
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Terminal 1' }],
      output: [{ label: '2', description: 'Terminal 2' }],
    },
  },

  // Thyristor
  8: {
    type: 8,
    family: 'LK',
    name: 'LK_TH',
    displayName: 'Thyristor (SCR)',
    category: 'semiconductors',
    description: 'Gate turn-on thyristor with natural current zero turn-off',
    shortcut: 'Y',
    defaultPrefix: 'TH',
    parameters: [
      {
        index: 1,
        key: 'param1',
        label: 'Forward Voltage Drop (uF)',
        description: 'Forward threshold voltage drop in Volts',
        defaultValue: 0.8,
        unit: 'V',
        min: 0,
      },
      {
        index: 2,
        key: 'param2',
        label: 'On-Resistance (rON)',
        description: 'On-state slope resistance',
        defaultValue: 10e-3,
        unit: 'Ω',
      },
      {
        index: 3,
        key: 'param3',
        label: 'Off-Resistance (rOFF)',
        description: 'Off-state blocking resistance',
        defaultValue: 1e7,
        unit: 'Ω',
      },
    ],
    terminals: {
      input: [{ label: 'A', description: 'Anode' }],
      output: [{ label: 'K', description: 'Cathode' }],
    },
  },

  // Mutual inductance coupler (classic LK_M): declares coupling factor k
  // between two coupled inductors. Simulates via the mutual-coupling solver;
  // primarily produced by imported classic circuits.
  9: {
    type: 9,
    family: 'LK',
    name: 'LK_M',
    displayName: 'Mutual Coupling (k)',
    category: 'transformers',
    description:
      'Declares the magnetic coupling factor k between two coupled inductors (LK_LKOP2). ' +
      'Pinless by design — like a SPICE K statement it connects by reference, not by wires: ' +
      'choose the two inductors in Properties and the sheet draws dashed coupling guides.',
    shortcut: 'T',
    defaultPrefix: 'K',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Coupling Factor (k)',
        description: 'Coupling coefficient between the two inductors (0..1)',
        defaultValue: 0.98,
        unit: '',
        min: 0,
        max: 1,
      },
    ],
    terminals: {
      input: [],
      output: [],
    },
  },

  // IGBT
  10: {
    type: 10,
    family: 'LK',
    name: 'LK_IGBT',
    displayName: 'IGBT',
    category: 'semiconductors',
    description: 'Insulated Gate Bipolar Transistor with saturation drop',
    shortcut: 'G',
    defaultPrefix: 'T',
    parameters: [
      {
        index: 1,
        key: 'param1',
        label: 'Saturation Drop (Vce,sat / uF)',
        description: 'Forward saturation voltage drop in Volts',
        defaultValue: 0.8,
        unit: 'V',
        min: 0,
      },
      {
        index: 2,
        key: 'param2',
        label: 'On-Resistance (rON)',
        description: 'On-state differential slope resistance',
        defaultValue: 10e-3,
        unit: 'Ω',
      },
      {
        index: 3,
        key: 'param3',
        label: 'Off-Resistance (rOFF)',
        description: 'Off-state blocking leakage resistance',
        defaultValue: 1e7,
        unit: 'Ω',
      },
    ],
    terminals: {
      input: [{ label: 'C', description: 'Collector' }],
      output: [{ label: 'E', description: 'Emitter' }],
    },
  },

  // Coupable Inductor (LKOP2) — engine: inductor stamper
  12: {
    type: 12,
    family: 'LK',
    name: 'LK_LKOP2',
    displayName: 'Coupled Inductor',
    category: 'transformers',
    description: 'Inductor supporting mutual magnetic coupling matrix (couple via the coupledComponent parameter)',
    defaultPrefix: 'Lcop',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Self-Inductance (L)',
        description: 'Self inductance in Henrys',
        defaultValue: 1e-3,
        unit: 'H',
        min: 1e-12,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Initial Current (iL0)',
        description: 'Initial current in Amperes',
        defaultValue: 0,
        unit: 'A',
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Terminal 1' }],
      output: [{ label: '2', description: 'Terminal 2' }],
    },
  },

  // LISN — Line Impedance Stabilization Network (expanded into EMC network)
  13: {
    type: 13,
    family: 'LK',
    name: 'LK_LISN',
    displayName: 'LISN',
    category: 'passives',
    description: 'Line Impedance Stabilization Network for conducted EMC measurements (exposes <name>_meas probe signal)',
    defaultPrefix: 'LISN',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Standard Preset',
        description: 'Conducted-EMC impedance standard or custom network values',
        defaultValue: 0,
        options: [
          { label: 'CISPR 16-1-2 / V-AMN (50 µH / 50 Ω)', value: 0, hint: 'Mains EMC 150 kHz – 30 MHz (L=50 µH, Cmeas=0.1 µF, Rmeas=50 Ω).' },
          { label: 'CISPR 25 Automotive (5 µH / 50 Ω)', value: 1, hint: 'Automotive DC EMC (L=5 µH, Cmeas=0.1 µF, Rmeas=50 Ω).' },
          { label: 'MIL-STD-461 (50 µH / 0.25 µF)', value: 2, hint: 'Defense/aerospace EMC (L=50 µH, Cmeas=0.25 µF, Rmeas=50 Ω).' },
          { label: 'Custom', value: 3, hint: 'Manually specify L_line, C_meas, R_meas, C_line, and R_damp.' },
        ],
      },
      { index: 1, key: 'param1', label: 'Line Inductance (L_line)', description: 'Series line RF-choke inductance', defaultValue: 50e-6, unit: 'H', min: 1e-9, visibleWhen: { key: 'param0', values: [3] } },
      { index: 2, key: 'param2', label: 'Measurement Cap (C_meas)', description: 'Coupling capacitor to the 50 Ω measurement port', defaultValue: 0.1e-6, unit: 'F', min: 1e-12, visibleWhen: { key: 'param0', values: [3] } },
      { index: 3, key: 'param3', label: 'Measurement Load (R_meas)', description: 'EMI receiver termination resistance', defaultValue: 50, unit: 'Ω', min: 1e-3, visibleWhen: { key: 'param0', values: [3] } },
      { index: 4, key: 'param4', label: 'Decoupling Cap (C_line)', description: 'Supply-side RF decoupling capacitor', defaultValue: 1e-6, unit: 'F', min: 1e-12, visibleWhen: { key: 'param0', values: [3] } },
      { index: 5, key: 'param5', label: 'Damping Resistor (R_damp)', description: 'Supply-side damping resistor', defaultValue: 5, unit: 'Ω', min: 1e-4, visibleWhen: { key: 'param0', values: [3] } },
    ],
    terminals: {
      input: [{ label: 'Line', description: 'Supply / Line Input' }],
      output: [{ label: 'DUT', description: 'Equipment Under Test Output' }],
    },
  },

  // Brushed DC / Universal AC-DC Motor (LK_MOTOR) — Separately Excited, Series, Universal AC, Shunt
  14: {
    type: 14,
    family: 'LK',
    name: 'LK_MOTOR',
    displayName: 'DC Motor (Excited)',
    category: 'machines',
    description: 'MNA-coupled brushed DC & Universal AC/DC motor supporting Separately Excited (4-pin), Series DC, Universal AC/DC, and Shunt DC topologies with nonlinear field B-H saturation, brush drop, armature reaction, and iron loss',
    defaultPrefix: 'M_DC',
    parameters: [
      { index: 3, key: 'param3', label: 'Excitation Mode', description: 'Winding connection topology', defaultValue: 0, unit: '', options: [{ label: 'Separately Excited DC (4-pin)', value: 0 }, { label: 'Series DC (2-pin)', value: 1 }, { label: 'Universal AC/DC (2-pin)', value: 2 }, { label: 'Shunt DC (2-pin)', value: 3 }] },
      { index: 0, key: 'param0', label: 'Armature Resistance (R_a)', description: 'Armature winding resistance at T_ref', defaultValue: 0.5, unit: 'Ω', min: 1e-6 },
      { index: 1, key: 'param1', label: 'Armature Inductance (L_a)', description: 'Armature winding inductance', defaultValue: 0.01, unit: 'H', min: 1e-6 },
      { index: 2, key: 'param2', label: 'Field Mutual Constant (K_f)', description: 'Unsaturated torque/EMF constant per amp of field current', defaultValue: 0.05, unit: 'H', min: 1e-6 },
      { index: 4, key: 'param4', label: 'Field Resistance (R_f)', description: 'Field winding resistance at T_ref', defaultValue: 20.0, unit: 'Ω', min: 1e-6 },
      { index: 5, key: 'param5', label: 'Field Inductance (L_f)', description: 'Unsaturated field winding self-inductance', defaultValue: 0.05, unit: 'H', min: 1e-6 },
      { index: 6, key: 'param6', label: 'Initial Field Current (i_f0)', description: 'Initial field winding current', defaultValue: 0, unit: 'A' },
      { index: 20, key: 'param20', label: 'Brush Voltage Drop (V_brush)', description: 'Total two-brush contact voltage drop', defaultValue: 0, unit: 'V', min: 0 },
      { index: 21, key: 'param21', label: 'Brush Transition Current (i_eps)', description: 'Smooth tanh knee current for brush drop', defaultValue: 0.05, unit: 'A', min: 1e-4 },
      { index: 22, key: 'param22', label: 'Armature Reaction (k_ar)', description: 'Demagnetization factor 1/(1 + k_ar·|i_a|)', defaultValue: 0, unit: '1/A', min: 0 },
      { index: 23, key: 'param23', label: 'Field Saturation Curve', description: 'Nonlinear B-H curve for field flux', defaultValue: 0, unit: '', options: [{ label: 'Auto (Froelich on Universal)', value: 0 }, { label: 'Froelich', value: 1 }, { label: 'Hyperbolic Tangent (tanh)', value: 2 }, { label: 'Linear', value: 3 }] },
      { index: 24, key: 'param24', label: 'Saturation Knee Current (i_sat)', description: 'Field saturation knee current', defaultValue: 5.0, unit: 'A', min: 1e-4 },
      { index: 25, key: 'param25', label: 'Field Leakage Fraction (σ_f)', description: 'Linear leakage fraction of L_f (0.02..0.50)', defaultValue: 0.1, unit: '', min: 0.02, max: 0.5 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.005, unit: 'kg·m²', min: 1e-7 },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Linear viscous damping coefficient', defaultValue: 0.001, unit: 'N·m·s/rad', min: 0 },
      { index: 32, key: 'param32', label: 'Coulomb Friction (T_c)', description: 'Dry sliding friction torque', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 10, key: 'param10', label: 'Load Torque (T_load)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 31, key: 'param31', label: 'Core-Loss Resistance (R_c)', description: 'Iron-loss resistance (parallel across A1-A2 in Universal AC mode)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 15, key: 'param15', label: 'Initial Armature Current (i_a0)', description: 'Initial armature current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed (omega0)', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle (theta0)', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      { index: 33, key: 'param33', label: 'Load Profile', description: 'Mechanical load torque model', defaultValue: 0, unit: '', options: [{ label: 'Constant Torque', value: 0 }, { label: 'Fan / Blower', value: 1 }, { label: 'External Signal', value: 2 }, { label: 'Water Pump', value: 3 }, { label: 'Heat Pump Compressor', value: 4 }, { label: 'Washing Machine', value: 5 }, { label: 'EV Traction', value: 6 }, { label: 'Opposing Constant (Coulomb/Brake)', value: 7 }] },
      { index: 34, key: 'param34', label: 'Load Linear Coeff (k1)', description: 'Linear viscous load coefficient', defaultValue: 0, unit: 'N·m·s/rad', min: 0 },
      { index: 35, key: 'param35', label: 'Load Quad Coeff (k2)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, unit: 'N·m·s²/rad²', min: 0 },
      { index: 36, key: 'param36', label: 'Rotor Lock Mode', description: 'Shaft mechanical brake / lock mode', defaultValue: 0, unit: '', options: [{ label: 'Unlocked', value: 0 }, { label: 'Always Locked', value: 1 }, { label: 'Lock at Time', value: 2 }, { label: 'External Signal', value: 3 }] },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target angle for locked-rotor mode', defaultValue: 0, unit: 'deg' },
      { index: 38, key: 'param38', label: 'Lock Angle Units', description: '0 = mechanical deg, 1 = electrical deg', defaultValue: 0, unit: '', options: [{ label: 'Mechanical deg', value: 0 }, { label: 'Electrical deg', value: 1 }] },
      { index: 39, key: 'param39', label: 'Lock Trigger Time', description: 'Time to engage rotor lock (mode = 2)', defaultValue: 0, unit: 's', min: 0 },
      { index: 40, key: 'param40', label: 'Brake Holding Torque (T_hold)', description: '0 = rigid lock, >0 = finite brake slip threshold', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 41, key: 'param41', label: 'Copper Temp Coeff (alpha_Cu)', description: 'Winding copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_a and R_f', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Field Temp (T_stator)', description: 'Operating stator/field winding temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Armature Temp (T_rotor)', description: 'Operating rotor/armature winding temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [{ label: 'A1', description: 'Armature +' }, { label: 'A2', description: 'Armature −' }],
      output: [{ label: 'F+', description: 'Field +' }, { label: 'F−', description: 'Field −' }],
    },
  },

  // Permanent Magnet Synchronous Machine (MNA-coupled dq flux-linkage model)
  15: {
    type: 15,
    family: 'LK',
    name: 'LK_MOTOR_PMSM',
    displayName: 'PMSM Motor',
    category: 'machines',
    description: 'MNA-coupled Permanent Magnet Synchronous Machine (SPMSM, IPMSM, BLDC, SynRM) with dq flux-linkage core, saturation, harmonics, core loss, load presets, rotor lock, and thermal hooks. Shows a 4th Neutral (N) pin when Winding Connection = Star + Neutral.',
    defaultPrefix: 'PMSM',
    parameters: [
      { index: 12, key: 'param12', label: 'Stator Resistance (Rs)', description: 'Stator phase resistance at T_ref', defaultValue: 0.5, unit: 'Ω' },
      { index: 13, key: 'param13', label: 'd-axis Inductance (Ld)', description: 'Unsaturated direct-axis inductance', defaultValue: 2e-3, unit: 'H' },
      { index: 14, key: 'param14', label: 'q-axis Inductance (Lq)', description: 'Unsaturated quadrature-axis inductance', defaultValue: 2e-3, unit: 'H' },
      { index: 7, key: 'param7', label: 'PM Flux Linkage (ψm)', description: 'Permanent magnet flux linkage per phase (0 for SynRM)', defaultValue: 0.15, unit: 'Wb' },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 1, min: 1, step: 1 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 4e-4, unit: 'kg·m²' },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Viscous damping coefficient', defaultValue: 2e-4, unit: 'N·m·s/rad' },
      { index: 32, key: 'param32', label: 'Coulomb Friction (Tc)', description: 'Smoothed Coulomb breakaway friction torque', defaultValue: 0, unit: 'N·m' },
      { index: 10, key: 'param10', label: 'Load Torque (TL)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 15, key: 'param15', label: 'Initial Current ia0', description: 'Initial phase A current', defaultValue: 0, unit: 'A' },
      { index: 16, key: 'param16', label: 'Initial Current ib0', description: 'Initial phase B current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed ω0', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle θ0', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      {
        index: 19,
        key: 'param19',
        label: 'Winding Connection',
        description: 'Stator 3-phase winding topology',
        defaultValue: 0,
        options: [
          { label: 'Floating Star (Y)', value: 0, hint: '3-pin floating star default (U, V, W).' },
          { label: 'Star + Neutral (Y-N)', value: 1, hint: '4-pin star with accessible neutral N.' },
          { label: 'Delta (Δ)', value: 2, hint: '3-pin internal delta connection (U, V, W).' },
        ],
      },
      {
        index: 20,
        key: 'param20',
        label: 'Saturation Mode',
        description: 'Inductance / flux-linkage saturation model',
        defaultValue: 0,
        options: [
          { label: 'Linear', value: 0, hint: 'Constant Ld and Lq.' },
          { label: 'Parametric Saturation', value: 1, hint: 'Analytic saturation with optional cross-coupling.' },
          { label: '2D CSV LUT', value: 2, hint: 'Current-dependent 2D flux/inductance CSV lookup table.' },
        ],
      },
      { index: 21, key: 'param21', label: 'Saturated Ld (Ld_sat)', description: 'Saturated direct-axis inductance', defaultValue: 2e-3, unit: 'H', visibleWhen: { key: 'param20', values: [1] } },
      { index: 22, key: 'param22', label: 'Saturated Lq (Lq_sat)', description: 'Saturated quadrature-axis inductance', defaultValue: 2e-3, unit: 'H', visibleWhen: { key: 'param20', values: [1] } },
      { index: 23, key: 'param23', label: 'Id Saturation Knee', description: 'd-axis saturation knee current', defaultValue: 20, unit: 'A', visibleWhen: { key: 'param20', values: [1] } },
      { index: 24, key: 'param24', label: 'Iq Saturation Knee', description: 'q-axis saturation knee current', defaultValue: 20, unit: 'A', visibleWhen: { key: 'param20', values: [1] } },
      { index: 25, key: 'param25', label: 'Cross-Coupling Factor', description: 'd/q cross-saturation coupling factor (0..1)', defaultValue: 0, visibleWhen: { key: 'param20', values: [1] } },
      {
        index: 26,
        key: 'param26',
        label: 'Back-EMF Mode',
        description: 'Phase back-EMF waveform shape',
        defaultValue: 0,
        options: [
          { label: 'Sinusoidal', value: 0, hint: 'Ideal sinusoidal PMSM back-EMF.' },
          { label: 'Trapezoidal 120° (BLDC)', value: 1, hint: '120° flat-top trapezoidal BLDC back-EMF.' },
          { label: 'Custom Harmonics', value: 2, hint: 'Fundamental + 5th/7th harmonics and cogging.' },
        ],
      },
      { index: 27, key: 'param27', label: '5th Harmonic (h5)', description: 'Relative 5th harmonic back-EMF amplitude', defaultValue: 0, visibleWhen: { key: 'param26', values: [2] } },
      { index: 28, key: 'param28', label: '7th Harmonic (h7)', description: 'Relative 7th harmonic back-EMF amplitude', defaultValue: 0, visibleWhen: { key: 'param26', values: [2] } },
      { index: 29, key: 'param29', label: 'Cogging Torque Amp', description: 'Peak cogging torque ripple', defaultValue: 0, unit: 'N·m', visibleWhen: { key: 'param26', values: [2] } },
      { index: 30, key: 'param30', label: 'Cogging Order', description: 'Cogging cycles per mechanical revolution', defaultValue: 0, visibleWhen: { key: 'param26', values: [2] } },
      { index: 31, key: 'param31', label: 'Core Loss Resistance (Rc)', description: 'Equivalent parallel iron-loss resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      {
        index: 33,
        key: 'param33',
        label: 'Load Type',
        description: 'Built-in mechanical load preset',
        defaultValue: 0,
        options: [
          { label: 'Constant Torque', value: 0, hint: 'Uses constant Load Torque (TL).' },
          { label: 'Fan / Quadratic', value: 1, hint: 'TL = k1*ω + k2*ω|ω|.' },
          { label: 'External Signal', value: 2, hint: 'Driven by extTorqueSignal.' },
          { label: 'Water Pump', value: 3, hint: 'Centrifugal (check-valve knee) or positive-displacement pump.' },
          { label: 'Heat Pump Compressor', value: 4, hint: 'Polytropic mean torque + angle-periodic harmonics.' },
          { label: 'Washing Machine Drum', value: 5, hint: 'Belt ratio, water drag, unbalance gravity ripple, optional compliance.' },
          { label: 'Automotive / EV Traction', value: 6, hint: 'Longitudinal road load with 4-quadrant regenerative braking.' },
          { label: 'Opposing Constant (Coulomb/Brake)', value: 7, hint: 'Direction-aware constant opposing torque |TL|*tanh(ω/ε).' },
        ],
      },
      { index: 34, key: 'param34', label: 'Load k1 (Linear)', description: 'Linear viscous load coefficient', defaultValue: 0, visibleWhen: { key: 'param33', values: [1] } },
      { index: 35, key: 'param35', label: 'Load k2 (Quadratic)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, visibleWhen: { key: 'param33', values: [1] } },
      { index: 46, key: 'param46', label: 'Load Param 0', description: 'Mode-dependent (Pump: mode 0/1; Comp: type 0..2; Washer: G; EV: mass kg; Opposing Constant: omegaEps rad/s)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6, 7] } },
      { index: 47, key: 'param47', label: 'Load Param 1', description: 'Mode-dependent (Pump: H_stat m; Comp: T_mean Nm; Washer: eta; EV: r_wheel m)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 48, key: 'param48', label: 'Load Param 2', description: 'Mode-dependent (Pump: a_H; Comp: P_evap bar; Washer: J_drum; EV: C_rr)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 49, key: 'param49', label: 'Load Param 3', description: 'Mode-dependent (Pump: c_Q; Comp: P_cond bar; Washer: T_fric; EV: C_d)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 50, key: 'param50', label: 'Load Param 4', description: 'Mode-dependent (Pump: k_sys; Comp: k_p; Washer: k_water; EV: Area m²)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 51, key: 'param51', label: 'Load Param 5', description: 'Mode-dependent (Pump: eta; Comp: A1 Nm; Washer: m_unb kg; EV: grade0 rad)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 52, key: 'param52', label: 'Load Param 6', description: 'Mode-dependent (Pump: k_churn; Comp: A2 Nm; Washer: r_drum m; EV: grade_step rad)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 53, key: 'param53', label: 'Load Param 7', description: 'Mode-dependent (Pump: T_c; Comp: A3 Nm; Washer: K_belt; EV: G_final)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      { index: 54, key: 'param54', label: 'Load Param 8', description: 'Mode-dependent (Pump: V_d; Comp: B; Washer: C_belt; EV: eta_g)', defaultValue: 0, visibleWhen: { key: 'param33', values: [3, 4, 5, 6] } },
      {
        index: 55,
        key: 'param55',
        label: '3-Node Thermal Preset',
        description: 'Dynamic stator/rotor RC thermal network preset',
        defaultValue: 0,
        options: [
          { label: 'Disabled (Static T_stator / T_rotor)', value: 0 },
          { label: 'TEFC 2.2 kW Industrial (Class F, 155 degC)', value: 1 },
          { label: 'EV Water-Cooled Traction (Class H, 180 degC)', value: 2 },
          { label: 'Appliance Fan-Cooled (Class B, 130 degC)', value: 3 },
        ],
      },
      { index: 56, key: 'param56', label: 'Ambient Temperature', description: 'Coolant/ambient temperature for the thermal network (<= -273.15 uses T_ref)', defaultValue: -1000, unit: 'degC', visibleWhen: { key: 'param55', values: [1, 2, 3] } },
      { index: 57, key: 'param57', label: 'Over-Temperature Limit', description: 'Winding/rotor over-temperature fault threshold (0 = preset default)', defaultValue: 0, unit: 'degC' },
      { index: 58, key: 'param58', label: 'Demagnetization Temperature', description: 'Magnet demagnetization temperature threshold (0 = preset default)', defaultValue: 0, unit: 'degC' },
      { index: 59, key: 'param59', label: 'Demagnetization Current', description: 'Negative d-axis current fault threshold (0 = disabled)', defaultValue: 0, unit: 'A' },
      {
        index: 36,
        key: 'param36',
        label: 'Rotor Lock Mode',
        description: 'Shaft lock / brake mode for open-loop or stall-detection SIL tests',
        defaultValue: 0,
        options: [
          { label: 'Unlocked', value: 0, hint: 'Normal free-spinning shaft dynamics.' },
          { label: 'Always Locked at Angle', value: 1, hint: 'Holds rotor at Lock Angle from t = 0.' },
          { label: 'Lock at Time (t_lock)', value: 2, hint: 'Engages rotor lock when t >= t_lock.' },
          { label: 'External Signal', value: 3, hint: 'Engages lock when extLockSignal > 0.5.' },
        ],
      },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target lock angle in degrees', defaultValue: 0, unit: 'deg', visibleWhen: { key: 'param36', values: [1, 2, 3] } },
      {
        index: 38,
        key: 'param38',
        label: 'Lock Angle Reference',
        description: 'Interpret Lock Angle as mechanical or electrical degrees',
        defaultValue: 0,
        options: [
          { label: 'Mechanical Deg', value: 0 },
          { label: 'Electrical Deg', value: 1 },
        ],
        visibleWhen: { key: 'param36', values: [1, 2, 3] },
      },
      { index: 39, key: 'param39', label: 'Lock Time (t_lock)', description: 'Simulation time when brake engages', defaultValue: 0, unit: 's', visibleWhen: { key: 'param36', values: [2] } },
      { index: 40, key: 'param40', label: 'Holding Torque (T_hold)', description: 'Maximum brake holding torque (0 = rigid lock)', defaultValue: 0, unit: 'N·m', visibleWhen: { key: 'param36', values: [1, 2, 3] } },
      { index: 41, key: 'param41', label: 'Copper α_Cu', description: 'Stator resistance temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Magnet α_PM', description: 'PM flux linkage temperature coefficient', defaultValue: -0.0012, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Parameter reference temperature', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator winding temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor magnet temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [],
    },
  },

  // Average-Value 3-Phase Inverter (power-conserving DC-to-3~ converter)
  54: {
    type: 54,
    family: 'LK',
    name: 'LK_INV_AVG',
    displayName: 'Average 3-Phase Inverter',
    category: 'machines',
    description: 'Average-value 3-phase inverter bridging DC+, DC- and U, V, W with power-conserving DC-link current i_dc = sum(d_k * i_k). Ideal for fast multi-second SIL runs using the exact same C DLL.',
    defaultPrefix: 'INV',
    parameters: [
      { index: 0, key: 'param0', label: 'On-Resistance (r_on)', description: 'Equivalent per-phase series conduction resistance', defaultValue: 1e-3, unit: 'Ω' },
      { index: 1, key: 'param1', label: 'Dead-Time (t_dead)', description: 'Optional dead-time voltage error approximation', defaultValue: 0, unit: 's' },
      { index: 2, key: 'param2', label: 'PWM Frequency (f_pwm)', description: 'Equivalent switching frequency for dead-time error', defaultValue: 10000, unit: 'Hz' },
    ],
    terminals: {
      input: [
        { label: 'DC+', description: 'DC-link positive terminal' },
        { label: 'DC-', description: 'DC-link negative terminal' },
      ],
      output: [
        { label: 'U', description: 'Phase U output' },
        { label: 'V', description: 'Phase V output' },
        { label: 'W', description: 'Phase W output' },
      ],
    },
  },

  // Wound-rotor / electrically excited synchronous machine, salient pole (5-winding MNA model)
  16: {
    type: 16,
    family: 'LK',
    name: 'LK_MOTOR_SMSALIENT',
    displayName: 'Sync Motor (Salient)',
    category: 'machines',
    description: 'MNA-coupled 5-winding salient-pole electrically excited synchronous machine (EESM) with external rotor field (F+, F-), optional d/q dampers, core loss, load suite, rotor lock, and thermal hooks.',
    defaultPrefix: 'SM',
    parameters: [
      { index: 12, key: 'param12', label: 'Stator Resistance (Rs)', description: 'Stator phase resistance at T_ref', defaultValue: 0.5, unit: 'Ω' },
      { index: 13, key: 'param13', label: 'd-axis Inductance (Ld)', description: 'Direct-axis synchronous inductance', defaultValue: 8e-3, unit: 'H' },
      { index: 14, key: 'param14', label: 'q-axis Inductance (Lq)', description: 'Quadrature-axis synchronous inductance', defaultValue: 4e-3, unit: 'H' },
      { index: 7, key: 'param7', label: 'Field Mutual (Mf)', description: 'Field-to-stator d-axis mutual inductance', defaultValue: 0.05, unit: 'H' },
      { index: 20, key: 'param20', label: 'Field Resistance (Rf)', description: 'Rotor field winding resistance at T_ref', defaultValue: 5.0, unit: 'Ω' },
      { index: 21, key: 'param21', label: 'Field Inductance (Lf)', description: 'Rotor field self-inductance', defaultValue: 0.5, unit: 'H' },
      { index: 22, key: 'param22', label: 'Initial Field Current if0', description: 'Initial rotor field current', defaultValue: 0, unit: 'A' },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 2, min: 1, step: 1 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.05, unit: 'kg·m²' },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Viscous damping coefficient', defaultValue: 1e-3, unit: 'N·m·s/rad' },
      { index: 32, key: 'param32', label: 'Coulomb Friction (Tc)', description: 'Smoothed Coulomb breakaway friction torque', defaultValue: 0, unit: 'N·m' },
      { index: 10, key: 'param10', label: 'Load Torque (TL)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 17, key: 'param17', label: 'Initial Speed ω0', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle θ0', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      {
        index: 19,
        key: 'param19',
        label: 'Winding Connection',
        description: 'Stator 3-phase winding topology',
        defaultValue: 0,
        options: [
          { label: 'Floating Star (Y)', value: 0 },
          { label: 'Star + Neutral (Y-N)', value: 1 },
          { label: 'Delta (Δ)', value: 2 },
        ],
      },
      { index: 23, key: 'param23', label: 'Damper d Resistance (Rkd)', description: 'd-axis damper resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      { index: 24, key: 'param24', label: 'Damper d Inductance (Lkd)', description: 'd-axis damper self-inductance', defaultValue: 0, unit: 'H' },
      { index: 26, key: 'param26', label: 'Damper q Resistance (Rkq)', description: 'q-axis damper resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      { index: 27, key: 'param27', label: 'Damper q Inductance (Lkq)', description: 'q-axis damper self-inductance', defaultValue: 0, unit: 'H' },
      { index: 31, key: 'param31', label: 'Core Loss Resistance (Rc)', description: 'Parallel iron-loss resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      {
        index: 33,
        key: 'param33',
        label: 'Load Type',
        description: 'Built-in mechanical load preset',
        defaultValue: 0,
        options: [
          { label: 'Constant Torque', value: 0 },
          { label: 'Fan / Quadratic', value: 1 },
          { label: 'External Signal', value: 2 },
          { label: 'Water Pump', value: 3 },
          { label: 'Heat Pump Compressor', value: 4 },
          { label: 'Washing Machine Drum', value: 5 },
          { label: 'Automotive / EV Traction', value: 6 },
          { label: 'Opposing Constant (Coulomb/Brake)', value: 7 },
        ],
      },
      {
        index: 36,
        key: 'param36',
        label: 'Rotor Lock Mode',
        description: 'Shaft lock / brake mode',
        defaultValue: 0,
        options: [
          { label: 'Unlocked', value: 0 },
          { label: 'Always Locked at Angle', value: 1 },
          { label: 'Lock at Time (t_lock)', value: 2 },
          { label: 'External Signal', value: 3 },
        ],
      },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target lock angle in degrees', defaultValue: 0, unit: 'deg', visibleWhen: { key: 'param36', values: [1, 2, 3] } },
      { index: 39, key: 'param39', label: 'Lock Time (t_lock)', description: 'Time when brake engages', defaultValue: 0, unit: 's', visibleWhen: { key: 'param36', values: [2] } },
      { index: 41, key: 'param41', label: 'Stator Temp Coeff (alpha_Cu)', description: 'Copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Rotor Field Temp Coeff (alpha_f)', description: 'Rotor field copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_s and R_f', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor field temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [
        { label: 'F+', description: 'Rotor field positive terminal' },
        { label: 'F-', description: 'Rotor field negative terminal' },
      ],
    },
  },

  // Wound-rotor / electrically excited synchronous machine, round rotor (Ld = Lq)
  17: {
    type: 17,
    family: 'LK',
    name: 'LK_MOTOR_SMROUND',
    displayName: 'Sync Motor (Round)',
    category: 'machines',
    description: 'MNA-coupled 5-winding round-rotor electrically excited synchronous machine (Ld = Lq) with external rotor field (F+, F-), optional d/q dampers, core loss, load suite, rotor lock, and thermal hooks.',
    defaultPrefix: 'SM',
    parameters: [
      { index: 12, key: 'param12', label: 'Stator Resistance (Rs)', description: 'Stator phase resistance at T_ref', defaultValue: 0.5, unit: 'Ω' },
      { index: 13, key: 'param13', label: 'Synchronous Inductance (Ld=Lq)', description: 'Round-rotor synchronous inductance', defaultValue: 8e-3, unit: 'H' },
      { index: 7, key: 'param7', label: 'Field Mutual (Mf)', description: 'Field-to-stator mutual inductance', defaultValue: 0.05, unit: 'H' },
      { index: 20, key: 'param20', label: 'Field Resistance (Rf)', description: 'Rotor field winding resistance at T_ref', defaultValue: 5.0, unit: 'Ω' },
      { index: 21, key: 'param21', label: 'Field Inductance (Lf)', description: 'Rotor field self-inductance', defaultValue: 0.5, unit: 'H' },
      { index: 22, key: 'param22', label: 'Initial Field Current if0', description: 'Initial rotor field current', defaultValue: 0, unit: 'A' },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 2, min: 1, step: 1 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.05, unit: 'kg·m²' },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Viscous damping coefficient', defaultValue: 1e-3, unit: 'N·m·s/rad' },
      { index: 32, key: 'param32', label: 'Coulomb Friction (Tc)', description: 'Smoothed Coulomb breakaway friction torque', defaultValue: 0, unit: 'N·m' },
      { index: 10, key: 'param10', label: 'Load Torque (TL)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 17, key: 'param17', label: 'Initial Speed ω0', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle θ0', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      {
        index: 19,
        key: 'param19',
        label: 'Winding Connection',
        description: 'Stator 3-phase winding topology',
        defaultValue: 0,
        options: [
          { label: 'Floating Star (Y)', value: 0 },
          { label: 'Star + Neutral (Y-N)', value: 1 },
          { label: 'Delta (Δ)', value: 2 },
        ],
      },
      { index: 23, key: 'param23', label: 'Damper d Resistance (Rkd)', description: 'd-axis damper resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      { index: 24, key: 'param24', label: 'Damper d Inductance (Lkd)', description: 'd-axis damper self-inductance', defaultValue: 0, unit: 'H' },
      { index: 26, key: 'param26', label: 'Damper q Resistance (Rkq)', description: 'q-axis damper resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      { index: 27, key: 'param27', label: 'Damper q Inductance (Lkq)', description: 'q-axis damper self-inductance', defaultValue: 0, unit: 'H' },
      { index: 31, key: 'param31', label: 'Core Loss Resistance (Rc)', description: 'Parallel iron-loss resistance (0 = disabled)', defaultValue: 0, unit: 'Ω' },
      {
        index: 33,
        key: 'param33',
        label: 'Load Type',
        description: 'Built-in mechanical load preset',
        defaultValue: 0,
        options: [
          { label: 'Constant Torque', value: 0 },
          { label: 'Fan / Quadratic', value: 1 },
          { label: 'External Signal', value: 2 },
          { label: 'Water Pump', value: 3 },
          { label: 'Heat Pump Compressor', value: 4 },
          { label: 'Washing Machine Drum', value: 5 },
          { label: 'Automotive / EV Traction', value: 6 },
          { label: 'Opposing Constant (Coulomb/Brake)', value: 7 },
        ],
      },
      {
        index: 36,
        key: 'param36',
        label: 'Rotor Lock Mode',
        description: 'Shaft lock / brake mode',
        defaultValue: 0,
        options: [
          { label: 'Unlocked', value: 0 },
          { label: 'Always Locked at Angle', value: 1 },
          { label: 'Lock at Time (t_lock)', value: 2 },
          { label: 'External Signal', value: 3 },
        ],
      },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target lock angle in degrees', defaultValue: 0, unit: 'deg', visibleWhen: { key: 'param36', values: [1, 2, 3] } },
      { index: 39, key: 'param39', label: 'Lock Time (t_lock)', description: 'Time when brake engages', defaultValue: 0, unit: 's', visibleWhen: { key: 'param36', values: [2] } },
      { index: 41, key: 'param41', label: 'Stator Temp Coeff (alpha_Cu)', description: 'Copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Rotor Field Temp Coeff (alpha_f)', description: 'Rotor field copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_s and R_f', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor field temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [
        { label: 'F+', description: 'Rotor field positive terminal' },
        { label: 'F-', description: 'Rotor field negative terminal' },
      ],
    },
  },

  // Induction machine, cage rotor (not yet stamped by the core engine)
  // Induction machine with cage rotor (LK_MOTOR_IMA) — MNA-coupled stationary alpha-beta model
  18: {
    type: 18,
    family: 'LK',
    name: 'LK_MOTOR_IMA',
    displayName: 'Induction Motor (Cage)',
    category: 'machines',
    description: 'MNA-coupled 3-phase squirrel-cage induction machine in stationary alpha-beta flux coordinates with optional double-cage rotor, rotor lock, load presets, and thermal scaling',
    defaultPrefix: 'IM',
    parameters: [
      { index: 7, key: 'param7', label: 'Magnetizing Inductance (L_m0)', description: 'Unsaturated magnetizing inductance', defaultValue: 0.15, unit: 'H', min: 1e-6 },
      { index: 12, key: 'param12', label: 'Stator Resistance (R_s)', description: 'Stator phase resistance at reference temperature', defaultValue: 1.2, unit: 'Ω', min: 1e-6 },
      { index: 13, key: 'param13', label: 'Stator Leakage Inductance (L_ls)', description: 'Stator leakage inductance per phase', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 14, key: 'param14', label: 'Rotor Leakage Inductance (L_lr1)', description: 'Primary rotor cage leakage inductance (stator-referred)', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 20, key: 'param20', label: 'Rotor Resistance (R_r1)', description: 'Primary rotor cage resistance (stator-referred)', defaultValue: 1.0, unit: 'Ω', min: 1e-6 },
      { index: 21, key: 'param21', label: '2nd Cage Resistance (R_r2)', description: 'Optional deep-bar / double-cage resistance (0 = single cage)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 22, key: 'param22', label: '2nd Cage Leakage (L_lr2)', description: 'Optional deep-bar / double-cage leakage inductance', defaultValue: 0, unit: 'H', min: 0 },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 2, unit: '', min: 1 },
      { index: 19, key: 'param19', label: 'Winding Connection', description: 'Stator winding topology', defaultValue: 0, unit: '', options: [{ label: 'Star Floating (Y)', value: 0 }, { label: 'Star + Neutral (Y-N)', value: 1 }, { label: 'Delta (Δ)', value: 2 }] },
      { index: 23, key: 'param23', label: 'Saturation Mode', description: 'Main-flux saturation L_m(|psi_m|)', defaultValue: 0, unit: '', options: [{ label: 'Auto (on for IMSAT)', value: 0 }, { label: 'Linear', value: 1 }, { label: 'Saturated', value: 2 }] },
      { index: 24, key: 'param24', label: 'Saturation Knee Flux (psi_sat)', description: 'Magnetizing flux linkage knee for saturation', defaultValue: 0.85, unit: 'Wb', min: 1e-4 },
      { index: 25, key: 'param25', label: 'Deep-Sat. Inductance (L_m,sat)', description: 'Asymptotic saturated magnetizing inductance (0 = auto 0.3*L_m0)', defaultValue: 0, unit: 'H', min: 0 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.02, unit: 'kg·m²', min: 1e-7 },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Linear viscous damping coefficient', defaultValue: 0.001, unit: 'N·m·s/rad', min: 0 },
      { index: 32, key: 'param32', label: 'Coulomb Friction (T_c)', description: 'Dry sliding friction torque', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 10, key: 'param10', label: 'Load Torque (T_load)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 31, key: 'param31', label: 'Core-Loss Resistance (R_c)', description: 'Parallel iron-loss equivalent resistance (0 = disabled)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 15, key: 'param15', label: 'Initial Current Ia0', description: 'Initial phase A current', defaultValue: 0, unit: 'A' },
      { index: 16, key: 'param16', label: 'Initial Current Ib0', description: 'Initial phase B current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed (omega0)', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle (theta0)', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      { index: 33, key: 'param33', label: 'Load Profile', description: 'Mechanical load torque model', defaultValue: 0, unit: '', options: [{ label: 'Constant Torque', value: 0 }, { label: 'Fan / Blower', value: 1 }, { label: 'External Signal', value: 2 }, { label: 'Water Pump', value: 3 }, { label: 'Heat Pump Compressor', value: 4 }, { label: 'Washing Machine', value: 5 }, { label: 'EV Traction', value: 6 }, { label: 'Opposing Constant (Coulomb/Brake)', value: 7 }] },
      { index: 34, key: 'param34', label: 'Load Linear Coeff (k1)', description: 'Linear viscous load coefficient', defaultValue: 0, unit: 'N·m·s/rad', min: 0 },
      { index: 35, key: 'param35', label: 'Load Quad Coeff (k2)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, unit: 'N·m·s²/rad²', min: 0 },
      { index: 36, key: 'param36', label: 'Rotor Lock Mode', description: 'Shaft mechanical brake / lock mode', defaultValue: 0, unit: '', options: [{ label: 'Unlocked', value: 0 }, { label: 'Always Locked', value: 1 }, { label: 'Lock at Time', value: 2 }, { label: 'External Signal', value: 3 }] },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target angle for locked-rotor mode', defaultValue: 0, unit: 'deg' },
      { index: 38, key: 'param38', label: 'Lock Angle Units', description: '0 = mechanical deg, 1 = electrical deg', defaultValue: 0, unit: '', options: [{ label: 'Mechanical deg', value: 0 }, { label: 'Electrical deg', value: 1 }] },
      { index: 39, key: 'param39', label: 'Lock Trigger Time', description: 'Time to engage rotor lock (mode = 2)', defaultValue: 0, unit: 's', min: 0 },
      { index: 40, key: 'param40', label: 'Brake Holding Torque (T_hold)', description: '0 = rigid lock, >0 = finite brake slip threshold', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 41, key: 'param41', label: 'Stator Temp Coeff (alpha_Cu)', description: 'Copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Rotor Temp Coeff (alpha_Al)', description: 'Rotor cage aluminum/copper temperature coefficient', defaultValue: 0.00403, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_s and R_r', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator winding temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor cage temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [],
    },
  },

  // Generic induction machine (LK_MOTOR_IMC) — supports single- and double-cage (deep-bar) rotors
  20: {
    type: 20,
    family: 'LK',
    name: 'LK_MOTOR_IMC',
    displayName: 'Induction Motor',
    category: 'machines',
    description: 'MNA-coupled generic 3-phase induction machine supporting single- or double-cage (deep-bar) rotors, Star/Star-N/Delta, and rotor lock',
    defaultPrefix: 'IM',
    parameters: [
      { index: 7, key: 'param7', label: 'Magnetizing Inductance (L_m0)', description: 'Unsaturated magnetizing inductance', defaultValue: 0.15, unit: 'H', min: 1e-6 },
      { index: 12, key: 'param12', label: 'Stator Resistance (R_s)', description: 'Stator phase resistance at reference temperature', defaultValue: 1.2, unit: 'Ω', min: 1e-6 },
      { index: 13, key: 'param13', label: 'Stator Leakage Inductance (L_ls)', description: 'Stator leakage inductance per phase', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 14, key: 'param14', label: 'Rotor Leakage Inductance (L_lr1)', description: 'Primary rotor cage leakage inductance (stator-referred)', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 20, key: 'param20', label: 'Rotor Resistance (R_r1)', description: 'Primary rotor cage resistance (stator-referred)', defaultValue: 1.0, unit: 'Ω', min: 1e-6 },
      { index: 21, key: 'param21', label: '2nd Cage Resistance (R_r2)', description: 'Optional deep-bar / double-cage resistance (0 = single cage)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 22, key: 'param22', label: '2nd Cage Leakage (L_lr2)', description: 'Optional deep-bar / double-cage leakage inductance', defaultValue: 0, unit: 'H', min: 0 },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 2, unit: '', min: 1 },
      { index: 19, key: 'param19', label: 'Winding Connection', description: 'Stator winding topology', defaultValue: 0, unit: '', options: [{ label: 'Star Floating (Y)', value: 0 }, { label: 'Star + Neutral (Y-N)', value: 1 }, { label: 'Delta (Δ)', value: 2 }] },
      { index: 23, key: 'param23', label: 'Saturation Mode', description: 'Main-flux saturation L_m(|psi_m|)', defaultValue: 0, unit: '', options: [{ label: 'Auto (on for IMSAT)', value: 0 }, { label: 'Linear', value: 1 }, { label: 'Saturated', value: 2 }] },
      { index: 24, key: 'param24', label: 'Saturation Knee Flux (psi_sat)', description: 'Magnetizing flux linkage knee for saturation', defaultValue: 0.85, unit: 'Wb', min: 1e-4 },
      { index: 25, key: 'param25', label: 'Deep-Sat. Inductance (L_m,sat)', description: 'Asymptotic saturated magnetizing inductance (0 = auto 0.3*L_m0)', defaultValue: 0, unit: 'H', min: 0 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.02, unit: 'kg·m²', min: 1e-7 },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Linear viscous damping coefficient', defaultValue: 0.001, unit: 'N·m·s/rad', min: 0 },
      { index: 32, key: 'param32', label: 'Coulomb Friction (T_c)', description: 'Dry sliding friction torque', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 10, key: 'param10', label: 'Load Torque (T_load)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 31, key: 'param31', label: 'Core-Loss Resistance (R_c)', description: 'Parallel iron-loss equivalent resistance (0 = disabled)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 15, key: 'param15', label: 'Initial Current Ia0', description: 'Initial phase A current', defaultValue: 0, unit: 'A' },
      { index: 16, key: 'param16', label: 'Initial Current Ib0', description: 'Initial phase B current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed (omega0)', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle (theta0)', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      { index: 33, key: 'param33', label: 'Load Profile', description: 'Mechanical load torque model', defaultValue: 0, unit: '', options: [{ label: 'Constant Torque', value: 0 }, { label: 'Fan / Blower', value: 1 }, { label: 'External Signal', value: 2 }, { label: 'Water Pump', value: 3 }, { label: 'Heat Pump Compressor', value: 4 }, { label: 'Washing Machine', value: 5 }, { label: 'EV Traction', value: 6 }, { label: 'Opposing Constant (Coulomb/Brake)', value: 7 }] },
      { index: 34, key: 'param34', label: 'Load Linear Coeff (k1)', description: 'Linear viscous load coefficient', defaultValue: 0, unit: 'N·m·s/rad', min: 0 },
      { index: 35, key: 'param35', label: 'Load Quad Coeff (k2)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, unit: 'N·m·s²/rad²', min: 0 },
      { index: 36, key: 'param36', label: 'Rotor Lock Mode', description: 'Shaft mechanical brake / lock mode', defaultValue: 0, unit: '', options: [{ label: 'Unlocked', value: 0 }, { label: 'Always Locked', value: 1 }, { label: 'Lock at Time', value: 2 }, { label: 'External Signal', value: 3 }] },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target angle for locked-rotor mode', defaultValue: 0, unit: 'deg' },
      { index: 38, key: 'param38', label: 'Lock Angle Units', description: '0 = mechanical deg, 1 = electrical deg', defaultValue: 0, unit: '', options: [{ label: 'Mechanical deg', value: 0 }, { label: 'Electrical deg', value: 1 }] },
      { index: 39, key: 'param39', label: 'Lock Trigger Time', description: 'Time to engage rotor lock (mode = 2)', defaultValue: 0, unit: 's', min: 0 },
      { index: 40, key: 'param40', label: 'Brake Holding Torque (T_hold)', description: '0 = rigid lock, >0 = finite brake slip threshold', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 41, key: 'param41', label: 'Stator Temp Coeff (alpha_Cu)', description: 'Copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Rotor Temp Coeff (alpha_Al)', description: 'Rotor cage aluminum/copper temperature coefficient', defaultValue: 0.00403, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_s and R_r', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator winding temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor cage temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [],
    },
  },

  // Saturable induction machine (LK_MOTOR_IMSAT) — nonlinear main-flux saturation L_m(|psi_m|)
  21: {
    type: 21,
    family: 'LK',
    name: 'LK_MOTOR_IMSAT',
    displayName: 'Induction Motor (Sat.)',
    category: 'machines',
    description: 'MNA-coupled 3-phase induction machine with nonlinear main-flux saturation L_m(|psi_m|), optional double-cage rotor, and thermal scaling',
    defaultPrefix: 'IM',
    parameters: [
      { index: 7, key: 'param7', label: 'Magnetizing Inductance (L_m0)', description: 'Unsaturated magnetizing inductance', defaultValue: 0.15, unit: 'H', min: 1e-6 },
      { index: 12, key: 'param12', label: 'Stator Resistance (R_s)', description: 'Stator phase resistance at reference temperature', defaultValue: 1.2, unit: 'Ω', min: 1e-6 },
      { index: 13, key: 'param13', label: 'Stator Leakage Inductance (L_ls)', description: 'Stator leakage inductance per phase', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 14, key: 'param14', label: 'Rotor Leakage Inductance (L_lr1)', description: 'Primary rotor cage leakage inductance (stator-referred)', defaultValue: 0.008, unit: 'H', min: 1e-6 },
      { index: 20, key: 'param20', label: 'Rotor Resistance (R_r1)', description: 'Primary rotor cage resistance (stator-referred)', defaultValue: 1.0, unit: 'Ω', min: 1e-6 },
      { index: 21, key: 'param21', label: '2nd Cage Resistance (R_r2)', description: 'Optional deep-bar / double-cage resistance (0 = single cage)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 22, key: 'param22', label: '2nd Cage Leakage (L_lr2)', description: 'Optional deep-bar / double-cage leakage inductance', defaultValue: 0, unit: 'H', min: 0 },
      { index: 11, key: 'param11', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 2, unit: '', min: 1 },
      { index: 19, key: 'param19', label: 'Winding Connection', description: 'Stator winding topology', defaultValue: 0, unit: '', options: [{ label: 'Star Floating (Y)', value: 0 }, { label: 'Star + Neutral (Y-N)', value: 1 }, { label: 'Delta (Δ)', value: 2 }] },
      { index: 23, key: 'param23', label: 'Saturation Mode', description: 'Main-flux saturation L_m(|psi_m|)', defaultValue: 0, unit: '', options: [{ label: 'Auto (on for IMSAT)', value: 0 }, { label: 'Linear', value: 1 }, { label: 'Saturated', value: 2 }] },
      { index: 24, key: 'param24', label: 'Saturation Knee Flux (psi_sat)', description: 'Magnetizing flux linkage knee for saturation', defaultValue: 0.85, unit: 'Wb', min: 1e-4 },
      { index: 25, key: 'param25', label: 'Deep-Sat. Inductance (L_m,sat)', description: 'Asymptotic saturated magnetizing inductance (0 = auto 0.3*L_m0)', defaultValue: 0, unit: 'H', min: 0 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.02, unit: 'kg·m²', min: 1e-7 },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Linear viscous damping coefficient', defaultValue: 0.001, unit: 'N·m·s/rad', min: 0 },
      { index: 32, key: 'param32', label: 'Coulomb Friction (T_c)', description: 'Dry sliding friction torque', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 10, key: 'param10', label: 'Load Torque (T_load)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 31, key: 'param31', label: 'Core-Loss Resistance (R_c)', description: 'Parallel iron-loss equivalent resistance (0 = disabled)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 15, key: 'param15', label: 'Initial Current Ia0', description: 'Initial phase A current', defaultValue: 0, unit: 'A' },
      { index: 16, key: 'param16', label: 'Initial Current Ib0', description: 'Initial phase B current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed (omega0)', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle (theta0)', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      { index: 33, key: 'param33', label: 'Load Profile', description: 'Mechanical load torque model', defaultValue: 0, unit: '', options: [{ label: 'Constant Torque', value: 0 }, { label: 'Fan / Blower', value: 1 }, { label: 'External Signal', value: 2 }, { label: 'Water Pump', value: 3 }, { label: 'Heat Pump Compressor', value: 4 }, { label: 'Washing Machine', value: 5 }, { label: 'EV Traction', value: 6 }, { label: 'Opposing Constant (Coulomb/Brake)', value: 7 }] },
      { index: 34, key: 'param34', label: 'Load Linear Coeff (k1)', description: 'Linear viscous load coefficient', defaultValue: 0, unit: 'N·m·s/rad', min: 0 },
      { index: 35, key: 'param35', label: 'Load Quad Coeff (k2)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, unit: 'N·m·s²/rad²', min: 0 },
      { index: 36, key: 'param36', label: 'Rotor Lock Mode', description: 'Shaft mechanical brake / lock mode', defaultValue: 0, unit: '', options: [{ label: 'Unlocked', value: 0 }, { label: 'Always Locked', value: 1 }, { label: 'Lock at Time', value: 2 }, { label: 'External Signal', value: 3 }] },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target angle for locked-rotor mode', defaultValue: 0, unit: 'deg' },
      { index: 38, key: 'param38', label: 'Lock Angle Units', description: '0 = mechanical deg, 1 = electrical deg', defaultValue: 0, unit: '', options: [{ label: 'Mechanical deg', value: 0 }, { label: 'Electrical deg', value: 1 }] },
      { index: 39, key: 'param39', label: 'Lock Trigger Time', description: 'Time to engage rotor lock (mode = 2)', defaultValue: 0, unit: 's', min: 0 },
      { index: 40, key: 'param40', label: 'Brake Holding Torque (T_hold)', description: '0 = rigid lock, >0 = finite brake slip threshold', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 41, key: 'param41', label: 'Stator Temp Coeff (alpha_Cu)', description: 'Copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Rotor Temp Coeff (alpha_Al)', description: 'Rotor cage aluminum/copper temperature coefficient', defaultValue: 0.00403, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature for R_s and R_r', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Stator Temp (T_stator)', description: 'Operating stator winding temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Rotor Temp (T_rotor)', description: 'Operating rotor cage temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [
        { label: 'U', description: 'Phase U' },
        { label: 'V', description: 'Phase V' },
        { label: 'W', description: 'Phase W' },
      ],
      output: [],
    },
  },

  // Operational amplifier (OPV1) — expanded into macro-model with rail clamping
  22: {
    type: 22,
    family: 'LK',
    name: 'LK_OPV1',
    displayName: 'Op-Amp',
    category: 'machines',
    description: 'Macro-model operational amplifier with input/output impedance, dominant pole, and rail clamping',
    defaultPrefix: 'OP',
    parameters: [
      { index: 0, key: 'param0', label: 'Input Resistance (rIN)', description: 'Differential input resistance in Ohms', defaultValue: 90000, unit: 'Ω', min: 1 },
      { index: 1, key: 'param1', label: 'Output Resistance (rOUT)', description: 'Output series resistance in Ohms', defaultValue: 0.12, unit: 'Ω', min: 1e-4 },
      { index: 4, key: 'param4', label: 'Corner Frequency (fp)', description: 'Open-loop dominant pole frequency (0 = wideband)', defaultValue: 1e5, unit: 'Hz', min: 0 },
      { index: 5, key: 'param5', label: 'Open-Loop DC Gain (Av)', description: 'Differential open-loop DC voltage gain', defaultValue: 10000, unit: 'V/V', min: 1 },
      { index: 6, key: 'param6', label: 'Slew Rate (SR)', description: 'Maximum output rate of change dV/dt (0 = unlimited)', defaultValue: 0, unit: 'V/s', min: 0 },
      { index: 7, key: 'param7', label: 'Max Output Voltage (U_max)', description: 'Positive saturation output rail limit', defaultValue: 12.0, unit: 'V' },
      { index: 8, key: 'param8', label: 'Min Output Voltage (U_min)', description: 'Negative saturation output rail limit', defaultValue: -12.0, unit: 'V' },
    ],
    terminals: {
      input: [
        { label: '+', description: 'Non-Inverting Input (+)' },
        { label: '−', description: 'Inverting Input (−)' },
      ],
      output: [{ label: 'out', description: 'Amplifier Output' }],
    },
  },

  // Ideal transformer (LK_TRANS)
  23: {
    type: 23,
    family: 'LK',
    name: 'LK_TRANS',
    displayName: 'Ideal Transformer',
    category: 'transformers',
    description: 'Lossless two-winding ideal transformer (N1:N2) — simulated by the web engine via a coupled voltage-source pair',
    defaultPrefix: 'TR',
    parameters: [
      { index: 0, key: 'param0', label: 'Primary Turns (n1)', description: 'Number of turns on primary winding', defaultValue: 10, unit: 'turns', min: 1 },
      { index: 1, key: 'param1', label: 'Secondary Turns (n2)', description: 'Number of turns on secondary winding', defaultValue: 2, unit: 'turns', min: 1 },
      { index: 2, key: 'param2', label: 'Polarity', description: 'Winding polarity (+1 normal, -1 inverted)', defaultValue: -1, unit: '', options: [ { label: 'Inverted (-1)', value: -1 }, { label: 'Normal (+1)', value: 1 } ] },
    ],
    terminals: {
      input: [
        { label: 'P1', description: 'Primary Top' },
        { label: 'P2', description: 'Primary Bottom' },
      ],
      output: [
        { label: 'S1', description: 'Secondary Top' },
        { label: 'S2', description: 'Secondary Bottom' },
      ],
    },
  },

  // Magnetic reluctance (REL_RELUCTANCE) — engine: resistor stamper
  24: {
    type: 24,
    family: 'LK',
    name: 'REL_RELUCTANCE',
    displayName: 'Reluctance',
    category: 'transformers',
    description: 'Magnetic reluctance element of the reluctance network (Rm = F / Φ)',
    defaultPrefix: 'Rm',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Reluctance (Rm)',
        description: 'Magnetic reluctance in inverse Henrys',
        defaultValue: 1.0,
        unit: '1/H',
        min: 1e-9,
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Reluctance Terminal 1' }],
      output: [{ label: '2', description: 'Reluctance Terminal 2' }],
    },
  },

  // Reluctance network coil (REL_INDUCTOR)
  25: {
    type: 25,
    family: 'LK',
    name: 'REL_INDUCTOR',
    displayName: 'Reluctance Coil',
    category: 'transformers',
    description: 'Inductor winding coupled into a magnetic reluctance core (exposes Phi_<name> flux channel when coupled)',
    defaultPrefix: 'Lrel',
    parameters: [
      { index: 0, key: 'param0', label: 'Inductance (L)', description: 'Winding inductance in Henrys', defaultValue: 1e-3, unit: 'H', min: 1e-12 },
      { index: 1, key: 'param1', label: 'Initial Current (iL0)', description: 'Initial winding current in Amperes', defaultValue: 0, unit: 'A' },
      { index: 2, key: 'param2', label: 'Winding Turns (N)', description: 'Turns count for coupled reluctance core (Θ = N·i, v = N·dΦ/dt)', defaultValue: 10, unit: 'turns', min: 1 },
    ],
    terminals: {
      input: [{ label: '1', description: 'Coil Terminal 1' }],
      output: [{ label: '2', description: 'Coil Terminal 2' }],
    },
  },

  // Magnetomotive force source (REL_MMF) — engine: voltage source stamper
  26: {
    type: 26,
    family: 'LK',
    name: 'REL_MMF',
    displayName: 'MMF Source',
    category: 'transformers',
    description: 'Magnetomotive force source of the reluctance network (Θ = N·I)',
    defaultPrefix: 'MMF',
    parameters: [
      { index: 0, key: 'param0', label: 'Source Type', description: 'MMF source mode (401 = constant)', defaultValue: 401, unit: '' },
      { index: 1, key: 'param1', label: 'MMF (Θ)', description: 'Magnetomotive force in ampere-turns', defaultValue: 100, unit: 'A' },
    ],
    terminals: {
      input: [{ label: '1', description: 'MMF Entry' }],
      output: [{ label: '2', description: 'MMF Exit' }],
    },
  },

  // Power MOSFET with antiparallel body diode — engine: MOSFET stamper
  28: {
    type: 28,
    family: 'LK',
    name: 'LK_MOSFET',
    displayName: 'Power MOSFET',
    category: 'semiconductors',
    description: 'Power MOSFET switch with antiparallel body diode',
    shortcut: 'M',
    defaultPrefix: 'M',
    parameters: [
      {
        index: 1,
        key: 'param1',
        label: 'Body Diode Drop (uF)',
        description: 'Body diode forward voltage drop in Volts',
        defaultValue: 0.8,
        unit: 'V',
        min: 0,
      },
      {
        index: 2,
        key: 'param2',
        label: 'On-Resistance (Rds,on)',
        description: 'Drain-source on-state channel resistance',
        defaultValue: 10e-3,
        unit: 'Ω',
        min: 1e-6,
      },
      {
        index: 3,
        key: 'param3',
        label: 'Off-Resistance (Rds,off)',
        description: 'Drain-source off-state blocking resistance',
        defaultValue: 1e7,
        unit: 'Ω',
      },
    ],
    terminals: {
      input: [{ label: 'D', description: 'Drain' }],
      output: [{ label: 'S', description: 'Source' }],
    },
  },

  // Subcircuit terminal
  29: {
    type: 29,
    family: 'LK',
    name: 'LK_TERMINAL',
    displayName: 'Subcircuit Terminal',
    category: 'terminals',
    description: 'Subcircuit boundary terminal pin',
    defaultPrefix: 'PIN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Terminal Pin' }],
      output: [{ label: 'out', description: 'Terminal Pin' }],
    },
  },

  // Global terminal / net label
  31: {
    type: 31,
    family: 'LK',
    name: 'LK_GLOBAL_TERMINAL',
    displayName: 'Global Net / Ground',
    category: 'terminals',
    description: 'Global named circuit net or reference node (e.g. GND)',
    defaultPrefix: 'GND',
    parameters: [],
    terminals: {
      input: [{ label: '1', description: 'Ground Connection Pin' }],
      output: [],
    },
  },

  // BJT transistor (LK_BJT)
  33: {
    type: 33,
    family: 'LK',
    name: 'LK_BJT',
    displayName: 'BJT Transistor',
    category: 'semiconductors',
    description: 'Bipolar junction transistor (NPN/PNP): base resistor, junction diodes and beta current sources — simulated by the web engine',
    shortcut: 'B',
    defaultPrefix: 'Q',
    parameters: [
      {
        index: 1,
        key: 'param1',
        label: 'Forward Beta (βF)',
        description: 'Forward current gain from base to collector',
        defaultValue: 100,
        unit: '',
        min: 1,
      },
      {
        index: 2,
        key: 'param2',
        label: 'Backward Beta (βR)',
        description: 'Reverse (inverse-mode) current gain',
        defaultValue: 60,
        unit: '',
        min: 1,
      },
      {
        index: 3,
        key: 'param3',
        label: 'Base Resistance (rB)',
        description: 'Internal series resistance of the base connection',
        defaultValue: 0.1,
        unit: 'Ω',
        min: 0.001,
      },
      {
        index: 4,
        key: 'param4',
        label: 'Polarity',
        description: 'Transistor polarity',
        defaultValue: 1,
        unit: '',
        options: [
          { label: 'NPN (+1)', value: 1 },
          { label: 'PNP (-1)', value: -1 },
        ],
      },
    ],
    terminals: {
      input: [
        { label: 'C', description: 'Collector' },
        { label: 'B', description: 'Base' },
      ],
      output: [{ label: 'E', description: 'Emitter' }],
    },
  },

  // Reluctance network terminal
  30: {
    type: 30,
    family: 'LK',
    name: 'REL_TERMINAL',
    displayName: 'Reluctance Terminal',
    category: 'terminals',
    description: 'Reluctance network boundary terminal pin',
    defaultPrefix: 'RPIN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Terminal Pin' }],
      output: [{ label: 'out', description: 'Terminal Pin' }],
    },
  },

  // Thermal chip loss (TH_PvCHIP)
  41: {
    type: 41,
    family: 'THERM',
    name: 'TH_PvCHIP',
    displayName: 'Thermal Chip (Pv)',
    category: 'thermal',
    description: 'Injects either a constant heat loss (W) or live dissipated power from a coupled semiconductor or resistor',
    defaultPrefix: 'Pv',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Loss Source Mode',
        description: 'Choose fixed power loss or live coupling to an electrical component',
        defaultValue: 401,
        options: [
          { label: 'Constant Power Loss (W)', value: 401, hint: 'Injects the fixed heat power specified below.' },
          { label: 'Coupled to Electrical Component', value: 403, hint: 'Automatically tracks real-time losses from a linked switch, diode, or resistor.' },
        ],
      },
      {
        index: 1,
        key: 'param1',
        label: 'Chip Power Loss (Pv)',
        description: 'Constant dissipated chip power in Watts',
        defaultValue: 10.0,
        unit: 'W',
        min: 0,
        visibleWhen: { key: 'param0', values: [401] },
      },
      {
        index: 2,
        key: 'param2',
        label: 'Temp Coefficient (α / kT)',
        description: 'Closed-loop electro-thermal feedback: α [1/K] for R(T)=R0·(1+α·ΔT) on resistors/switches/MOSFETs, or kT [V/K] for Vf(T)=Vf0−kT·ΔT on diodes/IGBTs/thyristors (0 disables feedback)',
        defaultValue: 0.0,
        unit: '1/K | V/K',
        visibleWhen: { key: 'param0', values: [403] },
      },
      {
        index: 3,
        key: 'param3',
        label: 'Reference Temperature (T0)',
        description: 'Reference temperature where nominal R0 / Vf0 is specified',
        defaultValue: 25.0,
        unit: '°C',
        visibleWhen: { key: 'param0', values: [403] },
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Heat Flow Return' }],
      output: [{ label: '2', description: 'Heat Flow Entry (to Junction)' }],
    },
  },

  // Thermal module (TH_MODUL) — expanded into Cauer Rth/Cth stage
  42: {
    type: 42,
    family: 'THERM',
    name: 'TH_MODUL',
    displayName: 'Thermal Module',
    category: 'thermal',
    description: 'Module housing thermal model expanded into a Cauer RC stage (Rth chip-to-heatsink, Cth chip-to-ground)',
    defaultPrefix: 'MOD',
    parameters: [
      { index: 0, key: 'param0', label: 'Thermal Resistance (Rth)', description: 'Chip-to-heatsink thermal resistance in Kelvin per Watt', defaultValue: 1.0, unit: 'K/W', min: 1e-6 },
      { index: 1, key: 'param1', label: 'Thermal Capacitance (Cth)', description: 'Chip heat capacity to thermal reference in Joules per Kelvin', defaultValue: 1.0, unit: 'J/K', min: 1e-6 },
      { index: 2, key: 'param2', label: 'Initial Temperature (T0)', description: 'Initial chip/junction temperature at t = 0', defaultValue: 25.0, unit: '°C' },
    ],
    terminals: {
      input: [{ label: '1', description: 'Chip / Junction Side' }],
      output: [{ label: '2', description: 'Heatsink / Case Side' }],
    },
  },

  // Thermal heat flow source (TH_FLOW) — engine: current source stamper
  44: {
    type: 44,
    family: 'THERM',
    name: 'TH_FLOW',
    displayName: 'Heat Flow Source (Ploss)',
    category: 'thermal',
    description: 'Injected heat power source in Watts',
    defaultPrefix: 'Ploss',
    parameters: [
      { index: 0, key: 'param0', label: 'Source Type', description: 'Heat flow source mode (401 = constant)', defaultValue: 401, unit: '' },
      { index: 1, key: 'param1', label: 'Power Loss (P)', description: 'Heat dissipation power in Watts', defaultValue: 10.0, unit: 'W' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Heat Flow Entry' }],
      output: [{ label: 'out', description: 'Heat Flow Exit' }],
    },
  },

  // Thermal temperature source (TH_TEMP) — engine: voltage source stamper
  45: {
    type: 45,
    family: 'THERM',
    name: 'TH_TEMP',
    displayName: 'Temperature Source',
    category: 'thermal',
    description: 'Fixed or modulated temperature boundary condition',
    defaultPrefix: 'Tsrc',
    parameters: [
      { index: 0, key: 'param0', label: 'Source Type', description: 'Temperature source mode (401 = constant)', defaultValue: 401, unit: '' },
      { index: 1, key: 'param1', label: 'Temperature (T)', description: 'Fixed temperature in °C or K', defaultValue: 25.0, unit: '°C' },
    ],
    terminals: {
      input: [{ label: '+', description: 'Temperature Output' }],
      output: [{ label: '−', description: 'Thermal Reference' }],
    },
  },

  // Thermal resistance (TH_RTH) — engine: resistor stamper
  46: {
    type: 46,
    family: 'THERM',
    name: 'TH_RTH',
    displayName: 'Thermal Resistor',
    category: 'thermal',
    description: 'Thermal resistance for heat conduction (ΔT = P · Rth)',
    defaultPrefix: 'Rth',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Thermal Resistance (Rth)',
        description: 'Thermal resistance in Kelvin per Watt',
        defaultValue: 1.0,
        unit: 'K/W',
        min: 1e-6,
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Thermal Node 1' }],
      output: [{ label: '2', description: 'Thermal Node 2' }],
    },
  },

  // Thermal capacitance (TH_CTH) — engine: capacitor stamper
  47: {
    type: 47,
    family: 'THERM',
    name: 'TH_CTH',
    displayName: 'Thermal Capacitor',
    category: 'thermal',
    description: 'Thermal heat capacitance (P = Cth · dT/dt)',
    defaultPrefix: 'Cth',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Thermal Capacitance (Cth)',
        description: 'Heat capacity in Joules per Kelvin',
        defaultValue: 1.0,
        unit: 'J/K',
        min: 1e-6,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Initial Temp (T0)',
        description: 'Initial temperature in °C or K',
        defaultValue: 25.0,
        unit: '°C',
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Thermal Node 1' }],
      output: [{ label: '2', description: 'Thermal Node 2' }],
    },
  },

  // Ambient temperature (TH_AMBIENT)
  48: {
    type: 48,
    family: 'THERM',
    name: 'TH_AMBIENT',
    displayName: 'Ambient Temperature',
    category: 'thermal',
    description: 'Ambient environment temperature boundary reference relative to thermal ground (0 °C)',
    defaultPrefix: 'Tamb',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Reference Mode',
        description: 'Fixed ambient temperature boundary condition',
        defaultValue: 401,
        options: [
          { label: 'Fixed Ambient Temperature (°C)', value: 401, hint: 'Pins this thermal node to the temperature specified below.' },
        ],
      },
      { index: 1, key: 'param1', label: 'Ambient Temp (Tamb)', description: 'Ambient environment temperature in °C', defaultValue: 25.0, unit: '°C' },
    ],
    terminals: {
      input: [{ label: 'T', description: 'Ambient Temperature Node' }],
      output: [],
    },
  },

  // Thermal ground terminal (TH_GLOBAL_TERMINAL)
  50: {
    type: 50,
    family: 'THERM',
    name: 'TH_GLOBAL_TERMINAL',
    displayName: 'Thermal Ground',
    category: 'thermal',
    description: 'Thermal reference ground terminal (0 °C)',
    defaultPrefix: 'TH_GND',
    parameters: [],
    terminals: {
      input: [{ label: 'T', description: 'Thermal Ground Pin' }],
      output: [],
    },
  },

  // Permanent magnet DC motor (LK_MOTOR_PERM) — MNA-coupled brushed PM DC model
  51: {
    type: 51,
    family: 'LK',
    name: 'LK_MOTOR_PERM',
    displayName: 'DC Motor (PM)',
    category: 'machines',
    description: 'MNA-coupled permanent magnet DC machine with brush drop, rotor lock, load presets, core loss, and thermal scaling',
    defaultPrefix: 'M_DC',
    parameters: [
      { index: 0, key: 'param0', label: 'Armature Resistance (R_a)', description: 'Armature circuit resistance in Ohms', defaultValue: 0.5, unit: 'Ω', min: 1e-6 },
      { index: 1, key: 'param1', label: 'Armature Inductance (L_a)', description: 'Armature circuit inductance in Henrys', defaultValue: 2e-3, unit: 'H', min: 1e-6 },
      { index: 2, key: 'param2', label: 'Torque Constant (K_m)', description: 'Back-EMF and torque constant (V·s/rad or N·m/A)', defaultValue: 0.1, unit: 'N·m/A', min: 1e-6 },
      { index: 20, key: 'param20', label: 'Brush Voltage Drop (V_brush)', description: 'Total two-brush contact voltage drop', defaultValue: 0, unit: 'V', min: 0 },
      { index: 21, key: 'param21', label: 'Brush Transition Current (i_eps)', description: 'Smooth tanh knee current for brush drop', defaultValue: 0.05, unit: 'A', min: 1e-4 },
      { index: 9, key: 'param9', label: 'Rotor Inertia (J)', description: 'Total shaft moment of inertia', defaultValue: 0.005, unit: 'kg·m²', min: 1e-7 },
      { index: 8, key: 'param8', label: 'Viscous Friction (B)', description: 'Linear viscous damping coefficient', defaultValue: 0.001, unit: 'N·m·s/rad', min: 0 },
      { index: 32, key: 'param32', label: 'Coulomb Friction (T_c)', description: 'Dry sliding friction torque', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 10, key: 'param10', label: 'Load Torque (T_load)', description: 'Constant mechanical load torque', defaultValue: 0, unit: 'N·m' },
      { index: 31, key: 'param31', label: 'Core-Loss Resistance (R_c)', description: 'Rotational iron-loss resistance (0 = disabled)', defaultValue: 0, unit: 'Ω', min: 0 },
      { index: 15, key: 'param15', label: 'Initial Armature Current (i_a0)', description: 'Initial armature current', defaultValue: 0, unit: 'A' },
      { index: 17, key: 'param17', label: 'Initial Speed (omega0)', description: 'Initial mechanical angular speed', defaultValue: 0, unit: 'rad/s' },
      { index: 18, key: 'param18', label: 'Initial Angle (theta0)', description: 'Initial mechanical rotor angle', defaultValue: 0, unit: 'rad' },
      { index: 33, key: 'param33', label: 'Load Profile', description: 'Mechanical load torque model', defaultValue: 0, unit: '', options: [{ label: 'Constant Torque', value: 0 }, { label: 'Fan / Blower', value: 1 }, { label: 'External Signal', value: 2 }, { label: 'Water Pump', value: 3 }, { label: 'Heat Pump Compressor', value: 4 }, { label: 'Washing Machine', value: 5 }, { label: 'EV Traction', value: 6 }, { label: 'Opposing Constant (Coulomb/Brake)', value: 7 }] },
      { index: 34, key: 'param34', label: 'Load Linear Coeff (k1)', description: 'Linear viscous load coefficient', defaultValue: 0, unit: 'N·m·s/rad', min: 0 },
      { index: 35, key: 'param35', label: 'Load Quad Coeff (k2)', description: 'Quadratic aerodynamic load coefficient', defaultValue: 0, unit: 'N·m·s²/rad²', min: 0 },
      { index: 36, key: 'param36', label: 'Rotor Lock Mode', description: 'Shaft mechanical brake / lock mode', defaultValue: 0, unit: '', options: [{ label: 'Unlocked', value: 0 }, { label: 'Always Locked', value: 1 }, { label: 'Lock at Time', value: 2 }, { label: 'External Signal', value: 3 }] },
      { index: 37, key: 'param37', label: 'Lock Angle', description: 'Target angle for locked-rotor mode', defaultValue: 0, unit: 'deg' },
      { index: 38, key: 'param38', label: 'Lock Angle Units', description: '0 = mechanical deg, 1 = electrical deg', defaultValue: 0, unit: '', options: [{ label: 'Mechanical deg', value: 0 }, { label: 'Electrical deg', value: 1 }] },
      { index: 39, key: 'param39', label: 'Lock Trigger Time', description: 'Time to engage rotor lock (mode = 2)', defaultValue: 0, unit: 's', min: 0 },
      { index: 40, key: 'param40', label: 'Brake Holding Torque (T_hold)', description: '0 = rigid lock, >0 = finite brake slip threshold', defaultValue: 0, unit: 'N·m', min: 0 },
      { index: 41, key: 'param41', label: 'Copper Temp Coeff (alpha_Cu)', description: 'Armature copper temperature coefficient', defaultValue: 0.00393, unit: '1/K' },
      { index: 42, key: 'param42', label: 'Magnet Temp Coeff (alpha_PM)', description: 'Permanent magnet flux temp coefficient', defaultValue: 0, unit: '1/K' },
      { index: 43, key: 'param43', label: 'Reference Temp (T_ref)', description: 'Reference temperature', defaultValue: 25, unit: '°C' },
      { index: 44, key: 'param44', label: 'Magnet Temp (T_stator)', description: 'Operating stator/magnet temperature', defaultValue: 25, unit: '°C' },
      { index: 45, key: 'param45', label: 'Armature Temp (T_rotor)', description: 'Operating rotor/armature temperature', defaultValue: 25, unit: '°C' },
    ],
    terminals: {
      input: [{ label: 'A1', description: 'Armature +' }],
      output: [{ label: 'A2', description: 'Armature −' }],
    },
  },

  // Non-linear reluctance (NONLIN_REL)
  52: {
    type: 52,
    family: 'LK',
    name: 'NONLIN_REL',
    displayName: 'Non-linear Reluctance',
    category: 'transformers',
    description: 'Reluctance element with non-linear B-H saturation characteristic (Newton-Raphson solver)',
    defaultPrefix: 'RmNL',
    parameters: [
      { index: 0, key: 'param0', label: 'Unsaturated Reluctance (Rm0)', description: 'Small-signal reluctance at F = 0 (Permeance P0 = 1 / Rm0)', defaultValue: 100.0, unit: '1/H', min: 1e-9 },
      { index: 1, key: 'param1', label: 'Saturation Flux (Φ_sat)', description: 'Asymptotic core saturation flux magnitude (0 = purely linear)', defaultValue: 1e-2, unit: 'Wb', min: 0 },
      {
        index: 2,
        key: 'param2',
        label: 'Saturation Curve',
        description: 'Analytical B-H saturation model family',
        defaultValue: 0,
        options: [
          { label: 'Froelich', value: 0, hint: 'Φ = P0·F / (1 + P0·|F|/Φ_sat)' },
          { label: 'Hyperbolic Tangent (tanh)', value: 1, hint: 'Φ = Φ_sat · tanh(P0·F / Φ_sat)' },
          { label: 'Arctangent', value: 2, hint: 'Φ = (2·Φ_sat/π) · atan(π·P0·F / (2·Φ_sat))' },
          { label: 'Piecewise-Linear', value: 3, hint: 'Linear slope P0 up to knee Φ_sat, then P0 / μ_r_sat' },
        ],
      },
      {
        index: 3,
        key: 'param3',
        label: 'Saturated Permeability Ratio (μ_r_sat)',
        description: 'Ratio P0 / P_sat beyond the saturation knee',
        defaultValue: 1000,
        min: 1.01,
        visibleWhen: { key: 'param2', values: [3] },
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Reluctance Terminal 1' }],
      output: [{ label: '2', description: 'Reluctance Terminal 2' }],
    },
  },

  // Gate Driver Block (CONTROL)
  1000: {
    type: 1000,
    family: 'CONTROL',
    name: 'CTRL_GATE',
    displayName: 'Gate Driver',
    category: 'control',
    description: 'Coupled gate drive input block for semiconductor switches',
    defaultPrefix: 'GATE',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Initial State',
        description: 'Initial switch gate state',
        defaultValue: 0,
        unit: '',
        options: [
          { label: 'OFF (0)', value: 0 },
          { label: 'ON (1)', value: 1 },
        ],
      },
    ],
    terminals: {
      input: [{ label: 'gt', description: 'Gate Drive Signal' }],
      output: [],
    },
  },

  // ========== CONTROL-domain: Sensors & Feedback ==========

  1001: {
    type: 1001,
    family: 'CONTROL',
    name: 'CTRL_VOLT',
    displayName: 'Voltmeter',
    category: 'sensors',
    description: 'Measures voltage for feeding into control blocks; to view waveforms, use Probe (P) or Oscilloscope',
    shortcut: 'U',
    defaultPrefix: 'V_meas',
    parameters: [],
    terminals: {
      input: [{ label: '+', description: 'Positive probe' }],
      output: [{ label: '−', description: 'Negative probe' }],
    },
  },

  1002: {
    type: 1002,
    family: 'CONTROL',
    name: 'CTRL_AMP',
    displayName: 'Ammeter',
    category: 'sensors',
    description: 'Measures current for feeding into control blocks; to view waveforms, use Probe (P) or Oscilloscope',
    shortcut: 'A',
    defaultPrefix: 'I_meas',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Current flow in' }],
      output: [{ label: 'out', description: 'Measurement output' }],
    },
  },

  1003: {
    type: 1003,
    family: 'CONTROL',
    name: 'CTRL_SCOPE',
    displayName: 'Scope',
    category: 'sensors',
    description: 'Oscilloscope display — records and visualises signals',
    defaultPrefix: 'SCOPE',
    parameters: [],
    terminals: {
      input: [
        { label: 'ch1', description: 'Channel 1' },
        { label: 'ch2', description: 'Channel 2' },
        { label: 'ch3', description: 'Channel 3' },
      ],
      output: [],
    },
  },

  // ========== CONTROL-domain: Signal Sources & Processing ==========

  1004: {
    type: 1004,
    family: 'CONTROL',
    name: 'CTRL_SIGNAL',
    displayName: 'Signal Source',
    category: 'control',
    description: 'Generates sine, triangle, PWM pulse/rectangle, or noise waveform signals',
    defaultPrefix: 'SIG',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Waveform Type',
        description: 'Signal waveform function',
        defaultValue: 404,
        unit: '',
        options: [
          { label: 'Rectangle / PWM', value: 404 },
          { label: 'Sine', value: 402 },
          { label: 'Triangle', value: 403 },
          {
            label: 'Random Noise',
            value: 405,
            hint: 'Random noise ignores amplitude, frequency, offset, phase, and duty cycle.',
          },
        ],
      },
      {
        index: 1,
        key: 'param1',
        label: 'Amplitude',
        description: 'Peak signal amplitude',
        defaultValue: 1.0,
        unit: 'V',
        step: 0.1,
        visibleWhen: { key: 'param0', values: [402, 403, 404] },
      },
      {
        index: 2,
        key: 'param2',
        label: 'Frequency (f)',
        description: 'Repetition frequency in Hz',
        defaultValue: 100000,
        unit: 'Hz',
        min: 1e-3,
        step: 1000,
        visibleWhen: { key: 'param0', values: [402, 403, 404] },
      },
      {
        index: 3,
        key: 'param3',
        label: 'DC Offset',
        description: 'Constant vertical offset',
        defaultValue: 0.0,
        unit: 'V',
        step: 0.1,
        visibleWhen: { key: 'param0', values: [402, 403, 404] },
      },
      {
        index: 4,
        key: 'param4',
        label: 'Phase',
        description: 'Initial phase angle in radians',
        defaultValue: 0.0,
        unit: 'rad',
        step: 0.1,
        visibleWhen: { key: 'param0', values: [402, 403, 404] },
      },
      {
        index: 5,
        key: 'param5',
        label: 'Duty Cycle (D)',
        description: 'Pulse duty ratio (0..1) for PWM rectangle, rise fraction for triangle',
        defaultValue: 0.5,
        unit: '',
        min: 0.0,
        max: 1.0,
        step: 0.01,
        visibleWhen: { key: 'param0', values: [403, 404] },
      },
    ],
    terminals: {
      input: [],
      output: [{ label: 'out', description: 'Signal output' }],
    },
  },

  1005: {
    type: 1005,
    family: 'CONTROL',
    name: 'CTRL_CONSTANT',
    displayName: 'Constant',
    category: 'control',
    description: 'Outputs a constant value',
    defaultPrefix: 'K',
    parameters: [
      { index: 0, key: 'param0', label: 'Value (k)', description: 'Constant output value', defaultValue: 1, unit: '' },
    ],
    terminals: {
      input: [],
      output: [{ label: 'out', description: 'Constant output' }],
    },
  },

  1006: {
    type: 1006,
    family: 'CONTROL',
    name: 'CTRL_GAIN',
    displayName: 'Gain',
    category: 'control',
    description: 'Multiplies input signal by a constant factor k',
    defaultPrefix: 'GAIN',
    parameters: [
      { index: 0, key: 'param0', label: 'Gain (k)', description: 'Multiplication factor', defaultValue: 1, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Amplified output' }],
    },
  },

  1007: {
    type: 1007,
    family: 'CONTROL',
    name: 'CTRL_PI',
    displayName: 'PI Controller',
    category: 'control',
    description: 'Proportional-Integral controller with optional output saturation, conditional-integration anti-windup, and discrete ZOH sample rate',
    defaultPrefix: 'PI',
    parameters: [
      { index: 0, key: 'param0', label: 'Kp', description: 'Proportional gain', defaultValue: 1, unit: '' },
      { index: 1, key: 'param1', label: 'Ti', description: 'Integration time constant (0 = P-only)', defaultValue: 0.01, unit: 's' },
      { index: 2, key: 'param2', label: 'Output Min (y_min)', description: 'Lower output clamp (active when y_max > y_min)', defaultValue: 0, unit: '' },
      { index: 3, key: 'param3', label: 'Output Max (y_max)', description: 'Upper output clamp (active when y_max > y_min)', defaultValue: 0, unit: '' },
      { index: 4, key: 'param4', label: 'Anti-Windup', description: 'Conditional integration clamping during saturation', defaultValue: 1, unit: '', options: [{ label: 'Conditional Clamp', value: 1 }, { label: 'None', value: 2 }] },
      { index: 5, key: 'param5', label: 'Sample Rate (f_s)', description: 'Discrete ZOH update rate (0 = continuous)', defaultValue: 0, unit: 'Hz', min: 0 },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Error input' }],
      output: [{ label: 'out', description: 'Controller output' }],
    },
  },

  1008: {
    type: 1008,
    family: 'CONTROL',
    name: 'CTRL_PT1',
    displayName: 'PT1 Low-Pass',
    category: 'control',
    description: 'First-order low-pass filter (PT1 element)',
    defaultPrefix: 'PT1',
    parameters: [
      { index: 0, key: 'param0', label: 'Time Constant (τ)', description: 'Filter time constant', defaultValue: 0.001, unit: 's' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Filtered output' }],
    },
  },

  1009: {
    type: 1009,
    family: 'CONTROL',
    name: 'CTRL_INTEGRATOR',
    displayName: 'Integrator',
    category: 'control',
    description: 'Time integration of input signal (∫): y = y0 + ∫ in dt. Input 0 is the signal to integrate; Input 1 is the reset trigger (when rst >= 1, output resets to initial value; unwired resets stay 0).',
    defaultPrefix: 'INT',
    parameters: [
      { index: 0, key: 'param0', label: 'Initial Value (y0)', description: 'Initial integrator state upon simulation start or reset', defaultValue: 0, unit: '' },
    ],
    terminals: {
      input: [
        { label: 'in', description: 'Signal to integrate' },
        { label: 'rst', description: 'Reset trigger (resets state to initial value when >= 1; unwired stays 0)' },
      ],
      output: [{ label: 'out', description: 'Integrated output signal' }],
    },
  },

  1010: {
    type: 1010,
    family: 'CONTROL',
    name: 'CTRL_COMPARATOR',
    displayName: 'Comparator',
    category: 'control',
    description: 'Compares two signals — outputs 1 if in1 > in2, else 0',
    defaultPrefix: 'CMP',
    parameters: [],
    terminals: {
      input: [
        { label: '+', description: 'Non-inverting input' },
        { label: '−', description: 'Inverting input' },
      ],
      output: [{ label: 'out', description: 'Binary output (0 or 1)' }],
    },
  },

  // ========== CONTROL-domain: Logic Gates ==========

  1011: {
    type: 1011,
    family: 'CONTROL',
    name: 'CTRL_AND',
    displayName: 'AND Gate',
    category: 'logic',
    description: 'Logical AND — output = 1 only if ALL inputs > 0.5',
    defaultPrefix: 'AND',
    parameters: [],
    terminals: {
      input: [
        { label: 'A', description: 'Input A' },
        { label: 'B', description: 'Input B' },
      ],
      output: [{ label: 'Q', description: 'AND output' }],
    },
  },

  1012: {
    type: 1012,
    family: 'CONTROL',
    name: 'CTRL_OR',
    displayName: 'OR Gate',
    category: 'logic',
    description: 'Logical OR — output = 1 if ANY input > 0.5',
    defaultPrefix: 'OR',
    parameters: [],
    terminals: {
      input: [
        { label: 'A', description: 'Input A' },
        { label: 'B', description: 'Input B' },
      ],
      output: [{ label: 'Q', description: 'OR output' }],
    },
  },

  1013: {
    type: 1013,
    family: 'CONTROL',
    name: 'CTRL_NOT',
    displayName: 'NOT Gate',
    category: 'logic',
    description: 'Logical NOT / Inverter — output = 1 if input ≤ 0.5',
    defaultPrefix: 'NOT',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input' }],
      output: [{ label: 'Q', description: 'Inverted output' }],
    },
  },

  1014: {
    type: 1014,
    family: 'CONTROL',
    name: 'CTRL_MUX',
    displayName: 'Multiplexer (2-to-1)',
    category: 'control',
    description: '2-to-1 multiplexer / signal selector: switches between two data inputs based on the selector control signal. When sel < 0.5, passes in0; when sel >= 0.5, passes in1.',
    defaultPrefix: 'MUX',
    parameters: [],
    terminals: {
      input: [
        { label: 'sel', description: 'Selector control input (< 0.5 selects in0, >= 0.5 selects in1)' },
        { label: 'in0', description: 'Data input 0 (passed to output when sel < 0.5)' },
        { label: 'in1', description: 'Data input 1 (passed to output when sel >= 0.5)' },
      ],
      output: [{ label: 'out', description: 'Selected output signal' }],
    },
  },

  1015: {
    type: 1015,
    family: 'CONTROL',
    name: 'CTRL_DELAY',
    displayName: 'Time Delay',
    category: 'control',
    description: 'Delays input signal by a configurable time τ',
    defaultPrefix: 'DELAY',
    parameters: [
      { index: 0, key: 'param0', label: 'Delay Time (τ)', description: 'Signal delay time', defaultValue: 0.001, unit: 's' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Delayed output' }],
    },
  },

  1016: {
    type: 1016,
    family: 'CONTROL',
    name: 'CTRL_SCRIPT',
    displayName: 'Function Block (Script)',
    category: 'control',
    description: 'Custom programmable function block executing math expressions or script logic',
    defaultPrefix: 'FUNC',
    parameters: [
      { index: 0, key: 'sourceCode', label: 'Script / Formula', description: 'Calculates yOUT from xIN signals, t, dt, math functions', defaultValue: 'yOUT[0] = xIN[0];' },
      { index: 1, key: 'anzXIN', label: 'Inputs', description: 'Number of input signals', defaultValue: 1 },
      { index: 2, key: 'anzYOUT', label: 'Outputs', description: 'Number of output signals', defaultValue: 1 },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Signal output' }],
    },
  },

  1017: {
    type: 1017,
    family: 'CONTROL',
    name: 'CTRL_SUB',
    displayName: 'Subtract',
    category: 'control',
    description: 'Subtracts input 1 from input 0: out = in0 − in1 (ideal for error calculation)',
    defaultPrefix: 'SUB',
    parameters: [],
    terminals: {
      input: [
        { label: '+', description: 'Minuend (reference/target)' },
        { label: '−', description: 'Subtrahend (actual/feedback)' },
      ],
      output: [{ label: 'out', description: 'Difference / Error signal' }],
    },
  },

  1018: {
    type: 1018,
    family: 'CONTROL',
    name: 'CTRL_ADD',
    displayName: 'Add',
    category: 'control',
    description: 'Adds two signals: out = in0 + in1',
    defaultPrefix: 'ADD',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Sum output' }],
    },
  },

  1019: {
    type: 1019,
    family: 'CONTROL',
    name: 'CTRL_MUL',
    displayName: 'Multiply',
    category: 'control',
    description: 'Multiplies two signals: out = in0 × in1',
    defaultPrefix: 'MUL',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Product output' }],
    },
  },

  1020: {
    type: 1020,
    family: 'CONTROL',
    name: 'CTRL_DIV',
    displayName: 'Divide',
    category: 'control',
    description: 'Divides input 0 by input 1: out = in0 / in1',
    defaultPrefix: 'DIV',
    parameters: [],
    terminals: {
      input: [
        { label: 'num', description: 'Numerator (in0)' },
        { label: 'den', description: 'Denominator (in1)' },
      ],
      output: [{ label: 'out', description: 'Quotient output' }],
    },
  },

  1021: {
    type: 1021,
    family: 'CONTROL',
    name: 'CTRL_LIMIT',
    displayName: 'Limiter',
    category: 'control',
    description: 'Limits signal amplitude between Min and Max bounds',
    defaultPrefix: 'LIM',
    parameters: [
      { index: 0, key: 'param0', label: 'Min', description: 'Lower limit bound', defaultValue: -1, unit: '' },
      { index: 1, key: 'param1', label: 'Max', description: 'Upper limit bound', defaultValue: 1, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Limited output' }],
    },
  },

  1022: {
    type: 1022,
    family: 'CONTROL',
    name: 'CTRL_ABS',
    displayName: 'Absolute Value',
    category: 'control',
    description: 'Computes absolute value: out = |in|',
    defaultPrefix: 'ABS',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Absolute output' }],
    },
  },

  1023: {
    type: 1023,
    family: 'CONTROL',
    name: 'CTRL_SQRT',
    displayName: 'Square Root',
    category: 'control',
    description: 'Computes square root: out = √(in)',
    defaultPrefix: 'SQRT',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Square root output' }],
    },
  },

  1024: {
    type: 1024,
    family: 'CONTROL',
    name: 'CTRL_EXP',
    displayName: 'Exponential',
    category: 'control',
    description: 'Natural exponential function: out = e^(in)',
    defaultPrefix: 'EXP',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Exponential output' }],
    },
  },

  1025: {
    type: 1025,
    family: 'CONTROL',
    name: 'CTRL_LN',
    displayName: 'Natural Log',
    category: 'control',
    description: 'Natural logarithm: out = ln(in)',
    defaultPrefix: 'LN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Logarithmic output' }],
    },
  },

  1026: {
    type: 1026,
    family: 'CONTROL',
    name: 'CTRL_SIN',
    displayName: 'Sine',
    category: 'control',
    description: 'Trigonometric sine: out = sin(in)',
    defaultPrefix: 'SIN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input angle (rad)' }],
      output: [{ label: 'out', description: 'Sine output' }],
    },
  },

  1027: {
    type: 1027,
    family: 'CONTROL',
    name: 'CTRL_COS',
    displayName: 'Cosine',
    category: 'control',
    description: 'Trigonometric cosine: out = cos(in)',
    defaultPrefix: 'COS',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input angle (rad)' }],
      output: [{ label: 'out', description: 'Cosine output' }],
    },
  },

  1028: {
    type: 1028,
    family: 'CONTROL',
    name: 'CTRL_MIN',
    displayName: 'Minimum',
    category: 'control',
    description: 'Selects the smaller of two signals: out = min(in0, in1)',
    defaultPrefix: 'MIN',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Minimum output' }],
    },
  },

  1029: {
    type: 1029,
    family: 'CONTROL',
    name: 'CTRL_MAX',
    displayName: 'Maximum',
    category: 'control',
    description: 'Selects the larger of two signals: out = max(in0, in1)',
    defaultPrefix: 'MAX',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Maximum output' }],
    },
  },

  1030: {
    type: 1030,
    family: 'CONTROL',
    name: 'CTRL_HYS',
    displayName: 'Hysteresis',
    category: 'control',
    description: 'Hysteresis comparator with threshold window ±H: outputs +1 when in > +H, -1 when in < -H, and retains previous state inside the [-H, +H] deadband.',
    defaultPrefix: 'HYS',
    parameters: [
      { index: 0, key: 'param0', label: 'Hysteresis Window (H)', description: 'Switching threshold window (switches at +H and -H)', defaultValue: 0.1, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input to compare' }],
      output: [{ label: 'out', description: 'Hysteresis state output (+1, -1, or latched)' }],
    },
  },

  1031: {
    type: 1031,
    family: 'CONTROL',
    name: 'CTRL_PT2',
    displayName: 'PT2 Filter',
    category: 'control',
    description: 'Second-order low-pass filter element: G(s) = K / (1 + (τ·s)²).',
    defaultPrefix: 'PT2',
    parameters: [
      { index: 0, key: 'param0', label: 'Time Constant (τ)', description: 'Filter time constant', defaultValue: 0.001, unit: 's' },
      { index: 1, key: 'param1', label: 'Gain (K)', description: 'DC Gain', defaultValue: 1, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Filtered output' }],
    },
  },

  1032: {
    type: 1032,
    family: 'CONTROL',
    name: 'CTRL_PD',
    displayName: 'Derivative / PD Element',
    category: 'control',
    description: 'Discrete derivative differentiator: computes discrete time derivative y = (Kd / Δt) · (in - in_old).',
    defaultPrefix: 'PD',
    parameters: [
      { index: 0, key: 'param0', label: 'Derivative Gain (Kd)', description: 'Gain for discrete derivative calculation: y = Kd · dx/dt', defaultValue: 1, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Differentiated output' }],
    },
  },

  1033: {
    type: 1033,
    family: 'CONTROL',
    name: 'CTRL_SAMPLEHOLD',
    displayName: 'Sample & Hold',
    category: 'control',
    description: 'Samples input signal on rising edge of clock: in0=data, in1=clock',
    defaultPrefix: 'SH',
    parameters: [],
    terminals: {
      input: [
        { label: 'd', description: 'Data input' },
        { label: 'clk', description: 'Clock / Trigger' },
      ],
      output: [{ label: 'out', description: 'Sampled output' }],
    },
  },

  1034: {
    type: 1034,
    family: 'CONTROL',
    name: 'CTRL_TIME',
    displayName: 'Simulation Time',
    category: 'control',
    description: 'Outputs current simulation elapsed time t in seconds',
    defaultPrefix: 'TIME',
    parameters: [],
    terminals: {
      input: [],
      output: [{ label: 't', description: 'Current simulation time (s)' }],
    },
  },

  1035: {
    type: 1035,
    family: 'CONTROL',
    name: 'CTRL_XOR',
    displayName: 'XOR Gate',
    category: 'logic',
    description: 'Logical XOR — output = 1 when inputs differ',
    defaultPrefix: 'XOR',
    parameters: [],
    terminals: {
      input: [
        { label: 'A', description: 'Input A' },
        { label: 'B', description: 'Input B' },
      ],
      output: [{ label: 'Q', description: 'XOR output' }],
    },
  },

  1036: {
    type: 1036,
    family: 'CONTROL',
    name: 'CTRL_GE',
    displayName: 'Greater-or-Equal (≥)',
    category: 'control',
    description: 'Compares two signals — outputs 1 if in0 ≥ in1, else 0',
    defaultPrefix: 'GE',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Binary output (0 or 1)' }],
    },
  },

  1037: {
    type: 1037,
    family: 'CONTROL',
    name: 'CTRL_DEADTIME',
    displayName: 'PWM Dead-Time',
    category: 'control',
    description: 'Generates complementary high-side and low-side gate signals with dead-time band',
    defaultPrefix: 'DT',
    parameters: [
      { index: 0, key: 'param0', label: 'Dead Time (t_dead)', description: 'Dead time window in seconds', defaultValue: 200e-9, unit: 's' },
    ],
    terminals: {
      input: [{ label: 'pwm', description: 'Input PWM signal' }],
      output: [
        { label: 'hi', description: 'High-side gate drive' },
        { label: 'lo', description: 'Low-side gate drive' },
      ],
    },
  },

  61: {
    type: 61,
    family: 'CONTROL',
    name: 'C_JAVA_FUNCTION',
    displayName: 'Java Block (Classic)',
    category: 'control',
    description: 'Classic GeckoCIRCUITS Java programmable function block',
    defaultPrefix: 'JAVA',
    parameters: [
      { index: 0, key: 'sourceCode', label: 'Java Code', description: 'Calculates yOUT from xIN signals in Java syntax', defaultValue: 'yOUT[0] = xIN[0];' },
      { index: 1, key: 'anzXIN', label: 'Inputs', description: 'Number of input signals', defaultValue: 1 },
      { index: 2, key: 'anzYOUT', label: 'Outputs', description: 'Number of output signals', defaultValue: 1 },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Signal output' }],
    },
  },
  88: {
    type: 88,
    family: 'CONTROL',
    name: 'C_NATIVE_C_FUNCTION',
    displayName: 'C Library Block (NativeC)',
    category: 'control',
    description: 'Software-in-the-loop (SIL): binds a self-built host shared library (dll/so/dylib) implementing the gecko_c_block.h contract (gecko_init/gecko_step/gecko_deinit + optional gecko_slow_step) with configurable fast/slow multi-rate triggering and pipeline delay.',
    defaultPrefix: 'CNATC',
    parameters: [
      { index: 0, key: 'libraryPath', label: 'Library Path', description: 'Path to the shared library (dll/so/dylib) implementing gecko_step; relative paths resolve against the circuit file', defaultValue: '' },
      { index: 1, key: 'anzXIN', label: 'Inputs', description: 'Number of input signals (n_in)', defaultValue: 3 },
      { index: 2, key: 'anzYOUT', label: 'Outputs', description: 'Number of output signals (n_out)', defaultValue: 2 },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Signal input' }],
      output: [{ label: 'out', description: 'Signal output' }],
    },
  },

  1038: {
    type: 1038,
    family: 'CONTROL',
    name: 'CTRL_ASIN',
    displayName: 'Arc Sine (asin)',
    category: 'control',
    description: 'Trigonometric arc sine function: y = asin(u) in radians',
    defaultPrefix: 'ASIN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal [-1..1]' }],
      output: [{ label: 'out', description: 'Output angle in radians' }],
    },
  },
  1039: {
    type: 1039,
    family: 'CONTROL',
    name: 'CTRL_ACOS',
    displayName: 'Arc Cosine (acos)',
    category: 'control',
    description: 'Trigonometric arc cosine function: y = acos(u) in radians',
    defaultPrefix: 'ACOS',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal [-1..1]' }],
      output: [{ label: 'out', description: 'Output angle in radians' }],
    },
  },
  1040: {
    type: 1040,
    family: 'CONTROL',
    name: 'CTRL_TAN',
    displayName: 'Tangent (tan)',
    category: 'control',
    description: 'Trigonometric tangent function: y = tan(u)',
    defaultPrefix: 'TAN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input angle in radians' }],
      output: [{ label: 'out', description: 'Tangent output' }],
    },
  },
  1041: {
    type: 1041,
    family: 'CONTROL',
    name: 'CTRL_ATAN',
    displayName: 'Arc Tangent (atan)',
    category: 'control',
    description: 'Trigonometric arc tangent function: y = atan(u) in radians',
    defaultPrefix: 'ATAN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal' }],
      output: [{ label: 'out', description: 'Output angle in radians' }],
    },
  },
  1042: {
    type: 1042,
    family: 'CONTROL',
    name: 'CTRL_SQR',
    displayName: 'Square (x²)',
    category: 'control',
    description: 'Square function: y = u²',
    defaultPrefix: 'SQR',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal' }],
      output: [{ label: 'out', description: 'Squared output' }],
    },
  },
  1043: {
    type: 1043,
    family: 'CONTROL',
    name: 'CTRL_POW',
    displayName: 'Power (xʸ)',
    category: 'control',
    description: 'Power function: y = in0^in1',
    defaultPrefix: 'POW',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Base input' },
        { label: 'in1', description: 'Exponent input' },
      ],
      output: [{ label: 'out', description: 'Power output' }],
    },
  },
  1044: {
    type: 1044,
    family: 'CONTROL',
    name: 'CTRL_ROUND',
    displayName: 'Round',
    category: 'control',
    description: 'Rounds input signal to the nearest integer: y = round(u)',
    defaultPrefix: 'RND',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal' }],
      output: [{ label: 'out', description: 'Rounded integer output' }],
    },
  },
  1045: {
    type: 1045,
    family: 'CONTROL',
    name: 'CTRL_SIGN',
    displayName: 'Signum (sgn)',
    category: 'control',
    description: 'Sign function: returns 1 for u > 0, -1 for u < 0, 0 for u == 0',
    defaultPrefix: 'SGN',
    parameters: [],
    terminals: {
      input: [{ label: 'in', description: 'Input signal' }],
      output: [{ label: 'out', description: 'Sign output (-1, 0, 1)' }],
    },
  },
  1046: {
    type: 1046,
    family: 'CONTROL',
    name: 'CTRL_EQ',
    displayName: 'Equal (==)',
    category: 'control',
    description: 'Equality comparator: outputs 1 if in0 == in1, else 0',
    defaultPrefix: 'EQ',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Binary output (0 or 1)' }],
    },
  },
  1047: {
    type: 1047,
    family: 'CONTROL',
    name: 'CTRL_NE',
    displayName: 'Not Equal (!=)',
    category: 'control',
    description: 'Inequality comparator: outputs 1 if in0 != in1, else 0',
    defaultPrefix: 'NE',
    parameters: [],
    terminals: {
      input: [
        { label: 'in0', description: 'Input 0' },
        { label: 'in1', description: 'Input 1' },
      ],
      output: [{ label: 'out', description: 'Binary output (0 or 1)' }],
    },
  },
  1048: {
    type: 1048,
    family: 'CONTROL',
    name: 'CTRL_COUNTER',
    displayName: 'Counter',
    category: 'control',
    description: 'Digital pulse counter: increments on rising edges of clock (threshold 0.5); resets to zero when reset > 0.5.',
    defaultPrefix: 'CNT',
    parameters: [],
    terminals: {
      input: [
        { label: 'clk', description: 'Clock / pulse input (increments count on rising edge >= 0.5)' },
        { label: 'reset', description: 'Reset trigger input (resets count to 0 when > 0.5)' },
      ],
      output: [{ label: 'cnt', description: 'Integer counter value output' }],
    },
  },
  1049: {
    type: 1049,
    family: 'CONTROL',
    name: 'CTRL_ABCDQ',
    displayName: 'abc → dq0 Transform',
    category: 'control',
    description: 'Park/Clarke transformation from 3-phase stationary coordinates (a, b, c) to rotating orthogonal coordinates (d, q, 0) using rotor angle theta.',
    defaultPrefix: 'DQ',
    parameters: [],
    terminals: {
      input: [
        { label: 'a', description: 'Phase a input signal' },
        { label: 'b', description: 'Phase b input signal' },
        { label: 'c', description: 'Phase c input signal' },
        { label: 'theta', description: 'Rotor transformation angle theta in radians' },
      ],
      output: [
        { label: 'd', description: 'Direct-axis output (d)' },
        { label: 'q', description: 'Quadrature-axis output (q)' },
        { label: 'zero', description: 'Zero-sequence output (0)' },
      ],
    },
  },
  1050: {
    type: 1050,
    family: 'CONTROL',
    name: 'CTRL_DQABC',
    displayName: 'dq0 → abc Transform',
    category: 'control',
    description: 'Inverse Park/Clarke transformation reconstructing 3-phase stationary signals (a, b, c) from rotating orthogonal coordinates (d, q, 0) using rotor angle theta.',
    defaultPrefix: 'IQ',
    parameters: [],
    terminals: {
      input: [
        { label: 'd', description: 'Direct-axis input (d)' },
        { label: 'q', description: 'Quadrature-axis input (q)' },
        { label: 'zero', description: 'Zero-sequence input (0)' },
        { label: 'theta', description: 'Rotor transformation angle theta in radians' },
      ],
      output: [
        { label: 'a', description: 'Phase a reconstructed output' },
        { label: 'b', description: 'Phase b reconstructed output' },
        { label: 'c', description: 'Phase c reconstructed output' },
      ],
    },
  },
  1051: {
    type: 1051,
    family: 'CONTROL',
    name: 'CTRL_THYR_CTRL',
    displayName: 'Thyristor Control',
    category: 'control',
    description: 'Firing angle generator for line-commutated 3-phase thyristor bridge (B6C). Synchronizes to AC mains via uSync and outputs 6 gate pulses for thyristors 1 to 6.',
    defaultPrefix: 'THC',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Gate On Time',
        description: 'Duration of gate firing pulses in seconds',
        defaultValue: 0.004,
        unit: 's',
        min: 0.0001,
        max: 0.1,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Line Frequency',
        description: 'AC mains synchronization frequency in Hertz',
        defaultValue: 50.0,
        unit: 'Hz',
        min: 1.0,
        max: 1000.0,
      },
      {
        index: 2,
        key: 'param2',
        label: 'Phase Shift',
        description: 'Synchronization phase shift angle in degrees',
        defaultValue: 30.0,
        unit: 'deg',
        min: -180.0,
        max: 180.0,
      },
    ],
    terminals: {
      input: [
        { label: 'uSync', description: 'Line synchronization phase voltage (e.g. Thyristor A1 phase voltage)' },
        { label: 'alpha', description: 'Firing delay angle alpha in degrees' },
      ],
      output: [
        { label: 'gate1', description: 'Thyristor 1 (Phase A positive) gate pulse' },
        { label: 'gate2', description: 'Thyristor 2 (Phase B positive) gate pulse' },
        { label: 'gate3', description: 'Thyristor 3 (Phase C positive) gate pulse' },
        { label: 'gate4', description: 'Thyristor 4 (Phase A negative) gate pulse' },
        { label: 'gate5', description: 'Thyristor 5 (Phase B negative) gate pulse' },
        { label: 'gate6', description: 'Thyristor 6 (Phase C negative) gate pulse' },
      ],
    },
  },
  1052: {
    type: 1052,
    family: 'CONTROL',
    name: 'CTRL_PMSM_CONTROL',
    displayName: 'PMSM FOC Controller',
    category: 'control',
    description: 'Field-Oriented Control (FOC) for permanent magnet synchronous machines. Cascaded speed and d-q current PI loops with Clarke & Park transformations. Gains can be wired or set via parameters.',
    defaultPrefix: 'FOC',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Speed Kp (kpN)',
        description: 'Speed PI controller proportional gain (used if pin kpN unwired)',
        defaultValue: 2.0,
        min: 0,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Speed Tn (tN)',
        description: 'Speed PI controller integral time constant in seconds (used if pin tN unwired)',
        defaultValue: 0.05,
        unit: 's',
        min: 0.0001,
      },
      {
        index: 2,
        key: 'param2',
        label: 'Iq Limit (nLimit)',
        description: 'Speed controller output limit / maximum q-axis reference current in Amperes',
        defaultValue: 20.0,
        unit: 'A',
        min: 0,
      },
      {
        index: 3,
        key: 'param3',
        label: 'Current Kp (kpI)',
        description: 'Current PI controller proportional gain (used if pin kpI unwired)',
        defaultValue: 5.0,
        min: 0,
      },
      {
        index: 4,
        key: 'param4',
        label: 'Current Ti (tI)',
        description: 'Current PI controller integral time constant in seconds (used if pin tI unwired)',
        defaultValue: 0.01,
        unit: 's',
        min: 0.0001,
      },
      {
        index: 5,
        key: 'param5',
        label: 'Voltage Limit (iLimit)',
        description: 'Current controller output limit / maximum voltage command in Volts',
        defaultValue: 400.0,
        unit: 'V',
        min: 0,
      },
    ],
    terminals: {
      input: [
        { label: 'ia', description: 'Stator current phase A (A)' },
        { label: 'ib', description: 'Stator current phase B (A)' },
        { label: 'omega', description: 'Mechanical rotor speed ω in rad/s' },
        { label: 'phi', description: 'Electrical rotor angle φ in radians' },
        { label: 'nRef', description: 'Rotor speed setpoint n* in rpm' },
        { label: 'kpN', description: 'Speed PI proportional gain (or configure via Parameters)' },
        { label: 'tN', description: 'Speed PI integration time Tn in s (or configure via Parameters)' },
        { label: 'nLim', description: 'Speed controller output limit / Iq max in A' },
        { label: 'kpI', description: 'Current PI proportional gain (or configure via Parameters)' },
        { label: 'tI', description: 'Current PI integration time Ti in s (or configure via Parameters)' },
        { label: 'iLim', description: 'Current controller output limit / V max in V' },
        { label: 'fP', description: 'Controller enable flag (> 0.999 = active, <= 0.999 = freeze)' },
      ],
      output: [
        { label: 'valpha', description: 'Stator voltage command v_alpha (V)' },
        { label: 'vbeta', description: 'Stator voltage command v_beta (V)' },
        { label: 'vqRef', description: 'q-axis voltage command Vq* (V)' },
        { label: 'vdRef', description: 'd-axis voltage command Vd* (V)' },
        { label: 'iqRef', description: 'q-axis current setpoint Iq* (A)' },
        { label: 'idRef', description: 'd-axis current setpoint Id* = 0 (A)' },
        { label: 'iq', description: 'Measured q-axis current Iq (A)' },
        { label: 'id', description: 'Measured d-axis current Id (A)' },
      ],
    },
  },
  1053: {
    type: 1053,
    family: 'CONTROL',
    name: 'CTRL_PMSM_MODULATOR',
    displayName: 'PMSM Modulator',
    category: 'control',
    description: 'Space vector PWM modulator for three-phase PMSM inverters. Compares sector dwell times against triangular carrier to synthesize switching commands.',
    defaultPrefix: 'MOD',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'DC-Link Voltage (Vdc)',
        description: 'DC link voltage in Volts (used if vdc pin is unwired)',
        defaultValue: 600.0,
        unit: 'V',
        min: 1.0,
      },
    ],
    terminals: {
      input: [
        { label: 'valpha', description: 'Stationary alpha voltage command (V)' },
        { label: 'vbeta', description: 'Stationary beta voltage command (V)' },
        { label: 'tri', description: 'Triangular carrier waveform (-1 to +1)' },
        { label: 'vdc', description: 'DC-link voltage Vdc in Volts' },
      ],
      output: [
        { label: 'sA', description: 'Phase A / U gate switching command (0 or 1)' },
        { label: 'sB', description: 'Phase B / V gate switching command (0 or 1)' },
        { label: 'sC', description: 'Phase C / W gate switching command (0 or 1)' },
      ],
    },
  },
  1054: {
    type: 1054,
    family: 'CONTROL',
    name: 'CTRL_DEMUX',
    displayName: 'Demultiplexer (Demux)',
    category: 'control',
    description: 'Demultiplexer / bus splitter: extracts individual scalar output channels from an input vector signal (from script blocks or multi-channel buses).',
    defaultPrefix: 'DMX',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Output Channels',
        description: 'Number of scalar output channels extracted from the input vector',
        defaultValue: 3,
        min: 1,
        max: 16,
      },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Multiplexed vector input signal' }],
      output: [
        { label: 'out0', description: 'Channel 0 scalar output' },
        { label: 'out1', description: 'Channel 1 scalar output' },
        { label: 'out2', description: 'Channel 2 scalar output' },
      ],
    },
  },
  1055: {
    type: 1055,
    family: 'CONTROL',
    name: 'CTRL_SPACE_VECTOR',
    displayName: 'Space Vector Modulator',
    category: 'control',
    description: 'Space vector PWM modulator for three-phase converter systems: converts stationary orthogonal alpha-beta voltage commands into inverter gate switching states.',
    defaultPrefix: 'SVM',
    parameters: [],
    terminals: {
      input: [
        { label: 'valpha', description: 'Stationary alpha voltage command (V)' },
        { label: 'vbeta', description: 'Stationary beta voltage command (V)' },
      ],
      output: [
        { label: 'sA', description: 'Phase A gate switching command' },
        { label: 'sB', description: 'Phase B gate switching command' },
        { label: 'sC', description: 'Phase C gate switching command' },
      ],
    },
  },
  1056: {
    type: 1056,
    family: 'CONTROL',
    name: 'CTRL_SDFT',
    displayName: 'Sliding DFT',
    category: 'control',
    description: 'Sliding Discrete Fourier Transform (SDFT) tracking the fundamental harmonic amplitude in real time with single-step circular buffer recursion.',
    defaultPrefix: 'SDFT',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Averaging Span',
        description: 'Sliding window integration time span in seconds (typically 1 / f0 = 0.02s)',
        defaultValue: 0.02,
        unit: 's',
        min: 0.0001,
      },
      {
        index: 1,
        key: 'param1',
        label: 'Frequency (f0)',
        description: 'Fundamental tracking harmonic frequency in Hertz',
        defaultValue: 50.0,
        unit: 'Hz',
        min: 1.0,
        max: 10000.0,
      },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Input signal to analyze' }],
      output: [{ label: 'mag', description: 'Fundamental harmonic magnitude output' }],
    },
  },
  1059: {
    type: 1059,
    family: 'CONTROL',
    name: 'CTRL_PWM_3PH',
    displayName: '3-Phase PWM Peripheral',
    category: 'control',
    description: 'Emulates a microcontroller 3-phase PWM timer (center-aligned or sawtooth carrier, dead-time insertion, shadow-register duty reload, and PWM-synchronized ADC trigger pulse).',
    defaultPrefix: 'PWM3',
    parameters: [
      { index: 0, key: 'param0', label: 'PWM Frequency (f_pwm)', description: 'Carrier switching frequency', defaultValue: 10000, unit: 'Hz' },
      {
        index: 1,
        key: 'param1',
        label: 'Carrier Mode',
        description: 'PWM carrier waveform shape',
        defaultValue: 0,
        options: [
          { label: 'Center-Aligned Triangle', value: 0 },
          { label: 'Sawtooth', value: 1 },
        ],
      },
      { index: 2, key: 'param2', label: 'Dead-Time (t_dead)', description: 'Complementary turn-on blanking delay', defaultValue: 1e-6, unit: 's' },
      {
        index: 3,
        key: 'param3',
        label: 'ADC Sample Trigger',
        description: 'Carrier phase where adc_trig fires (Active High: Valley=V7 high-side ON, Peak=V0 low-side ON)',
        defaultValue: 0,
        options: [
          { label: 'Valley (0.0 — V7, high-side ON)', value: 0 },
          { label: 'Peak (0.5 — V0, low-side ON)', value: 1 },
          { label: 'Valley & Peak', value: 2 },
          { label: 'Custom Phase', value: 3 },
          { label: 'Single-Shunt Dual Sample (phi_s1, phi_s2)', value: 4, hint: 'Emits independent SOCA (trig) and SOCB (trig2) pulses for single-shunt DC-link current reconstruction.' },
        ],
      },
      { index: 4, key: 'param4', label: 'Custom Sample Phase 1', description: 'Normalized trigger 1 phase in [0, 1)', defaultValue: 0, min: 0, max: 0.9999, visibleWhen: { key: 'param3', values: [3, 4] } },
      { index: 5, key: 'param5', label: 'Trigger Every N Periods', description: 'Prescaler divider (1 = every period, 2 = every second, ...)', defaultValue: 1, min: 1, step: 1 },
      {
        index: 6,
        key: 'param6',
        label: 'Duty Reload Timing',
        description: 'Shadow-register duty cycle reload instant',
        defaultValue: 0,
        options: [
          { label: 'Next Valley', value: 0 },
          { label: 'Next Peak', value: 1 },
          { label: 'Valley & Peak', value: 2 },
          { label: 'Immediate', value: 3 },
        ],
      },
      { index: 7, key: 'param7', label: 'Default Sample Phase 2', description: 'Fallback normalized trigger 2 phase in [0, 1) for single-shunt dual mode', defaultValue: 0.75, min: 0, max: 0.9999, visibleWhen: { key: 'param3', values: [4] } },
      {
        index: 8,
        key: 'param8',
        label: 'Compare Polarity',
        description: 'Carrier comparison polarity (Active Low puts low-side ON V0 at Valley like STM32/C2000)',
        defaultValue: 0,
        options: [
          { label: 'Active High (Valley=V7, Peak=V0)', value: 0 },
          { label: 'Active Low (Valley=V0, Peak=V7)', value: 1 },
        ],
      },
      {
        index: 9,
        key: 'param9',
        label: 'Duty Input Scale',
        description: 'Interpret d_u/d_v/d_w as normalized [0..1] or percentage [0..100%]',
        defaultValue: 0,
        options: [
          { label: 'Normalized (0..1)', value: 0 },
          { label: 'Percent (0..100%)', value: 1 },
        ],
      },
    ],
    terminals: {
      input: [
        { label: 'd_u', description: 'Phase U duty cycle ([0..1] or [0..100%])' },
        { label: 'd_v', description: 'Phase V duty cycle ([0..1] or [0..100%])' },
        { label: 'd_w', description: 'Phase W duty cycle ([0..1] or [0..100%])' },
        { label: 'en', description: 'Mode: 0=All OFF, 1=PWM Active, 2=Static Low-Sides ON (dead-time safe)' },
        { label: 'phi_s1', description: 'Dynamic sample phase 1 [0..1) (single-shunt)', optional: true },
        { label: 'phi_s2', description: 'Dynamic sample phase 2 [0..1) (single-shunt)', optional: true },
      ],
      output: [
        { label: 'GH_U', description: 'Phase U high-side gate' },
        { label: 'GL_U', description: 'Phase U low-side gate' },
        { label: 'GH_V', description: 'Phase V high-side gate' },
        { label: 'GL_V', description: 'Phase V low-side gate' },
        { label: 'GH_W', description: 'Phase W high-side gate' },
        { label: 'GL_W', description: 'Phase W low-side gate' },
        { label: 'trig', description: 'Synchronized ADC/ISR trigger 1 (SOCA)' },
        { label: 'trig2', description: 'Single-shunt ADC trigger 2 (SOCB)', optional: true },
      ],
    },
  },
  1060: {
    type: 1060,
    family: 'CONTROL',
    name: 'CTRL_ADC_SENSOR',
    displayName: 'ADC & Analog Sensor',
    category: 'control',
    description: 'Realistic analog sensor and ADC front-end with 1st-order RC anti-aliasing filter, triggered sample-and-hold, offset/gain error, Gaussian noise, clamping, and finite-bit quantization.',
    defaultPrefix: 'ADC',
    parameters: [
      { index: 0, key: 'param0', label: 'Resolution (bits)', description: 'Quantization bit depth (0 = ideal continuous)', defaultValue: 12, min: 0, max: 24, step: 1 },
      {
        index: 1,
        key: 'param1',
        label: 'Output Mode',
        description: 'Output scaling convention',
        defaultValue: 0,
        options: [
          { label: 'Engineering Units', value: 0 },
          { label: 'Raw ADC Counts', value: 1 },
        ],
      },
      { index: 2, key: 'param2', label: 'Full-Scale Min', description: 'Minimum clamp / 0-count input value', defaultValue: -50 },
      { index: 3, key: 'param3', label: 'Full-Scale Max', description: 'Maximum clamp / full-count input value', defaultValue: 50 },
      { index: 4, key: 'param4', label: 'DC Offset', description: 'Additive sensor offset', defaultValue: 0 },
      { index: 5, key: 'param5', label: 'Gain Error (rel)', description: 'Relative gain error (e.g. 0.01 = +1%)', defaultValue: 0 },
      { index: 6, key: 'param6', label: 'Noise StdDev', description: 'Gaussian noise standard deviation', defaultValue: 0 },
      { index: 7, key: 'param7', label: 'RC Anti-Aliasing fc', description: '1st-order RC cutoff frequency (0 = off)', defaultValue: 0, unit: 'Hz' },
      {
        index: 8,
        key: 'param8',
        label: 'Sample on Trigger',
        description: 'Sample-and-hold trigger mode',
        defaultValue: 1,
        options: [
          { label: 'Triggered S&H', value: 1 },
          { label: 'Continuous', value: 0 },
        ],
      },
      { index: 9, key: 'param9', label: 'Noise RNG Seed', description: 'Deterministic seed for Gaussian noise', defaultValue: 42 },
    ],
    terminals: {
      input: [
        { label: 'in', description: 'Analog input signal' },
        { label: 'trig', description: 'ADC sample trigger (adc_trig)' },
      ],
      output: [{ label: 'out', description: 'Sampled/quantized output' }],
    },
  },
  1061: {
    type: 1061,
    family: 'CONTROL',
    name: 'CTRL_ENCODER',
    displayName: 'Rotor Position Sensor / Encoder',
    category: 'control',
    description: 'Aliasing-free rotor position & speed sensor (Incremental ABZ, Hall 120°, Absolute, Resolver Sin/Cos, Ideal, Sensorless) with adc_trig counter latching, M/T speed estimation, homing, and fault injection.',
    defaultPrefix: 'ENC',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Sensor Mode',
        description: 'Rotor position sensor technology',
        defaultValue: 0,
        options: [
          { label: 'Incremental ABZ', value: 0 },
          { label: 'Hall 120°', value: 1 },
          { label: 'Absolute', value: 2 },
          { label: 'Resolver Sin/Cos', value: 3 },
          { label: 'Ideal', value: 4 },
          { label: 'None / Sensorless', value: 5 },
        ],
      },
      { index: 1, key: 'param1', label: 'Resolution (PPR)', description: 'Pulses per mechanical revolution', defaultValue: 1024, min: 1, step: 1 },
      {
        index: 2,
        key: 'param2',
        label: 'Quadrature Decoding',
        description: 'Edge decoding multiplier',
        defaultValue: 4,
        options: [
          { label: '1x', value: 1 },
          { label: '2x', value: 2 },
          { label: '4x', value: 4 },
        ],
      },
      { index: 3, key: 'param3', label: 'Pole Pairs', description: 'Motor pole pairs (for Hall sectors)', defaultValue: 1, min: 1, step: 1 },
      { index: 4, key: 'param4', label: 'Index Offset', description: 'Z-index mechanical offset angle', defaultValue: 0, unit: 'rad' },
      { index: 5, key: 'param5', label: 'Alignment Offset', description: 'Electrical/mechanical zero alignment offset', defaultValue: 0, unit: 'rad' },
      {
        index: 6,
        key: 'param6',
        label: 'Speed Method',
        description: 'Digital speed estimator algorithm',
        defaultValue: 2,
        options: [
          { label: 'M-Method', value: 0 },
          { label: 'T-Method', value: 1 },
          { label: 'M/T Hybrid', value: 2 },
        ],
      },
      { index: 7, key: 'param7', label: 'Absolute Bit Depth', description: 'Bit depth for absolute encoder mode', defaultValue: 14, min: 4, max: 24, step: 1 },
      { index: 8, key: 'param8', label: 'Angle Noise StdDev', description: 'Additive measurement noise', defaultValue: 0, unit: 'rad' },
      {
        index: 9,
        key: 'param9',
        label: 'Fault Injection',
        description: 'Optional sensor fault mode',
        defaultValue: 0,
        options: [
          { label: 'None', value: 0 },
          { label: 'Open Channel A', value: 1 },
          { label: 'Stuck Outputs', value: 2 },
          { label: 'Missed Pulse', value: 3 },
        ],
      },
      {
        index: 10,
        key: 'param10',
        label: 'Latch on adc_trig',
        description: 'Latch count/angle/speed on trigger rising edge',
        defaultValue: 1,
        options: [
          { label: 'Yes (Triggered)', value: 1 },
          { label: 'No (Continuous)', value: 0 },
        ],
      },
      {
        index: 11,
        key: 'param11',
        label: 'Require Z Homing',
        description: 'Hold count at zero until first Z-index pulse',
        defaultValue: 0,
        options: [
          { label: 'No', value: 0 },
          { label: 'Yes', value: 1 },
        ],
      },
    ],
    terminals: {
      input: [
        { label: 'th_m', description: 'Mechanical angle input (optional if name-coupled)', optional: true },
        { label: 'trig', description: 'Counter latch trigger (adc_trig)', optional: true },
      ],
      output: [
        { label: 'A', description: 'Channel A / Hall U / Resolver sin', optional: true },
        { label: 'B', description: 'Channel B / Hall V / Resolver cos', optional: true },
        { label: 'Z', description: 'Index Z / Hall W', optional: true },
        { label: 'cnt', description: 'Unwrapped count / Hall sector', optional: true },
        { label: 'th', description: 'Measured angle [rad]', optional: true },
        { label: 'w', description: 'Estimated speed [rad/s]', optional: true },
      ],
    },
  },
  1062: {
    type: 1062,
    family: 'CONTROL',
    name: 'CTRL_MECH_LOAD',
    displayName: 'Mechanical Load',
    category: 'control',
    description: 'Standalone composable mechanical load (Fan, Water Pump, Heat Pump Compressor, Washing Machine Drum, EV Traction). Can be name-coupled to a motor shaft or wired via w_m/th_m inputs.',
    defaultPrefix: 'LOAD',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Load Type',
        description: 'Physical mechanical load model',
        defaultValue: 1,
        options: [
          { label: 'Constant Torque', value: 0 },
          { label: 'Fan / Blower', value: 1 },
          { label: 'Water Pump', value: 2 },
          { label: 'Heat Pump Compressor', value: 3 },
          { label: 'Washing Machine Drum', value: 4 },
          { label: 'Automotive / EV Traction', value: 5 },
        ],
      },
      { index: 1, key: 'param1', label: 'Gear / Belt Ratio (G)', description: 'omega_motor / omega_load (0 = model default)', defaultValue: 0 },
      { index: 2, key: 'param2', label: 'Efficiency (η)', description: 'Mechanical transmission efficiency in (0, 1] (0 = default)', defaultValue: 0 },
      { index: 3, key: 'param3', label: 'Load Inertia (J_L)', description: 'Additional load-side moment of inertia', defaultValue: 0, unit: 'kg·m²' },
      { index: 4, key: 'param4', label: 'Param 0', description: 'Load model parameter 0', defaultValue: 0 },
      { index: 5, key: 'param5', label: 'Param 1', description: 'Load model parameter 1', defaultValue: 0 },
      { index: 6, key: 'param6', label: 'Param 2', description: 'Load model parameter 2', defaultValue: 0 },
      { index: 7, key: 'param7', label: 'Param 3', description: 'Load model parameter 3', defaultValue: 0 },
      { index: 8, key: 'param8', label: 'Param 4', description: 'Load model parameter 4', defaultValue: 0 },
      { index: 9, key: 'param9', label: 'Param 5', description: 'Load model parameter 5', defaultValue: 0 },
      { index: 10, key: 'param10', label: 'Param 6', description: 'Load model parameter 6', defaultValue: 0 },
      { index: 11, key: 'param11', label: 'Param 7', description: 'Load model parameter 7', defaultValue: 0 },
    ],
    terminals: {
      input: [
        { label: 'w_m', description: 'Mechanical angular speed [rad/s] (optional if name-coupled)' },
        { label: 'th_m', description: 'Mechanical rotor angle [rad] (optional if name-coupled)' },
        { label: 'aux', description: 'Optional modulation (valve, pressure scale, grade, etc.)' },
      ],
      output: [
        { label: 'T_L', description: 'Opposing load torque at motor shaft [N·m]' },
        { label: 'aux_out', description: 'Secondary output (flow m³/s, km/h, drum RPM, pulsation Nm)' },
        { label: 'P_L', description: 'Instantaneous mechanical load power [W]' },
      ],
    },
  },
  1063: {
    type: 1063,
    family: 'CONTROL',
    name: 'CTRL_SVPWM_DUTY',
    displayName: 'SVPWM / SPWM Duty Modulator',
    category: 'control',
    description: 'Converts dq+theta_e, alpha-beta, or abc voltage commands directly to normalized [0..1] 3-phase duty cycles with min-max SVPWM or SPWM and circular over-modulation clamping (no C/Script needed).',
    defaultPrefix: 'SVPWM',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Input Frame',
        description: 'Coordinate frame of inputs [0..2]',
        defaultValue: 0,
        options: [
          { label: 'dq + θₑ (vd, vq, theta_e)', value: 0 },
          { label: 'αβ (valpha, vbeta)', value: 1 },
          { label: 'abc (va, vb, vc)', value: 2 },
        ],
      },
      {
        index: 1,
        key: 'param1',
        label: 'Modulation Scheme',
        description: 'Zero-sequence injection method',
        defaultValue: 0,
        options: [
          { label: 'SVPWM (min-max, Vdc/√3)', value: 0 },
          { label: 'SPWM (sine, Vdc/2)', value: 1 },
        ],
      },
      {
        index: 2,
        key: 'param2',
        label: 'Max Modulation Index',
        description: 'Circular voltage-vector clamp factor (default 1.0)',
        defaultValue: 1.0,
        min: 0.001,
        max: 2.0,
      },
    ],
    terminals: {
      input: [
        { label: 'in0', description: 'vd / valpha / va [V]' },
        { label: 'in1', description: 'vq / vbeta / vb [V]' },
        { label: 'in2', description: 'theta_e [rad] / unused / vc [V]' },
        { label: 'v_dc', description: 'DC-link voltage [V]' },
      ],
      output: [
        { label: 'd_u', description: 'Phase U duty [0..1]' },
        { label: 'd_v', description: 'Phase V duty [0..1]' },
        { label: 'd_w', description: 'Phase W duty [0..1]' },
        { label: 'm', description: 'Modulation index', optional: true },
        { label: 'ovm', description: 'Over-modulation flag (0/1)', optional: true },
      ],
    },
  },
  1064: {
    type: 1064,
    family: 'CONTROL',
    name: 'CTRL_RAMP_LIMIT',
    displayName: 'Ramp / Slew-Rate Limiter',
    category: 'control',
    description: 'Asymmetric rise/fall slew-rate limiter for smooth speed, torque, or V/f motor reference trajectories without Script blocks.',
    defaultPrefix: 'RAMP',
    parameters: [
      { index: 0, key: 'param0', label: 'Rise Rate', description: 'Maximum positive slope', defaultValue: 1000, unit: '1/s', min: 1e-9 },
      { index: 1, key: 'param1', label: 'Fall Rate', description: 'Maximum negative slope (0 = symmetric)', defaultValue: 0, unit: '1/s', min: 0 },
      { index: 2, key: 'param2', label: 'Initial Value', description: 'Output value at t = 0', defaultValue: 0, unit: '' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Reference input' }],
      output: [{ label: 'out', description: 'Rate-limited output' }],
    },
  },
  1065: {
    type: 1065,
    family: 'CONTROL',
    name: 'CTRL_FLUX_OBSERVER',
    displayName: 'Nonlinear Flux Observer',
    category: 'control',
    description: 'Native graphical Ortega nonlinear active flux observer + normalized cross-product PLL for zero-script sensorless PMSM and ASM FOC.',
    defaultPrefix: 'OBS',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Observer Mode',
        description: 'Machine flux observer algorithm',
        defaultValue: 0,
        options: [
          { label: 'PMSM Ortega Active Flux', value: 0 },
          { label: 'ASM Rotor Flux', value: 1 },
        ],
      },
      { index: 1, key: 'param1', label: 'Estimated Rs', description: 'Estimated stator phase resistance', defaultValue: 0.285, unit: 'Ω', min: 0 },
      { index: 2, key: 'param2', label: 'Estimated Ls', description: 'Estimated synchronous / transient inductance', defaultValue: 1.5e-3, unit: 'H', min: 0 },
      { index: 3, key: 'param3', label: 'Estimated Flux (ψ_m)', description: 'Nominal magnet / rotor flux linkage', defaultValue: 0.045, unit: 'Wb', min: 1e-5 },
      { index: 4, key: 'param4', label: 'Pole Pairs (p)', description: 'Number of magnetic pole pairs', defaultValue: 4, min: 1, step: 1 },
      { index: 5, key: 'param5', label: 'Observer Gain (γ)', description: 'Nonlinear flux magnitude stabilization gain', defaultValue: 50000, min: 0 },
      { index: 6, key: 'param6', label: 'PLL Bandwidth', description: 'Normalized cross-product PLL natural frequency', defaultValue: 24, unit: 'Hz', min: 0.5 },
      {
        index: 7,
        key: 'param7',
        label: 'Voltage Input Mode',
        description: 'Format of inputs u0..u2',
        defaultValue: 0,
        options: [
          { label: 'Duties (d_u, d_v, d_w) + Vdc', value: 0 },
          { label: 'Direct Voltages (v_a, v_b, v_c)', value: 1 },
        ],
      },
      { index: 8, key: 'param8', label: 'Initial Angle (θ₀)', description: 'Initial electrical rotor angle estimate', defaultValue: 0, unit: 'rad' },
      { index: 9, key: 'param9', label: 'Max Speed Clamp', description: 'Mechanical speed clamp magnitude for PLL', defaultValue: 500, unit: 'rad/s', min: 1 },
      { index: 10, key: 'param10', label: 'Lr / Lm Ratio', description: 'Rotor-to-magnetizing inductance scaling ratio (ASM rotor-flux mode)', defaultValue: 1.05, min: 0.5, visibleWhen: { key: 'param0', values: [1] } },
    ],
    terminals: {
      input: [
        { label: 'i_a', description: 'Sampled phase A current [A]' },
        { label: 'i_b', description: 'Sampled phase B current [A]' },
        { label: 'i_c', description: 'Sampled phase C current [A]' },
        { label: 'u0', description: 'Phase U duty [0..1] or v_a [V]' },
        { label: 'u1', description: 'Phase V duty [0..1] or v_b [V]' },
        { label: 'u2', description: 'Phase W duty [0..1] or v_c [V]' },
        { label: 'v_dc', description: 'DC-link voltage [V] (used in duty mode)', optional: true },
      ],
      output: [
        { label: 'th_e', description: 'Estimated electrical angle [rad]' },
        { label: 'w_m', description: 'Estimated mechanical speed [rad/s]' },
        { label: 'psi_a', description: 'Observed alpha-axis flux [Wb]', optional: true },
        { label: 'psi_b', description: 'Observed beta-axis flux [Wb]', optional: true },
      ],
    },
  },
  1066: {
    type: 1066,
    family: 'CONTROL',
    name: 'CTRL_GOTO',
    displayName: 'Signal Goto Flag',
    category: 'control',
    description: 'Wireless control signal Goto tag that broadcasts its input net to all matching Signal From flags without crossing wires.',
    defaultPrefix: 'GOTO',
    parameters: [
      { index: 0, key: 'signalTag', label: 'Signal Tag', description: 'Named control tag shared with matching From flags', defaultValue: 'sig_1' },
    ],
    terminals: {
      input: [{ label: 'in', description: 'Control signal to broadcast' }],
      output: [],
    },
  },
  1067: {
    type: 1067,
    family: 'CONTROL',
    name: 'CTRL_FROM',
    displayName: 'Signal From Flag',
    category: 'control',
    description: 'Wireless control signal From tag that receives its output value from the matching Signal Goto flag.',
    defaultPrefix: 'FROM',
    parameters: [
      { index: 0, key: 'signalTag', label: 'Signal Tag', description: 'Named control tag matching a Goto flag', defaultValue: 'sig_1' },
    ],
    terminals: {
      input: [],
      output: [{ label: 'out', description: 'Received control signal' }],
    },
  },
  1058: {
    type: 1058,
    family: 'CONTROL',
    name: 'CTRL_SPARSEMATRIX',
    displayName: 'Sparse Matrix Converter Modulator',
    category: 'control',
    description: 'Space Vector PWM Modulator for Indirect Sparse Matrix Converters (ISMC). Generates 6 rectifier and 3 inverter switching commands with zero-current switching (ZCS).',
    defaultPrefix: 'SPM',
    parameters: [],
    terminals: {
      input: [
        { label: 'fDR', description: 'Carrier / switching frequency reference' },
        { label: 'ur', description: 'Input mains phase R voltage' },
        { label: 'us', description: 'Input mains phase S voltage' },
        { label: 'ut', description: 'Input mains phase T voltage' },
        { label: 'uNmax', description: 'Input AC mains peak amplitude' },
        { label: 'uOUTmax', description: 'Desired peak output voltage amplitude' },
        { label: 'fOUT', description: 'Desired output frequency in Hz' },
        { label: 'phi2', description: 'Output vector reference angle in radians' },
      ],
      output: [
        { label: 'sRp', description: 'Rectifier stage R positive switch' },
        { label: 'sSp', description: 'Rectifier stage S positive switch' },
        { label: 'sTp', description: 'Rectifier stage T positive switch' },
        { label: 'sRm', description: 'Rectifier stage R negative switch' },
        { label: 'sSm', description: 'Rectifier stage S negative switch' },
        { label: 'sTm', description: 'Rectifier stage T negative switch' },
        { label: 's1', description: 'Inverter stage phase 1 switch' },
        { label: 's2', description: 'Inverter stage phase 2 switch' },
        { label: 's3', description: 'Inverter stage phase 3 switch' },
      ],
    },
  },
  2001: {
    type: 2001,
    family: 'SPECIAL',
    name: 'TEXTBOX',
    displayName: 'Note / Textbox',
    category: 'documentation',
    description: 'Rich Markdown documentation note rendered directly on the schematic canvas for circuit explanations and diagrams.',
    shortcut: 'N',
    defaultPrefix: 'NOTE',
    parameters: [
      {
        index: 0,
        key: 'text',
        label: 'Markdown Text',
        description: 'Formatted markdown documentation content displayed inside the note card.',
        defaultValue: '## Circuit Notes\nWrite markdown documentation here.',
      },
      {
        index: 1,
        key: 'width',
        label: 'Box Width',
        description: 'Card width in grid units.',
        defaultValue: 26,
        min: 6,
        max: 100,
        step: 1,
      },
      {
        index: 2,
        key: 'height',
        label: 'Box Height',
        description: 'Card height in grid units.',
        defaultValue: 14,
        min: 4,
        max: 80,
        step: 1,
      },
    ],
    terminals: {
      input: [],
      output: [],
    },
  },
};

/**
 * Checks whether a component is a rich Markdown documentation note / textbox.
 */
export function isTextboxComponent(component: {
  type: number;
  family?: string;
  name?: string;
} | null | undefined): boolean {
  if (!component) return false;
  return (
    component.type === 2001 ||
    component.type === SpecialComponentType.TEXTBOX ||
    component.family === 'SPECIAL' ||
    component.family === 'ANNOTATION' ||
    (typeof component.name === 'string' && component.name.startsWith('NOTE'))
  );
}

/**
 * Returns metadata for a component, falling back to a generic definition if unknown.
 */
export function getComponentMeta(
  type: number,
  family: string = 'LK',
  nameHint: string = '',
): ComponentMeta {
  let lookupType = type;
  if (family === 'SPECIAL' || family === 'ANNOTATION' || (nameHint && nameHint.startsWith('NOTE'))) {
    lookupType = 2001;
  } else if (family === 'CONTROL') {
    if (type === 1) lookupType = 1001; // Voltmeter
    else if (type === 2) lookupType = 1002; // Ammeter
    else if (type === 3) lookupType = 1005; // Constant
    else if (type === 4) lookupType = 1004; // Signal Source
    else if (type === 5) lookupType = 1003; // Scope
    else if (type === 6) lookupType = 1000; // Gate Driver
    else if (type === 7) lookupType = 1006; // Gain
    else if (type === 8) lookupType = 1008; // PT1
    else if (type === 9) lookupType = 1031; // PT2
    else if (type === 10) lookupType = 1007; // PI
    else if (type === 11) lookupType = 1030; // Hysteresis
    else if (type === 12) lookupType = 1018; // Add
    else if (type === 13) lookupType = 1017; // Sub
    else if (type === 14) lookupType = 1019; // Mul
    else if (type === 15) lookupType = 1020; // Div
    else if (type === 18) lookupType = 1013; // Not
    else if (type === 19) lookupType = 1011; // And
    else if (type === 20) lookupType = 1012; // Or
    else if (type === 21) lookupType = 1035; // Xor
    else if (type === 25) lookupType = 1015; // Delay
    else if (type === 26) lookupType = 1033; // SampleHold
    else if (type === 27) lookupType = 1021; // Limit
    else if (type === 29) lookupType = 1032; // PD
    else if (type === 32) lookupType = 1022; // Abs
    else if (type === 33) lookupType = 1044; // Round
    else if (type === 34) lookupType = 1026; // Sin
    else if (type === 35) lookupType = 1038; // ASIN
    else if (type === 36) lookupType = 1027; // Cos
    else if (type === 37) lookupType = 1039; // ACOS
    else if (type === 38) lookupType = 1040; // TAN
    else if (type === 39) lookupType = 1041; // ATAN
    else if (type === 40) lookupType = 1024; // Exp
    else if (type === 41) lookupType = 1025; // Ln
    else if (type === 42) lookupType = 1042; // SQR
    else if (type === 43) lookupType = 1023; // Sqrt
    else if (type === 44) lookupType = 1043; // POW
    else if (type === 45) lookupType = 1036; // GE
    else if (type === 46) lookupType = 1010; // GT (Comparator)
    else if (type === 47) lookupType = 1046; // EQ
    else if (type === 48) lookupType = 1047; // NE
    else if (type === 49) lookupType = 1028; // Min
    else if (type === 50) lookupType = 1029; // Max
    else if (type === 51) lookupType = 1045; // SIGN
    else if (type === 53) lookupType = 1048; // COUNTER
    else if (type === 58) lookupType = 1034; // Time
    else if (type === 59) lookupType = 1058; // SPARSEMATRIX
    else if (type === 63) lookupType = 1055; // SPACE_VECTOR
    else if (type === 64) lookupType = 1009; // Integrator
    else if (type === 65) lookupType = 1049; // ABCDQ
    else if (type === 66) lookupType = 1050; // DQABC
    else if (type === 72) lookupType = 1051; // THYR_CTRL
    else if (type === 76) lookupType = 1052; // PMSM_CONTROL
    else if (type === 77) lookupType = 1053; // PMSM_MODULATOR
    else if (type === 82) lookupType = 1056; // SDFT
    else if (type === 84) lookupType = 1014; // Selector / Mux
    else if (type === 85) lookupType = 1054; // DEMUX
  }
  const existing = COMPONENT_METAS[lookupType] ?? COMPONENT_METAS[type];
  if (existing) {
    return existing;
  }

  // Generic fallback
  const cleanName = nameHint ? nameHint.replace(/^[a-zA-Z]+_/, '') : `TYPE_${type}`;
  return {
    type,
    family,
    name: nameHint || `${family}_${type}`,
    displayName: cleanName.charAt(0).toUpperCase() + cleanName.slice(1),
    category: family === 'THERM' ? 'thermal' : 'passives',
    description: `Generic component of type ${type} in domain ${family}`,
    defaultPrefix: 'COMP',
    parameters: [
      {
        index: 0,
        key: 'param0',
        label: 'Parameter 0',
        description: 'Primary value',
        defaultValue: 10.0,
        unit: '',
      },
      {
        index: 1,
        key: 'param1',
        label: 'Parameter 1',
        description: 'Secondary value',
        defaultValue: 0.0,
        unit: '',
      },
    ],
    terminals: {
      input: [{ label: '1', description: 'Terminal 1' }],
      output: [{ label: '2', description: 'Terminal 2' }],
    },
  };
}

/**
 * Common engineering multipliers for SI units.
 */
const SI_PREFIXES: Record<string, number> = {
  f: 1e-15,
  p: 1e-12,
  n: 1e-9,
  u: 1e-6,
  µ: 1e-6,
  m: 1e-3,
  k: 1e3,
  K: 1e3,
  M: 1e6,
  G: 1e9,
  T: 1e12,
};

/**
 * Parses user input strings with engineering SI notation into standard double.
 * Examples: '10k' -> 10000, '4.7u' -> 4.7e-6, '100n' -> 1e-7, '1.5M' -> 1.5e6, '22m' -> 0.022.
 */
export function parseEngineeringValue(input: string): number | null {
  if (!input || typeof input !== 'string') return null;
  const trimmed = input.trim().replace(/\s+/g, '').replace(/−/g, '-');
  if (!trimmed) return null;

  // Direct number or exponential notation (e.g. 1e-3, 0.05, -12.4)
  const num = Number(trimmed);
  if (Number.isFinite(num)) {
    return num;
  }

  // Engineering shorthand with implicit decimal point: 4k7 = 4.7k = 4700,
  // 100n1 = 100.1n. The digit after the SI prefix is the first decimal.
  const shorthand = /^([+-]?[0-9]+)([fpnuµmkKMGT])([0-9])([0-9]*)$/.exec(trimmed);
  if (shorthand) {
    const baseVal = Number(shorthand[1]);
    const prefix = shorthand[2];
    const decimals = Number("0." + shorthand[3] + (shorthand[4] || ""));
    if (Number.isFinite(baseVal) && SI_PREFIXES[prefix] !== undefined) {
      return (baseVal + decimals) * SI_PREFIXES[prefix];
    }
  }

  // Check for number + optional SI prefix + optional unit (e.g. 10k, 10kΩ, 100uF, 24V, 50Hz, 10A, 20%)
  const match = /^([+-]?[0-9]*\.?[0-9]+(?:[eE][+-]?[0-9]+)?)([fpnuµmkKMGT])?([a-zA-ZΩ°%]+)?$/.exec(trimmed);
  if (match) {
    const baseVal = Number(match[1]);
    const prefix = match[2];
    const unit = match[3];
    if (Number.isFinite(baseVal)) {
      let val = baseVal;
      if (prefix && SI_PREFIXES[prefix] !== undefined) {
        val *= SI_PREFIXES[prefix];
      }
      if (unit === '%') {
        val /= 100;
      }
      return val;
    }
  }

  return null;
}

/**
 * Formats a numeric value into a concise human-readable string with SI prefix.
 * e.g. 10000 -> '10 k', 0.0000047 -> '4.7 µ', 0.001 -> '1 m'.
 */
export function formatEngineeringValue(value: number, unit = ''): string {
  if (!Number.isFinite(value)) return '—';
  if (value === 0) return unit ? `0 ${unit}` : '0';

  const abs = Math.abs(value);
  const sign = value < 0 ? '−' : '';

  if (abs >= 1e9 || roundDec(abs / 1e6, 3) >= 1000) {
    return `${sign}${roundDec(abs / 1e9, 3)} G${unit}`;
  }
  if (abs >= 1e6 || roundDec(abs / 1e3, 3) >= 1000) {
    return `${sign}${roundDec(abs / 1e6, 3)} M${unit}`;
  }
  if (abs >= 1e3 || roundDec(abs, 3) >= 1000) {
    return `${sign}${roundDec(abs / 1e3, 3)} k${unit}`;
  }
  if (abs >= 1) {
    return `${sign}${roundDec(abs, 3)}${unit ? ' ' + unit : ''}`;
  }
  // 0.1 … 1 stays a plain decimal: these are usually dimensionless ratios
  // (coupling factor k, duty cycle) where "999 m" would read as milli-units.
  if (abs >= 0.1) {
    return `${sign}${roundDec(abs, 3)}${unit ? ' ' + unit : ''}`;
  }
  if (abs >= 1e-3 || roundDec(abs * 1e6, 3) >= 1000) {
    return `${sign}${roundDec(abs * 1e3, 3)} m${unit}`;
  }
  if (abs >= 1e-6 || roundDec(abs * 1e9, 3) >= 1000) {
    return `${sign}${roundDec(abs * 1e6, 3)} µ${unit}`;
  }
  if (abs >= 1e-9 || roundDec(abs * 1e12, 3) >= 1000) {
    return `${sign}${roundDec(abs * 1e9, 3)} n${unit}`;
  }
  if (abs >= 1e-12) {
    return `${sign}${roundDec(abs * 1e12, 3)} p${unit}`;
  }

  return `${sign}${value.toExponential(2)}${unit ? ' ' + unit : ''}`;
}

function roundDec(val: number, decimals: number): number {
  const factor = 10 ** decimals;
  return Math.round(val * factor) / factor;
}

export function isGateDriver(component: { type: number; family?: string; name?: string } | null | undefined): boolean {
  if (!component) return false;
  return (
    component.type === CTRL_TYPE.GATE ||
    component.type === 1000 ||
    (component.family === 'CONTROL' && component.type === CTRL_TYPE.LEGACY_GATE) ||
    component.name?.startsWith('GATE') === true
  );
}

export function isSwitchComponent(component: { type: number; family?: string; name?: string } | null | undefined): boolean {
  if (!component) return false;
  return (
    component.type === LkComponentType.IDEAL_SWITCH ||
    component.type === LkComponentType.THYRISTOR ||
    component.type === LkComponentType.IGBT ||
    component.type === LkComponentType.MOSFET ||
    component.type === LkComponentType.BJT ||
    // type 9 (LK_M mutual inductance / transformer) is NOT a gate-controlled
    // switch and must not show the gate-drive coupling section.
    component.name?.startsWith('S.') === true ||
    component.name?.startsWith('S_') === true ||
    component.name?.startsWith('TH.') === true ||
    component.name?.startsWith('IGBT') === true ||
    component.name?.startsWith('MOS') === true
  );
}

export function isAmmeterComponent(component: { type?: number; family?: string; name?: string } | null | undefined): boolean {
  if (!component) return false;
  return (
    component.type === ControlComponentType.AMMETER ||
    (component.family === 'CONTROL' && component.type === ControlComponentType.LEGACY_AMMETER) ||
    component.name?.startsWith('AMP') === true ||
    component.name?.startsWith('AMR') === true
  );
}

export function isVoltmeterComponent(component: { type?: number; family?: string; name?: string } | null | undefined): boolean {
  if (!component) return false;
  return (
    component.type === ControlComponentType.VOLTMETER ||
    (component.family === 'CONTROL' && component.type === ControlComponentType.LEGACY_VOLTMETER) ||
    component.name?.startsWith('VOLT') === true ||
    component.name?.startsWith('V_meas') === true
  );
}

export type VoltmeterTarget =
  | { kind: 'component'; target: string }
  | { kind: 'node'; nodeA: string; nodeB?: string; isGroundReferenced: boolean };

function isGroundNodeName(node: string): boolean {
  const lower = node.trim().replace(/^\/+/, '').toLowerCase();
  return lower === '0' || lower === 'gnd' || lower === 'ground' || lower.startsWith('gnd.');
}

/**
 * Resolves the electrical measurement target of a voltmeter component:
 * either a coupled power component or a (ground-referenced or differential) node pair.
 */
export function resolveVoltmeterTarget(
  component: { type?: number; family?: string; parameters?: Record<string, unknown> } | null | undefined,
): VoltmeterTarget | null {
  if (!component) return null;
  const coupled = getCoupledComponentName(component);
  if (coupled) {
    return { kind: 'component', target: coupled };
  }
  const rawA = String(component.parameters?.nodeA ?? component.parameters?.positiveNode ?? '')
    .trim()
    .replace(/^\/+/, '');
  if (!rawA || rawA === SENTINEL_UNSET) {
    return null;
  }
  const rawB = String(component.parameters?.nodeB ?? component.parameters?.negativeNode ?? '')
    .trim()
    .replace(/^\/+/, '');
  const nodeB = rawB && rawB !== SENTINEL_UNSET ? rawB : undefined;
  return {
    kind: 'node',
    nodeA: rawA,
    nodeB,
    isGroundReferenced: !nodeB || isGroundNodeName(nodeB),
  };
}

const SIGNAL_SLOT_0_LK_TYPES: ReadonlySet<number> = new Set([
  LkComponentType.INV_AVG,
  LkComponentType.MOTOR_DC,
  LkComponentType.MOTOR_PMSM,
  LkComponentType.MOTOR_SM_SALIENT,
  LkComponentType.MOTOR_SM_ROUND,
  LkComponentType.MOTOR_IM_CAGE,
  LkComponentType.MOTOR_IM,
  LkComponentType.MOTOR_IM_SAT,
  LkComponentType.MOTOR_DC_PERM,
]);

export function getCoupledComponentName(
  component: { type?: number; family?: string; parameters?: Record<string, unknown> } | null | undefined,
): string {
  if (!component?.parameters) return '';
  if (
    component.family === 'CONTROL' &&
    (component.type === ControlComponentType.SIGNAL_GOTO || component.type === ControlComponentType.SIGNAL_FROM)
  ) {
    return '';
  }
  if (
    component.family !== 'CONTROL' &&
    component.type !== undefined &&
    SIGNAL_SLOT_0_LK_TYPES.has(component.type)
  ) {
    return '';
  }
  const val = component.parameters.coupledComponent;
  if (!val) return '';
  let str = String(val).trim();
  if (str.startsWith('/')) {
    str = str.substring(1);
  }
  if (str === 'none' || str === SENTINEL_UNSET) return '';
  return str;
}

/**
 * True for the classic mutual-inductance coupler (LK_M, type 9). It is a
 * pinless declaration element — like a SPICE `K` statement, it has no wires;
 * it references the uids of two coupled inductors in raw parameter slots
 * 1 and 2 and declares the coupling factor k in slot 0.
 */
export function isMutualCoupler(
  component: { type: number; family?: string } | null | undefined,
): boolean {
  if (!component) return false;
  return component.family !== 'CONTROL' && component.type === LkComponentType.MUTUAL_INDUCTANCE;
}

/**
 * True for the coupled inductor (LK_LKOP2, type 12), the only element the
 * netlist accepts as a target of a mutual coupler.
 */
export function isCoupledInductor(
  component: { type: number; family?: string } | null | undefined,
): boolean {
  if (!component) return false;
  return component.family !== 'CONTROL' && component.type === LkComponentType.COUPLED_INDUCTOR;
}

/**
 * Raw-parameter uids of the two inductors a mutual coupler references
 * ([param1, param2]). Zeros mean "not configured".
 */
export function getMutualCouplingUids(
  component: { parameters?: Record<string, unknown> } | null | undefined,
): [number, number] {
  const a = Number(component?.parameters?.param1);
  const b = Number(component?.parameters?.param2);
  return [Number.isFinite(a) ? a : 0, Number.isFinite(b) ? b : 0];
}

const NON_BRANCH_COMPONENT_TYPES = new Set<number>([
  LkComponentType.MUTUAL_INDUCTANCE, // 9: K_coupler (magnetic coupling coefficient, not a branch)
  14, 15, 16, 17, 18, 20, 21, 51, // Motors (multi-port; expose <name>.ia etc. instead of 2-pin branch probes)
  LkComponentType.INV_AVG, // 54: Average 3-phase inverter (multi-port)
  29, 30, // Subcircuit terminals
  LkComponentType.GLOBAL_TERMINAL, // 31: GND / global terminal
  32, // Reluctance global terminal
  49, 50, // Thermal non-branch / terminals
  ControlComponentType.LEGACY_JAVA_FUNCTION, // 61
  SpecialComponentType.TEXTBOX, // 2001
]);

/** Returns true when the component is a reluctance-coupled coil (`REL_INDUCTOR`, type 25). */
export function isReluctanceCoil(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.REL_INDUCTOR && component.family !== 'CONTROL';
}

/** Returns true when the component is a nonlinear saturating reluctance (`NONLIN_REL`, type 52). */
export function isNonlinearReluctance(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.NONLINEAR_RELUCTANCE && component.family !== 'CONTROL';
}

/** Returns true when the component is a Line Impedance Stabilization Network (`LK_LISN`, type 13). */
export function isLisnComponent(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.LISN && component.family !== 'CONTROL';
}

/** Returns true when the component is an operational amplifier macro-model (`LK_OPV1`, type 22). */
export function isOpAmpComponent(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.OPAMP && component.family !== 'CONTROL';
}

/** Returns true when the component is a thermal power loss chip (`TH_PvCHIP`, type 41). */
export function isThermalLossChip(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.THERMAL_PV_CHIP && component.family === 'THERM';
}

/** Returns true when the component is a thermal Cauer module (`TH_MODUL`, type 42). */
export function isThermalModule(component: { type?: number; family?: string } | null | undefined): boolean {
  return !!component && component.type === LkComponentType.THERMAL_MODULE && component.family === 'THERM';
}

/**
 * Returns true if the component is an electrical power circuit branch element (resistor, inductor,
 * capacitor, semiconductor switch, diode, transformer, etc.) that supports virtual branch current
 * I(...) and voltage drop V(...) probing without requiring physical meter components.
 */
export function isCircuitPowerComponent(
  component: { type?: number; family?: string; name?: string } | null | undefined,
): boolean {
  if (!component) return false;
  if (component.family === 'CONTROL' || component.family === 'THERM' || component.family === 'SPECIAL') {
    return false;
  }
  // Check against non-branch, control, or special type IDs first
  if (component.type != null) {
    if (component.type >= 1000 || NON_BRANCH_COMPONENT_TYPES.has(component.type)) {
      return false;
    }
  }
  const n = component.name || '';
  if (
    n === 'GND' ||
    n.startsWith('GND.') ||
    n.startsWith('K_') ||
    n.startsWith('VOLT') ||
    n.startsWith('AMP') ||
    n.startsWith('GATE') ||
    n.startsWith('SCOPE') ||
    n.startsWith('CTRL') ||
    n.startsWith('PI') ||
    n.startsWith('NOTE') ||
    n.startsWith('TEXT')
  ) {
    return false;
  }
  if (component.family === 'CIRCUIT' || component.family === 'LK') {
    return true;
  }
  return true;
}

/**
 * Returns true if the component supports impedance-based Open/Short bypass
 * (Resistors, Ideal Switches, or LK components exposing explicit R/r/rON).
 */
export function supportsComponentBypass(
  component: {
    type?: number;
    family?: string;
    name?: string;
    parameters?: Record<string, unknown>;
  } | null | undefined,
): boolean {
  if (!component || !isCircuitPowerComponent(component)) return false;
  if (component.type === LkComponentType.RESISTOR || component.type === LkComponentType.IDEAL_SWITCH) {
    return true;
  }
  const params = component.parameters;
  if (!params) return false;
  return params.R !== undefined || params.r !== undefined || params.rON !== undefined;
}

export interface AvailableSignalMetadata {
  name: string;
  domain: 'electrical' | 'control' | 'thermal' | 'other';
  category: 'voltage' | 'current' | 'control' | 'other';
  sourceDescription: string;
  /** Name of the associated component if this signal is bound to a component. */
  componentName?: string;
  /** High-level tree group for scope signal picker. */
  group?: 'power' | 'nets' | 'control' | 'thermal_magnetic';
  /** Concise human-readable inline subtitle (e.g. "MOSFET current", "AMP_U → I(R_SU)"). */
  subtitle?: string;
  /** Short physical unit or badge label (e.g. "A", "V", "N·m", "Flag", "CTRL"). */
  unit?: string;
  /** Compact display label without component prefix (used inside grouped motor sections). */
  shortLabel?: string;
  /** True when the signal is a machine/motor internal telemetry or fault output. */
  isMotorSignal?: boolean;
  /** True when the signal is emitted by a user-placed ammeter or voltmeter probe. */
  isUserProbe?: boolean;
}

type SignalMetadataExtra = Partial<
  Pick<AvailableSignalMetadata, 'subtitle' | 'unit' | 'shortLabel' | 'isMotorSignal' | 'isUserProbe'>
>;

export function extractAvailableSignalDetails(
  components: Array<{
    name: string;
    type?: number;
    family?: string;
    parameters?: Record<string, unknown>;
    inputLabels?: string[];
    outputLabels?: string[];
  }>,
  wires?: Array<{ label?: string; type?: string; domain?: string }>,
): AvailableSignalMetadata[] {
  const signalMap = new Map<string, AvailableSignalMetadata>();

  const register = (
    name: string | undefined,
    domain: 'electrical' | 'control' | 'thermal' | 'other',
    category: 'voltage' | 'current' | 'control' | 'other',
    sourceDescription: string,
    componentName?: string,
    group?: 'power' | 'nets' | 'control' | 'thermal_magnetic',
    extra?: SignalMetadataExtra,
    upgradeIfProbe?: boolean,
  ) => {
    if (!name) return;
    const trimmed = name.trim().replace(/^\/+/, '');
    if (!trimmed || trimmed === SENTINEL_UNSET) return;
    const resolvedGroup =
      group ?? (domain === 'control' ? 'control' : domain === 'thermal' ? 'thermal_magnetic' : 'power');
    const existing = signalMap.get(trimmed);
    if (!existing) {
      signalMap.set(trimmed, {
        name: trimmed,
        domain,
        category,
        sourceDescription,
        componentName,
        group: resolvedGroup,
        ...extra,
      });
    } else if (upgradeIfProbe && extra?.isUserProbe) {
      signalMap.set(trimmed, {
        ...existing,
        domain,
        category,
        sourceDescription,
        componentName,
        group: resolvedGroup,
        ...extra,
      });
    }
  };

  if (wires) {
    for (const wire of wires) {
      if (wire.label && wire.label.trim() && wire.label.trim() !== SENTINEL_UNSET) {
        const lbl = wire.label.trim();
        const isControl = wire.type === 'CONTROL' || wire.domain === 'CONTROL';
        const domain = isControl ? 'control' : 'electrical';
        let category: 'voltage' | 'current' | 'control' | 'other' = isControl ? 'control' : 'voltage';
        const lower = lbl.toLowerCase();
        if (lower.startsWith('i_') || lower.startsWith('i(') || lower.startsWith('il')) {
          category = 'current';
        } else if (lower.startsWith('v_') || lower.startsWith('v(') || lower.startsWith('u')) {
          category = 'voltage';
        }
        const netGroup: 'nets' | 'control' = isControl ? 'control' : 'nets';
        register(
          lbl,
          domain,
          category,
          `${isControl ? 'Control' : 'Electrical'} Net "${lbl}"`,
          undefined,
          netGroup,
          { unit: category === 'control' ? 'CTRL' : category === 'current' ? 'A' : 'V' },
        );
        if (!isControl && !lbl.startsWith('V(') && !lbl.startsWith('I(') && !isGroundNodeName(lbl)) {
          register(
            `V(${lbl})`,
            'electrical',
            'voltage',
            `Node Voltage V(${lbl})`,
            undefined,
            'nets',
            { unit: 'V', subtitle: 'Node voltage' },
          );
        }
      }
    }
  }

  for (const comp of components) {
    if (
      (comp.type === LkComponentType.MOTOR_SM_SALIENT ||
        comp.type === LkComponentType.MOTOR_SM_ROUND) &&
      comp.family !== 'CONTROL'
    ) {
      const smSignals: Array<[string, 'electrical' | 'other', 'voltage' | 'current' | 'other', string, string]> = [
        ['ia', 'electrical', 'current', 'Phase A current', 'A'],
        ['ib', 'electrical', 'current', 'Phase B current', 'A'],
        ['ic', 'electrical', 'current', 'Phase C current', 'A'],
        ['if', 'electrical', 'current', 'Rotor field current', 'A'],
        ['id', 'electrical', 'current', 'd-axis current', 'A'],
        ['iq', 'electrical', 'current', 'q-axis current', 'A'],
        ['ikd', 'electrical', 'current', 'd-axis damper current', 'A'],
        ['ikq', 'electrical', 'current', 'q-axis damper current', 'A'],
        ['psi_d', 'other', 'other', 'd-axis flux linkage', 'Wb'],
        ['psi_q', 'other', 'other', 'q-axis flux linkage', 'Wb'],
        ['psi_f', 'other', 'other', 'Field flux linkage', 'Wb'],
        ['omega_m', 'other', 'other', 'Mechanical angular speed', 'rad/s'],
        ['n_rpm', 'other', 'other', 'Rotor speed', 'RPM'],
        ['theta_m', 'other', 'other', 'Mechanical angle', 'rad'],
        ['theta_e', 'other', 'other', 'Electrical angle', 'rad'],
        ['Te', 'other', 'other', 'Electromagnetic torque', 'N·m'],
        ['Tload', 'other', 'other', 'Load torque', 'N·m'],
        ['P_elec', 'other', 'other', 'Stator active power', 'W'],
        ['Q_elec', 'other', 'other', 'Stator reactive power', 'var'],
        ['P_field', 'other', 'other', 'Rotor field excitation power', 'W'],
        ['P_mech', 'other', 'other', 'Mechanical shaft power', 'W'],
        ['P_cu', 'other', 'other', 'Copper + damper loss', 'W'],
        ['P_fe', 'other', 'other', 'Core loss', 'W'],
      ];
      for (const [suffix, dom, cat, desc, unit] of smSignals) {
        register(`${comp.name}.${suffix}`, dom, cat, `${desc} of ${comp.name}`, comp.name, 'power', {
          shortLabel: suffix,
          subtitle: desc,
          unit,
          isMotorSignal: true,
        });
      }
    }
    if (comp.type === LkComponentType.MOTOR_PMSM && comp.family !== 'CONTROL') {
      const motorSignals: Array<[string, 'electrical' | 'other', 'voltage' | 'current' | 'other', string, string]> = [
        ['ia', 'electrical', 'current', 'Phase A current', 'A'],
        ['ib', 'electrical', 'current', 'Phase B current', 'A'],
        ['ic', 'electrical', 'current', 'Phase C current', 'A'],
        ['id', 'electrical', 'current', 'd-axis current', 'A'],
        ['iq', 'electrical', 'current', 'q-axis current', 'A'],
        ['psi_d', 'other', 'other', 'd-axis flux linkage', 'Wb'],
        ['psi_q', 'other', 'other', 'q-axis flux linkage', 'Wb'],
        ['omega_m', 'other', 'other', 'Mechanical angular speed', 'rad/s'],
        ['n_rpm', 'other', 'other', 'Rotor speed', 'RPM'],
        ['theta_m', 'other', 'other', 'Mechanical angle', 'rad'],
        ['theta_e', 'other', 'other', 'Electrical angle', 'rad'],
        ['Te', 'other', 'other', 'Electromagnetic torque', 'N·m'],
        ['Tload', 'other', 'other', 'Load torque', 'N·m'],
        ['P_elec', 'other', 'other', 'Electrical input power', 'W'],
        ['P_mech', 'other', 'other', 'Mechanical shaft power', 'W'],
        ['P_cu', 'other', 'other', 'Copper loss', 'W'],
        ['P_fe', 'other', 'other', 'Core loss', 'W'],
        ['T_stator_w', 'other', 'other', 'Stator winding temp', '°C'],
        ['T_stator_core', 'other', 'other', 'Stator core temp', '°C'],
        ['T_rotor_est', 'other', 'other', 'Rotor / magnet temp', '°C'],
        ['fault_overtemp', 'other', 'other', 'Over-temperature fault', 'Flag'],
        ['fault_demag', 'other', 'other', 'Demagnetization fault', 'Flag'],
      ];
      for (const [suffix, dom, cat, desc, unit] of motorSignals) {
        register(`${comp.name}.${suffix}`, dom, cat, `${desc} of ${comp.name}`, comp.name, 'power', {
          shortLabel: suffix,
          subtitle: desc,
          unit,
          isMotorSignal: true,
        });
      }
    }
    if (
      (comp.type === LkComponentType.MOTOR_IM_CAGE ||
        comp.type === LkComponentType.MOTOR_IM ||
        comp.type === LkComponentType.MOTOR_IM_SAT) &&
      comp.family !== 'CONTROL'
    ) {
      const imSignals: Array<[string, 'electrical' | 'other', 'voltage' | 'current' | 'other', string, string]> = [
        ['ia', 'electrical', 'current', 'Phase A current', 'A'],
        ['ib', 'electrical', 'current', 'Phase B current', 'A'],
        ['ic', 'electrical', 'current', 'Phase C current', 'A'],
        ['ialpha', 'electrical', 'current', 'Stator alpha-axis current', 'A'],
        ['ibeta', 'electrical', 'current', 'Stator beta-axis current', 'A'],
        ['ir_alpha', 'electrical', 'current', 'Rotor alpha-axis current', 'A'],
        ['ir_beta', 'electrical', 'current', 'Rotor beta-axis current', 'A'],
        ['psi_sa', 'other', 'other', 'Stator alpha flux linkage', 'Wb'],
        ['psi_sb', 'other', 'other', 'Stator beta flux linkage', 'Wb'],
        ['psi_ra', 'other', 'other', 'Rotor alpha flux linkage', 'Wb'],
        ['psi_rb', 'other', 'other', 'Rotor beta flux linkage', 'Wb'],
        ['psi_m', 'other', 'other', 'Magnetizing flux magnitude', 'Wb'],
        ['Lm_eff', 'other', 'other', 'Effective magnetizing inductance', 'H'],
        ['slip', 'other', 'other', 'Instantaneous slip', ''],
        ['omega_m', 'other', 'other', 'Mechanical angular speed', 'rad/s'],
        ['n_rpm', 'other', 'other', 'Rotor speed', 'RPM'],
        ['theta_m', 'other', 'other', 'Mechanical angle', 'rad'],
        ['theta_e', 'other', 'other', 'Electrical angle', 'rad'],
        ['Te', 'other', 'other', 'Electromagnetic torque', 'N·m'],
        ['Tload', 'other', 'other', 'Load torque', 'N·m'],
        ['P_elec', 'other', 'other', 'Stator active power', 'W'],
        ['Q_elec', 'other', 'other', 'Stator reactive power', 'var'],
        ['P_mech', 'other', 'other', 'Mechanical shaft power', 'W'],
        ['P_cu', 'other', 'other', 'Total copper loss (stator + rotor)', 'W'],
        ['P_cu_r', 'other', 'other', 'Rotor cage copper loss', 'W'],
        ['P_fe', 'other', 'other', 'Core loss', 'W'],
      ];
      for (const [suffix, dom, cat, desc, unit] of imSignals) {
        register(`${comp.name}.${suffix}`, dom, cat, `${desc} of ${comp.name}`, comp.name, 'power', {
          shortLabel: suffix,
          subtitle: desc,
          unit,
          isMotorSignal: true,
        });
      }
    }
    if (
      (comp.type === LkComponentType.MOTOR_DC ||
        comp.type === LkComponentType.MOTOR_DC_PERM) &&
      comp.family !== 'CONTROL'
    ) {
      const dcSignals: Array<[string, 'electrical' | 'other', 'voltage' | 'current' | 'other', string, string]> = [
        ['ia', 'electrical', 'current', 'Armature current', 'A'],
        ['if', 'electrical', 'current', 'Field current', 'A'],
        ['va', 'electrical', 'voltage', 'Armature terminal voltage', 'V'],
        ['vf', 'electrical', 'voltage', 'Field terminal voltage', 'V'],
        ['psi_f', 'other', 'other', 'Field flux linkage', 'Wb'],
        ['phi_eff', 'other', 'other', 'Effective air-gap flux', 'Wb'],
        ['e_bemf', 'electrical', 'voltage', 'Rotational back-EMF', 'V'],
        ['v_brush', 'electrical', 'voltage', 'Brush voltage drop', 'V'],
        ['omega_m', 'other', 'other', 'Mechanical angular speed', 'rad/s'],
        ['n_rpm', 'other', 'other', 'Rotor speed', 'RPM'],
        ['theta_m', 'other', 'other', 'Mechanical angle', 'rad'],
        ['Te', 'other', 'other', 'Electromagnetic torque', 'N·m'],
        ['Tload', 'other', 'other', 'Load torque', 'N·m'],
        ['P_elec', 'other', 'other', 'Electrical input power', 'W'],
        ['P_field', 'other', 'other', 'Field excitation power', 'W'],
        ['P_mech', 'other', 'other', 'Mechanical shaft power', 'W'],
        ['P_cu', 'other', 'other', 'Total copper + brush loss', 'W'],
        ['P_brush', 'other', 'other', 'Brush contact loss', 'W'],
        ['P_fe', 'other', 'other', 'Core loss', 'W'],
      ];
      for (const [suffix, dom, cat, desc, unit] of dcSignals) {
        register(`${comp.name}.${suffix}`, dom, cat, `${desc} of ${comp.name}`, comp.name, 'power', {
          shortLabel: suffix,
          subtitle: desc,
          unit,
          isMotorSignal: true,
        });
      }
    }
    if (comp.type === ControlComponentType.SIGNAL_GOTO && (!comp.family || comp.family === 'CONTROL')) {
      const rawTag = comp.parameters?.signalTag ?? comp.inputLabels?.[0] ?? '';
      const tag = String(rawTag).trim().replace(/^\/+/, '');
      if (tag && tag !== SENTINEL_UNSET) {
        register(tag, 'control', 'control', `Goto flag "${tag}" (${comp.name})`, comp.name, 'control', {
          unit: 'CTRL',
          subtitle: `Goto flag (${comp.name})`,
        });
      }
    }
    if (isCircuitPowerComponent(comp)) {
      const metaName =
        comp.type !== undefined
          ? (COMPONENT_METAS[comp.type]?.displayName ?? COMPONENT_METAS[comp.type]?.name)
          : undefined;
      register(
        `I(${comp.name})`,
        'electrical',
        'current',
        `Current through ${comp.name}`,
        comp.name,
        'power',
        { unit: 'A', subtitle: metaName ? `${metaName} current` : 'Branch current' },
      );
      register(
        `V(${comp.name})`,
        'electrical',
        'voltage',
        `Voltage across ${comp.name}`,
        comp.name,
        'power',
        { unit: 'V', subtitle: metaName ? `${metaName} voltage` : 'Branch voltage' },
      );
      const hasType = comp.type !== undefined;
      const isSwitch = hasType && isSwitchComponent({ type: comp.type!, family: comp.family, name: comp.name });
      if (isSwitch) {
        register(
          `Ploss_${comp.name}`,
          'other',
          'other',
          `Total switching and conduction loss for ${comp.name}`,
          comp.name,
          'power',
          { unit: 'W', subtitle: 'Switching & conduction loss' },
        );
      }
      if (comp.family === 'THERM' || isSwitch) {
        register(
          `Tj_${comp.name}`,
          'thermal',
          'other',
          `Junction temperature for ${comp.name}`,
          comp.name,
          'thermal_magnetic',
          { unit: '°C', subtitle: 'Junction temperature' },
        );
      }
      if ((hasType && isCoupledInductor({ type: comp.type!, family: comp.family })) || comp.type === LkComponentType.INDUCTOR || comp.type === LkComponentType.TRANSFORMER) {
        register(
          `Phi_${comp.name}`,
          'electrical',
          'other',
          `Magnetic flux for ${comp.name}`,
          comp.name,
          'thermal_magnetic',
          { unit: 'Wb', subtitle: 'Magnetic flux' },
        );
      }
    }

    const isVoltProbe = isVoltmeterComponent(comp);
    const isAmpProbe = isAmmeterComponent(comp);

    const isControl =
      comp.family === 'CONTROL' ||
      (!comp.family &&
        (isVoltProbe ||
          isAmpProbe ||
          comp.name.startsWith('GATE') ||
          comp.name.startsWith('CTRL') ||
          comp.name.startsWith('PI')));
    const isThermal = comp.family === 'THERM';
    const domain = isThermal ? 'thermal' : isControl ? 'control' : 'electrical';

    let probeSubtitle: string | undefined;
    if (isAmpProbe) {
      const target = getCoupledComponentName(comp);
      probeSubtitle = target ? `${comp.name} → I(${target})` : `Ammeter ${comp.name}`;
    } else if (isVoltProbe) {
      const target = resolveVoltmeterTarget(comp);
      if (target?.kind === 'component') {
        probeSubtitle = `${comp.name} → V(${target.target})`;
      } else if (target?.kind === 'node') {
        probeSubtitle = target.isGroundReferenced
          ? `${comp.name} → V(${target.nodeA})`
          : `${comp.name} → V(${target.nodeA})−V(${target.nodeB})`;
      } else {
        probeSubtitle = `Voltmeter ${comp.name}`;
      }
    }

    if (comp.inputLabels) {
      for (const lbl of comp.inputLabels) {
        register(
          lbl,
          domain,
          isControl ? 'control' : 'other',
          `Terminal on ${comp.name}`,
          comp.name,
          isControl ? 'control' : 'power',
          isControl ? { unit: 'CTRL' } : undefined,
        );
      }
    }

    if (comp.outputLabels) {
      for (const lbl of comp.outputLabels) {
        if (isVoltProbe || isAmpProbe) {
          register(
            lbl,
            domain,
            isAmpProbe ? 'current' : 'voltage',
            probeSubtitle ?? `Output of ${comp.name}`,
            comp.name,
            'control',
            {
              unit: isAmpProbe ? 'A' : 'V',
              subtitle: probeSubtitle,
              isUserProbe: true,
            },
            true,
          );
        } else {
          register(
            lbl,
            domain,
            isControl ? 'control' : 'other',
            `Output of ${comp.name}`,
            comp.name,
            isControl ? 'control' : 'power',
            isControl ? { unit: 'CTRL' } : undefined,
          );
        }
      }
    }

    if (
      isVoltProbe ||
      isAmpProbe ||
      ((!comp.family || comp.family === 'CONTROL') &&
        (comp.type === ControlComponentType.SIGNAL_SOURCE ||
          comp.type === ControlComponentType.LEGACY_SIGNAL_SOURCE ||
          comp.type === ControlComponentType.SCRIPT ||
          comp.type === ControlComponentType.LEGACY_JAVA_FUNCTION ||
          comp.type === ControlComponentType.NATIVE_C ||
          comp.type === ControlComponentType.DEADTIME ||
          comp.name.startsWith('SIGNAL') ||
          comp.name.startsWith('SCRIPT') ||
          comp.name.startsWith('JAVA') ||
          comp.name.startsWith('CNATC')))
    ) {
      const hasOutputLabel = (comp.outputLabels ?? []).some(
        (l) => l?.trim() && l.trim() !== SENTINEL_UNSET,
      );
      if (!hasOutputLabel) {
        const isVolt = isVoltProbe;
        const isAmp = isAmpProbe;
        const cat = isVolt ? 'voltage' : isAmp ? 'current' : 'control';
        const extra: SignalMetadataExtra =
          isVolt || isAmp
            ? { unit: isAmp ? 'A' : 'V', subtitle: probeSubtitle, isUserProbe: true }
            : { unit: 'CTRL' };
        const isScriptOrDeadtime =
          comp.type === ControlComponentType.SCRIPT ||
          comp.type === ControlComponentType.LEGACY_JAVA_FUNCTION ||
          comp.type === ControlComponentType.NATIVE_C ||
          comp.type === ControlComponentType.DEADTIME ||
          comp.name.startsWith('SCRIPT') ||
          comp.name.startsWith('JAVA') ||
          comp.name.startsWith('CNATC');
        const { outputCount } = resolveComponentPinCounts(comp);
        if (isScriptOrDeadtime && outputCount > 1) {
          for (let j = 0; j < outputCount; j++) {
            register(
              `${comp.name}.${j + 1}`,
              'control',
              cat,
              `Output ${j + 1} of ${comp.name}`,
              comp.name,
              'control',
              extra,
            );
          }
        } else {
          register(
            comp.name,
            'control',
            cat,
            probeSubtitle ?? `Output of ${comp.name}`,
            comp.name,
            'control',
            extra,
            isVolt || isAmp,
          );
        }
      }
    }
  }

  if (!signalMap.has('0')) {
    signalMap.set('0', {
      name: '0',
      domain: 'electrical',
      category: 'voltage',
      sourceDescription: 'Circuit Ground Reference (0V)',
      group: 'nets',
    });
  }

  return Array.from(signalMap.values()).sort((a, b) =>
    a.name.localeCompare(b.name, undefined, { numeric: true }),
  );
}

export function extractAvailableSignals(
  components: Array<{
    name: string;
    type?: number;
    family?: string;
    inputLabels?: string[];
    outputLabels?: string[];
  }>,
  wires?: Array<{ label?: string; type?: string; domain?: string }>,
): string[] {
  return extractAvailableSignalDetails(components, wires).map((s) => s.name);
}


