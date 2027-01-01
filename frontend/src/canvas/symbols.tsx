/**
 * SVG symbol rendering for schematic components. Symbols are drawn in a
 * local coordinate system in pixels (u = dpix = one grid unit) around the
 * component origin, in base orientation WEST_EAST (input terminal left at
 * -2u, output right at +2u). Rotation by orientation code is applied
 * via an SVG transform.
 */
import { memo } from 'react';
import type { EditorComponent } from '../model/types';
import { CTRL_TYPE, resolveComponentPinCounts, getComponentMeta } from '../model/componentSchema';
import {
  buildScheduleTooltip,
  buildTimingBadge,
  getCodeBlockHalfWidth,
  getTriggeredInputPins,
  isCodeBlockComponent,
  parseControlBlockConfig,
  resolveDisplayPinLabel,
  resolvePortNames,
} from '../model/controlBlockConfig';
import { Orientation, CANVAS_METRICS, LkComponentType, SENTINEL_UNSET } from '../model/constants';
import {
  DEFAULT_CONSTANT_VALUE,
  isConstantBlock,
  parseConstantEnumOptions,
} from '../model/constantEnum';
import { TWO_PORT_DIST, SCRIPT_PIN_STEP } from '../model/geometry';

/** Rotation angle (deg) that maps WEST_EAST base orientation to the given code. */
export function orientationAngle(orientation: number): number {
  switch (orientation) {
    case Orientation.EAST_WEST:
      return 180;
    case Orientation.NORTH_SOUTH:
      return 90;
    case Orientation.SOUTH_NORTH:
      return 270;
    case Orientation.WEST_EAST:
    default:
      return 0;
  }
}

/**
 * Rotation angle for CONTROL blocks: the classic editor orients their
 * terminals horizontally for NORTH_SOUTH (controlFlowVector), so the angle
 * is a quarter turn behind the LK orientationAngle.
 */
export function controlOrientationAngle(orientation: number): number {
  switch (orientation) {
    case Orientation.SOUTH_NORTH:
      return 180;
    case Orientation.WEST_EAST:
      return 270;
    case Orientation.EAST_WEST:
      return 90;
    case Orientation.NORTH_SOUTH:
    default:
      return 0;
  }
}

/**
 * Rotation angle for TRANSFORMER: the base symbol is drawn in NORTH_SOUTH (503)
 * (upright: primary winding on the left at x=-1, secondary on the right at x=+1).
 * The rotation cycle 503 -> 504 -> 501 -> 502 steps clockwise by 90°:
 * - 503 (NORTH_SOUTH): 0° (leads at (-1, ±2) and (+1, ±2))
 * - 504 (EAST_WEST):   90° (leads at (±2, -1) and (±2, +1))
 * - 501 (SOUTH_NORTH): 180° (leads at (+1, ±2) and (-1, ±2))
 * - 502 (WEST_EAST):   270° (leads at (±2, +1) and (±2, -1))
 * Matches classicPinOffset in geometry.ts and NetlistBuilder in backend.
 */
export function transformerOrientationAngle(orientation: number): number {
  switch (orientation) {
    case Orientation.EAST_WEST:
      return 90;
    case Orientation.SOUTH_NORTH:
      return 180;
    case Orientation.WEST_EAST:
      return 270;
    case Orientation.NORTH_SOUTH:
    default:
      return 0;
  }
}

const LEAD = CANVAS_METRICS.LEAD_LENGTH;

/**
 * Renders the component's body symbol, rotated to match its orientation.
 * Terminals are rendered separately by the sheet so wiring hit-targets
 * stay in sheet-space coordinates.
 */
export const ComponentSymbol = memo(function ComponentSymbol({
  component,
  dpix,
  showPinIndices = false,
}: {
  component: EditorComponent;
  dpix: number;
  showPinIndices?: boolean;
}) {
  const u = dpix;
  const isClassicMultiPin =
    component.family !== 'CONTROL' &&
    (component.type === 23 ||
      component.type === LkComponentType.TRANSFORMER ||
      component.type === LkComponentType.MOTOR_PMSM ||
      component.type === LkComponentType.MOTOR_SM_SALIENT ||
      component.type === LkComponentType.MOTOR_SM_ROUND ||
      component.type === LkComponentType.MOTOR_IM_CAGE ||
      component.type === LkComponentType.MOTOR_IM ||
      component.type === LkComponentType.MOTOR_IM_SAT ||
      (component.type === LkComponentType.MOTOR_DC &&
        Math.round(Number(component.parameters?.param3 ?? 0)) === 0) ||
      component.type === LkComponentType.INV_AVG);
  const isGlobalTerminal =
    component.family !== 'CONTROL' &&
    (component.type === 31 ||
      component.type === 32 ||
      component.type === 50 ||
      component.type === LkComponentType.GLOBAL_TERMINAL);
  const angle = component.family === 'CONTROL' || isGlobalTerminal
    ? controlOrientationAngle(component.orientation)
    : isClassicMultiPin
      ? transformerOrientationAngle(component.orientation)
      : orientationAngle(component.orientation);
  const { inputCount, outputCount } = resolveComponentPinCounts(component);
  const meta = getComponentMeta(component.type, component.family, component.name);
  const isGenericCodeBlock = isCodeBlockComponent(component);
  // On generic code blocks (C/C++, Java, f(x)), show resolved port names inside
  // the chassis (local alias override if set, else wire net label), falling back
  // to x0.. / y0.. when unlabeled. Sheet suppresses duplicate outside badges.
  const blockCfg = isGenericCodeBlock ? parseControlBlockConfig(component) : null;
  const halfWidthUnits = isGenericCodeBlock ? getCodeBlockHalfWidth(component) : TWO_PORT_DIST;
  const triggerPins = blockCfg ? getTriggeredInputPins(blockCfg) : undefined;
  const timingBadge = blockCfg ? buildTimingBadge(blockCfg) : null;
  const scheduleTooltip = blockCfg
    ? buildScheduleTooltip(
        component.name,
        resolvePortNames(component.inputLabels, blockCfg.inputPins, inputCount, 'in'),
        resolvePortNames(component.outputLabels, blockCfg.outputPins, outputCount, 'out'),
        blockCfg,
      )
    : undefined;
  const inLabels = isGenericCodeBlock && blockCfg
    ? Array.from({ length: inputCount }, (_, i) =>
        resolveDisplayPinLabel(component.inputLabels, blockCfg.inputPins, i, 'x'),
      )
    : meta?.terminals?.input && meta.terminals.input.length > 0
      ? meta.terminals.input.map((t) => t.label)
      : component.inputLabels && component.inputLabels.length > 0
        ? component.inputLabels
        : undefined;
  const outLabels = isGenericCodeBlock && blockCfg
    ? Array.from({ length: outputCount }, (_, j) =>
        resolveDisplayPinLabel(component.outputLabels, blockCfg.outputPins, j, 'y'),
      )
    : meta?.terminals?.output && meta.terminals.output.length > 0
      ? meta.terminals.output.map((t) => t.label)
      : component.outputLabels && component.outputLabels.length > 0
        ? component.outputLabels
        : undefined;

  const enumValueText =
    isConstantBlock(component) && parseConstantEnumOptions(component).length > 0
      ? String(Number(component.parameters?.param0 ?? DEFAULT_CONSTANT_VALUE))
      : undefined;

  return (
    <g transform={`rotate(${angle})`}>
      {scheduleTooltip && <title>{scheduleTooltip}</title>}
      <SymbolByType
        type={component.type}
        u={u}
        family={component.family}
        inputCount={inputCount}
        outputCount={outputCount}
        inLabels={inLabels}
        outLabels={outLabels}
        halfWidthUnits={halfWidthUnits}
        triggerPins={triggerPins}
        timingBadge={timingBadge}
        showPinIndices={showPinIndices}
        enumValueText={enumValueText}
        hasNeutral={
          (component.type === LkComponentType.MOTOR_PMSM ||
            component.type === LkComponentType.MOTOR_SM_SALIENT ||
            component.type === LkComponentType.MOTOR_SM_ROUND ||
            component.type === LkComponentType.MOTOR_IM_CAGE ||
            component.type === LkComponentType.MOTOR_IM ||
            component.type === LkComponentType.MOTOR_IM_SAT) &&
          Math.round(Number(component.parameters?.param19 ?? 0)) === 1
        }
      />
    </g>
  );
});

