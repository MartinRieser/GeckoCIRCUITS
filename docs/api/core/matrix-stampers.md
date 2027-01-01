---
title: Matrix Stampers API
---

# Matrix Stampers API

Package: `gecko.core.circuit.matrix`

MNA (Modified Nodal Analysis) matrix stamping strategies for circuit simulation. Each component type has a stamper that knows how to contribute to the system matrices.

## Overview

The MNA equation is: **A * x = b**

- **A** - admittance/conductance matrix
- **x** - vector of unknowns (node voltages, branch currents)
- **b** - source/excitation vector

Each component type stamps its contribution differently into A and b.

---

## IMatrixStamper

Strategy interface for stamping component contributions into MNA matrices.

### Methods

#### `stampMatrixA`

```java
void stampMatrixA(MatrixAccumulator a, int nodeX, int nodeY, int nodeZ,
                  double[] parameter, double dt);
```

Stamps the component's contribution into the A matrix accumulator (conductance/admittance).

**Example (resistor R between nodes x and y):**

- `a.add(x, x, 1/R)`
- `a.add(y, y, 1/R)`
- `a.add(x, y, -1/R)`
- `a.add(y, x, -1/R)`

**Parameters:**

| Parameter | Description |
|-----------|-------------|
| `a` | The `MatrixAccumulator` to stamp into |
| `nodeX` | First node index |
| `nodeY` | Second node index |
| `nodeZ` | Auxiliary node index (for voltage sources, inductors) |
| `parameter` | Component parameters array |
| `dt` | Time step size |

#### `stampVectorB`

```java
void stampVectorB(double[] b, int nodeX, int nodeY, int nodeZ,
                  double[] parameter, double dt, double time,
                  double[] previousValues);
```

Stamps the component's contribution into the b vector (sources).

**Example (current source I from node x to y):**

- `b[x] -= I`
- `b[y] += I`

#### `calculateCurrent`

```java
double calculateCurrent(double nodeVoltageX, double nodeVoltageY,
                        double[] parameter, double dt, double previousCurrent);
```

Calculates the component current after matrix solution.

#### `getAdmittanceWeight`

```java
double getAdmittanceWeight(double parameterValue, double dt);
```

Gets the admittance weight factor (e.g., `1/R` for resistor, `C/dt` for capacitor).

---

## IStatefulStamper

Extension of `IMatrixStamper` for components that maintain internal state across time steps (e.g., inductors, capacitors with history).

---

## StamperRegistry

Registry that maps circuit component types to their matrix stamper implementations. Implements the Strategy pattern for MNA matrix stamping.

```java
StamperRegistry registry = StamperRegistry.createDefault();
IMatrixStamper stamper = registry.getStamper(CircuitTypCore.LK_R);
stamper.stampMatrixA(a, nodeX, nodeY, nodeZ, params, dt);
```

### Methods

| Method | Returns | Description |
|--------|---------|-------------|
| `createDefault()` | `StamperRegistry` | Factory with all standard stampers |
| `getStamper(type)` | `IMatrixStamper` | Get stamper for component type |
| `register(type, stamper)` | `void` | Register custom stamper |
| `getSupportedTypes()` | `Set<CircuitTypCore>` | All registered types |
| `hasStamper(type)` | `boolean` | Check if type is registered |

---

## Built-in Stamper Implementations

| Class | Component | A-matrix Pattern |
|-------|-----------|-----------------|
| `ResistorStamper` | Resistor | `1/R` conductance |
| `CapacitorStamper` | Capacitor | `C/dt` companion model |
| `InductorStamper` | Inductor | `dt/L` companion model |
| `VoltageSourceStamper` | Voltage source | Branch equation row |
| `CurrentSourceStamper` | Current source | b-vector only |
| `DiodeStamper` | Diode | Piecewise-linear model |
| `MOSFETStamper` | MOSFET | Switch + on-resistance |
| `IGBTStamper` | IGBT | Switch + saturation voltage |
| `ThyristorStamper` | Thyristor | Latching switch model |
| `IdealSwitchStamper` | Ideal switch | Zero/infinite impedance |
| `NonlinearReluctanceStamper` | Nonlinear saturating reluctance (`NONLIN_REL`, type 52) | Newton-Raphson tangent permeance (`1/P_diff`) + companion flux offset |

`StamperRegistry.createDefault()` also maps `TH_AMBIENT` (48) to `VoltageSourceStamper`, `TH_PvCHIP` (41) to `CurrentSourceStamper`, and `REL_INDUCTOR` (25) to `InductorStamper`. Macro-expanded components (`TH_MODUL` [42], `LK_OPV1` [22], `LK_LISN` [13], `LK_BJT` [33], `LK_TRANS` [23]) are expanded into primitive MNA branches in `NetlistBuilder`.

---

## SolverContext

Configuration context for the simulation solver, specifying which integration method to use.

| Solver | Constant | Description |
|--------|----------|-------------|
| Backward Euler | `SOLVER_BE` | First-order implicit, unconditionally stable |
| Trapezoidal | `SOLVER_TRZ` | Second-order, may exhibit numerical oscillation |
| Gear-Shichman | `SOLVER_GS` | Multi-step BDF2 with variable-step ratio scaling (`r = dt_n / dt_{n-1}`), good for stiff circuits |
| TR-BDF2 | `SOLVER_TRBDF2` | L-stable second-order Bank et al. (1985) composite method (TRZ stage `gamma = 2 - sqrt(2)` followed by BDF2 stage `1 - gamma`) |

## Related

- [Simulation Engine](simulation.md)
- [Control Calculators](calculators.md)
