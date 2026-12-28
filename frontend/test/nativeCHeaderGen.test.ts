import { describe, expect, it } from 'vitest';
import { generateNativeCHeader } from '../src/model/nativeCHeaderGen';
import { syncHeaderPathExtension } from '../src/model/controlBlockConfig';

describe('NativeC header & bridge generator', () => {
  it('generates deterministic C99 single-header bridges defaulting to float with double option', () => {
    const res = generateNativeCHeader({
      blockName: 'foc_ctrl',
      inputLabels: ['ia-m', 'ia-m', '', 'adc_trig'],
      outputLabels: ['d_u', 'd_v', 'd_w'],
      execMode: 2,
      slowTaskMode: 1,
    });
    expect(res.headerFilename).toBe('foc_ctrl_gecko.h');
    expect(res.skeletonFilename).toBe('foc_ctrl.c');
    expect(res.language).toBe('c');
    expect(res.scalarType).toBe('float');
    expect(res.headerCode).toContain('#ifndef FOC_CTRL_GECKO_H');
    expect(res.headerCode).toContain('#define GECKO_NUM_INPUTS  4');
    expect(res.headerCode).toContain('#define GECKO_NUM_OUTPUTS 3');
    expect(res.headerCode).toContain('GECKO_IN_IA_M');
    expect(res.headerCode).toContain('GECKO_IN_IA_M_1');
    expect(res.headerCode).toContain('GECKO_IN_PIN2');
    expect(res.headerCode).toContain('#define GECKO_TRIGGER_IN_INDEX       (GECKO_NUM_INPUTS - 1)');
    expect(res.headerCode).toContain('typedef float FocCtrlReal;');
    expect(res.headerCode).toContain('float d_u;');
    expect(res.headerCode).toContain('} FocCtrlInputs;');
    expect(res.headerCode).toContain('} FocCtrlOutputs;');
    expect(res.headerCode).toContain('#ifdef GECKO_IMPLEMENT_BRIDGE');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_task_slow_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_task_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_slow_step(');
    expect(res.headerCode).toContain('GECKO_EXPORT void gecko_step(');
    expect(res.headerCode).toContain('(float)(xIN[0])');
    expect(res.headerCode).toContain('(double)(out->d_u)');
    expect(res.cSkeletonCode).toContain('#define GECKO_IMPLEMENT_BRIDGE');
    expect(res.cSkeletonCode).toContain('void slow_step(const FocCtrlInputs*');
    expect(res.cSkeletonCode).toContain('void step(const FocCtrlInputs*');
    expect(res.cSkeletonCode).toContain('float t, float dt)');

    const cDouble = generateNativeCHeader({
      blockName: 'foc_ctrl',
      inputLabels: ['ia'],
      outputLabels: ['d_u'],
      execMode: 0,
      slowTaskMode: 0,
      scalarType: 'double',
    });
    expect(cDouble.scalarType).toBe('double');
    expect(cDouble.headerCode).toContain('typedef double FocCtrlReal;');
    expect(cDouble.headerCode).toContain('double ia;');
    expect(cDouble.cSkeletonCode).toContain('double t, double dt)');
  });

  it('generates portable C++20 header and ABI bridge defaulting to float with double option', () => {
    const cppFloat = generateNativeCHeader({
      blockName: 'CTRL_MCU',
      inputLabels: ['v_dc', 'i_u'],
      outputLabels: ['d_u_pct', 'pwm_mode'],
      execMode: 1,
      slowTaskMode: 1,
      language: 'cpp',
    });
    expect(cppFloat.language).toBe('cpp');
    expect(cppFloat.scalarType).toBe('float');
    expect(cppFloat.headerFilename).toBe('ctrl_mcu_gecko.hpp');
    expect(cppFloat.skeletonFilename).toBe('ctrl_mcu_exports.cpp');
    expect(cppFloat.headerGuard).toBe('CTRL_MCU_GECKO_HPP');
    expect(cppFloat.headerCode).not.toContain('gecko_c_block.h');
    expect(cppFloat.headerCode).toContain('namespace ctrl_mcu {');
    expect(cppFloat.headerCode).toContain('using Real = float;');
    expect(cppFloat.headerCode).toContain('static_assert(sizeof(Real) == 4');
    expect(cppFloat.headerCode).toContain('inline constexpr int kInVDc = 0;');
    expect(cppFloat.headerCode).toContain('inline constexpr int kOutPwmMode = 1;');
    expect(cppFloat.headerCode).toContain('class Controller final');
    expect(cppFloat.headerCode).toContain('Real v_dc{};');
    expect(cppFloat.headerCode).toContain('Real d_u_pct{};');
    expect(cppFloat.cSkeletonCode).toContain('#include "gecko_c_block.h"');
    expect(cppFloat.cSkeletonCode).toContain('#include "ctrl_mcu_gecko.hpp"');
    expect(cppFloat.cSkeletonCode).toContain('constinit ctrl_mcu::Controller g_controller{};');
    expect(cppFloat.cSkeletonCode).toContain('std::is_trivially_destructible_v<ctrl_mcu::Controller>');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT int gecko_param_count(void)');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT const char* gecko_param_name(int index)');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT int gecko_param_set(const char* name, double value)');
    expect(cppFloat.cSkeletonCode).toContain('constexpr double kRealMax');
    expect(cppFloat.cSkeletonCode).toContain('#if defined(__cpp_exceptions)');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT void gecko_task_slow_step(');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT void gecko_task_step(');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT void gecko_slow_step(');
    expect(cppFloat.cSkeletonCode).toContain('GECKO_EXPORT void gecko_step(');

    const cppDouble = generateNativeCHeader({
      blockName: 'CTRL_MCU',
      inputLabels: ['v_dc'],
      outputLabels: ['d_u_pct'],
      execMode: 0,
      slowTaskMode: 0,
      language: 'cpp',
      scalarType: 'double',
    });
    expect(cppDouble.scalarType).toBe('double');
    expect(cppDouble.headerCode).toContain('using Real = double;');
    expect(cppDouble.headerCode).toContain('static_assert(sizeof(Real) == 8');
    expect(cppDouble.cSkeletonCode).not.toContain('kRealMax');
  });

  it('deduplicates colliding macro bases and sanitizes leading digits', () => {
    const res = generateNativeCHeader({
      blockName: '1st_ctrl',
      inputLabels: ['x_2', 'x', 'x'],
      outputLabels: ['y'],
      execMode: 0,
      slowTaskMode: 0,
    });
    expect(res.headerGuard).toMatch(/^[A-Z_][A-Z0-9_]*$/);
    expect(res.headerFilename).toMatch(/^[a-z_][a-z0-9_]*\.h$/);
    const inMacros = [...res.headerCode.matchAll(/#define (GECKO_IN_[A-Z0-9_]+)/g)].map((m) => m[1]);
    expect(inMacros).toHaveLength(3);
    expect(new Set(inMacros).size).toBe(3);
  });

  it('escapes C/C++ keywords, reserves Controller hook names, and handles empty C++ blocks', () => {
    const keywordCfg = {
      inputPins: [],
      outputPins: [],
      tasks: [
        {
          name: 'delete',
          triggerMode: 'EVERY_STEP' as const,
          freqHz: 0,
          phaseOffsetSec: 0,
          triggerPin: 0,
          triggerSignal: '',
          edgeMode: 'RISING' as const,
          threshold: 0.5,
          pwmBlock: '',
          pwmEvent: 'VALLEY' as const,
          pwmPhase: 0,
          divider: 1,
          parentTask: '',
          pipelineDelay: 0,
          code: '',
        },
        {
          name: 'reset_state',
          triggerMode: 'EVERY_STEP' as const,
          freqHz: 0,
          phaseOffsetSec: 0,
          triggerPin: 0,
          triggerSignal: '',
          edgeMode: 'RISING' as const,
          threshold: 0.5,
          pwmBlock: '',
          pwmEvent: 'VALLEY' as const,
          pwmPhase: 0,
          divider: 1,
          parentTask: '',
          pipelineDelay: 0,
          code: '',
        },
        {
          name: 'set_parameter',
          triggerMode: 'EVERY_STEP' as const,
          freqHz: 0,
          phaseOffsetSec: 0,
          triggerPin: 0,
          triggerSignal: '',
          edgeMode: 'RISING' as const,
          threshold: 0.5,
          pwmBlock: '',
          pwmEvent: 'VALLEY' as const,
          pwmPhase: 0,
          divider: 1,
          parentTask: '',
          pipelineDelay: 0,
          code: '',
        },
        {
          name: 'parameter_count',
          triggerMode: 'EVERY_STEP' as const,
          freqHz: 0,
          phaseOffsetSec: 0,
          triggerPin: 0,
          triggerSignal: '',
          edgeMode: 'RISING' as const,
          threshold: 0.5,
          pwmBlock: '',
          pwmEvent: 'VALLEY' as const,
          pwmPhase: 0,
          divider: 1,
          parentTask: '',
          pipelineDelay: 0,
          code: '',
        },
      ],
      boxHalfWidth: 0,
      headerPath: '',
      headerAutoSync: false,
      headerLanguage: 'cpp' as const,
      headerScalarType: 'double' as const,
    };

    // Inherits headerLanguage ('cpp') and headerScalarType ('double') from blockConfig
    const cppKw = generateNativeCHeader({
      blockName: 'int',
      inputLabels: ['new', 'class'],
      outputLabels: ['delete'],
      execMode: 0,
      slowTaskMode: 0,
      blockConfig: keywordCfg,
    });
    expect(cppKw.language).toBe('cpp');
    expect(cppKw.scalarType).toBe('double');
    expect(cppKw.headerCode).toContain('namespace int_ {');
    expect(cppKw.headerCode).toContain('Real new_{};');
    expect(cppKw.headerCode).toContain('Real class_{};');
    expect(cppKw.headerCode).toContain('Real delete_{};');
    expect(cppKw.headerCode).toContain('void delete_(const Inputs& in, Outputs& out, Real t, Real dt) noexcept');
    expect(cppKw.headerCode).toContain('void reset_state_(const Inputs& in, Outputs& out, Real t, Real dt) noexcept');
    expect(cppKw.headerCode).toContain('void set_parameter_(const Inputs& in, Outputs& out, Real t, Real dt) noexcept');
    expect(cppKw.headerCode).toContain('void parameter_count_(const Inputs& in, Outputs& out, Real t, Real dt) noexcept');
    // Exported symbols keep unescaped task stems to match ControlTaskScheduler lookup
    expect(cppKw.cSkeletonCode).toContain('GECKO_EXPORT void gecko_task_delete(');
    expect(cppKw.cSkeletonCode).toContain('g_controller.delete_(');
    expect(cppKw.cSkeletonCode).toContain('GECKO_EXPORT void gecko_task_reset_state(');
    expect(cppKw.cSkeletonCode).toContain('g_controller.reset_state_(');

    const cKw = generateNativeCHeader({
      blockName: 'int',
      inputLabels: ['new', 'class'],
      outputLabels: ['delete'],
      execMode: 0,
      slowTaskMode: 0,
      blockConfig: { ...keywordCfg, headerLanguage: 'c', headerScalarType: 'float' },
    });
    expect(cKw.headerCode).toContain('float new_;');
    expect(cKw.headerCode).toContain('float class_;');
    expect(cKw.headerCode).toContain('float delete_;');
    expect(cKw.headerCode).toContain('void delete_(const IntInputs* in, IntOutputs* out, float t, float dt);');
    expect(cKw.headerCode).toContain('GECKO_EXPORT void gecko_task_delete(');

    const cppEmpty = generateNativeCHeader({
      blockName: 'empty_blk',
      inputLabels: [],
      outputLabels: [],
      execMode: 0,
      slowTaskMode: 0,
      language: 'cpp',
      scalarType: 'float',
    });
    expect(cppEmpty.cSkeletonCode).toContain('(void)xIN; (void)n_in;');
    expect(cppEmpty.cSkeletonCode).toContain('(void)yOUT; (void)n_out;');
    expect(cppEmpty.cSkeletonCode).toContain('(void)yOUT; (void)n_out; (void)out;');
  });

  it('syncHeaderPathExtension updates .h/.hpp extensions while keeping blank or custom paths', () => {
    expect(syncHeaderPathExtension('src/ctrl_gecko.h', 'cpp')).toBe('src/ctrl_gecko.hpp');
    expect(syncHeaderPathExtension('ctrl_gecko.hpp', 'c')).toBe('ctrl_gecko.h');
    expect(syncHeaderPathExtension('ctrl_gecko.hxx', 'c')).toBe('ctrl_gecko.h');
    expect(syncHeaderPathExtension('', 'cpp')).toBe('');
    expect(syncHeaderPathExtension('src/custom_bridge.inc', 'cpp')).toBe('src/custom_bridge.inc');
  });
});