/** Standalone SVG preview symbol for palette cards, dialogs, and headers. */
export function SymbolPreview({
  type,
  family = 'LK',
  size = 48,
  color = 'currentColor',
}: {
  type: number;
  family?: string;
  size?: number;
  color?: string;
}) {
  const u = CANVAS_METRICS.PREVIEW_SYMBOL_U;
  const isTransformer =
    (family === 'LK' || !family) &&
    (type === 23 || type === LkComponentType.TRANSFORMER);
  const meta = getComponentMeta(type, family);
  const inCount = meta?.terminals?.input?.length ?? 1;
  const outCount = meta?.terminals?.output?.length ?? 1;
  const maxPins = Math.max(inCount, outCount, 1);
  const heightSpan = (maxPins - 1) * 1.0;
  const viewBox = isTransformer
    ? `-${2.2 * u} -${2.2 * u} ${4.4 * u} ${4.4 * u}`
    : maxPins > 1
      ? `-${2.4 * u} -${1.8 * u} ${4.8 * u} ${(3.6 + heightSpan) * u}`
      : `-${2.4 * u} -${1.8 * u} ${4.8 * u} ${3.6 * u}`;
  return (
    <svg
      width={size}
      height={size}
      viewBox={viewBox}
      style={{ display: 'block', overflow: 'visible', color }}
      className="symbol-preview-svg"
    >
      <g stroke={color} strokeWidth={1.4} fill="none">
        <SymbolByType
          type={type}
          u={u}
          family={family}
          inputCount={inCount}
          outputCount={outCount}
          inLabels={meta?.terminals?.input?.map((t) => t.label)}
          outLabels={meta?.terminals?.output?.map((t) => t.label)}
        />
      </g>
    </svg>
  );
}

/**
 * Clean SVG symbol preview for the Note / Textbox component in palette and dialogs.
 */
export function TextboxPreviewSymbol({ u }: { u: number }) {
  const w = 2.4 * u;
  const h = 2.0 * u;
  return (
    <g className="symbol-textbox">
      <rect
        x={-w / 2}
        y={-h / 2}
        width={w}
        height={h}
        rx={3}
        fill="rgba(30, 41, 59, 0.95)"
        stroke="#38bdf8"
        strokeWidth={1.5}
      />
      <rect
        x={-w / 2}
        y={-h / 2}
        width={w}
        height={0.55 * u}
        rx={2}
        fill="rgba(56, 189, 248, 0.25)"
      />
      <circle cx={-w / 2 + 0.3 * u} cy={-h / 2 + 0.28 * u} r={0.12 * u} fill="#38bdf8" />
      <line
        x1={-w / 2 + 0.3 * u}
        y1={-h / 2 + 0.95 * u}
        x2={w / 2 - 0.3 * u}
        y2={-h / 2 + 0.95 * u}
        stroke="#94a3b8"
        strokeWidth={1.2}
        strokeLinecap="round"
      />
      <line
        x1={-w / 2 + 0.3 * u}
        y1={-h / 2 + 1.35 * u}
        x2={w / 2 - 0.5 * u}
        y2={-h / 2 + 1.35 * u}
        stroke="#64748b"
        strokeWidth={1.2}
        strokeLinecap="round"
      />
      <line
        x1={-w / 2 + 0.3 * u}
        y1={-h / 2 + 1.7 * u}
        x2={w / 2 - 0.8 * u}
        y2={-h / 2 + 1.7 * u}
        stroke="#38bdf8"
        strokeWidth={1.2}
        strokeLinecap="round"
      />
    </g>
  );
}

export function SymbolByType({
  type,
  u,
  family = 'LK',
  inputCount = 1,
  outputCount = 1,
  inLabels,
  outLabels,
  hasNeutral = false,
  halfWidthUnits = TWO_PORT_DIST,
  triggerPins,
  timingBadge,
  showPinIndices = false,
  enumValueText,
}: {
  type: number;
  u: number;
  family?: string;
  inputCount?: number;
  outputCount?: number;
  inLabels?: string[];
  outLabels?: string[];
  hasNeutral?: boolean;
  halfWidthUnits?: number;
  triggerPins?: Set<number>;
  timingBadge?: string | null;
  showPinIndices?: boolean;
  enumValueText?: string;
}) {
  if (type === 2001 || family === 'SPECIAL' || family === 'ANNOTATION') {
    return <TextboxPreviewSymbol u={u} />;
  }

  // CONTROL blocks come in two numbering ranges: legacy classic-editor
  // numbers (1-84) and web catalog numbers (1001+); see CTRL_TYPE. The case
  // labels below are .ipes type keys, not free-form constants.
  if (family === 'CONTROL') {
    switch (type) {
      case 1:
      case 1001:
        return <VoltmeterSymbol u={u} />;
      case 2:
      case 1002:
        return <AmmeterSymbol u={u} />;
      case CTRL_TYPE.LEGACY_CONSTANT:
      case CTRL_TYPE.CONSTANT:
        return <ConstantBlockSymbol u={u} valueText={enumValueText} />;
      case CTRL_TYPE.LEGACY_SIGNAL_SOURCE:
      case CTRL_TYPE.SIGNAL_SOURCE:
        return <SignalSourceSymbol u={u} />;
      case CTRL_TYPE.LEGACY_SCOPE:
      case CTRL_TYPE.SCOPE:
        return <ScopeSymbol u={u} inputCount={inputCount} inLabels={inLabels} />;
      case CTRL_TYPE.LEGACY_GATE:
      case CTRL_TYPE.GATE:
      case 1000:
        return <GateSymbol u={u} />;
      case 7:
      case 1006:
        return <GainTriangleSymbol u={u} />;
      case 8:
      case 1008:
        return <ControlBlockLabel u={u} label="PT1" />;
      case 9:
      case 1031:
        return <ControlBlockLabel u={u} label="PT2" />;
      case 10:
      case 1007:
        return <ControlBlockLabel u={u} label="PI" />;
      case 11:
      case 1030:
        return <ControlBlockLabel u={u} label="HYS" />;
      case 12:
      case 1018:
        return <TwoInputControlSymbol u={u} label="+" />;
      case 13:
      case 1017:
        return <TwoInputControlSymbol u={u} label="−" in0Label="+" in1Label="−" />;
      case 14:
      case 1019:
        return <TwoInputControlSymbol u={u} label="×" />;
      case 15:
      case 1020:
        return <TwoInputControlSymbol u={u} label="÷" in0Label="num" in1Label="den" />;
      case 18:
      case 1013:
        return <NotGateSymbol u={u} />;
      case 19:
      case 1011:
        return <AndGateSymbol u={u} />;
      case 20:
      case 1012:
        return <OrGateSymbol u={u} />;
      case 21:
      case 1035:
        return <XorGateSymbol u={u} />;
      case 25:
      case 1015:
        return <ControlBlockLabel u={u} label="τ" />;
      case 26:
      case 1033:
        return <TwoInputControlSymbol u={u} label="S/H" in0Label="d" in1Label="clk" />;
      case 27:
      case 1021:
        return <ControlBlockLabel u={u} label="LIM" />;
      case 29:
      case 1032:
        return <ControlBlockLabel u={u} label="PD" />;
      case 32:
      case 1022:
        return <ControlBlockLabel u={u} label="|x|" />;
      case 34:
      case 1026:
        return <ControlBlockLabel u={u} label="sin" />;
      case 36:
      case 1027:
        return <ControlBlockLabel u={u} label="cos" />;
      case 40:
      case 1024:
        return <ControlBlockLabel u={u} label="exp" />;
      case 41:
      case 1025:
        return <ControlBlockLabel u={u} label="ln" />;
      case 43:
      case 1023:
        return <ControlBlockLabel u={u} label="√" />;
      case 45:
      case 1036:
        return <TwoInputControlSymbol u={u} label="≥" in0Label="a" in1Label="b" />;
      case 46:
      case 1010:
        return <ComparatorSymbol u={u} />;
      case 49:
      case 1028:
        return <TwoInputControlSymbol u={u} label="min" in0Label="a" in1Label="b" />;
      case 50:
      case 1029:
        return <TwoInputControlSymbol u={u} label="max" in0Label="a" in1Label="b" />;
      case 58:
      case 1034:
        return <TimeSourceSymbol u={u} />;
      case 64:
      case 1009:
        return <TwoInputControlSymbol u={u} label="∫" in0Label="in" in1Label="rst" />;
      case 84:
      case 1014:
        return <MuxSymbol u={u} />;
      case 1037:
        return <DeadTimeSymbol u={u} />;
      case 35:
      case 1038:
        return <ControlBlockLabel u={u} label="asin" />;
      case 37:
      case 1039:
        return <ControlBlockLabel u={u} label="acos" />;
      case 38:
      case 1040:
        return <ControlBlockLabel u={u} label="tan" />;
      case 39:
      case 1041:
        return <ControlBlockLabel u={u} label="atan" />;
      case 42:
      case 1042:
        return <ControlBlockLabel u={u} label="x²" />;
      case 44:
      case 1043:
        return <TwoInputControlSymbol u={u} label="xʸ" in0Label="x" in1Label="y" />;
      case 33:
      case 1044:
        return <ControlBlockLabel u={u} label="rnd" />;
      case 51:
      case 1045:
        return <ControlBlockLabel u={u} label="sgn" />;
      case 47:
      case 1046:
        return <TwoInputControlSymbol u={u} label="==" in0Label="a" in1Label="b" />;
      case 48:
      case 1047:
        return <TwoInputControlSymbol u={u} label="!=" in0Label="a" in1Label="b" />;
      case 53:
      case 1048:
        return <TwoInputControlSymbol u={u} label="CNT" in0Label="clk" in1Label="rst" />;
      case 65:
      case 1049:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="abc→dq" inLabels={inLabels} outLabels={outLabels} />;
      case 66:
      case 1050:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="dq→abc" inLabels={inLabels} outLabels={outLabels} />;
      case 72:
      case 1051:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="ThyrCtrl" inLabels={inLabels} outLabels={outLabels} />;
      case 76:
      case 1052:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="FOC" inLabels={inLabels} outLabels={outLabels} />;
      case 77:
      case 1053:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="PWM" inLabels={inLabels} outLabels={outLabels} />;
      case 85:
      case 1054:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="DEMUX" inLabels={inLabels} outLabels={outLabels} />;
      case 63:
      case 1055:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="SVPWM" inLabels={inLabels} outLabels={outLabels} />;
      case 82:
      case 1056:
        return <ControlBlockLabel u={u} label="SDFT" />;
      case 59:
      case 1058:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="SPM" inLabels={inLabels} outLabels={outLabels} />;
      case 1059:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="PWM 3~" inLabels={inLabels} outLabels={outLabels} />;
      case 1060:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="ADC" inLabels={inLabels} outLabels={outLabels} />;
      case 1061:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="ENC" inLabels={inLabels} outLabels={outLabels} />;
      case 1062:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="LOAD" inLabels={inLabels} outLabels={outLabels} />;
      case 1065:
        return <ScriptFunctionBlockSymbol u={u} inCount={inputCount} outCount={outputCount} label="FLUX OBS" inLabels={inLabels} outLabels={outLabels} />;
      case 1066: {
        // Pointed wireless signal Goto flag (input on left at -2*u)
        const s = Math.max(u, 8);
        return (
          <g className="sym-goto-flag" strokeLinecap="round" strokeLinejoin="round">
            <line x1={-2 * u} y1={0} x2={-1.15 * u} y2={0} stroke="currentColor" strokeWidth={1.6} />
            <polygon
              points={`${-1.15 * u},${-0.55 * s} ${0.75 * u},${-0.55 * s} ${1.35 * u},0 ${0.75 * u},${0.55 * s} ${-1.15 * u},${0.55 * s}`}
              fill="rgba(56, 189, 248, 0.16)"
              stroke="currentColor"
              strokeWidth={1.4}
            />
            <text x={-0.1 * u} y={0} textAnchor="middle" dominantBaseline="central" fontSize={Math.max(8, s * 0.62)} fill="currentColor" stroke="none">
              G
            </text>
          </g>
        );
      }
      case 1067: {
        // Pointed wireless signal From flag (output on right at +2*u)
        const s = Math.max(u, 8);
        return (
          <g className="sym-from-flag" strokeLinecap="round" strokeLinejoin="round">
            <line x1={1.15 * u} y1={0} x2={2 * u} y2={0} stroke="currentColor" strokeWidth={1.6} />
            <polygon
              points={`${-1.35 * u},${-0.55 * s} ${0.75 * u},${-0.55 * s} ${1.15 * u},0 ${0.75 * u},${0.55 * s} ${-1.35 * u},${0.55 * s} ${-0.85 * u},0`}
              fill="rgba(52, 211, 153, 0.16)"
              stroke="currentColor"
              strokeWidth={1.4}
            />
            <text x={0.05 * u} y={0} textAnchor="middle" dominantBaseline="central" fontSize={Math.max(8, s * 0.62)} fill="currentColor" stroke="none">
              F
            </text>
          </g>
        );
      }
      case CTRL_TYPE.LEGACY_JAVA_FUNCTION:
      case CTRL_TYPE.NATIVE_C:
      case CTRL_TYPE.SCRIPT: {
        const label =
          type === CTRL_TYPE.LEGACY_JAVA_FUNCTION
            ? 'JAVA'
            : type === CTRL_TYPE.NATIVE_C
              ? 'C/C++'
              : 'f(x)';
        return (
          <ScriptFunctionBlockSymbol
            u={u}
            inCount={inputCount}
            outCount={outputCount}
            label={label}
            inLabels={inLabels}
            outLabels={outLabels}
            halfWidthUnits={halfWidthUnits}
            triggerPins={triggerPins}
            timingBadge={timingBadge}
            showPinIndices={showPinIndices}
          />
        );
      }
      default:
        return <GenericBox u={u} family={family} type={type} />;
    }
  }

  switch (type) {
    case 1:
      return <Resistor u={u} />;
    case 2:
      return <Inductor u={u} />;
    case 3:
      return <Capacitor u={u} />;
    case 4:
      return <VoltageSource u={u} />;
    case 5:
      return <CurrentSource u={u} />;
    case 6:
      return <Diode u={u} />;
    case 7:
      return <SwitchSymbol u={u} />;
    case 8:
      return <Thyristor u={u} />;
    case 9:
      return <MutualCouplingSymbol u={u} />;
    case 10:
    case 28:
    case 33:
      return <Transistor type={type} u={u} />;
    case 12:
      return <InductorCoupled u={u} />;
    case 13:
      return <LISNSymbol u={u} />;
    case 15:
      return <PmsmMotorSymbol u={u} hasNeutral={!!hasNeutral} />;
    case 16:
      return <SyncMotorSymbol u={u} hasNeutral={!!hasNeutral} badge="SM-S" />;
    case 17:
      return <SyncMotorSymbol u={u} hasNeutral={!!hasNeutral} badge="SM-R" />;
    case 18:
      return <PmsmMotorSymbol u={u} hasNeutral={!!hasNeutral} badge="IM-C" />;
    case 20:
      return <PmsmMotorSymbol u={u} hasNeutral={!!hasNeutral} badge="IM" />;
    case 21:
      return <PmsmMotorSymbol u={u} hasNeutral={!!hasNeutral} badge="IM-S" />;
    case 53:
      return <AvgInverterSymbol u={u} />;
    case 14:
      return <DcMotorSymbol u={u} badge="DC" />;
    case 51:
      return <DcMotorSymbol u={u} badge="PM-DC" />;
    case 22:
      return <OpAmp u={u} />;
    case 23:
      return <Transformer u={u} />;
    case 24:
    case 25:
    case 26:
    case 52:
      return <ReluctanceSymbol u={u} type={type} />;
    case 29:
    case 30:
    case 49:
      return <TerminalSymbol u={u} />;
    case 31:
    case 32:
    case 50:
      return <GlobalTerminalSymbol u={u} />;
    case 44:
      return <HeatFlowSource u={u} />;
    case 45:
      return <TemperatureSource u={u} />;
    case 46:
      return <ThermalResistor u={u} />;
    case 47:
      return <ThermalCapacitor u={u} />;
    case 48:
      return <AmbientSymbol u={u} />;
    default:
      return <GenericBox u={u} family={family} type={type} />;
  }
}

function leads(u: number) {
  return (
    <>
      <line x1={-LEAD * u} y1={0} x2={-0.85 * u} y2={0} />
      <line x1={0.85 * u} y1={0} x2={LEAD * u} y2={0} />
    </>
  );
}

function Resistor({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <rect x={-0.85 * u} y={-0.45 * u} width={1.7 * u} height={0.9 * u} rx={1} />
    </g>
  );
}

function Inductor({ u }: { u: number }) {
  const arcs = [];
  for (let i = 0; i < 4; i++) {
    const x = (-0.8 + i * 0.4) * u;
    arcs.push(
      <path
        key={i}
        d={`M ${x} 0 A ${0.2 * u} ${0.25 * u} 0 0 1 ${x + 0.4 * u} 0`}
        strokeLinecap="round"
      />,
    );
  }
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.8 * u} y2={0} />
      <line x1={0.8 * u} y1={0} x2={LEAD * u} y2={0} />
      {arcs}
    </g>
  );
}

function InductorCoupled({ u }: { u: number }) {
  return (
    <g>
      <Inductor u={u} />
      <line x1={-0.6 * u} y1={-0.45 * u} x2={0.6 * u} y2={-0.45 * u} strokeDasharray="2 2" />
    </g>
  );
}

function Capacitor({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.25 * u} y2={0} />
      <line x1={0.25 * u} y1={0} x2={LEAD * u} y2={0} />
      <line x1={-0.25 * u} y1={-0.6 * u} x2={-0.25 * u} y2={0.6 * u} strokeWidth={2} />
      <line x1={0.25 * u} y1={-0.6 * u} x2={0.25 * u} y2={0.6 * u} strokeWidth={2} />
    </g>
  );
}

function VoltageSource({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <circle r={0.85 * u} />
      <text
        x={-0.35 * u}
        y={0.18 * u}
        fontSize={0.52 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        +
      </text>
      <text
        x={0.35 * u}
        y={0.18 * u}
        fontSize={0.52 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        −
      </text>
    </g>
  );
}

function CurrentSource({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <circle r={0.85 * u} />
      <line x1={-0.45 * u} y1={0} x2={0.35 * u} y2={0} strokeWidth={1.6} />
      <path
        d={`M ${0.35 * u} 0 l ${-0.25 * u} ${-0.18 * u} l 0 ${0.36 * u} z`}
        fill="currentColor"
      />
    </g>
  );
}

function Diode({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.55 * u} y2={0} strokeWidth={1.8} />
      <line x1={0.55 * u} y1={0} x2={LEAD * u} y2={0} strokeWidth={1.8} />
      <path
        d={`M ${-0.55 * u} ${-0.55 * u} L ${-0.55 * u} ${0.55 * u} L ${0.55 * u} 0 z`}
        fill="rgba(255,255,255,0.08)"
      />
      <line x1={0.55 * u} y1={-0.55 * u} x2={0.55 * u} y2={0.55 * u} strokeWidth={1.8} />
    </g>
  );
}

function SwitchSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.5 * u} y2={0} />
      <line x1={0.5 * u} y1={0} x2={LEAD * u} y2={0} />
      <circle cx={-0.5 * u} cy={0} r={2} fill="currentColor" />
      <circle cx={0.5 * u} cy={0} r={2} fill="currentColor" />
      <line x1={-0.45 * u} y1={0} x2={0.45 * u} y2={-0.5 * u} strokeWidth={1.8} />
    </g>
  );
}

function Thyristor({ u }: { u: number }) {
  return (
    <g>
      <Diode u={u} />
      <line x1={0} y1={0.45 * u} x2={0} y2={0.85 * u} />
      <line x1={0} y1={0.85 * u} x2={0.45 * u} y2={0.85 * u} />
    </g>
  );
}

/**
 * Renders IEC 60617 / IEEE 315 un-circled semiconductor transistor symbols
 * for IGBT (`type=10`), MOSFET (`type=28`), and BJT (`type=33`), scaled to
 * match the visual footprint of passive components and diodes (`1.10 * u`
 * channel bar width, terminal leads extending to `±LEAD * u`).
 */
function Transistor({ type, u }: { type: number; u: number }) {
  const isMosfet = type === 28;
  const isIgbt = type === 10;
  const isBjt = type === 33;

  return (
    <g className="symbol-transistor">
      {/* Collector / Drain terminal lead (Terminal 0 at -LEAD * u, connecting at -0.70 * u) */}
      <line x1={-LEAD * u} y1={0} x2={-0.70 * u} y2={0} strokeWidth={1.8} />
      {/* Emitter / Source terminal lead (Terminal 1 at +LEAD * u, connecting at +0.70 * u) */}
      <line x1={0.70 * u} y1={0} x2={LEAD * u} y2={0} strokeWidth={1.8} />

      {/* Channel Bar: horizontal line at y = 0.32 * u (width 1.10 * u, matching Diode) */}
      {isMosfet ? (
        <>
          <line x1={-0.55 * u} y1={0.32 * u} x2={-0.22 * u} y2={0.32 * u} strokeWidth={2.4} />
          <line x1={-0.10 * u} y1={0.32 * u} x2={0.10 * u} y2={0.32 * u} strokeWidth={2.4} />
          <line x1={0.22 * u} y1={0.32 * u} x2={0.55 * u} y2={0.32 * u} strokeWidth={2.4} />
        </>
      ) : (
        <line x1={-0.55 * u} y1={0.32 * u} x2={0.55 * u} y2={0.32 * u} strokeWidth={isIgbt ? 2.6 : 2.4} />
      )}

      {/* Insulated Gate Bar for MOSFET and IGBT */}
      {!isBjt && (
        <>
          <line x1={-0.50 * u} y1={0.50 * u} x2={0.50 * u} y2={0.50 * u} strokeWidth={2.0} />
          <line x1={0} y1={0.50 * u} x2={0} y2={0.85 * u} strokeWidth={1.6} />
        </>
      )}

      {/* Direct Base lead for BJT */}
      {isBjt && (
        <line x1={0} y1={0.32 * u} x2={0} y2={0.85 * u} strokeWidth={1.6} />
      )}

      {/* Collector diagonal: from (-0.70 * u, 0) to (-0.25 * u, 0.32 * u) */}
      <line x1={-0.70 * u} y1={0} x2={-0.25 * u} y2={0.32 * u} strokeWidth={1.8} />

      {/* Emitter diagonal: from (0.25 * u, 0.32 * u) to (0.70 * u, 0) */}
      <line x1={0.25 * u} y1={0.32 * u} x2={0.70 * u} y2={0} strokeWidth={1.8} />

      {/* Emitter arrow pointing outward towards (0.70 * u, 0) */}
      {isMosfet ? (
        <polygon
          points={`${0.08 * u},${0.18 * u} ${-0.08 * u},${0.18 * u} 0,${0.32 * u}`}
          fill="currentColor"
        />
      ) : (
        <polygon
          points={`${0.70 * u},0 ${0.48 * u},${-0.10 * u} ${0.54 * u},${0.08 * u}`}
          fill="currentColor"
        />
      )}

      {/* Device family badge placed cleanly above diagonals */}
      <text
        x={0}
        y={-0.18 * u}
        fontSize={0.30 * u}
        fill="currentColor"
        stroke="none"
        fontWeight="bold"
        textAnchor="middle"
      >
        {isMosfet ? 'MOS' : isIgbt ? 'IGBT' : isBjt ? 'BJT' : 'T'}
      </text>
    </g>
  );
}

function MutualCouplingSymbol({ u }: { u: number }) {
  return (
    <g className="symbol-mutual-coupling">
      {/* Two parallel magnetic core lines */}
      <line x1={-3} y1={-1.2 * u} x2={-3} y2={1.2 * u} stroke="currentColor" strokeWidth={2} strokeLinecap="round" />
      <line x1={3} y1={-1.2 * u} x2={3} y2={1.2 * u} stroke="currentColor" strokeWidth={2} strokeLinecap="round" />
      {/* Magnetic coupling core badge */}
      <rect x={-0.45 * u} y={-0.3 * u} width={0.9 * u} height={0.6 * u} rx={3} style={{ fill: 'var(--pill-bg)' }} stroke="currentColor" strokeWidth={1} />
      <text x={0} y={0.14 * u} textAnchor="middle" fontSize={0.38 * u} fill="currentColor" stroke="none" fontWeight="bold">
        k
      </text>
    </g>
  );
}

function Transformer({ u }: { u: number }) {
  const arcRadiusX = 0.35 * u;
  const arcRadiusY = 0.3 * u;
  const primArcs = [];
  const secArcs = [];

  for (let i = 0; i < 4; i++) {
    const yStart = (-1.2 + i * 0.6) * u;
    const yEnd = (-0.6 + i * 0.6) * u;
    // Primary (left): starts at x = -1*u, bulges inward towards core (sweep-flag 0)
    primArcs.push(
      <path
        key={`p-${i}`}
        d={`M ${-1 * u} ${yStart} A ${arcRadiusX} ${arcRadiusY} 0 0 0 ${-1 * u} ${yEnd}`}
        strokeLinecap="round"
      />,
    );
    // Secondary (right): starts at x = 1*u, bulges inward towards core (sweep-flag 1)
    secArcs.push(
      <path
        key={`s-${i}`}
        d={`M ${1 * u} ${yStart} A ${arcRadiusX} ${arcRadiusY} 0 0 1 ${1 * u} ${yEnd}`}
        strokeLinecap="round"
      />,
    );
  }

  return (
    <g>
      {/* Primary leads connecting exactly to terminals at (-1*u, ±2*u) */}
      <line x1={-1 * u} y1={-2 * u} x2={-1 * u} y2={-1.2 * u} />
      <line x1={-1 * u} y1={1.2 * u} x2={-1 * u} y2={2 * u} />
      {primArcs}

      {/* Secondary leads connecting exactly to terminals at (1*u, ±2*u) */}
      <line x1={1 * u} y1={-2 * u} x2={1 * u} y2={-1.2 * u} />
      <line x1={1 * u} y1={1.2 * u} x2={1 * u} y2={2 * u} />
      {secArcs}

      {/* Magnetic core lines */}
      <line x1={-0.12 * u} y1={-1.3 * u} x2={-0.12 * u} y2={1.3 * u} strokeWidth={1.5} />
      <line x1={0.12 * u} y1={-1.3 * u} x2={0.12 * u} y2={1.3 * u} strokeWidth={1.5} />

      {/* Polarity dots at top pins (P1 and S1) */}
      <circle cx={-0.65 * u} cy={-1.6 * u} r={0.12 * u} fill="currentColor" stroke="none" />
      <circle cx={0.65 * u} cy={-1.6 * u} r={0.12 * u} fill="currentColor" stroke="none" />

      {/* Winding indicator labels */}
      <text
        x={-1.45 * u}
        y={0.15 * u}
        textAnchor="middle"
        fontSize={0.45 * u}
        fill="currentColor"
        stroke="none"
        opacity={0.65}
        fontWeight="bold"
      >
        P
      </text>
      <text
        x={1.45 * u}
        y={0.15 * u}
        textAnchor="middle"
        fontSize={0.45 * u}
        fill="currentColor"
        stroke="none"
        opacity={0.65}
        fontWeight="bold"
      >
        S
      </text>
    </g>
  );
}

function DcMotorSymbol({ u, badge }: { u: number; badge: string }) {
  return (
    <g>
      {leads(u)}
      <circle r={0.95 * u} />
      <text
        x={0}
        y={0.18 * u}
        fontSize={0.42 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        {badge}
      </text>
    </g>
  );
}

function PmsmMotorSymbol({ u, hasNeutral, badge = 'PMSM' }: { u: number; hasNeutral: boolean; badge?: string }) {
  return (
    <g>
      {/* 3-phase stator leads matching classicPinOffset (-2, 1/0/-1) -> SVG y = -posY */}
      <line x1={-2 * u} y1={-1 * u} x2={-0.9 * u} y2={-1 * u} />
      <line x1={-0.9 * u} y1={-1 * u} x2={-0.75 * u} y2={-0.65 * u} />
      <line x1={-2 * u} y1={0} x2={-0.95 * u} y2={0} />
      <line x1={-2 * u} y1={1 * u} x2={-0.9 * u} y2={1 * u} />
      <line x1={-0.9 * u} y1={1 * u} x2={-0.75 * u} y2={0.65 * u} />
      {/* Optional neutral lead matching (2, 0) */}
      {hasNeutral && <line x1={0.95 * u} y1={0} x2={2 * u} y2={0} />}
      <circle r={0.95 * u} />
      <text
        x={0}
        y={0.18 * u}
        fontSize={0.44 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        {badge}
      </text>
    </g>
  );
}

function SyncMotorSymbol({ u, hasNeutral, badge }: { u: number; hasNeutral: boolean; badge: string }) {
  return (
    <g>
      {/* Stator 3-phase leads at (-2, -1/0/+1) */}
      <line x1={-2 * u} y1={-1 * u} x2={-0.9 * u} y2={-1 * u} />
      <line x1={-0.9 * u} y1={-1 * u} x2={-0.75 * u} y2={-0.65 * u} />
      <line x1={-2 * u} y1={0} x2={-0.95 * u} y2={0} />
      <line x1={-2 * u} y1={1 * u} x2={-0.9 * u} y2={1 * u} />
      <line x1={-0.9 * u} y1={1 * u} x2={-0.75 * u} y2={0.65 * u} />
      {/* Rotor field leads F+ / F- at (+2, -1/+1) */}
      <line x1={0.9 * u} y1={-1 * u} x2={2 * u} y2={-1 * u} />
      <line x1={0.75 * u} y1={-0.65 * u} x2={0.9 * u} y2={-1 * u} />
      <line x1={0.9 * u} y1={1 * u} x2={2 * u} y2={1 * u} />
      <line x1={0.75 * u} y1={0.65 * u} x2={0.9 * u} y2={1 * u} />
      {/* Optional neutral lead matching (2, 0) */}
      {hasNeutral && <line x1={0.95 * u} y1={0} x2={2 * u} y2={0} />}
      <circle r={0.95 * u} />
      <text
        x={0}
        y={0.18 * u}
        fontSize={0.42 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        {badge}
      </text>
    </g>
  );
}

function AvgInverterSymbol({ u }: { u: number }) {
  return (
    <g>
      {/* DC+ / DC- leads at (-2, ±1) */}
      <line x1={-2 * u} y1={-1 * u} x2={-1.1 * u} y2={-1 * u} />
      <line x1={-2 * u} y1={1 * u} x2={-1.1 * u} y2={1 * u} />
      {/* U / V / W leads at (+2, -1/0/+1) */}
      <line x1={1.1 * u} y1={-1 * u} x2={2 * u} y2={-1 * u} />
      <line x1={1.1 * u} y1={0} x2={2 * u} y2={0} />
      <line x1={1.1 * u} y1={1 * u} x2={2 * u} y2={1 * u} />
      <rect x={-1.1 * u} y={-1.4 * u} width={2.2 * u} height={2.8 * u} rx={2} fill="rgba(255,255,255,0.05)" />
      <line x1={-1.1 * u} y1={1.4 * u} x2={1.1 * u} y2={-1.4 * u} strokeWidth={1.1} opacity={0.6} />
      <text
        x={-0.55 * u}
        y={-0.45 * u}
        fontSize={0.46 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        =
      </text>
      <text
        x={0.5 * u}
        y={0.85 * u}
        fontSize={0.46 * u}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        3~
      </text>
    </g>
  );
}

function OpAmp({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={-1 * u} x2={-0.75 * u} y2={-1 * u} />
      <line x1={-0.75 * u} y1={-1 * u} x2={-0.75 * u} y2={-0.5 * u} />
      <line x1={-LEAD * u} y1={1 * u} x2={-0.75 * u} y2={1 * u} />
      <line x1={-0.75 * u} y1={1 * u} x2={-0.75 * u} y2={0.5 * u} />
      <line x1={0.75 * u} y1={0} x2={LEAD * u} y2={0} />
      <path d={`M ${-0.75 * u} ${-1.1 * u} L ${-0.75 * u} ${1.1 * u} L ${0.75 * u} 0 z`} fill="rgba(255,255,255,0.05)" />
      <text x={-0.55 * u} y={-0.3 * u} fontSize={0.52 * u} fill="currentColor" stroke="none" fontWeight="bold">
        +
      </text>
      <text x={-0.55 * u} y={0.62 * u} fontSize={0.52 * u} fill="currentColor" stroke="none" fontWeight="bold">
        −
      </text>
    </g>
  );
}

function ThermalResistor({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <rect x={-0.85 * u} y={-0.45 * u} width={1.7 * u} height={0.9 * u} rx={1} strokeDasharray="3 2" />
      <text x={0} y={0.14 * u} fontSize={0.38 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        Rth
      </text>
    </g>
  );
}

function ThermalCapacitor({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.25 * u} y2={0} />
      <line x1={0.25 * u} y1={0} x2={LEAD * u} y2={0} />
      <line x1={-0.25 * u} y1={-0.6 * u} x2={-0.25 * u} y2={0.6 * u} strokeDasharray="3 2" strokeWidth={2} />
      <line x1={0.25 * u} y1={-0.6 * u} x2={0.25 * u} y2={0.6 * u} strokeDasharray="3 2" strokeWidth={2} />
      <text x={0} y={-0.75 * u} fontSize={0.38 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        Cth
      </text>
    </g>
  );
}

function TemperatureSource({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <circle r={0.85 * u} strokeDasharray="4 2" />
      <text x={0} y={0.22 * u} fontSize={0.65 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        T
      </text>
    </g>
  );
}

function HeatFlowSource({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <circle r={0.85 * u} strokeDasharray="4 2" />
      <line x1={-0.45 * u} y1={0} x2={0.35 * u} y2={0} strokeWidth={1.6} />
      <path d={`M ${0.35 * u} 0 l ${-0.25 * u} ${-0.18 * u} l 0 ${0.36 * u} z`} fill="currentColor" />
      <text x={0} y={-0.35 * u} fontSize={0.34 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        Pth
      </text>
    </g>
  );
}

function AmbientSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={0} y2={0} />
      <circle cx={0} cy={0} r={0.65 * u} />
      <text x={0} y={0.12 * u} fontSize={0.32 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        amb
      </text>
    </g>
  );
}

function TerminalSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={0} y2={0} />
      <circle cx={0} cy={0} r={0.3 * u} fill="rgba(255,255,255,0.2)" />
    </g>
  );
}

/**
 * Renders a single-pin global ground terminal symbol (`LK_GLOBAL_TERMINAL=31`,
 * `REL_GLOBAL_TERMINAL=32`, `TH_GLOBAL_TERMINAL=50`) with its vertical stem
 * connecting at `(0, -LEAD * u)` and horizontal ground bars centered at `(0, 0)`.
 */
function GlobalTerminalSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={0} y1={-LEAD * u} x2={0} y2={0} />
      <line x1={-0.7 * u} y1={0} x2={0.7 * u} y2={0} strokeWidth={2} />
      <line x1={-0.45 * u} y1={0.25 * u} x2={0.45 * u} y2={0.25 * u} strokeWidth={1.6} />
      <line x1={-0.2 * u} y1={0.5 * u} x2={0.2 * u} y2={0.5 * u} strokeWidth={1.2} />
    </g>
  );
}

function ReluctanceSymbol({ u, type }: { u: number; type: number }) {
  const label = type === 26 ? 'MMF' : type === 25 ? 'L_rel' : 'Rm';
  return (
    <g>
      {leads(u)}
      <rect x={-0.8 * u} y={-0.5 * u} width={1.6 * u} height={1.0 * u} />
      <line x1={-0.8 * u} y1={-0.5 * u} x2={0.8 * u} y2={0.5 * u} />
      <text x={0} y={0.82 * u} fontSize={0.36 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        {label}
      </text>
    </g>
  );
}

function LISNSymbol({ u }: { u: number }) {
  return (
    <g>
      {leads(u)}
      <rect x={-0.85 * u} y={-0.5 * u} width={1.7 * u} height={1.0 * u} rx={2} />
      <text x={0} y={0.14 * u} fontSize={0.38 * u} fill="currentColor" stroke="none" textAnchor="middle" fontWeight="bold">
        LISN
      </text>
    </g>
  );
}

function GenericBox({
  u,
  family,
  type,
}: {
  u: number;
  family?: string;
  type: number;
}) {
  const label = family ? `${family}${type}` : `T${type}`;
  const boxW = Math.max(1.5 * u, (label.length * 0.24 + 0.5) * u);
  const boxH = 1.5 * u;
  const fs = Math.min(0.42 * u, (boxW - 0.2 * u) / (label.length * 0.65));

  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} />
      <rect x={-boxW / 2} y={-boxH / 2} width={boxW} height={boxH} rx={2} />
      <text
        x={0}
        y={fs * 0.35}
        fontSize={fs}
        fill="currentColor"
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        {label}
      </text>
    </g>
  );
}

// ========== CONTROL-domain symbols (green #4ade80) ==========

const CTRL_COLOR = '#4ade80';

function controlLeads(u: number, boxW: number = 1.5 * u) {
  return (
    <>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
    </>
  );
}

function VoltmeterSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={0.65 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <circle
        cx={0}
        cy={0}
        r={0.65 * u}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.08)"
      />
      <text
        x={0}
        y={0.24 * u}
        fontSize={0.68 * u}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        V
      </text>
    </g>
  );
}

function AmmeterSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={0.65 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <circle
        cx={0}
        cy={0}
        r={0.65 * u}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.08)"
      />
      <text
        x={0}
        y={0.24 * u}
        fontSize={0.68 * u}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        A
      </text>
    </g>
  );
}

function ScopeSymbol({
  u,
  inputCount = 1,
  inLabels = [],
}: {
  u: number;
  inputCount?: number;
  inLabels?: (string | undefined)[];
}) {
  // Anchored pin block, in lockstep with terminalPositions: channel 1 sits
  // on the component's anchor row, further channels extend downward (step
  // MULTI_PIN_STEP). The chassis is top-anchored too, so adding a channel
  // appends a pin + chassis row without moving anything above.
  const step = CANVAS_METRICS.MULTI_PIN_STEP;
  const span = (inputCount - 1) * step; // y-offset of the last pin
  const top = -0.9 * u;
  const bottom = (span + 0.9) * u;
  const bodyH = bottom - top;
  const midY = (top + bottom) / 2;

  return (
    <g>
      {/* Main Scope Chassis */}
      <rect
        x={-0.9 * u}
        y={top}
        width={1.8 * u}
        height={bodyH}
        rx={4}
        stroke={CTRL_COLOR}
        strokeWidth={1.6}
        fill="rgba(74,222,128,0.06)"
      />

      {/* Screen Area */}
      <rect
        x={-0.45 * u}
        y={top + 0.3 * u}
        width={1.15 * u}
        height={bodyH - 0.6 * u}
        rx={2}
        stroke={CTRL_COLOR}
        strokeWidth={1.0}
        strokeOpacity={0.6}
        fill="rgba(15,23,42,0.6)"
      />

      {/* Mini display waveform */}
      <path
        d={`M ${-0.35 * u} ${midY} Q ${-0.15 * u} ${midY - 0.35 * u} ${0.1 * u} ${midY} Q ${0.35 * u} ${midY + 0.35 * u} ${0.55 * u} ${midY}`}
        stroke={CTRL_COLOR}
        strokeWidth={1.2}
        fill="none"
      />

      {/* Channel Count badge if multi-channel */}
      {inputCount > 1 && (
        <text
          x={0.6 * u}
          y={top + 0.7 * u}
          fontSize={7}
          fill={CTRL_COLOR}
          stroke="none"
          fontWeight="bold"
          textAnchor="end"
          opacity={0.8}
        >
          {inputCount}CH
        </text>
      )}

      {/* Input pins and channel labels */}
      {Array.from({ length: inputCount }).map((_, i) => {
        const offset = i * step * u;
        const label = inLabels[i]?.trim();
        return (
          <g key={i}>
            <line
              x1={-LEAD * u}
              y1={offset}
              x2={-0.9 * u}
              y2={offset}
              stroke={CTRL_COLOR}
              strokeWidth={1.5}
            />
            <text
              x={-1.4 * u}
              y={offset - 2}
              fontSize={8.5}
              fill={CTRL_COLOR}
              stroke="none"
              fontWeight="bold"
              textAnchor="middle"
            >
              {i + 1}
            </text>
            {label && label !== SENTINEL_UNSET && (
              <text
                x={-LEAD * u - 2}
                y={offset + 3}
                fontSize={7.5}
                fill="var(--text-dim, #94a3b8)"
                stroke="none"
                textAnchor="end"
                fontFamily="monospace"
              >
                {label.length > 7 ? label.slice(0, 6) + '…' : label}
              </text>
            )}
          </g>
        );
      })}
    </g>
  );
}

function SignalSourceSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={0.75 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} />
      <rect x={-0.75 * u} y={-0.65 * u} width={1.5 * u} height={1.3 * u} rx={3}
            stroke={CTRL_COLOR} strokeWidth={1.5} fill="rgba(74,222,128,0.06)" />
      <path
        d={`M ${-0.45 * u} 0 Q ${-0.2 * u} ${-0.35 * u} 0 0 Q ${0.2 * u} ${0.35 * u} ${0.45 * u} 0`}
        stroke={CTRL_COLOR} strokeWidth={1.4} fill="none" />
    </g>
  );
}

function ConstantBlockSymbol({ u, valueText }: { u: number; valueText?: string }) {
  return (
    <g>
      <line x1={0.65 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-0.65 * u}
        y={-0.55 * u}
        width={1.3 * u}
        height={1.1 * u}
        rx={3}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={0}
        y={0.5}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        {valueText ?? 'k'}
      </text>
    </g>
  );
}

function GateSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.6 * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <path
        d={`M ${-0.6 * u} ${-0.6 * u} L ${-0.6 * u} ${0.6 * u} L ${0.6 * u} 0 z`}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.1)"
      />
      <text
        x={-0.12 * u}
        y={0.5}
        fontSize={10.5}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        G
      </text>
    </g>
  );
}

function GainTriangleSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-0.65 * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={0.65 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <path
        d={`M ${-0.65 * u} ${-0.65 * u} L ${-0.65 * u} ${0.65 * u} L ${0.65 * u} 0 z`}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={-0.18 * u}
        y={0.5}
        fontSize={10.5}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        k
      </text>
    </g>
  );
}

function ControlBlockLabel({ u, label }: { u: number; label: string }) {
  const boxW = Math.max(1.8 * u, (label.length * 0.4 + 0.6) * u);
  const boxH = 1.3 * u;
  const fontSize = Math.max(9.5, Math.min(11, (boxW - 4) / (label.length * 0.62)));
  return (
    <g>
      {controlLeads(u, boxW)}
      <rect
        x={-boxW / 2}
        y={-boxH / 2}
        width={boxW}
        height={boxH}
        rx={3}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={0}
        y={0.5}
        fontSize={fontSize}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        {label}
      </text>
    </g>
  );
}

function TwoInputControlSymbol({
  u,
  label,
  in0Label,
  in1Label,
}: {
  u: number;
  label: string;
  in0Label?: string;
  in1Label?: string;
}) {
  const maxPinLen = Math.max(in0Label?.length || 0, in1Label?.length || 0);
  const labelLen = label.length;
  const hasPins = maxPinLen > 0;
  // Box width: accommodate readable pin text and center operator
  const boxW = hasPins
    ? Math.min(3.2 * u, Math.max(2.4 * u, (maxPinLen * 0.45 + labelLen * 0.45 + 0.8) * u))
    : Math.max(1.6 * u, (labelLen * 0.45 + 0.7) * u);
  const boxH = 2.2 * u;
  const pinFs = Math.max(8.5, maxPinLen > 2 ? 8.5 : 9.5);
  const labelFs = Math.max(10, Math.min(13, hasPins ? 1.0 * u : 1.3 * u));
  const labelX = hasPins ? boxW * 0.18 : 0;

  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={-boxW / 2} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-boxW / 2}
        y={-0.6 * u}
        width={boxW}
        height={boxH}
        rx={3}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={labelX}
        y={0.5 * u}
        fontSize={labelFs}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        {label}
      </text>
      {in0Label && (
        <text
          x={-boxW / 2 + 3}
          y={0}
          fontSize={pinFs}
          fill={CTRL_COLOR}
          stroke="none"
          fontWeight="bold"
          textAnchor="start"
          dominantBaseline="middle"
        >
          {in0Label}
        </text>
      )}
      {in1Label && (
        <text
          x={-boxW / 2 + 3}
          y={1 * u}
          fontSize={pinFs}
          fill={CTRL_COLOR}
          stroke="none"
          fontWeight="bold"
          textAnchor="start"
          dominantBaseline="middle"
        >
          {in1Label}
        </text>
      )}
    </g>
  );
}

function DeadTimeSymbol({ u }: { u: number }) {
  const boxW = 1.8 * u;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={1 * u} x2={LEAD * u} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-boxW / 2}
        y={-0.6 * u}
        width={boxW}
        height={2.2 * u}
        rx={3}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={-0.18 * u}
        y={0.5 * u}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        DT
      </text>
      <text
        x={boxW / 2 - 3}
        y={0}
        fontSize={9}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="end"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        H
      </text>
      <text
        x={boxW / 2 - 3}
        y={1 * u}
        fontSize={9}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="end"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        L
      </text>
    </g>
  );
}

function TimeSourceSymbol({ u }: { u: number }) {
  return (
    <g>
      <line x1={0.75 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <circle cx={0} cy={0} r={0.75 * u} stroke={CTRL_COLOR} strokeWidth={1.5} fill="rgba(74,222,128,0.06)" />
      <text
        x={0}
        y={0.5}
        fontSize={12}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        t
      </text>
    </g>
  );
}

/** IEC 60617-12 / DIN EN 60617-12 European Standard XOR Gate (=1) */
function XorGateSymbol({ u }: { u: number }) {
  const boxW = 1.3 * u;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={-boxW / 2} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-boxW / 2}
        y={-0.55 * u}
        width={boxW}
        height={2.1 * u}
        rx={2}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={0}
        y={0.68 * u}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        =1
      </text>
    </g>
  );
}

function ComparatorSymbol({ u }: { u: number }) {
  const topY = -0.55 * u;
  const botY = 1.55 * u;
  const midY = 0.5 * u;
  const apexX = 0.65 * u;
  const baseX = -0.65 * u;
  const fs = Math.max(9, 0.9 * u);

  return (
    <g>
      {/* Symmetrical input leads along integer grid rows y=0 and y=1*u */}
      <line x1={-LEAD * u} y1={0} x2={baseX} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={baseX} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />

      {/* Symmetrical Isosceles Comparator Triangle: axis of symmetry at midY (0.5*u) */}
      <path
        d={`M ${baseX} ${topY} L ${baseX} ${botY} L ${apexX} ${midY} z`}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />

      {/* Symmetrical output lead stepped from apex at midY to integer terminal row y=0 */}
      <path
        d={`M ${apexX} ${midY} L ${1.1 * u} ${midY} L ${1.1 * u} 0 L ${LEAD * u} 0`}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="none"
      />

      {/* Crisp, legible input polarity labels (+ and −) */}
      <text
        x={baseX + 0.28 * u}
        y={0.12 * u}
        fontSize={fs}
        fill={CTRL_COLOR}
        stroke="none"
        fontWeight="bold"
        textAnchor="middle"
        dominantBaseline="middle"
      >
        +
      </text>
      <text
        x={baseX + 0.28 * u}
        y={0.88 * u}
        fontSize={fs}
        fill={CTRL_COLOR}
        stroke="none"
        fontWeight="bold"
        textAnchor="middle"
        dominantBaseline="middle"
      >
        −
      </text>
    </g>
  );
}

/** IEC 60617-12 / DIN EN 60617-12 European Standard AND Gate (&) */
function AndGateSymbol({ u }: { u: number }) {
  const boxW = 1.3 * u;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={-boxW / 2} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-boxW / 2}
        y={-0.55 * u}
        width={boxW}
        height={2.1 * u}
        rx={2}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={0}
        y={0.68 * u}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        &amp;
      </text>
    </g>
  );
}

/** IEC 60617-12 / DIN EN 60617-12 European Standard OR Gate (≥1) */
function OrGateSymbol({ u }: { u: number }) {
  const boxW = 1.3 * u;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={-boxW / 2} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={-boxW / 2} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={boxW / 2} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={-boxW / 2}
        y={-0.55 * u}
        width={boxW}
        height={2.1 * u}
        rx={2}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={0}
        y={0.68 * u}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        fontWeight="bold"
      >
        ≥1
      </text>
    </g>
  );
}

/** IEC 60617-12 / DIN EN 60617-12 European Standard NOT Gate (1 with inversion bubble) */
function NotGateSymbol({ u }: { u: number }) {
  const boxW = 1.1 * u;
  const leftX = -boxW / 2;
  const rightX = boxW / 2;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={leftX} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <rect
        x={leftX}
        y={-0.55 * u}
        width={boxW}
        height={1.1 * u}
        rx={2}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      <text
        x={-0.08 * u}
        y={0.5}
        fontSize={11}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        1
      </text>
      {/* Inversion circle at output */}
      <circle
        cx={rightX + 0.1 * u}
        cy={0}
        r={0.1 * u}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(15,23,42,0.9)"
      />
      <line x1={rightX + 0.2 * u} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
    </g>
  );
}

function MuxSymbol({ u }: { u: number }) {
  const boxW = 2.0 * u;
  const leftX = -boxW / 2;
  const rightX = boxW / 2;
  return (
    <g>
      <line x1={-LEAD * u} y1={0} x2={leftX} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={1 * u} x2={leftX} y2={1 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={-LEAD * u} y1={2 * u} x2={leftX} y2={2 * u} stroke={CTRL_COLOR} strokeWidth={1.5} />
      <line x1={rightX} y1={0} x2={LEAD * u} y2={0} stroke={CTRL_COLOR} strokeWidth={1.5} />
      {/* Multiplexer trapezoid / function block */}
      <path
        d={`M ${leftX} ${-0.55 * u} L ${rightX} ${-0.55 * u} L ${rightX} ${0.65 * u} L ${leftX} ${2.55 * u} z`}
        stroke={CTRL_COLOR}
        strokeWidth={1.5}
        fill="rgba(74,222,128,0.06)"
      />
      {/* Pin function labels - bold, crisp 8.5px-9px */}
      <text
        x={leftX + 3}
        y={0}
        fontSize={8.5}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="start"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        sel
      </text>
      <text
        x={leftX + 3}
        y={1 * u}
        fontSize={9}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="start"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        0
      </text>
      <text
        x={leftX + 3}
        y={2 * u}
        fontSize={9}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="start"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        1
      </text>
      <text
        x={rightX - 3}
        y={0}
        fontSize={9}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="end"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        y
      </text>
      <text
        x={-0.1 * u}
        y={1.05 * u}
        fontSize={10.5}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
        fontWeight="bold"
      >
        MUX
      </text>
    </g>
  );
}

function truncateBlockPinLabel(raw: string, maxChars: number): string {
  if (raw.length <= maxChars) return raw;
  return `${raw.slice(0, Math.max(1, maxChars - 1))}…`;
}

function ScriptFunctionBlockSymbol({
  u,
  inCount = 1,
  outCount = 1,
  label = 'f(x)',
  inLabels,
  outLabels,
  halfWidthUnits = TWO_PORT_DIST,
  triggerPins,
  timingBadge,
  showPinIndices = false,
}: {
  u: number;
  inCount?: number;
  outCount?: number;
  label?: string;
  inLabels?: string[];
  outLabels?: string[];
  halfWidthUnits?: number;
  triggerPins?: Set<number>;
  timingBadge?: string | null;
  showPinIndices?: boolean;
}) {
  // Anchored unit-step pin block, in lockstep with terminalPositions and
  // the simulation core's terminal grid: input i on row i, output j on row
  // j, first pin on the component's anchor row, the block grows downward.
  const step = SCRIPT_PIN_STEP;
  const maxPins = Math.max(inCount, outCount, 1);
  const span = (maxPins - 1) * step;
  // Multi-pin blocks or blocks with a timing badge reserve a top header strip
  // so pin names never overlap the title or schedule pill.
  const hasHeaderBar = maxPins >= 2 || Boolean(timingBadge);
  const headerBottom = -0.5 * u;
  const top = hasHeaderBar ? -1.35 * u : -0.8 * u;
  const bottom = hasHeaderBar ? (span + 0.75) * u : (span + 0.8) * u;
  const boxH = Math.max(1.8 * u, bottom - top);
  const midY = (top + bottom) / 2;

  const hasLeftPins = inCount > 1 || Boolean(inLabels && inLabels.some(Boolean));
  const hasRightPins = outCount > 1 || Boolean(outLabels && outLabels.some(Boolean));
  const baseMaxChars = halfWidthUnits <= 2 ? 4 : Math.round((halfWidthUnits - 1) * 4);
  const maxPinChars = hasLeftPins && hasRightPins ? baseMaxChars : baseMaxChars + 3;

  const displayInLabels = Array.from({ length: inCount }, (_, i) => {
    const raw = inLabels?.[i] || (inCount > 1 ? `x${i}` : '');
    return raw ? truncateBlockPinLabel(raw, maxPinChars) : '';
  });
  const displayOutLabels = Array.from({ length: outCount }, (_, j) => {
    const raw = outLabels?.[j] || (outCount > 1 ? `y${j}` : '');
    return raw ? truncateBlockPinLabel(raw, maxPinChars) : '';
  });

  const maxInLabelLen = Math.max(0, ...displayInLabels.map((l) => l.length));
  const maxOutLabelLen = Math.max(0, ...displayOutLabels.map((l) => l.length));
  const headerText = timingBadge ? `${label} · ${timingBadge}` : label;
  const labelLen = headerText.length;

  // Box width stays strictly inside terminal pin distance (±halfWidthUnits * u)
  // leaving visible stub leads on both sides.
  const maxBoxW = (halfWidthUnits * 2 - 0.7) * u;
  const minBoxW = Math.max(2.7 * u, (halfWidthUnits * 2 - 1.3) * u);
  const pinSpace = (maxInLabelLen + maxOutLabelLen) * 0.44 * u;
  const labelSpace = (labelLen * 0.36 + 0.8) * u;
  const boxW = Math.min(maxBoxW, Math.max(minBoxW, pinSpace + 0.9 * u, labelSpace));

  // Header/center label font size
  const maxLabelW = boxW - 0.3 * u;
  const labelFontSize = hasHeaderBar
    ? Math.max(7.5, Math.min(10.5, maxLabelW / Math.max(1, labelLen * 0.62)))
    : Math.max(10, Math.min(13, maxLabelW / Math.max(1, labelLen * 0.65)));
  const pinFs = Math.max(7.5, Math.min(9.5, (maxInLabelLen > 5 || maxOutLabelLen > 5) ? 8 : 8.5));

  return (
    <g className="symbol-control-script">
      {/* Input leads connecting from terminal at -halfWidthUnits*u to box chassis */}
      {Array.from({ length: inCount }).map((_, i) => {
        const yOffset = i * step * u;
        return (
          <line
            key={`in-lead-${i}`}
            x1={-halfWidthUnits * u}
            y1={yOffset}
            x2={-boxW / 2}
            y2={yOffset}
            stroke={CTRL_COLOR}
            strokeWidth={1.5}
          />
        );
      })}

      {/* Output leads connecting from box chassis to terminal at +halfWidthUnits*u */}
      {Array.from({ length: outCount }).map((_, j) => {
        const yOffset = j * step * u;
        return (
          <line
            key={`out-lead-${j}`}
            x1={boxW / 2}
            y1={yOffset}
            x2={halfWidthUnits * u}
            y2={yOffset}
            stroke={CTRL_COLOR}
            strokeWidth={1.5}
          />
        );
      })}

      {/* Main Function Chassis */}
      <rect
        x={-boxW / 2}
        y={top}
        width={boxW}
        height={boxH}
        rx={4}
        stroke={CTRL_COLOR}
        strokeWidth={1.6}
        fill="rgba(74,222,128,0.08)"
      />

      {hasHeaderBar && (
        <line
          x1={-boxW / 2}
          y1={headerBottom}
          x2={boxW / 2}
          y2={headerBottom}
          stroke={CTRL_COLOR}
          strokeOpacity={0.45}
          strokeWidth={1}
        />
      )}

      {/* Badge label + compact timing pill */}
      <text
        x={0}
        y={hasHeaderBar ? (top + headerBottom) / 2 : midY}
        fontSize={labelFontSize}
        fontFamily="monospace"
        fontWeight="bold"
        fontStyle={label === 'f(x)' && !timingBadge ? 'italic' : 'normal'}
        fill={CTRL_COLOR}
        stroke="none"
        textAnchor="middle"
        dominantBaseline="middle"
      >
        {headerText}
      </text>

      {/* Clock-edge chevrons on wired trigger input pins */}
      {triggerPins &&
        Array.from(triggerPins).map((pinIdx) => {
          if (pinIdx < 0 || pinIdx >= inCount) return null;
          const yOffset = pinIdx * step * u;
          const cx = -boxW / 2;
          return (
            <polyline
              key={`trig-chevron-${pinIdx}`}
              points={`${cx},${yOffset - 0.22 * u} ${cx + 0.26 * u},${yOffset} ${cx},${yOffset + 0.22 * u}`}
              fill="none"
              stroke={CTRL_COLOR}
              strokeWidth={1.4}
            />
          );
        })}

      {/* Pin function labels displayed right next to terminals inside the chassis */}
      {displayInLabels.map((pinName, i) => {
        if (!pinName) return null;
        const yOffset = i * step * u;
        const isTrig = triggerPins?.has(i);
        return (
          <text
            key={`in-label-${i}`}
            x={-boxW / 2 + (isTrig ? 0.34 * u : 4)}
            y={yOffset}
            fontSize={pinFs}
            fontFamily="monospace"
            fill="rgba(74,222,128,0.95)"
            stroke="none"
            textAnchor="start"
            dominantBaseline="middle"
            fontWeight="bold"
          >
            {pinName}
          </text>
        );
      })}

      {displayOutLabels.map((pinName, j) => {
        if (!pinName) return null;
        const yOffset = j * step * u;
        return (
          <text
            key={`out-label-${j}`}
            x={boxW / 2 - 4}
            y={yOffset}
            fontSize={pinFs}
            fontFamily="monospace"
            fill="rgba(74,222,128,0.95)"
            stroke="none"
            textAnchor="end"
            dominantBaseline="middle"
            fontWeight="bold"
          >
            {pinName}
          </text>
        );
      })}

      {/* Optional pin index badges (x0, x1... / y0, y1...) shown above stub leads when toggled or selected,
          omitted when the inside label is already the same x{i}/y{j} fallback */}
      {showPinIndices &&
        Array.from({ length: inCount }, (_, i) => {
          const pinCode = `x${i}`;
          if (displayInLabels[i] === pinCode) return null;
          const yOffset = i * step * u;
          const stubMidX = (-halfWidthUnits * u - boxW / 2) / 2;
          return (
            <text
              key={`in-idx-${i}`}
              x={stubMidX}
              y={yOffset - 0.34 * u}
              fontSize={Math.max(6.5, Math.min(8, u * 0.48))}
              fontFamily="monospace"
              fontWeight="600"
              fill="#38bdf8"
              stroke="none"
              textAnchor="middle"
              dominantBaseline="auto"
            >
              {pinCode}
            </text>
          );
        })}
      {showPinIndices &&
        Array.from({ length: outCount }, (_, j) => {
          const pinCode = `y${j}`;
          if (displayOutLabels[j] === pinCode) return null;
          const yOffset = j * step * u;
          const stubMidX = (halfWidthUnits * u + boxW / 2) / 2;
          return (
            <text
              key={`out-idx-${j}`}
              x={stubMidX}
              y={yOffset - 0.34 * u}
              fontSize={Math.max(6.5, Math.min(8, u * 0.48))}
              fontFamily="monospace"
              fontWeight="600"
              fill="#38bdf8"
              stroke="none"
              textAnchor="middle"
              dominantBaseline="auto"
            >
              {pinCode}
            </text>
          );
        })}
    </g>
  );
}

