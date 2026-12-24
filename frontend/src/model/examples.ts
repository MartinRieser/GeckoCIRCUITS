/**
 * Built-in educational circuit examples and blank template in .ipes ASCII format.
 * Enables 1-click exploration and immediate simulation with zero component collisions
 * and cleanly routed measurement probes.
 */

export interface CircuitExample {
  id: string;
  name: string;
  category: string;
  description: string;
  content: string;
}

export { BLANK_CIRCUIT_IPES } from './blankCircuit';

export const BUCK_CONVERTER_IPES = `verbindungCONTROL (0)
<Verbindung>
label NIX_NIX_NIX
x[] 8 12 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label NIX_NIX_NIX
x[] 8 10 10 12 
y[] 33 33 29 29 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (2)
<Verbindung>
label NIX_NIX_NIX
x[] 20 22 22 24 
y[] 24 24 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (3)
<Verbindung>
label NIX_NIX_NIX
x[] 16 18 18 24 
y[] 28 28 29 29 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (4)
<Verbindung>
label NIX_NIX_NIX
x[] 28 32 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (5)
<Verbindung>
label NIX_NIX_NIX
x[] 36 42 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (6)
<Verbindung>
label NIX_NIX_NIX
x[] 46 50 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (7)
<Verbindung>
label NIX_NIX_NIX
x[] 54 60 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (8)
<Verbindung>
label NIX_NIX_NIX
x[] 56 56 60 
y[] 33 29 29 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (9)
<Verbindung>
label NIX_NIX_NIX
x[] 64 68 
y[] 28 28 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (10)
<Verbindung>
label NIX_NIX_NIX
x[] 8 12 
y[] 38 38 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (11)
<Verbindung>
label NIX_NIX_NIX
x[] 8 10 10 12 
y[] 43 43 39 39 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (12)
<Verbindung>
label NIX_NIX_NIX
x[] 20 22 22 24 
y[] 34 34 38 38 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (13)
<Verbindung>
label NIX_NIX_NIX
x[] 16 18 18 24 
y[] 38 38 39 39 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (14)
<Verbindung>
label NIX_NIX_NIX
x[] 28 40 40 42 
y[] 38 38 29 29 
enabledShorted 1
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label in_dc
x[] 6 6 
y[] 8 10 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (17)
<Verbindung>
label in_tot
x[] 6 14 
y[] 4 4 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (18)
<Verbindung>
label sw_node
x[] 18 22 26 
y[] 4 4 4 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (19)
<Verbindung>
label sw_node
x[] 22 22 
y[] 4 9 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (20)
<Verbindung>
label out
x[] 30 36 44 
y[] 4 4 4 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (21)
<Verbindung>
label out
x[] 36 36 
y[] 4 9 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (22)
<Verbindung>
label out
x[] 44 44 
y[] 4 9 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (23)
<Verbindung>
label 0
x[] 6 6 22 36 44 
y[] 14 18 18 18 18 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (24)
<Verbindung>
label 0
x[] 22 22 
y[] 13 18 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (25)
<Verbindung>
label 0
x[] 36 36 
y[] 13 18 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (26)
<Verbindung>
label 0
x[] 44 44 
y[] 13 18 
enabledShorted 1
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

e (27)
<ElementLK>
labelAnfangsKnoten[] /in_tot
labelEndKnoten[] /in_dc
enabledShorted 1
parentSheetIdentifier 0
typ 4
uniqueObjectIdentifier 100
x 6
y 6
parameter[] 402.0 5.0 50.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 5.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog V_AC

<\\ElementLK>

e (28)
<ElementLK>
labelAnfangsKnoten[] /in_dc
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 4
uniqueObjectIdentifier 101
x 6
y 12
parameter[] 401.0 50.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog V_DC

<\\ElementLK>

e (29)
<ElementLK>
labelAnfangsKnoten[] /in_tot
labelEndKnoten[] /sw_node
enabledShorted 1
parentSheetIdentifier 0
typ 7
uniqueObjectIdentifier 102
x 16
y 4
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 502
idStringDialog SW1

<\\ElementLK>

e (30)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw_node
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 103
x 22
y 11
parameter[] 1.0E7 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 501
idStringDialog D1

<\\ElementLK>

e (31)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /out
enabledShorted 1
parentSheetIdentifier 0
typ 2
uniqueObjectIdentifier 104
x 28
y 4
parameter[] 0.001 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 502
idStringDialog L1

<\\ElementLK>

e (32)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 3
uniqueObjectIdentifier 105
x 36
y 11
parameter[] 1.0E-4 0.0 0.0 0.0 0.0 0.0 1.0E-4 1.0E-4 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog C1

<\\ElementLK>

e (33)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 1
uniqueObjectIdentifier 106
x 44
y 11
parameter[] 5.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog R_LOAD

<\\ElementLK>

e (34)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 31
uniqueObjectIdentifier 107
x 6
y 20
parameter[] 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog GND

<\\ElementLK>

c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_out
enabledShorted 1
parentSheetIdentifier 0
typ 1001
uniqueObjectIdentifier 2001
coupledReferenceID[] 106 
x 6
y 28
parameter[] 0.0 
parameterString[] /R_LOAD
nameOpt[]
orientierung 503
idStringDialog VM_OUT

<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_in
enabledShorted 1
parentSheetIdentifier 0
typ 1001
uniqueObjectIdentifier 2002
x 6
y 38
parameter[] 
parameterString[] //in_tot//0/0
nameOpt[]
orientierung 503
idStringDialog VM_IN

<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_gate
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1000
uniqueObjectIdentifier 2004
coupledReferenceID[] 102 
x 70
y 28
parameter[] 0.0 
parameterString[] /SW1
nameOpt[]
orientierung 503
idStringDialog GATE_SW1

<\\ElementCONTROL>

c (4)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1033
uniqueObjectIdentifier 2005
x 14
y 28
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog SH_ADC

<\\ElementCONTROL>

c (5)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1004
uniqueObjectIdentifier 2006
x 6
y 33
parameter[] 404.0 1.0 2000.0 0.0 0.0 0.1 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CLK_FB

<\\ElementCONTROL>

c (6)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1005
uniqueObjectIdentifier 2007
x 18
y 24
parameter[] 10.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog V_REF

<\\ElementCONTROL>

c (7)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1017
uniqueObjectIdentifier 2008
x 26
y 28
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog SUB_ERR

<\\ElementCONTROL>

c (8)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1007
uniqueObjectIdentifier 2009
x 34
y 28
parameter[] 0.01 0.003 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog PI_REG

<\\ElementCONTROL>

c (9)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1018
uniqueObjectIdentifier 2010
x 44
y 28
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog ADD_FF

<\\ElementCONTROL>

c (10)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /duty
enabledShorted 1
parentSheetIdentifier 0
typ 1021
uniqueObjectIdentifier 2011
x 52
y 28
parameter[] 0.02 0.9 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog LIMIT

<\\ElementCONTROL>

c (11)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1004
uniqueObjectIdentifier 2012
x 54
y 33
parameter[] 403.0 0.5 20000.0 0.5 0.0 0.5 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog TRI

<\\ElementCONTROL>

c (12)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1010
uniqueObjectIdentifier 2013
x 62
y 28
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CMP

<\\ElementCONTROL>

c (13)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1033
uniqueObjectIdentifier 2014
x 14
y 38
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog SH_VIN

<\\ElementCONTROL>

c (14)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1004
uniqueObjectIdentifier 2015
x 6
y 43
parameter[] 404.0 1.0 2000.0 0.0 0.0 0.1 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CLK_FF

<\\ElementCONTROL>

c (15)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1005
uniqueObjectIdentifier 2016
x 18
y 34
parameter[] 10.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog V_REF_FF

<\\ElementCONTROL>

c (16)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 1020
uniqueObjectIdentifier 2017
x 26
y 38
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog DIV_FF

<\\ElementCONTROL>

sp (53)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 2001
uniqueObjectIdentifier 5001
x 78
y 40
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog INFO
boxWidth 38
boxHeight 30
<markdownText>
# DC-DC Buck Converter with Sampled Control (50V to 10V)

Step-down buck converter regulating **50 V DC** down to **10 V DC** with discrete 2 kHz sampled feedback and feedforward compensation.

### Power Stage & Filter Architecture
- **Input Supply**: 50 V DC nominal supply with 5 V / 50 Hz AC line ripple.
- **Switching Stage**: 20 kHz PWM gate control driving main switch \`SW1\`.
- **Inductor & Capacitor**: L1 = 200 µH choke, C1 = 100 µF filter, R = 2.0 Ω load (5 A nominal).

### Discrete Sampled Control Loop
1. **Feedback ADC**: \`SH_ADC\` samples load voltage at 2 kHz (T_s = 0.5 ms).
2. **Regulation**: \`SUB_ERR\` subtracts from \`V_REF\` (10 V) into \`PI_REG\`.
3. **Feedforward**: \`DIV_FF\` computes D_ff = V_ref / V_in from sampled input \`SH_VIN\`.
4. **Modulation**: \`ADD_FF\` sums feedforward and PI trim into 20 kHz carrier \`CMP\`.

### Observed Waveforms (Buck Waveforms)
- **V(sw_node)**: Pulsed switching node voltage (+50 V / 0 V) (Graph 1).
- **V(out)**: Regulated DC output voltage (+10 V target) (Graph 1).
- **V(in_tot)**: DC bus input voltage with 50 Hz AC ripple (Graph 1).
- **duty**: Real-time closed-loop duty ratio from feedforward PI controller (Graph 2).
<\\markdownText>

<\\ElementSPECIAL>

optimizerName[]
optimizerValue[] null
<scripterCode>

<\\scripterCode>
<scripterImports>

<\\scripterImports>
<scripterDeclarations>
 
<\\scripterDeclarations>
<extraScriptSourceFiles>
 
<\\extraScriptSourceFiles>

DtStor 2026-10-24
tDURATION 0.1
dt 2.0E-6
tPAUSE -1.0
T_pre 0.0
dt_pre 0.0
solverType 0
path 

dpix 16
fontSize 12
fontTyp Arial
fensterWidth -1
fensterHeight -1
worksheetSize 600x600
ANSICHT_SHOW_LK_NAME true
ANSICHT_SHOW_LK_PARAMETER true
ANSICHT_SHOW_LK_FLOWDIR false
ANSICHT_SHOW_LK_TEXTLINIE true
ANSICHT_SHOW_THERM_NAME true
ANSICHT_SHOW_THERM_PARAMETER true
ANSICHT_SHOW_THERM_FLOWDIR false
ANSICHT_SHOW_THERM_TEXTLINIE true
ANSICHT_SHOW_CONTROL_NAME true
ANSICHT_SHOW_CONTROL_PARAMETER true
ANSICHT_SHOW_CONTROL_TEXTLINIE true
FileVersion 175
UniqueFileId 0
dataContainerSignals[] /V(sw_node)/V(out)/V(in_tot)/duty

<graphRegisters>
count 1
<graphRegister>
id osci_1
name Buck Waveforms
numGraphs 2
signals V(sw_node),V(out),V(in_tot),duty
signalGraphs V(sw_node):1,V(out):1,V(in_tot):1,duty:2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>

=======================`;

export const BOOST_CONVERTER_IPES = `verbindungLeistungskreisANZAHL 8
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 11 12 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw_node
x[] 16 17 18 
y[] 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label sw_node
x[] 18 19 20 21 22 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label out
x[] 26 27 28 29 30 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label out
x[] 30 31 32 33 34 35 36 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label 0
x[] 18 19 20 21 22 23 24 25 26 27 28 29 30 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label 0
x[] 30 31 32 33 34 35 36 
y[] 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm
x[] 10 11 12 13 14 
y[] 16 16 16 16 16 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 6

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 12.0 50.0 0.0 0.0 0.5 0.0 12.0 0.0 -12.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw_node
enabledShorted 1
typ 2
uniqueObjectIdentifier 1002
x 14
y 6
parameter[] 2.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_boost
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S_boost
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /out
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 24
y 6
parameter[] 0.01 0.0 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog D_boost
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 30
y 8
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 36
y 8
parameter[] 20.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 2

c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 16
parameter[] 404.0 1.0 50000.0 0.0 0.0 0.5 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_GEN
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 16
y 16
parameter[] 0.0
parameterString[] /S_boost/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# DC-DC Boost Converter (Step-Up)

Step-up boost converter raising **12 V DC** input to **24 V DC** output at D = 0.50.

### Circuit Topology
- **Inductor (\`L_boost\`)**: Stores energy while \`S_boost\` conducts, then boosts voltage to the output.
- **Switch (\`S_boost\`)**: Controlled switching element driven at D = 0.50.
- **Diode (\`D_boost\`)**: Fast recovery diode blocking reverse discharge from output capacitor.
- **Output Capacitor (\`C_out\`)**: Filters switching ripple across the load.

### Observed Waveforms (Boost Waveforms)
- **V(out)**: Regulated step-up DC output voltage (~24 V) (Graph 1).
- **V(in)**: 12 V DC input supply (Graph 1).
- **I(L_boost)**: Boost inductor current ripple (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.012
dt 2.0E-7
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/V(in)/I(L_boost)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Boost Waveforms
numGraphs 2
signals V(out),V(in),I(L_boost)
signalGraphs V(out):1,V(in):1,I(L_boost):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const RECTIFIER_CIRCUIT_IPES = `verbindungLK (0)
<Verbindung>
label ac1
x[] 6 7 8 9 10 11 12 13 14 
y[] 10 10 10 10 10 10 10 10 10 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label ac2
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 
y[] 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label ac2
x[] 22 22 22 22 22 
y[] 14 13 12 11 10 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label dc_plus
x[] 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 
y[] 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 
y[] 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 18 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label dc_plus
x[] 30 30 30 30 30 
y[] 6 7 8 9 10 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label dc_plus
x[] 36 36 36 36 36 
y[] 6 7 8 9 10 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label 0
x[] 30 30 30 30 30 
y[] 14 15 16 17 18 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label 0
x[] 36 36 36 36 36 
y[] 14 15 16 17 18 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

e (9)
<ElementLK>
labelAnfangsKnoten[] /ac1
labelEndKnoten[] /ac2
enabledShorted 1
parentSheetIdentifier 0
typ 4
uniqueObjectIdentifier 1001
x 6
y 12
parameter[] 402.0 34.0 50.0 0.0 0.0 0.5 0.0 34.0 0.0 -34.0 0.0 1.0 1.7976931348623157E308 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_ac

<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /ac1
labelEndKnoten[] /dc_plus
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1002
x 14
y 8
parameter[] 0.01 0.0 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D1
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /ac1
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1003
x 14
y 16
parameter[] 0.01 0.0 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D2
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /ac2
labelEndKnoten[] /dc_plus
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1004
x 22
y 8
parameter[] 0.01 0.0 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D3
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /ac2
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1005
x 22
y 16
parameter[] 0.01 0.0 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D4
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /dc_plus
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 3
uniqueObjectIdentifier 1006
x 30
y 12
parameter[] 4.7E-4 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_filter

<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /dc_plus
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 1
uniqueObjectIdentifier 1007
x 36
y 12
parameter[] 50.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load

<\\ElementLK>

sp (19)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 2001
uniqueObjectIdentifier 9001
x 44
y 9
parameter[] NaN 
parameterString[]
nameOpt[]
orientierung 501
idStringDialog NOTE.1
boxWidth 36.0
boxHeight 28.0
<markdownText>
# Diode Bridge Rectifier (AC to DC)

Full-wave Graetz diode bridge converting **50 Hz AC** into a smoothed **DC bus voltage**.

### Operating Principles
- **AC Source (\`V_ac\`)**: 24 Vrms (34 V peak), 50 Hz sinusoidal source.
- **Bridge Diodes (\`D1\`–\`D4\`)**: Alternating pairs conduct during positive and negative half-cycles.
- **Filter Capacitor (\`C_filter\`)**: 470 µF reservoir smoothing the 100 Hz rectified ripple.
- **Load Resistor (\`R_load\`)**: 50 Ω DC load drawing ~0.5 A mean (~0.68 A peak).

### Observed Waveforms (Rectifier Waveforms)
- **V(dc_plus)**: Smoothed DC bus voltage with ripple ΔV_dc ≈ I_load / (2·f·C) (Graph 1).
- **V(ac1|ac2)**: 50 Hz sinusoidal AC input voltage (Graph 1).
- **I(R_load)**: Continuous resistive DC load current (Graph 2).
<\\markdownText>

<\\ElementSPECIAL>

optimizerName[]
optimizerValue[] null
<scripterCode>

<\\scripterCode>
<scripterImports>

<\\scripterImports>
<scripterDeclarations>
 
<\\scripterDeclarations>
<extraScriptSourceFiles>
 
<\\extraScriptSourceFiles>

DtStor 2026-11-07
tDURATION 0.04
dt 2.0E-6
tPAUSE -1.0
T_pre 0.0
dt_pre 2.0E-6
solverType 0
path 

dpix 16
fontSize 12
fontTyp Arial
fensterWidth -1
fensterHeight -1
worksheetSize 600x600
ANSICHT_SHOW_LK_NAME true
ANSICHT_SHOW_LK_PARAMETER true
ANSICHT_SHOW_LK_FLOWDIR false
ANSICHT_SHOW_LK_TEXTLINIE true
ANSICHT_SHOW_THERM_NAME true
ANSICHT_SHOW_THERM_PARAMETER true
ANSICHT_SHOW_THERM_FLOWDIR false
ANSICHT_SHOW_THERM_TEXTLINIE true
ANSICHT_SHOW_CONTROL_NAME true
ANSICHT_SHOW_CONTROL_PARAMETER true
ANSICHT_SHOW_CONTROL_TEXTLINIE true
FileVersion 1
UniqueFileId 0
dataContainerSignals[] /V(dc_plus)/V(ac1|ac2)/I(R_load)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Rectifier Waveforms
numGraphs 2
signals V(dc_plus),V(ac1|ac2),I(R_load)
signalGraphs V(dc_plus):1,V(ac1|ac2):1,I(R_load):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>

=======================`;

export const THREE_SCOPES_RLC_IPES = `verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label V_in
x[] 6 7 8 9 10 11 12 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label n_mid
x[] 16 17 18 19 20 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label V_out
x[] 24 25 26 27 28 29 30 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 0
elementANZAHL 4

e (0)
<ElementLK>
labelAnfangsKnoten[] /V_in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_step
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /V_in
labelEndKnoten[] /n_mid
enabledShorted 1
typ 1
uniqueObjectIdentifier 1002
x 14
y 6
parameter[] 5.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /n_mid
labelEndKnoten[] /V_out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1003
x 22
y 6
parameter[] 0.001 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /V_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1004
x 30
y 8
parameter[] 0.00001 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C1
<\\ElementLK>

controlANZAHL 0

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 36
y 6
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Multi-Instrument RLC Circuit

Demonstrates multiple oscilloscope view registers monitoring complementary sections of a second-order series RLC resonator.

### Circuit Topology
- **Step Source (\`V_step\`)**: Step voltage from 0 V to 24 V at t = 0.
- **Series Resistor (\`R1\`)**: 2.0 Ω damping resistance.
- **Series Inductor (\`L1\`)**: 1.0 mH energy storage.
- **Capacitor (\`C1\`)**: 10 µF resonator capacitance.
- Characteristic resonant frequency: ω_0 = 1/√(L·C) ≈ 10 krad/s (f_0 ≈ 1.59 kHz).

### Observed Waveforms
- **Step Response**: Output ringing \`V(V_out)\` and step \`V(V_in)\` (Graph 1), resonant current \`I(L1)\` (Graph 2).
- **Component Voltages**: Resistor \`V(R1)\` (Graph 1), inductor \`V(L1)\` (Graph 2), capacitor \`V(C1)\` (Graph 3).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.01
dt 1e-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(V_out)/V(V_in)/I(L1)
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Step Response
numGraphs 2
signals V(V_out),V(V_in),I(L1)
signalGraphs V(V_out):1,V(V_in):1,I(L1):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Component Voltages
numGraphs 3
signals V(R1),V(L1),V(C1)
signalGraphs V(R1):1,V(L1):2,V(C1):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const RLC_CIRCUIT_IPES = `verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 11 12 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label n_mid
x[] 16 17 18 19 20 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out
x[] 24 25 26 27 28 29 30 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 0
elementANZAHL 4

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_step
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /n_mid
enabledShorted 1
typ 1
uniqueObjectIdentifier 1002
x 14
y 6
parameter[] 2.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /n_mid
labelEndKnoten[] /out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1003
x 22
y 6
parameter[] 0.0005 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1004
x 30
y 8
parameter[] 0.00001 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C1
<\\ElementLK>

controlANZAHL 0

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 36
y 6
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# RLC Resonant Circuit

Second-order series RLC resonator demonstrating underdamped transient step response.

### Parameters & Resonance
- **Step Input**: 24 V DC step excitation.
- **Components**: \`R1\` = 2.0 Ω, \`L1\` = 1.0 mH, \`C1\` = 10 µF.
- **Damping Factor**: ζ = (R/2)·√(C/L) ≈ 0.10 (strongly underdamped).
- **Ringing Frequency**: f_d ≈ 1.58 kHz.

### Observed Waveforms (RLC Waveforms)
- **V(out)**: Underdamped oscillatory ringing step response across \`C1\` (~73% overshoot) (Graph 1).
- **V(in)**: 24 V input step voltage excitation (Graph 1).
- **I(L1)**: Resonant series inductor current (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.005
dt 1e-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/V(in)/I(L1)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name RLC Waveforms
numGraphs 2
signals V(out),V(in),I(L1)
signalGraphs V(out):1,V(in):1,I(L1):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const RC_FILTER_IPES = `verbindungLeistungskreisANZAHL 3
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 11 12 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label out
x[] 16 17 18 19 20 21 22 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 0
elementANZAHL 3

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 10.0 50.0 0.0 0.0 0.5 0.0 10.0 10.0 0.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_step
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /out
enabledShorted 1
typ 1
uniqueObjectIdentifier 1002
x 14
y 6
parameter[] 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 22
y 8
parameter[] 1.0E-6 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C1
<\\ElementLK>

controlANZAHL 0

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 32
y 6
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# RC Low-Pass Filter

First-order passive RC filter demonstrating step response and exponential capacitor charging curve.

### Circuit Parameters
- **Input Source (V_step)**: 10 V DC step input.
- **Series Resistor R1**: $1.0\\text{ k}\\Omega$.
- **Shunt Capacitor C1**: $1.0\\text{ µF}$.
- **Time Constant**: $\\tau = R \\cdot C = 1.0\\text{ ms}$.
- **Cutoff Frequency**: $f_c = \\frac{1}{2\\pi R C} \\approx 159.2\\text{ Hz}$.

### Observed Waveforms (Oscilloscope)
- **V(out)**: First-order exponential charging and discharging voltage across C1 (Graph 1).
- **V(in)**: Input pulse excitation voltage (Graph 1).
- **I(C1)**: Capacitor charging and discharging current spikes (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.01
dt 1e-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/V(in)/I(C1)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name RC Waveforms
numGraphs 2
signals V(out),V(in),I(C1)
signalGraphs V(out):1,V(in):1,I(C1):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;


export const SYNC_BUCK_IPES = `verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw_node
x[] 14 15 16 17 18 19 20 21 22 23 24 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out
x[] 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 6 6 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 2
verbindungCONTROL (0)
<Verbindung>
label pwm_hi
x[] 10 11 12 
y[] 18 18 18 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm_lo
x[] 10 10 11 12 
y[] 22 23 23 23 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 7

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw_node
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE_HI/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog S_hi
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE_LO/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S_lo
coupledReferenceID[] 2004
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw_node
enabledShorted 1
typ 6
uniqueObjectIdentifier 1007
x 22
y 8
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D_body
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1004
x 26
y 6
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 34
y 8
parameter[] 4.7E-5 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C.1
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 40
y 8
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 4

c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm_hi
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 18
parameter[] 404.0 1.0 50000.0 0.0 0.0 0.5 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_HI
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_hi
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 14
y 18
parameter[] 0.0
parameterString[] /S_hi/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_HI
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm_lo
enabledShorted 1
typ 4
uniqueObjectIdentifier 2003
x 8
y 22
parameter[] 404.0 1.0 50000.0 0.0 3.141592653589793 0.48 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_LO
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.48
phase 3.141592653589793
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_lo
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2004
x 14
y 23
parameter[] 0.0
parameterString[] /S_lo/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_LO
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Synchronous Buck Converter (50 kHz)

High-efficiency step-down converter using an active low-side switch instead of a freewheeling diode.

### Circuit Topology
- **Input (V_in)**: 24 V DC bus.
- **High-Side Switch (\`S_hi\`)**: Driven at 50 kHz (D = 0.48).
- **Low-Side Switch (\`S_lo\`)**: Complementary active freewheeling (with dead-band).
- **Body Diode (\`D_body\`)**: Handles dead-time commutation.
- **Output Filter**: L = 100 µH, C = 47 µF, R_load = 5.0 Ω.

### Observed Waveforms (Sync Buck Waveforms)
- **V(out)**: Low-ripple smoothed DC output voltage (~11.8 V) (Graph 1).
- **V(sw_node)**: 50 kHz complementary switching node waveform (Graph 1).
- **I(L.1)**: Filter inductor ripple current (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.001
dt 2.0E-7
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/V(sw_node)/I(L.1)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Sync Buck Waveforms
numGraphs 2
signals V(out),V(sw_node),I(L.1)
signalGraphs V(out):1,V(sw_node):1,I(L.1):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const BUCK_BOOST_IPES = `verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 11 12
y[] 6 6 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw_node
x[] 16 17 18 19 20 21 22
y[] 6 6 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_neg
x[] 26 27 28 29 30 31 32 33 34 35 36
y[] 6 6 6 6 6 6 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm
x[] 10 11 12 13 14 
y[] 16 16 16 16 16 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 6

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw_node
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 14
y 6
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog S.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /0
enabledShorted 1
typ 2
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 1.5E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog L.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /sw_node
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 24
y 6
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 504
idStringDialog D.1
<Verluste>
verlustTyp 1
rON 0.01
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm -1.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 30
y 8
parameter[] 4.7E-5 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 36
y 8
parameter[] 8.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 2

c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 16
parameter[] 404.0 1.0 50000.0 0.0 0.0 0.40 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_GEN
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.40
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 16
y 16
parameter[] 0.0
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Inverting Buck-Boost Converter (-16V)

Non-isolated inverting DC-DC topology producing negative output from positive **24 V DC** input at D = 0.40.

### Circuit Dynamics
- **Switch Interval (D·T)**: Main switch \`S.1\` conducts; inductor \`L.1\` charges from +24 V rail while diode \`D.1\` is reverse-biased.
- **Discharge Interval ((1−D)·T)**: \`S.1\` turns off; inductor reverses polarity and discharges through \`D.1\`, pulling output capacitor negative.
- **Steady-State Transfer**: V_out = −V_in · D / (1 − D) ≈ −16.0 V.

### Observed Waveforms (Buck-Boost Waveforms)
- **V(v_neg)**: Inverted negative DC output voltage (~−15.2 V under load) (Graph 1).
- **V(in)**: 24 V DC input supply (Graph 1).
- **I(L.1)**: Inductor charging/discharging current ripple (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.005
dt 2.0E-7
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_neg)/V(in)/I(L.1)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Buck-Boost Waveforms
numGraphs 2
signals V(v_neg),V(in),I(L.1)
signalGraphs V(v_neg):1,V(in):1,I(L.1):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const INVERTER_IPES = `verbindungLeistungskreisANZAHL 8
verbindungLK (0)
<Verbindung>
label dc_pos
x[] 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26
y[] 9 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26
y[] 13 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out_a
x[] 16 15 14 13 12 11 10 10 10 10 10 10 10 10 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32
y[] 11 11 11 11 11 11 11 10 9 8 7 6 5 4 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label out_b
x[] 26 25 24 23 22 21 20 20 20 20 20 20 20 20 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 44 44 44 44 44 44
y[] 11 11 11 11 11 11 11 12 13 14 15 16 17 18 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 18 17 16 15 14 13
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label out_b
x[] 38 38 38 38 38 38 38
y[] 19 18 17 16 15 14 13
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label load_p
x[] 36 37 38 39 40 41 42 43 44 44 44 44 44 44 44
y[] 3 3 3 3 3 3 3 3 3 4 5 6 7 8 9
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label load_p
x[] 38 38 38 38 38 38 38
y[] 3 4 5 6 7 8 9
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 4
verbindungCONTROL (0)
<Verbindung>
label pwm_a
x[] 10 11 12
y[] 23 23 23
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm_a
x[] 10 10 10 10 11 12 13 14 15 16 17 18 18 18 18
y[] 23 22 21 20 20 20 20 20 20 20 20 20 21 22 23
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (2)
<Verbindung>
label pwm_b
x[] 10 11 11 12 
y[] 27 27 28 28 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (3)
<Verbindung>
label pwm_b
x[] 10 10 10 10 10 11 12 13 14 15 16 17 18 18 18 18
y[] 27 28 29 30 31 31 31 31 31 31 31 31 31 30 29 28
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 12

e (0)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 11
parameter[] 401.0 40.0 50.0 0.0 0.0 0.5 0.0 40.0 0.0 -40.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_dc
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /out_a
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 9
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 12
y 13
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.2/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.2
coupledReferenceID[] 2004
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /dc_pos
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 16
y 9
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_a
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 16
y 13
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.2
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /out_b
enabledShorted 1
typ 7
uniqueObjectIdentifier 1006
x 22
y 9
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.3/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.3
coupledReferenceID[] 2009
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1007
x 22
y 13
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.4/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.4
coupledReferenceID[] 2008
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /dc_pos
enabledShorted 1
typ 6
uniqueObjectIdentifier 1008
x 26
y 9
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.3
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_b
enabledShorted 1
typ 6
uniqueObjectIdentifier 1009
x 26
y 13
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.4
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /load_p
enabledShorted 1
typ 2
uniqueObjectIdentifier 1010
x 34
y 3
parameter[] 0.001 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_filter
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
typ 3
uniqueObjectIdentifier 1011
x 38
y 11
parameter[] 2.0E-5 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_filter
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
typ 1
uniqueObjectIdentifier 1012
x 44
y 11
parameter[] 10.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 6

c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm_a
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 23
parameter[] 404.0 1.0 50.0 0.0 0.0 0.48 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_A
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50.0
tastverhaeltnis 0.48
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_a
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 14
y 23
parameter[] 0.0
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_a
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2008
x 20
y 23
parameter[] 0.0
parameterString[] /S.4/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.4
coupledReferenceID[] 1007
copyCoupledReferenceID[] 1007
<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm_b
enabledShorted 1
typ 4
uniqueObjectIdentifier 2003
x 8
y 27
parameter[] 404.0 1.0 50.0 0.0 3.141592653589793 0.48 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_B
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50.0
tastverhaeltnis 0.48
phase 3.141592653589793
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (4)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_b
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2004
x 14
y 28
parameter[] 0.0
parameterString[] /S.2/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.2
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

c (5)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_b
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2009
x 20
y 28
parameter[] 0.0
parameterString[] /S.3/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.3
coupledReferenceID[] 1006
copyCoupledReferenceID[] 1006
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 52
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Single-Phase H-Bridge Inverter (50 Hz)

Full-bridge DC-AC inverter converting **40 V DC** into a **50 Hz bipolar square wave** filtered by a second-order LC low-pass filter.

### Topology & Switching
- **H-Bridge (\`S.1\`–\`S.4\`)**: Four controlled switches in bridge legs A and B.
- **Modulation**: Complementary 50 Hz square waves driving diagonal pairs (\`S.1\`+\`S.4\` vs \`S.2\`+\`S.3\`).
- **LC Filter**: L = 1.0 mH, C = 20 µF (f_c ≈ 1.1 kHz); rings lightly at switching edges.
- **AC Load**: 10.0 Ω resistive load.

### Observed Waveforms (Inverter Waveforms)
- **V(load_p|out_b)**: LC-filtered 50 Hz AC load voltage (square wave with damped ringing) (Graph 1).
- **V(out_a|out_b)**: Unfiltered two-level switching voltage (+40 V / −40 V) between bridge legs (Graph 1).
- **I(L_filter)**: Filter inductor current (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.04
dt 2.0E-6
solverType 0
FileVersion 1
dataContainerSignals[] /V(load_p|out_b)/V(out_a|out_b)/I(L_filter)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Inverter Waveforms
numGraphs 2
signals V(load_p|out_b),V(out_a|out_b),I(L_filter)
signalGraphs V(load_p|out_b):1,V(out_a|out_b):1,I(L_filter):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const FLYBACK_IPES = `verbindungLeistungskreisANZAHL 5
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label p_sw
x[] 14 15 16 
y[] 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label s_fly
x[] 22 23 24 
y[] 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label out
x[] 28 29 30 31 32 33 34 35 36 37 38 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm
x[] 10 11 12 
y[] 16 16 16 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 8

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /p_sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog S.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /p_sw
labelEndKnoten[] /0
enabledShorted 1
typ 12
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog L_p
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /s_fly
enabledShorted 1
typ 12
uniqueObjectIdentifier 1004
x 22
y 8
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog L_s
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /NIX_NIX_NIX
labelEndKnoten[] /NIX_NIX_NIX
enabledShorted 1
typ 9
uniqueObjectIdentifier 1005
x 19
y 5
parameter[] 0.999 1003.0 1004.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog K_coupler
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /s_fly
labelEndKnoten[] /out
enabledShorted 1
typ 6
uniqueObjectIdentifier 1006
x 26
y 6
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog D_sec
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 32
y 8
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 38
y 8
parameter[] 10.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 2

c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 16
parameter[] 404.0 1.0 50000.0 0.0 0.0 0.40 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_GEN
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.40
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 14
y 16
parameter[] 0.0
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 46
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Flyback Isolated DC-DC Converter

Galvanically isolated DC-DC converter using magnetically coupled inductors (\`L_p\`, \`L_s\`, k = 0.999) for energy transfer.

### Circuit Topology
- **Coupled Inductor (\`K_coupler\`)**: Magnetically couples primary \`L_p\` and secondary \`L_s\` windings.
- **Primary Switch (\`S.1\`)**: Charges primary magnetizing inductance during on-time.
- **Secondary Diode (\`D_sec\`)**: Conducts during off-time to deliver energy to the isolated output.
- **Output Capacitor (\`C_out\`)**: Smooths secondary DC output voltage.

### Observed Waveforms (Flyback Waveforms)
- **V(out)**: Isolated secondary DC output voltage (~15 V) (Graph 1).
- **V(p_sw)**: Primary switch node voltage showing flyback spike and plateau (Graph 1).
- **I(L_p)**: Primary winding magnetizing current (Graph 2).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.005
dt 2.0E-7
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/V(p_sw)/I(L_p)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Flyback Waveforms
numGraphs 2
signals V(out),V(p_sw),I(L_p)
signalGraphs V(out):1,V(p_sw):1,I(L_p):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const CLOSED_LOOP_BUCK_IPES = `verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10
y[] 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw_node
x[] 14 15 16 17 18 19 20
y[] 6 6 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out
x[] 24 25 26 27 28 29 30 31 32 33 34
y[] 6 6 6 6 6 6 6 6 6 6 6
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 2
verbindungCONTROL (0)
<Verbindung>
label v_out_scope
x[] 10 11 12 13 14
y[] 16 16 16 16 16
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm
x[] 18 19 20 21 22 
y[] 16 16 16 16 16 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 6

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.0 0.0 0.5 0.0 24.0 0.0 -24.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw_node
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog S.1
coupledReferenceID[] 2003
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw_node
enabledShorted 1
typ 6
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1004
x 22
y 6
parameter[] 1.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L.1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 28
y 8
parameter[] 4.7E-5 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 34
y 8
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 3

c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_out_scope
enabledShorted 1
typ 1
uniqueObjectIdentifier 2001
x 8
y 16
parameter[] 0.0
parameterString[] /out/0/0
nameOpt[] null
orientierung 503
idStringDialog VOLT_OUT
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /v_out_scope
labelEndKnoten[] /pwm
enabledShorted 1
typ 61
uniqueObjectIdentifier 2002
x 16
y 16
parameter[] 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
orientierung 503
idStringDialog CTRL_MCU
anzXIN 1
anzYOUT 1
showName true
<sourceCode>
double v_ref = 12.0;
double v_fb = xIN[0];
double error = v_ref - v_fb;
v_int = v_int + error * dt * 250.0;
if (v_int > 0.85) v_int = 0.85;
if (v_int < 0.05) v_int = 0.05;
double duty = 0.03 * error + v_int;
if (duty > 0.85) duty = 0.85;
if (duty < 0.05) duty = 0.05;

double f_sw = 50000.0;
double T_sw = 1.0 / f_sw;
double t_cycle = t % T_sw;
if (t_cycle < duty * T_sw) {
    yOUT[0] = 1.0;
} else {
    yOUT[0] = 0.0;
}
return yOUT;
<\\sourceCode>
<staticCode>
<\\staticCode>
<importCode>
<\\importCode>
<staticVariables>
double v_int = 0.50;
<\\staticVariables>
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2003
x 24
y 16
parameter[] 0.0
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 36
boxHeight 28
<markdownText>
# Closed-Loop Regulated Buck (PI Control)

Voltage-mode closed-loop DC-DC converter featuring an embedded microcontroller **PI controller script block** regulating output voltage to **12.0 V DC**.

### Control Loop Architecture
- **Reference Target**: Desired voltage V_ref = 12.0 V.
- **Feedback Sensor**: \`VOLT_OUT\` samples output capacitor voltage.
- **Microcontroller Script (\`CTRL_MCU\`)**:
  - Calculates error e(t) = V_ref − v_meas(t).
  - Executes discrete PI regulator: u(t) = K_p·e(t) + K_i·∫e dt.
  - Generates PWM duty cycle clamped between 5% and 85%.
- **Gate Driver (\`GATE.1\`)**: Drives power switch \`S.1\` at 50 kHz.

### Observed Waveforms (Buck PI Waveforms)
- **V(out), v_out_scope**: Regulated 12.0 V DC output (with startup overshoot settling to zero steady-state error) and feedback signal (Graph 1).
- **I(L.1)**: Continuous filter inductor ripple current (Graph 2).
- **pwm**: Embedded PI controller 50 kHz PWM gate drive (Graph 3).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.003
dt 2.0E-7
solverType 0
FileVersion 1
dataContainerSignals[] /V(out)/v_out_scope/I(L.1)/pwm
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Buck PI Waveforms
numGraphs 3
signals V(out),v_out_scope,I(L.1),pwm
signalGraphs V(out):1,v_out_scope:1,I(L.1):2,pwm:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const PFC_BOOST_IPES = `verbindungLeistungskreisANZAHL 10
verbindungLK (0)
<Verbindung>
label ac1
x[] 2 3 4 5 6 7 8 8 8 8
y[] 7 7 7 7 7 7 7 8 9 10
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label ac2
x[] 2 3 4 5 6 7 8 9 10 11 12 13 14 14 14 14
y[] 11 11 11 11 11 11 11 11 11 11 11 11 11 10 9 8
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label rect_pos
x[] 8 9 10 11 12 13 14 15 16 17 18
y[] 4 4 4 4 4 4 4 4 4 4 4
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42
y[] 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label sw_node
x[] 22 23 24 25 26 27 28
y[] 4 4 4 4 4 4 4
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label sw_node
x[] 24 24 24 24
y[] 4 5 6 7
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label 0
x[] 24 24 24 24
y[] 11 12 13 14
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label 0
x[] 36 36 36 36
y[] 11 12 13 14
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label 0
x[] 42 42 42 42
y[] 11 12 13 14
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_dc
x[] 32 33 34 35 36 37 38 39 40 41 42
y[] 4 4 4 4 4 4 4 4 4 4 4
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label v_dc
x[] 36 36 36 36
y[] 4 5 6 7
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label v_dc
x[] 42 42 42 42
y[] 4 5 6 7
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 10

e (0)
<ElementLK>
labelAnfangsKnoten[] /ac1
labelEndKnoten[] /ac2
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 2
y 9
parameter[] 402.0 33.94 50.0 0.0 0.0 0.5 0.0 0.0 0.0 0.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_grid
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /ac1
labelEndKnoten[] /rect_pos
enabledShorted 1
typ 6
uniqueObjectIdentifier 1002
x 8
y 6
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /ac2
labelEndKnoten[] /rect_pos
enabledShorted 1
typ 6
uniqueObjectIdentifier 1003
x 14
y 6
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.2
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /ac1
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 8
y 12
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.3
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /ac2
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 14
y 12
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.4
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /rect_pos
labelEndKnoten[] /sw_node
enabledShorted 1
typ 2
uniqueObjectIdentifier 1006
x 20
y 4
parameter[] 8.0E-4 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_boost
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1007
x 24
y 9
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.1
coupledReferenceID[] 2003
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /v_dc
enabledShorted 1
typ 6
uniqueObjectIdentifier 1008
x 30
y 4
parameter[] 0.01 0.7 0.01 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog D_boost
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_dc
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1009
x 36
y 9
parameter[] 4.7E-4 45.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_dc
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /v_dc
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1010
x 42
y 9
parameter[] 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

controlANZAHL 4

c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_dc_meas
enabledShorted 1
typ 1
uniqueObjectIdentifier 2001
x 10
y 20
parameter[] 0.0
parameterString[] /v_dc/0/0
nameOpt[] null
orientierung 503
idStringDialog VOLT_DC
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /i_l
enabledShorted 1
typ 2
uniqueObjectIdentifier 2005
x 10
y 24
parameter[] 0.0
parameterString[] /L_boost/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog AMP_IL
coupledReferenceID[] 1006
copyCoupledReferenceID[] 1006
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] /v_dc_meas/i_l
labelEndKnoten[] /pwm
enabledShorted 1
typ 61
uniqueObjectIdentifier 2002
x 20
y 20
parameter[] 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
orientierung 503
idStringDialog CTRL_PFC
anzXIN 2
anzYOUT 1
showName true
<sourceCode>
//  Active-PFC boost control - runs once per simulation step (dt = 1 us)
//
//  Structure (average-current-mode PFC, textbook two-loop control):
//
//    v_dc --> [outer voltage loop: slow integrator] --> i_amp
//             (amplitude of the grid-current reference, ~5.9 A)
//    i_amp * |sin(wt)| --> i_ref  (rectified-sine current template)
//    i_ref, i_l --> [inner current loop: duty feedforward + PI] --> duty
//    duty --> [50 kHz PWM comparator] --> gate signal for S.1
//
//  The rectified-sine template forces the mains current to follow the
//  shape of the grid voltage, so the converter draws its current in
//  phase with the mains (power factor near 1).

// ---- parameters ------------------------------------------------------
double v_ref = 50.0;               // DC bus setpoint [V]
double v_pk  = 33.94;              // grid peak voltage [V] (24 Vrms * sqrt(2))
double f_sw  = 50000.0;            // PWM switching frequency [Hz]
double omega = 2.0 * PI * 50.0;    // grid angular frequency [rad/s]

// ---- measured inputs (wired to the block inputs) ----------------------
double v_dc = xIN[0];              // DC bus voltage, from VOLT_DC probe
double i_l  = xIN[1];              // inductor current, from AMP_IL probe

// ---- 1) outer voltage loop: bus regulation -> current amplitude -------
// Integral-only and deliberately SLOW: it must not react to the
// unavoidable 100 Hz bus ripple. (The previous version of this example
// fed the ripple straight into the duty cycle through a proportional
// term, which drove the bus into a 31..89 V limit cycle.)
double e_v = v_ref - v_dc;         // bus voltage error [V]
i_amp = i_amp + 40.0 * e_v * dt;   // integral action [A]
if (i_amp < 0.0) {
    i_amp = 0.0;                   // anti-windup: a diode rectifier
}
if (i_amp > 12.0) {
    i_amp = 12.0;                  // cannot push power back upstream
}

// ---- 2) current reference: rectified sine, in phase with the grid -----
double shape = abs(sin(omega * t));       // |sin| template, phase-locked
                                          // to the 50 Hz grid
double i_ref = i_amp * shape;             // instantaneous current ref [A]

// ---- 3) inner current loop: duty feedforward + PI ----------------------
// Averaged boost stage: L*di/dt = |v_grid| - (1-duty)*v_dc.
// The steady-state duty  d_ff = 1 - |v_grid|/v_dc  is fed forward, so
// the PI only trims the remaining error and the loop gain stays
// roughly constant over the grid period.
double v_rec = v_pk * shape;              // rectified grid voltage [V]
double d_ff  = 1.0 - v_rec / max(v_dc, 1.0);
double e_i  = i_ref - i_l;                // current tracking error [A]
i_int = i_int + 3000.0 * e_i * dt;        // PI integral term
double duty = d_ff + 0.1 * e_i + i_int;   // PI output = total duty cycle
if (duty < 0.0) {
    duty = 0.0;                           // duty limits: 0 = diode-only
}
if (duty > 0.95) {
    duty = 0.95;                          // 0.95 leaves off-time remaining
}

// ---- 4) PWM generation at f_sw -----------------------------------------
double t_cycle = t % (1.0 / f_sw);        // position within switching period
if (t_cycle < duty / f_sw) {
    yOUT[0] = 1.0;    // switch ON : inductor charges, current rises
} else {
    yOUT[0] = 0.0;    // switch OFF: inductor + grid feed C_dc and load
}
return yOUT;
<\\sourceCode>
<staticCode>
<\\staticCode>
<importCode>
<\\importCode>
<staticVariables>
double i_amp = 6.0;   // outer-loop state: grid current amplitude [A],
                      // starts near the operating point sqrt(2)*P/Vrms = 5.9 A
double i_int = 0.0;   // inner-loop state: PI integrator
<\\staticVariables>
<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2003
x 28
y 20
parameter[] 0.0
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1007
copyCoupledReferenceID[] 1007
<\\ElementCONTROL>

verbindungControlANZAHL 3
verbindungCONTROL (0)
<Verbindung>
label v_dc_meas
x[] 12 13 14 15 16 17 18
y[] 20 20 20 20 20 20 20
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label i_l
x[] 12 13 14 14 14 14 15 16 17 18
y[] 24 24 24 23 22 21 21 21 21 21
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (2)
<Verbindung>
label pwm
x[] 22 23 24 25 26
y[] 20 20 20 20 20
enabled true
connectorType 1
<\\Verbindung>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 46
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 38
boxHeight 30
<markdownText>
# Active PFC Boost Pre-Regulator (50 Hz)

Power Factor Correction circuit shaping AC line current into a clean sinusoid in-phase with grid voltage.

### Architecture & Control Loops
- **Diode Bridge & Boost Stage**: Full-wave bridge rectifier feeding an 800 µH boost inductor switched at 50 kHz.
- **Two-Loop Cascaded Controller**:
  1. **Outer Voltage Loop**: Slow PI controller maintaining 50 V DC output across bulk capacitor.
  2. **Inner Current Loop**: Fast controller forcing inductor current to track rectified grid voltage shape |sin(ωt)|.
- **Result**: Unity power factor (PF > 0.99) with low harmonic distortion (THD).

### Observed Waveforms (PFC Waveforms)
- **v_dc_meas, V(ac1|ac2)**: Regulated 50 V DC bus voltage and 50 Hz AC grid voltage (Graph 1).
- **i_l**: High-frequency boost inductor current tracking rectified sinusoidal envelope (Graph 2).
- **pwm**: 50 kHz gate drive signal (Graph 3).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.060
dt 1.0E-6
solverType 0
FileVersion 1
dataContainerSignals[] /v_dc_meas/V(ac1|ac2)/i_l/pwm
<graphRegisters>
count 1
<graphRegister>
id osci_1
name PFC Waveforms
numGraphs 3
signals v_dc_meas,V(ac1|ac2),i_l,pwm
signalGraphs v_dc_meas:1,V(ac1|ac2):1,i_l:2,pwm:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const SPWM_INVERTER_DEADTIME_IPES = `verbindungLK (0)
<Verbindung>
label dc_pos
x[] 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 
y[] 9 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 7 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 
y[] 13 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 15 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out_a
x[] 16 15 14 13 12 11 10 10 10 10 10 10 10 10 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 
y[] 11 11 11 11 11 11 11 10 9 8 7 6 5 4 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 3 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label out_b
x[] 26 25 24 23 22 21 20 20 20 20 20 20 20 20 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 44 44 44 44 44 44 
y[] 11 11 11 11 11 11 11 12 13 14 15 16 17 18 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 18 17 16 15 14 13 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label out_b
x[] 38 38 38 38 38 38 38 
y[] 19 18 17 16 15 14 13 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label load_p
x[] 36 37 38 39 40 41 42 43 44 44 44 44 44 44 44 
y[] 3 3 3 3 3 3 3 3 3 4 5 6 7 8 9 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label load_p
x[] 38 38 38 38 38 38 38 
y[] 3 4 5 6 7 8 9 
enabledShorted 0
parentSheetIdentifier 0
connectorType 0
<\\Verbindung>

verbindungCONTROL (7)
<Verbindung>
label v_ref
x[] 8 9 10 
y[] 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (8)
<Verbindung>
label v_meas
x[] 8 9 10 10 
y[] 24 24 24 21 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (9)
<Verbindung>
label v_err
x[] 14 15 16 
y[] 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (10)
<Verbindung>
label v_ctrl
x[] 20 21 22 
y[] 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (11)
<Verbindung>
label v_mod
x[] 26 27 28 
y[] 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (12)
<Verbindung>
label v_tri
x[] 26 27 28 28 
y[] 26 26 26 21 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (13)
<Verbindung>
label pwm
x[] 32 33 34 
y[] 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (14)
<Verbindung>
label gate_hi
x[] 38 39 40 41 42 43 44 45 46 
y[] 20 20 20 20 20 20 20 20 20 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (15)
<Verbindung>
label gate_hi
x[] 44 44 44 44 44 44 44 45 46 
y[] 20 21 22 23 24 25 26 26 26 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (16)
<Verbindung>
label gate_lo
x[] 38 39 39 39 39 39 39 39 39 39 39 39 39 40 41 42 43 44 45 46 
y[] 21 21 22 23 24 25 26 27 28 29 30 31 32 32 32 32 32 32 32 32 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

verbindungCONTROL (17)
<Verbindung>
label gate_lo
x[] 44 44 44 44 44 44 44 45 46 
y[] 32 33 34 35 36 37 38 38 38 
enabledShorted 0
parentSheetIdentifier 0
connectorType 1
<\\Verbindung>

e (18)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 4
uniqueObjectIdentifier 1001
x 6
y 11
parameter[] 401.0 40.0 50.0 0.0 0.0 0.5 0.0 40.0 0.0 -40.0 0.0 1.0 1.7976931348623157E308 0.0 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_dc

<\\ElementLK>

e (19)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /out_a
enabledShorted 1
parentSheetIdentifier 0
typ 7
uniqueObjectIdentifier 1002
coupledReferenceID[] 2002 
x 12
y 9
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0 
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.1
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (20)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 7
uniqueObjectIdentifier 1003
coupledReferenceID[] 2004 
x 12
y 13
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0 
parameterString[] /GATE.2/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.2
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (21)
<ElementLK>
labelAnfangsKnoten[] /dc_pos
labelEndKnoten[] /out_b
enabledShorted 1
parentSheetIdentifier 0
typ 7
uniqueObjectIdentifier 1004
coupledReferenceID[] 2009 
x 22
y 9
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0 
parameterString[] /GATE.3/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.3
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (22)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /0
enabledShorted 1
parentSheetIdentifier 0
typ 7
uniqueObjectIdentifier 1005
coupledReferenceID[] 2008 
x 22
y 13
parameter[] 1.0E7 0.01 1.0E7 0.0 0.0 0.0 3.0E-5 1.5E-5 0.0 0.0 0.0 0.0 1.0 
parameterString[] /GATE.4/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S.4
<Verluste>
verlustTyp 1
rON 0.01
uf 0.0
kON 3.0E-5
kOFF 1.5E-5
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (23)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /dc_pos
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1006
x 16
y 9
parameter[] 1.0E7 0.7 0.001 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<Verluste>
verlustTyp 1
rON 0.001
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (24)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_a
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1007
x 16
y 13
parameter[] 1.0E7 0.7 0.001 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.2
<Verluste>
verlustTyp 1
rON 0.001
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (25)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /dc_pos
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1008
x 26
y 9
parameter[] 1.0E7 0.7 0.001 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.3
<Verluste>
verlustTyp 1
rON 0.001
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (26)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_b
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 1009
x 26
y 13
parameter[] 1.0E7 0.7 0.001 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.4
<Verluste>
verlustTyp 1
rON 0.001
uf 0.7
kON 0.0
kOFF 0.0
uSWnorm 400.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>

<\\ElementLK>

e (27)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /load_p
enabledShorted 1
parentSheetIdentifier 0
typ 2
uniqueObjectIdentifier 1010
x 34
y 3
parameter[] 0.004 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_filter

<\\ElementLK>

e (28)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
parentSheetIdentifier 0
typ 3
uniqueObjectIdentifier 1011
x 38
y 11
parameter[] 2.0E-5 0.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_filter

<\\ElementLK>

e (29)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
parentSheetIdentifier 0
typ 1
uniqueObjectIdentifier 1012
x 44
y 11
parameter[] 10.0 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load

<\\ElementLK>

c (30)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_ref
enabledShorted 1
parentSheetIdentifier 0
typ 1004
uniqueObjectIdentifier 2001
x 6
y 20
parameter[] 402.0 20.0 50.0 0.0 0.0 0.5 0.0 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog V_REF
<detail>
typQuelle 402
anteilDC 0.0
amplitudeAC 20.0
frequenz 50.0
tastverhaeltnis 0.5
phase 0.0
<\\detail>

<\\ElementCONTROL>

c (31)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_meas
enabledShorted 1
parentSheetIdentifier 0
typ 1001
uniqueObjectIdentifier 2005
x 6
y 24
parameter[] 0.0 
parameterString[] /load_p/out_b/0
nameOpt[]
orientierung 503
idStringDialog VOLT_AC

<\\ElementCONTROL>

c (32)
<ElementCONTROL>
labelAnfangsKnoten[] /v_ref/v_meas
labelEndKnoten[] /v_err
enabledShorted 1
parentSheetIdentifier 0
typ 1017
uniqueObjectIdentifier 2011
x 12
y 20
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CTRL_SUB

<\\ElementCONTROL>

c (33)
<ElementCONTROL>
labelAnfangsKnoten[] /v_err
labelEndKnoten[] /v_ctrl
enabledShorted 1
parentSheetIdentifier 0
typ 1007
uniqueObjectIdentifier 2012
x 18
y 20
parameter[] 0.04 0.005 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CTRL_PI

<\\ElementCONTROL>

c (34)
<ElementCONTROL>
labelAnfangsKnoten[] /v_ctrl
labelEndKnoten[] /v_mod
enabledShorted 1
parentSheetIdentifier 0
typ 1021
uniqueObjectIdentifier 2013
x 24
y 20
parameter[] -0.95 0.95 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CTRL_LIM

<\\ElementCONTROL>

c (35)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /v_tri
enabledShorted 1
parentSheetIdentifier 0
typ 1004
uniqueObjectIdentifier 2014
x 24
y 26
parameter[] 403.0 1.0 5000.0 0.0 0.0 0.5 0.0 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog V_CARRIER
<detail>
typQuelle 403
anteilDC 0.0
amplitudeAC 1.0
frequenz 5000.0
tastverhaeltnis 0.5
phase 0.0
<\\detail>

<\\ElementCONTROL>

c (36)
<ElementCONTROL>
labelAnfangsKnoten[] /v_mod/v_tri
labelEndKnoten[] /pwm
enabledShorted 1
parentSheetIdentifier 0
typ 1010
uniqueObjectIdentifier 2015
x 30
y 20
parameter[] 0.0 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CTRL_CMP

<\\ElementCONTROL>

c (37)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm
labelEndKnoten[] /gate_hi/gate_lo
enabledShorted 1
parentSheetIdentifier 0
typ 1037
uniqueObjectIdentifier 2016
x 36
y 20
parameter[] 1.0E-6 
parameterString[]
nameOpt[]
orientierung 503
idStringDialog CTRL_DT

<\\ElementCONTROL>

c (38)
<ElementCONTROL>
labelAnfangsKnoten[] /gate_hi
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 2002
coupledReferenceID[] 1002 
x 48
y 20
parameter[] 0.0 
parameterString[] /S.1/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog GATE.1

<\\ElementCONTROL>

c (39)
<ElementCONTROL>
labelAnfangsKnoten[] /gate_hi
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 2008
coupledReferenceID[] 1005 
x 48
y 26
parameter[] 0.0 
parameterString[] /S.4/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog GATE.4

<\\ElementCONTROL>

c (40)
<ElementCONTROL>
labelAnfangsKnoten[] /gate_lo
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 2004
coupledReferenceID[] 1003 
x 48
y 32
parameter[] 0.0 
parameterString[] /S.2/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog GATE.2

<\\ElementCONTROL>

c (41)
<ElementCONTROL>
labelAnfangsKnoten[] /gate_lo
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 6
uniqueObjectIdentifier 2009
coupledReferenceID[] 1004 
x 48
y 38
parameter[] 0.0 
parameterString[] /S.3/NIX_NIX_NIX/0
nameOpt[]
orientierung 503
idStringDialog GATE.3

<\\ElementCONTROL>

sp (42)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
parentSheetIdentifier 0
typ 2001
uniqueObjectIdentifier 9001
x 6
y 37
parameter[] NaN 
parameterString[]
nameOpt[]
orientierung 501
idStringDialog NOTE.1
boxWidth 38.0
boxHeight 30.0
<markdownText>
# Closed-Loop SPWM Inverter with Dead-Time (50 Hz)

Sinusoidal PWM (SPWM) full-bridge inverter converting **40 V DC** into **50 Hz AC** with closed-loop voltage regulation and hardware dead-time protection.

### Control Pipeline Architecture
1. **Reference & Feedback**: \`V_REF\` generates a 50 Hz sinusoidal reference (20 V pk). \`VOLT_AC\` samples load voltage.
2. **Error & Regulation**: \`CTRL_SUB\` computes error (v_ref − v_meas), fed to \`CTRL_PI\` (K_p = 0.45, T_i = 2 ms) and \`CTRL_LIM\` clamped to [−1, 1].
3. **Modulation**: \`CTRL_CMP\` compares modulation signal with 10 kHz triangle carrier \`V_CARRIER\`.
4. **Shoot-Through Protection**: \`CTRL_DT\` inserts **1.0 µs dead-time** between complementary gate drives (\`gate_hi\` and \`gate_lo\`).

### Observed Waveforms (SPWM Waveforms)
- **v_ref, v_meas**: 50 Hz reference wave and filtered AC output voltage (Graph 1).
- **v_err**: Dynamic regulation error (Graph 2).
- **gate_hi, gate_lo**: Non-overlapping gate drives preventing DC bus cross-conduction (Graph 3).
<\\markdownText>

<\\ElementSPECIAL>

optimizerName[]
optimizerValue[] null
<scripterCode>

<\\scripterCode>
<scripterImports>

<\\scripterImports>
<scripterDeclarations>
 
<\\scripterDeclarations>
<extraScriptSourceFiles>
 
<\\extraScriptSourceFiles>

DtStor 2026-11-07
tDURATION 0.04
dt 1.0E-6
tPAUSE -1.0
T_pre 0.0
dt_pre 1.0E-6
solverType 0
path 

dpix 16
fontSize 12
fontTyp Arial
fensterWidth -1
fensterHeight -1
worksheetSize 600x600
ANSICHT_SHOW_LK_NAME true
ANSICHT_SHOW_LK_PARAMETER true
ANSICHT_SHOW_LK_FLOWDIR false
ANSICHT_SHOW_LK_TEXTLINIE true
ANSICHT_SHOW_THERM_NAME true
ANSICHT_SHOW_THERM_PARAMETER true
ANSICHT_SHOW_THERM_FLOWDIR false
ANSICHT_SHOW_THERM_TEXTLINIE true
ANSICHT_SHOW_CONTROL_NAME true
ANSICHT_SHOW_CONTROL_PARAMETER true
ANSICHT_SHOW_CONTROL_TEXTLINIE true
FileVersion 1
UniqueFileId 0
dataContainerSignals[] /v_ref/v_meas/v_err/gate_hi/gate_lo
<graphRegisters>
count 1
<graphRegister>
id osci_1
name SPWM Waveforms
numGraphs 3
signals v_ref,v_meas,v_err,gate_hi,gate_lo
signalGraphs v_ref:1,v_meas:1,v_err:2,gate_hi:3,gate_lo:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>

=======================`;

export const BUCK_LISN_THERMAL_IPES = `
verbindungLeistungskreisANZAHL 5
verbindungLK (0)
<Verbindung>
label in_bus
x[] 6 7 8 9 10 
y[] 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eut_in
x[] 14 15 16 17 18 19 20 
y[] 8 8 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label sw_node
x[] 24 25 26 27 28 29 30 31 32 
y[] 8 8 8 8 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_out
x[] 36 37 38 39 40 41 42 43 44 
y[] 8 8 8 8 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 
y[] 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 20 21 22 
y[] 17 17 17 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 7
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 8 8 8 8 8 8 9 10 
y[] 29 28 27 26 25 24 23 23 23 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label 0
x[] 8 9 10 
y[] 29 29 29 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label Tj_M1
x[] 14 15 16 17 18 
y[] 23 23 23 23 23 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (3)
<Verbindung>
label Tj_D1
x[] 14 15 16 17 18 
y[] 29 29 29 29 29 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (4)
<Verbindung>
label T_sink
x[] 22 23 24 25 26 26 26 26 27 28 
y[] 23 23 23 23 23 24 25 26 26 26 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (5)
<Verbindung>
label T_sink
x[] 22 23 24 25 26 26 26 26 
y[] 29 29 29 29 29 28 27 26 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (6)
<Verbindung>
label T_amb
x[] 32 33 34 35 36 
y[] 26 26 26 26 26 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 9

e (0)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 10
parameter[] 401.0 48.0 50.0 0.0 0.0 0.5 0.0 48.0 0.0 -48.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /eut_in
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 8
parameter[] 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 10
parameter[] 1.0E-5 48.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_in
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /sw_node
enabledShorted 1
typ 7
uniqueObjectIdentifier 1004
x 22
y 8
parameter[] 1.0E7 0.12 1.0E7 0.0 0.0 0.0 4.0E-5 2.0E-5 0.0 0.0 0.0 0.0 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.12
uf 0.0
kON 4.0E-5
kOFF 2.0E-5
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw_node
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 28
y 10
parameter[] 0.05 0.8 0.05 1.0E7 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<Verluste>
verlustTyp 1
rON 0.05
uf 0.8
kON 0.0
kOFF 0.0
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /sw_node
labelEndKnoten[] /v_out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1006
x 34
y 8
parameter[] 2.0E-4 5.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_buck
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 38
y 10
parameter[] 1.0E-4 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 44
y 10
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1009
x 6
y 14
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[] 
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 18
y 17
parameter[] 404.0 1.0 25000.0 0.0 0.0 0.5 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[] 
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 24
y 17
parameter[] 0.0
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1004
copyCoupledReferenceID[] 1004
<\\ElementCONTROL>

thermANZAHL 7
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_M1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 23
parameter[] 403.0 0.0
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv.1
coupledReferenceID[] 1004
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_M1
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 20
y 23
parameter[] 3.0 1.0E-3 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.1
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_D1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3003
x 12
y 29
parameter[] 403.0 0.0
parameterString[] /D.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv.2
coupledReferenceID[] 1005
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_D1
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3004
x 20
y 29
parameter[] 3.5 1.0E-3 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.2
<\\ElementTHERM>

eTH (4)
<ElementTHERM>
labelAnfangsKnoten[] /T_sink
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3005
x 30
y 26
parameter[] 2.0 2.0E-3 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.3
<\\ElementTHERM>

eTH (5)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[] 
enabledShorted 1
typ 48
uniqueObjectIdentifier 3006
x 36
y 28
parameter[] 401.0 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (6)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 50
uniqueObjectIdentifier 3007
x 8
y 31
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 48
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 28
<markdownText>
# EMC Buck Converter (LISN + Coupled Thermal)

Coupled multi-domain **48 V -> 24 V** buck converter combining conducted-EMI measurement and a shared-heatsink Cauer thermal network.

### Electrical & EMC Stage
- **LISN.1 (CISPR 16-1-2)**: 50 µH / 50 Ω network isolating the 48 V DC source and exposing conducted-EMI voltage \`LISN.1_meas\`.
- **Power Stage**: \`M.1\` (25 kHz, D=0.5, rON=0.12 Ω), \`D.1\` (Uf=0.8 V), \`L_buck\` (200 µH), \`C_out\` (100 µF), \`R_load\` (4 Ω).

### Coupled Thermal Network
- **Pv.1 -> MOD.1**: Live MOSFET switching & conduction loss heats \`Tj_M1\` (3.0 K/W, 1 mJ/K).
- **Pv.2 -> MOD.2**: Live diode loss heats \`Tj_D1\` (3.5 K/W, 1 mJ/K).
- **MOD.3 -> Tamb.1**: Shared heatsink \`T_sink\` (2.0 K/W, 2 mJ/K) to **25 °C** ambient.

### Waveforms
- **Power & Conducted EMI**: \`V(v_out)\`, \`V(eut_in)\`, \`LISN.1_meas\`, \`I(L_buck)\`.
- **Coupled Thermal Network**: \`Tj_M1\`, \`Tj_D1\`, \`T_sink\`, \`T_amb\`.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.025
dt 1.0E-6
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/V(eut_in)/LISN.1_meas/I(L_buck)/Tj_M1/Tj_D1/T_sink/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Power & Conducted EMI
numGraphs 3
signals V(v_out),V(eut_in),LISN.1_meas,I(L_buck)
signalGraphs V(v_out):1,V(eut_in):1,LISN.1_meas:2,I(L_buck):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Coupled Thermal Network
numGraphs 1
signals Tj_M1,Tj_D1,T_sink,T_amb
signalGraphs Tj_M1:1,Tj_D1:1,T_sink:1,T_amb:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const OPAMP_ACTIVE_FILTER_LIMITER_IPES = `
verbindungLeistungskreisANZAHL 15
verbindungLK (0)
<Verbindung>
label v_in
x[] 6 7 8 9 10 10 10 10 10 10 10 
y[] 7 7 7 7 7 8 9 10 11 12 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label v_sig
x[] 6 6 6 
y[] 11 12 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 6 6 
y[] 17 18 19 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 16 17 18 
y[] 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label v_inv1
x[] 14 15 16 17 18 
y[] 13 13 13 13 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label v_inv1
x[] 14 14 14 14 14 14 14 14 15 16 17 18 
y[] 13 12 11 10 9 8 7 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label v_inv1
x[] 14 14 14 14 14 15 16 17 18 
y[] 6 5 4 3 2 2 2 2 2 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label v_filt
x[] 22 23 24 25 26 27 28 29 30 
y[] 12 12 12 12 12 12 12 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label v_filt
x[] 22 23 24 25 25 25 25 25 25 25 
y[] 6 6 6 6 7 8 9 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_filt
x[] 22 23 24 25 25 25 25 25 
y[] 2 2 2 2 3 4 5 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label v_fb2
x[] 30 29 28 28 28 28 28 
y[] 14 14 14 15 16 17 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label v_fb2
x[] 28 29 30 
y[] 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label v_clip
x[] 34 35 36 37 38 38 38 38 
y[] 13 13 13 13 13 14 15 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label v_clip
x[] 34 35 36 36 36 36 36 36 
y[] 18 18 18 17 16 15 14 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label 0
x[] 28 29 30 31 32 33 34 35 36 37 38 38 38 
y[] 22 22 22 22 22 22 22 22 22 22 22 21 20 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 13

e (0)
<ElementLK>
labelAnfangsKnoten[] /v_sig
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 15
parameter[] 402.0 1.0 100.0 0.0 0.0 0.5 0.0 1.0 0.0 -1.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_sig
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /v_sig
enabledShorted 1
typ 4
uniqueObjectIdentifier 1002
x 6
y 9
parameter[] 402.0 0.6 20000.0 0.0 0.0 0.5 0.0 0.6 0.0 -0.6 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_noise
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1003
x 6
y 21
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /v_inv1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1004
x 12
y 13
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_in
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0/v_inv1
labelEndKnoten[] /v_filt/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1005
x 20
y 12
parameter[] 1.0E8 50.0 0.0 0.0 100.0 100000.0 0.0 15.0 -15.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1006
x 16
y 9
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.2
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_inv1
labelEndKnoten[] /v_filt
enabledShorted 1
typ 1
uniqueObjectIdentifier 1007
x 20
y 6
parameter[] 20000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_f1
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_inv1
labelEndKnoten[] /v_filt
enabledShorted 1
typ 3
uniqueObjectIdentifier 1008
x 20
y 2
parameter[] 1.5E-8 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_f1
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_filt/v_fb2
labelEndKnoten[] /v_clip/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1009
x 32
y 13
parameter[] 1.0E8 50.0 0.0 0.0 100.0 100000.0 0.0 5.0 -5.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP.2
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /v_fb2
labelEndKnoten[] /v_clip
enabledShorted 1
typ 1
uniqueObjectIdentifier 1010
x 32
y 18
parameter[] 30000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_f2
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /v_fb2
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1011
x 28
y 20
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_g2
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /v_clip
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1012
x 38
y 18
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1013
x 28
y 24
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.3
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 42
y 2
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Two-Stage Op-Amp Active Filter & Limiter

Cascaded analog signal-conditioning chain using two **LK_OPV1** operational amplifier macro-models.

### Input Signal
- **U_sig**: 100 Hz, 1.0 Vpk desired sine wave.
- **U_noise**: 20 kHz, 0.6 Vpk high-frequency ripple in series.

### Stage 1: Inverting Active Low-Pass Filter (\`OP.1\`)
- **R_in = 10 kΩ**, **R_f1 = 20 kΩ**, **C_f1 = 15 nF** (±15 V rails).
- DC gain **-2.0**, cutoff **fc = 530 Hz**, attenuating 20 kHz noise by **>31 dB**.

### Stage 2: Non-Inverting Precision Limiter (\`OP.2\`)
- **R_g2 = 10 kΩ**, **R_f2 = 30 kΩ** (gain **+4.0**, **±5.0 V** rails).
- Amplifies the clean 100 Hz sine and clamps peaks squarely at **±5.0 V** into \`R_load\` (10 kΩ).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.03
dt 2.0E-6
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_in)/V(v_filt)/V(v_clip)/I(R_load)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Active Filter & Limiter
numGraphs 3
signals V(v_in),V(v_filt),V(v_clip)
signalGraphs V(v_in):1,V(v_filt):2,V(v_clip):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const SATURABLE_CHOKE_RELUCTANCE_IPES = `
verbindungLeistungskreisANZAHL 6
verbindungLK (0)
<Verbindung>
label v_ac
x[] 6 7 8 9 10 11 12 13 14 
y[] 8 8 8 8 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label v_load
x[] 18 19 20 21 22 23 24 25 26 
y[] 8 8 8 8 8 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 
y[] 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label mmf_src
x[] 6 7 8 9 10 11 12 13 14 
y[] 20 20 20 20 20 20 20 20 20 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label mmf_core
x[] 18 19 20 21 22 23 24 25 26 
y[] 20 20 20 20 20 20 20 20 20 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 
y[] 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 24 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 8

e (0)
<ElementLK>
labelAnfangsKnoten[] /v_ac
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 10
parameter[] 402.0 48.0 50.0 0.0 0.0 0.5 0.0 48.0 0.0 -48.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_ac
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /v_ac
labelEndKnoten[] /v_load
enabledShorted 1
typ 25
uniqueObjectIdentifier 1002
x 16
y 8
parameter[] 0.064 0.0 40.0
parameterString[] /Rm_sat/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog Lrel.1
coupledReferenceID[] 1007
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /v_load
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1003
x 26
y 10
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1004
x 6
y 14
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /0
enabledShorted 1
typ 26
uniqueObjectIdentifier 1005
x 6
y 22
parameter[] 402.0 200.0 50.0 0.0 0.0 0.5 0.0 200.0 0.0 -200.0 0.0 1.0 1.7976931348623157E308 0.0 0.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog MMF.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /mmf_core
enabledShorted 1
typ 24
uniqueObjectIdentifier 1006
x 16
y 20
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog Rm_gap
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /mmf_core
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1007
x 26
y 22
parameter[] 25000.0 0.002 1.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_sat
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] 
enabledShorted 1
typ 31
uniqueObjectIdentifier 1008
x 6
y 26
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[] 
labelEndKnoten[] 
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 32
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Saturable Power Choke & Nonlinear Reluctance

Demonstrates nonlinear magnetic core saturation in both an electrical winding (**REL_INDUCTOR**) and a standalone magnetic reluctance divider (**NONLIN_REL**).

### Subcircuit A: Coupled Saturable Choke
- **U_ac**: 50 Hz, 48 Vpk AC source feeding \`R_load\` (4 Ω).
- **Lrel.1**: 40 turns, L0 = 64 mH, auto-coupled to **Rm_sat** (tanh curve, Rm0 = 25 kA/Wb, Phi_sat = 2.0 mWb).
- Saturation knee at **I_knee ≈ 1.25 A** creates peaky magnetizing current and flat-topped flux \`Phi_Lrel.1\`.

### Subcircuit B: Magnetic Reluctance Divider
- **MMF.1**: 50 Hz, 200 A-turns sinusoidal magnetomotive force.
- **Rm_gap (10 kA/Wb)** in series with **Rm_sat (NONLIN_REL)**: flux saturates cleanly near **±2.0 mWb** while most MMF drops across the saturated core.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.06
dt 2.0E-5
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_ac)/V(v_load)/I(Lrel.1)/Phi_Lrel.1/V(mmf_core)/I(Rm_sat)
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Saturable Choke
numGraphs 3
signals V(v_ac),V(v_load),I(Lrel.1),Phi_Lrel.1
signalGraphs V(v_ac):1,V(v_load):1,I(Lrel.1):2,Phi_Lrel.1:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Magnetic Reluctance Divider
numGraphs 2
signals V(mmf_core),I(Rm_sat)
signalGraphs V(mmf_core):1,I(Rm_sat):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const SYNC_BUCK_DUAL_THERMAL_IPES = `
verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw
x[] 14 15 16 17 18 19 20 21 22 23 24 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_out
x[] 28 29 30 31 32 33 34 35 36 37 38 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 2
verbindungCONTROL (0)
<Verbindung>
label pwm_hi
x[] 10 11 12 
y[] 15 15 15 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm_lo
x[] 26 27 28 
y[] 15 15 15 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 9
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 8 8 8 8 8 8 9 10 
y[] 28 27 26 25 24 23 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label 0
x[] 8 9 10 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label Tj_hi
x[] 14 15 16 
y[] 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (3)
<Verbindung>
label T_case_hi
x[] 20 21 22 
y[] 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (4)
<Verbindung>
label Tj_lo
x[] 14 15 16 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (5)
<Verbindung>
label T_case_lo
x[] 20 21 22 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (6)
<Verbindung>
label T_sink
x[] 26 27 28 28 28 28 29 30 
y[] 22 22 22 23 24 25 25 25 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (7)
<Verbindung>
label T_sink
x[] 26 27 28 28 28 28 
y[] 28 28 28 27 26 25 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (8)
<Verbindung>
label T_amb
x[] 34 35 36 37 38 
y[] 25 25 25 25 25 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 8

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.000000E+07 0.06 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 3.000000E-05 1.500000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_HI/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog S_hi
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.06
uf 0.0
kON 3e-05
kOFF 1.5e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 1.000000E+07 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 1.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_LO/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S_lo
coupledReferenceID[] 2004
<Verluste>
verlustTyp 1
rON 0.04
uf 0.0
kON 1e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 22
y 8
parameter[] 0.02 0.7 0.02 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D_body
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 2
uniqueObjectIdentifier 1005
x 26
y 6
parameter[] 0.0001 5.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_f
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1006
x 32
y 8
parameter[] 0.0001 12.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_f
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1007
x 38
y 8
parameter[] 2.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1008
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

controlANZAHL 4
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_hi
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 8
y 15
parameter[] 404.0 1.0 50000.0 0.000000E+00 0.000000E+00 0.25 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_HI
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.25
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_hi
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 14
y 15
parameter[] 0.000000E+00
parameterString[] /S_hi/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_HI
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_lo
enabledShorted 1
typ 4
uniqueObjectIdentifier 2003
x 24
y 15
parameter[] 404.0 1.0 50000.0 0.000000E+00 1.6964600329384885 0.71 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_LO
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.71
phase 1.6964600329384885
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_lo
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2004
x 30
y 15
parameter[] 0.000000E+00
parameterString[] /S_lo/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_LO
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

thermANZAHL 9
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_hi
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 22
parameter[] 403.0 0.000000E+00
parameterString[] /S_hi/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_hi
coupledReferenceID[] 1002
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_hi
labelEndKnoten[] /T_case_hi
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 18
y 22
parameter[] 2.5 0.001 40.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_hi
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /T_case_hi
labelEndKnoten[] /T_sink
enabledShorted 1
typ 46
uniqueObjectIdentifier 3003
x 24
y 22
parameter[] 0.8
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Rth_tim1
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_lo
enabledShorted 1
typ 41
uniqueObjectIdentifier 3004
x 12
y 28
parameter[] 403.0 0.000000E+00
parameterString[] /S_lo/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_lo
coupledReferenceID[] 1003
<\\ElementTHERM>

eTH (4)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_lo
labelEndKnoten[] /T_case_lo
enabledShorted 1
typ 42
uniqueObjectIdentifier 3005
x 18
y 28
parameter[] 2.0 0.001 40.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_lo
<\\ElementTHERM>

eTH (5)
<ElementTHERM>
labelAnfangsKnoten[] /T_case_lo
labelEndKnoten[] /T_sink
enabledShorted 1
typ 46
uniqueObjectIdentifier 3006
x 24
y 28
parameter[] 0.8
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Rth_tim2
<\\ElementTHERM>

eTH (6)
<ElementTHERM>
labelAnfangsKnoten[] /T_sink
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3007
x 32
y 25
parameter[] 1.8 0.002 40.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_sink
<\\ElementTHERM>

eTH (7)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3008
x 38
y 27
parameter[] 401.0 40.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (8)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3009
x 8
y 30
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 42
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 28
<markdownText>
# Sync Buck with Dual-MOSFET Thermal Tree

**48 V -> 12 V** synchronous buck converter (50 kHz) with separate high-side and low-side thermal paths, thermal interface materials (TIM), and a **40 °C** ambient.

### Power Stage
- **S_hi (D=0.26)** & **S_lo (D=0.72, 180° phase)**: Active switching pair with \`<Verluste>\` loss models.
- **L_f = 100 µH**, **C_f = 100 µF**, **R_load = 2.0 Ω** (~72 W output).

### Coupled Thermal Tree
- **Pv_hi -> MOD_hi (2.5 K/W) -> Rth_tim1 (0.8 K/W) -> T_sink**
- **Pv_lo -> MOD_lo (2.0 K/W) -> Rth_tim2 (0.8 K/W) -> T_sink**
- **MOD_sink (1.8 K/W, 2 mJ/K) -> Tamb.1 (40 °C)**
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/I(L_f)/Tj_hi/Tj_lo/T_sink/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Power Stage
numGraphs 2
signals V(v_out),I(L_f)
signalGraphs V(v_out):1,I(L_f):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Thermal Tree
numGraphs 1
signals Tj_hi,Tj_lo,T_sink,T_amb
signalGraphs Tj_hi:1,Tj_lo:1,T_sink:1,T_amb:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const HBRIDGE_INVERTER_THERMAL_IPES = `
verbindungLeistungskreisANZAHL 12
verbindungLK (0)
<Verbindung>
label dc_p
x[] 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 8 7 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 12 13 14 15 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label out_a
x[] 14 14 14 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label out_a
x[] 14 15 16 17 18 19 20 
y[] 11 11 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label out_a
x[] 18 18 18 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label load_p
x[] 24 25 26 
y[] 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label load_p
x[] 25 25 25 25 25 26 
y[] 11 12 13 14 15 15 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label out_b
x[] 30 31 32 33 34 35 36 
y[] 11 11 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label out_b
x[] 30 31 32 32 32 32 32 
y[] 15 15 15 14 13 12 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label out_b
x[] 36 36 36 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label out_b
x[] 40 40 40 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label out_b
x[] 36 37 38 39 40 
y[] 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 4
verbindungCONTROL (0)
<Verbindung>
label pwm_a
x[] 8 9 10 
y[] 20 20 20 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm_a
x[] 9 9 9 10 11 12 13 14 15 16 16 16 
y[] 20 19 18 18 18 18 18 18 18 18 19 20 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (2)
<Verbindung>
label pwm_b
x[] 28 29 30 
y[] 20 20 20 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (3)
<Verbindung>
label pwm_b
x[] 29 29 29 30 31 32 33 34 35 36 36 36 
y[] 20 19 18 18 18 18 18 18 18 18 19 20 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 11
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 8 8 8 8 8 8 8 8 8 8 8 8 8 9 10 
y[] 39 38 37 36 35 34 33 32 31 30 29 28 27 26 26 26 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label 0
x[] 8 9 10 
y[] 30 30 30 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label 0
x[] 8 9 10 
y[] 35 35 35 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (3)
<Verbindung>
label 0
x[] 8 9 10 
y[] 39 39 39 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (4)
<Verbindung>
label Tj_legA
x[] 14 15 16 16 16 17 18 
y[] 26 26 26 27 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (5)
<Verbindung>
label Tj_legA
x[] 14 15 16 16 16 
y[] 30 30 30 29 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (6)
<Verbindung>
label Tj_legB
x[] 14 15 16 16 16 17 18 
y[] 35 35 35 36 37 37 37 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (7)
<Verbindung>
label Tj_legB
x[] 14 15 16 16 16 
y[] 39 39 39 38 37 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (8)
<Verbindung>
label T_plate
x[] 22 23 24 25 26 26 26 26 26 27 28 
y[] 28 28 28 28 28 29 30 31 32 32 32 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (9)
<Verbindung>
label T_plate
x[] 22 23 24 25 26 26 26 26 26 26 
y[] 37 37 37 37 37 36 35 34 33 32 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (10)
<Verbindung>
label T_amb
x[] 32 33 34 35 36 
y[] 32 32 32 32 32 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 13

e (0)
<ElementLK>
labelAnfangsKnoten[] /dc_p
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 10
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_dc
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1002
x 6
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /dc_p
labelEndKnoten[] /out_a
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 14
y 8
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /dc_p
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 18
y 8
parameter[] 0.04 0.8 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1005
x 14
y 14
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_3/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S3
coupledReferenceID[] 2004
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_a
enabledShorted 1
typ 6
uniqueObjectIdentifier 1006
x 18
y 14
parameter[] 0.04 0.8 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D3
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /dc_p
labelEndKnoten[] /out_b
enabledShorted 1
typ 7
uniqueObjectIdentifier 1007
x 36
y 8
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_2/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S2
coupledReferenceID[] 2003
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /dc_p
enabledShorted 1
typ 6
uniqueObjectIdentifier 1008
x 40
y 8
parameter[] 0.04 0.8 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D2
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /out_b
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1009
x 36
y 14
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_4/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog S4
coupledReferenceID[] 2005
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /out_b
enabledShorted 1
typ 6
uniqueObjectIdentifier 1010
x 40
y 14
parameter[] 0.04 0.8 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D4
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /out_a
labelEndKnoten[] /load_p
enabledShorted 1
typ 2
uniqueObjectIdentifier 1011
x 22
y 11
parameter[] 0.002 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_f
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
typ 1
uniqueObjectIdentifier 1012
x 28
y 11
parameter[] 8.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_load
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /load_p
labelEndKnoten[] /out_b
enabledShorted 1
typ 3
uniqueObjectIdentifier 1013
x 28
y 15
parameter[] 2.200000E-05 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_f
<\\ElementLK>

controlANZAHL 6
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_a
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 6
y 20
parameter[] 404.0 1.0 50.0 0.000000E+00 0.000000E+00 0.48 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_A
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50.0
tastverhaeltnis 0.48
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_a
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 12
y 20
parameter[] 0.000000E+00
parameterString[] /S1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_1
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_a
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2005
x 18
y 20
parameter[] 0.000000E+00
parameterString[] /S4/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_4
coupledReferenceID[] 1009
copyCoupledReferenceID[] 1009
<\\ElementCONTROL>

c (3)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_b
enabledShorted 1
typ 4
uniqueObjectIdentifier 2006
x 26
y 20
parameter[] 404.0 1.0 50.0 0.000000E+00 3.141592653589793 0.48 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM_B
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50.0
tastverhaeltnis 0.48
phase 3.141592653589793
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (4)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_b
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2003
x 32
y 20
parameter[] 0.000000E+00
parameterString[] /S2/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_2
coupledReferenceID[] 1007
copyCoupledReferenceID[] 1007
<\\ElementCONTROL>

c (5)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_b
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2004
x 38
y 20
parameter[] 0.000000E+00
parameterString[] /S3/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_3
coupledReferenceID[] 1005
copyCoupledReferenceID[] 1005
<\\ElementCONTROL>

thermANZAHL 9
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_legA
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 26
parameter[] 403.0 0.000000E+00
parameterString[] /S1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_1
coupledReferenceID[] 1003
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_legA
enabledShorted 1
typ 41
uniqueObjectIdentifier 3002
x 12
y 30
parameter[] 403.0 0.000000E+00
parameterString[] /S3/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_2
coupledReferenceID[] 1005
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_legA
labelEndKnoten[] /T_plate
enabledShorted 1
typ 42
uniqueObjectIdentifier 3003
x 20
y 28
parameter[] 2.5 0.0015 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_legA
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_legB
enabledShorted 1
typ 41
uniqueObjectIdentifier 3004
x 12
y 35
parameter[] 403.0 0.000000E+00
parameterString[] /S2/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_3
coupledReferenceID[] 1007
<\\ElementTHERM>

eTH (4)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_legB
enabledShorted 1
typ 41
uniqueObjectIdentifier 3005
x 12
y 39
parameter[] 403.0 0.000000E+00
parameterString[] /S4/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_4
coupledReferenceID[] 1009
<\\ElementTHERM>

eTH (5)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_legB
labelEndKnoten[] /T_plate
enabledShorted 1
typ 42
uniqueObjectIdentifier 3006
x 20
y 37
parameter[] 2.5 0.0015 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_legB
<\\ElementTHERM>

eTH (6)
<ElementTHERM>
labelAnfangsKnoten[] /T_plate
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3007
x 30
y 32
parameter[] 1.5 0.002 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_plate
<\\ElementTHERM>

eTH (7)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3008
x 36
y 34
parameter[] 401.0 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (8)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3009
x 8
y 41
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 28
<markdownText>
# H-Bridge 50 Hz Inverter + Thermal Stack

Full-bridge **48 V DC -> 50 Hz AC** inverter with 4 active switches (\`S1..S4\`) and a 4-chip coupled Cauer thermal stack sharing a cold-plate at **30 °C**.

### Electrical Stage
- **S1/S4 & S2/S3**: Complementary 50 Hz drives (D=0.48 dead-band).
- **LC Output Filter**: \`L_f = 2 mH\`, \`C_f = 22 µF\`, \`R_load = 8.0 Ω\`.

### 4-Switch Thermal Stack
- **Leg A**: \`Pv_1 + Pv_2\` summed into \`MOD_legA\` (2.5 K/W, 1.5 mJ/K).
- **Leg B**: \`Pv_3 + Pv_4\` summed into \`MOD_legB\` (2.5 K/W, 1.5 mJ/K).
- **Shared Cold-Plate**: \`MOD_plate\` (1.5 K/W, 2 mJ/K) -> \`Tamb.1\` (30 °C).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.04
dt 2.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(out_a|out_b)/V(load_p|out_b)/I(L_f)/Tj_legA/Tj_legB/T_plate/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name H-Bridge Output
numGraphs 2
signals V(out_a|out_b),V(load_p|out_b),I(L_f)
signalGraphs V(out_a|out_b):1,V(load_p|out_b):1,I(L_f):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name 4-Switch Thermal Stack
numGraphs 1
signals Tj_legA,Tj_legB,T_plate,T_amb
signalGraphs Tj_legA:1,Tj_legB:1,T_plate:1,T_amb:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const BOOST_THERMAL_CASCADE_IPES = `
verbindungLeistungskreisANZAHL 4
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw
x[] 14 15 16 17 18 19 20 21 22 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_out
x[] 26 27 28 29 30 31 32 33 34 35 36 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 14 15 16 
y[] 15 15 15 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 8
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 8 8 8 8 8 8 9 10 
y[] 28 27 26 25 24 23 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label 0
x[] 8 9 10 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label Tj_M1
x[] 14 15 16 
y[] 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (3)
<Verbindung>
label T_pkgM
x[] 20 21 22 
y[] 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (4)
<Verbindung>
label Tj_D1
x[] 14 15 16 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (5)
<Verbindung>
label T_sink
x[] 26 27 28 28 28 28 29 30 
y[] 22 22 22 23 24 25 25 25 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (6)
<Verbindung>
label T_sink
x[] 20 21 22 23 24 25 26 27 28 28 28 28 
y[] 28 28 28 28 28 28 28 28 28 27 26 25 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (7)
<Verbindung>
label T_amb
x[] 34 35 36 37 38 
y[] 25 25 25 25 25 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 7

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 24.0 0.000000E+00 -24.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw
enabledShorted 1
typ 2
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 0.00022 7.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_boost
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 1.000000E+07 0.08 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 3.000000E-05 2.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.08
uf 0.0
kON 3e-05
kOFF 2e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 6
uniqueObjectIdentifier 1004
x 24
y 6
parameter[] 0.05 0.8 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog D.1
<Verluste>
verlustTyp 1
rON 0.05
uf 0.8
kON 0.0
kOFF 0.0
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 30
y 8
parameter[] 0.0001 46.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 36
y 8
parameter[] 12.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1007
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 12
y 15
parameter[] 404.0 1.0 25000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 18
y 15
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1003
copyCoupledReferenceID[] 1003
<\\ElementCONTROL>

thermANZAHL 8
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_M1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 22
parameter[] 403.0 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_M1
coupledReferenceID[] 1003
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_M1
labelEndKnoten[] /T_pkgM
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 18
y 22
parameter[] 1.8 0.0008 35.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_dieM
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /T_pkgM
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3003
x 24
y 22
parameter[] 1.4 0.0012 35.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_pkgM
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_D1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3004
x 12
y 28
parameter[] 403.0 0.000000E+00
parameterString[] /D.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_D1
coupledReferenceID[] 1004
<\\ElementTHERM>

eTH (4)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_D1
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3005
x 18
y 28
parameter[] 2.5 0.001 35.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_dieD
<\\ElementTHERM>

eTH (5)
<ElementTHERM>
labelAnfangsKnoten[] /T_sink
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3006
x 32
y 25
parameter[] 1.5 0.002 35.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD_hs
<\\ElementTHERM>

eTH (6)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3007
x 38
y 27
parameter[] 401.0 35.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (7)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3008
x 8
y 30
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 42
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 28
<markdownText>
# Boost Converter + 4-Stage Thermal Cascade

**24 V -> 48 V** step-up converter (25 kHz) with a multi-layer Cauer thermal cascade from silicon die to ambient.

### Electrical Stage
- **L_boost = 220 µH**, **M.1 (D=0.5)**, **D.1 (Uf=0.8 V)**, **C_out = 100 µF**, **R_load = 12 Ω**.

### 4-Stage Cauer Cascade
- **MOSFET Path**: \`Pv_M1 -> MOD_dieM (1.8 K/W) -> T_pkgM -> MOD_pkgM (1.4 K/W) -> T_sink\`
- **Diode Path**: \`Pv_D1 -> MOD_dieD (2.5 K/W) -> T_sink\`
- **Heatsink**: \`MOD_hs (1.5 K/W, 2 mJ/K) -> Tamb.1 (35 °C)\`
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.025
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/I(L_boost)/Tj_M1/T_pkgM/Tj_D1/T_sink/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Boost Converter
numGraphs 2
signals V(v_out),I(L_boost)
signalGraphs V(v_out):1,I(L_boost):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name 4-Stage Thermal Cascade
numGraphs 1
signals Tj_M1,T_pkgM,Tj_D1,T_sink,T_amb
signalGraphs Tj_M1:1,T_pkgM:1,Tj_D1:1,T_sink:1,T_amb:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const AUTOMOTIVE_CISPR25_BOOST_EMC_IPES = `
verbindungLeistungskreisANZAHL 15
verbindungLK (0)
<Verbindung>
label bat
x[] 6 6 6 7 8 9 10 
y[] 8 7 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eut_in
x[] 14 15 16 17 18 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label eut_in
x[] 16 16 16 
y[] 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label bus_f
x[] 22 23 24 25 26 27 28 29 30 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label bus_f
x[] 24 24 24 
y[] 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label sw
x[] 34 35 36 37 38 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label sw
x[] 36 36 36 
y[] 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label v_out
x[] 42 43 44 45 46 47 48 48 48 
y[] 6 6 6 6 6 6 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label v_out
x[] 44 44 44 
y[] 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label 0
x[] 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 45 46 47 48 
y[] 12 13 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label 0
x[] 16 16 16 
y[] 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label 0
x[] 24 24 24 
y[] 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label 0
x[] 36 36 36 
y[] 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label 0
x[] 44 44 44 
y[] 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label 0
x[] 48 48 48 
y[] 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 30 31 32 
y[] 19 19 19 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 13

e (0)
<ElementLK>
labelAnfangsKnoten[] /bat
labelEndKnoten[] /eut_in
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN.1
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 10
parameter[] 4.700000E-06 12.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_emi1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /bus_f
enabledShorted 1
typ 2
uniqueObjectIdentifier 1004
x 20
y 6
parameter[] 1.000000E-05 4.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_emi
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /bus_f
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 24
y 10
parameter[] 2.200000E-05 12.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_emi2
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /bus_f
labelEndKnoten[] /sw
enabledShorted 1
typ 2
uniqueObjectIdentifier 1008
x 32
y 6
parameter[] 0.0001 4.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_boost
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /0
enabledShorted 1
typ 7
uniqueObjectIdentifier 1009
x 36
y 10
parameter[] 1.000000E+07 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.05
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 6
uniqueObjectIdentifier 1010
x 40
y 6
parameter[] 0.04 0.6 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog D.1
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1011
x 44
y 10
parameter[] 0.0001 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1012
x 48
y 10
parameter[] 10.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1013
x 6
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /bat
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 10
parameter[] 401.0 12.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 12.0 0.000000E+00 -12.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_bat
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /bus_f
labelEndKnoten[] /dmp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 28
y 8
parameter[] 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_d
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /dmp
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 28
y 12
parameter[] 2.200000E-05 12.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_d
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 28
y 19
parameter[] 404.0 1.0 50000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 50000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 34
y 19
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1009
copyCoupledReferenceID[] 1009
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 52
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Automotive CISPR-25 Boost + Pi Filter

**12 V -> 24 V** automotive boost converter (50 kHz) tested through a **CISPR-25 LISN** (\`5 µH / 50 Ω\`) with a damped LC Pi input filter.

### EMC Input Stage
- **LISN.1 (preset 1)**: CISPR-25 automotive impedance network exposing \`LISN.1_meas\`.
- **Damped Pi Filter**: \`C_emi1 = 4.7 µF\`, \`L_emi = 10 µH\`, \`C_emi2 = 22 µF\`, plus \`R_d (1 Ω) + C_d (22 µF)\` damping leg.

### Boost Stage
- \`L_boost = 100 µH\`, \`M.1 (50 kHz, D=0.5)\`, \`D.1\`, \`C_out = 100 µF\`, \`R_load = 10 Ω\`.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.01
dt 5.0E-07
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/V(eut_in)/LISN.1_meas/I(L_boost)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name CISPR-25 Conducted EMI
numGraphs 3
signals V(v_out),V(eut_in),LISN.1_meas,I(L_boost)
signalGraphs V(v_out):1,V(eut_in):1,LISN.1_meas:2,I(L_boost):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const AEROSPACE_MIL461_BUCKBOOST_EMC_IPES = `
verbindungLeistungskreisANZAHL 5
verbindungLK (0)
<Verbindung>
label in_bus
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eut_in
x[] 14 15 16 17 18 19 20 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label sw
x[] 24 25 26 27 28 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_neg
x[] 32 33 34 35 36 37 38 39 40 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 18 19 20 
y[] 15 15 15 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 3
verbindungTHERM (0)
<Verbindung>
label 0
x[] 10 11 12 
y[] 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label Tj_M1
x[] 16 17 18 19 20 
y[] 22 22 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label T_bay
x[] 24 25 26 27 28 
y[] 22 22 22 22 22 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 9

e (0)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 28.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 28.0 0.000000E+00 -28.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_28v
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /eut_in
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 2.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 1.500000E-05 28.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_in
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1004
x 22
y 6
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 2e-05
kOFF 1e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /0
enabledShorted 1
typ 2
uniqueObjectIdentifier 1005
x 26
y 8
parameter[] 0.00015 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog L_bb
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /sw
enabledShorted 1
typ 6
uniqueObjectIdentifier 1006
x 30
y 6
parameter[] 0.05 0.7 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 504
idStringDialog D.1
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 34
y 8
parameter[] 0.0001 -17.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_neg
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 40
y 8
parameter[] 6.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1009
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 16
y 15
parameter[] 404.0 1.0 25000.0 0.000000E+00 0.000000E+00 0.4 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.4
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 22
y 15
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1004
copyCoupledReferenceID[] 1004
<\\ElementCONTROL>

thermANZAHL 4
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_M1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 14
y 22
parameter[] 403.0 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv_M1
coupledReferenceID[] 1004
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_M1
labelEndKnoten[] /T_bay
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 22
y 22
parameter[] 3.0 0.001 50.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.1
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /T_bay
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3003
x 28
y 24
parameter[] 401.0 50.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3004
x 10
y 24
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 44
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Avionics MIL-STD-461 Buck-Boost

**28 V DC** avionics bus feeding an inverting buck-boost converter (**~ -17 V** output) through a **MIL-STD-461 LISN** with thermal modeling in a **50 °C** equipment bay.

### EMC & Power Stage
- **LISN.1 (preset 2)**: MIL-STD-461 (\`50 µH / 0.25 µF / 50 Ω\`).
- **Inverting Buck-Boost**: \`M.1 (25 kHz, D=0.40)\`, \`L_bb = 150 µH\`, \`D.1\`, \`C_out = 100 µF\`, \`R_load = 6 Ω\`.

### Thermal Stage
- \`Pv_M1\` (coupled to \`M.1\`) -> \`MOD.1 (3.0 K/W, 1 mJ/K)\` -> \`Tamb.1 (50 °C)\`.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_neg)/V(eut_in)/LISN.1_meas/I(L_bb)/Tj_M1/T_bay
<graphRegisters>
count 2
<graphRegister>
id osci_1
name MIL-STD-461 Power & EMI
numGraphs 3
signals V(v_neg),V(eut_in),LISN.1_meas,I(L_bb)
signalGraphs V(v_neg):1,V(eut_in):1,LISN.1_meas:2,I(L_bb):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Avionics Bay Thermal
numGraphs 1
signals Tj_M1,T_bay
signalGraphs Tj_M1:1,T_bay:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const DUAL_LISN_EMI_FILTER_BENCH_IPES = `
verbindungLeistungskreisANZAHL 11
verbindungLK (0)
<Verbindung>
label inA
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eutA
x[] 14 15 16 17 18 19 20 21 22 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label swA
x[] 26 27 28 29 30 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_outA
x[] 34 35 36 37 38 39 40 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label inB
x[] 6 7 8 9 10 
y[] 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label eutB
x[] 14 15 16 17 18 
y[] 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label busB
x[] 22 23 24 25 26 
y[] 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label swB
x[] 30 31 32 33 34 
y[] 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_outB
x[] 38 39 40 41 42 43 44 
y[] 18 18 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 
y[] 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 2
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 18 19 20 21 22 
y[] 28 28 28 28 28 
enabled true
connectorType 1
<\\Verbindung>

verbindungCONTROL (1)
<Verbindung>
label pwm_g
x[] 20 20 20 21 22 23 24 25 26 27 28 28 28 
y[] 28 27 26 26 26 26 26 26 26 26 26 27 28 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 20

e (0)
<ElementLK>
labelAnfangsKnoten[] /inA
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_inA
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /inA
labelEndKnoten[] /eutA
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN_A
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eutA
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 2.200000E-06 48.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_raw
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /eutA
labelEndKnoten[] /swA
enabledShorted 1
typ 7
uniqueObjectIdentifier 1004
x 24
y 6
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_A/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M_A
coupledReferenceID[] 2002
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /swA
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 28
y 8
parameter[] 0.05 0.7 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D_A
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /swA
labelEndKnoten[] /v_outA
enabledShorted 1
typ 2
uniqueObjectIdentifier 1006
x 32
y 6
parameter[] 0.0002 3.8
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_A
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_outA
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 36
y 8
parameter[] 0.0001 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_outA
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_outA
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 40
y 8
parameter[] 6.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_loadA
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1009
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /inB
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1011
x 6
y 20
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_inB
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /inB
labelEndKnoten[] /eutB
enabledShorted 1
typ 13
uniqueObjectIdentifier 1012
x 12
y 18
parameter[] 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN_B
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /eutB
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1013
x 16
y 20
parameter[] 4.700000E-06 48.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_f1
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /eutB
labelEndKnoten[] /busB
enabledShorted 1
typ 2
uniqueObjectIdentifier 1014
x 20
y 18
parameter[] 4.700000E-05 2.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_emi
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /busB
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1015
x 24
y 20
parameter[] 2.200000E-05 48.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_f2
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /busB
labelEndKnoten[] /swB
enabledShorted 1
typ 7
uniqueObjectIdentifier 1016
x 28
y 18
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE_B/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M_B
coupledReferenceID[] 2003
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /swB
enabledShorted 1
typ 6
uniqueObjectIdentifier 1017
x 32
y 20
parameter[] 0.05 0.7 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D_B
<\\ElementLK>

e (16)
<ElementLK>
labelAnfangsKnoten[] /swB
labelEndKnoten[] /v_outB
enabledShorted 1
typ 2
uniqueObjectIdentifier 1018
x 36
y 18
parameter[] 0.0002 3.8
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_B
<\\ElementLK>

e (17)
<ElementLK>
labelAnfangsKnoten[] /v_outB
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1019
x 40
y 20
parameter[] 0.0001 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_outB
<\\ElementLK>

e (18)
<ElementLK>
labelAnfangsKnoten[] /v_outB
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1020
x 44
y 20
parameter[] 6.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_loadB
<\\ElementLK>

e (19)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1021
x 6
y 24
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

controlANZAHL 3
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 16
y 28
parameter[] 404.0 1.0 25000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 24
y 28
parameter[] 0.000000E+00
parameterString[] /M_A/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_A
coupledReferenceID[] 1004
copyCoupledReferenceID[] 1004
<\\ElementCONTROL>

c (2)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2003
x 30
y 28
parameter[] 0.000000E+00
parameterString[] /M_B/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE_B
coupledReferenceID[] 1016
copyCoupledReferenceID[] 1016
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 48
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Dual-LISN EMI Filter Benchmark

Side-by-side comparison of conducted emissions on two identical **48 V -> 23 V** buck converters (25 kHz, 6 Ω load) measured through **CISPR 16-1-2 LISNs**.

### Channel A — Unfiltered (\`LISN_A_meas\`)
- Only a minimal \`2.2 µF\` input capacitor \`C_raw\` absorbs switching current pulses.

### Channel B — LC-Filtered (\`LISN_B_meas\`)
- Input LC filter (\`C_f1 = 4.7 µF\`, \`L_emi = 47 µH\`, \`C_f2 = 22 µF\`) strongly attenuates conducted ripple seen by \`LISN_B\`.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.01
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_outA)/V(v_outB)/LISN_A_meas/LISN_B_meas
<graphRegisters>
count 1
<graphRegister>
id osci_1
name EMI Filter Benchmark
numGraphs 3
signals V(v_outA),V(v_outB),LISN_A_meas,LISN_B_meas
signalGraphs V(v_outA):1,V(v_outB):1,LISN_A_meas:2,LISN_B_meas:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const OPAMP_INSTRUMENTATION_AMP_IPES = `
verbindungLeistungskreisANZAHL 18
verbindungLK (0)
<Verbindung>
label v_in_n
x[] 6 6 6 6 6 
y[] 10 11 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 6 
y[] 18 19 20 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_in_p
x[] 6 7 8 9 10 11 12 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_in_n
x[] 6 7 8 9 9 9 9 9 10 11 12 
y[] 12 12 12 12 13 14 15 16 16 16 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label v_g1
x[] 12 11 10 10 10 
y[] 8 8 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label v_g1
x[] 12 13 14 15 16 16 16 
y[] 8 8 8 8 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label v_g2
x[] 12 11 10 10 10 10 10 
y[] 18 18 18 17 16 15 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label v_g2
x[] 16 15 15 15 15 15 14 13 12 
y[] 14 14 15 16 17 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label v_a1
x[] 16 17 18 19 20 21 22 
y[] 7 7 7 7 7 7 7 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_a1
x[] 20 20 20 20 
y[] 7 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label v_a2
x[] 16 17 18 19 20 21 22 
y[] 17 17 17 17 17 17 17 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label v_a2
x[] 20 20 20 20 
y[] 17 16 15 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label v_d_p
x[] 26 27 28 28 
y[] 7 7 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label v_d_p
x[] 28 29 29 29 29 29 30 
y[] 7 7 8 9 10 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label v_d_m
x[] 26 27 28 29 29 29 29 29 30 
y[] 17 17 17 17 16 15 14 13 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (15)
<Verbindung>
label v_d_m
x[] 29 29 30 
y[] 17 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label v_out
x[] 34 35 36 37 38 
y[] 12 12 12 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (17)
<Verbindung>
label v_out
x[] 34 35 36 36 36 36 36 36 36 
y[] 18 18 18 17 16 15 14 13 12 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 16

e (0)
<ElementLK>
labelAnfangsKnoten[] /v_in_n
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 16
parameter[] 402.0 4.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 4.0 0.000000E+00 -4.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_cm
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /v_in_p
labelEndKnoten[] /v_in_n
enabledShorted 1
typ 4
uniqueObjectIdentifier 1002
x 6
y 8
parameter[] 402.0 0.3 500.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.3 0.000000E+00 -0.3 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_diff
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1003
x 6
y 22
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /v_in_p/v_g1
labelEndKnoten[] /v_a1/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1004
x 14
y 7
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /v_in_n/v_g2
labelEndKnoten[] /v_a2/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1005
x 14
y 17
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_2
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_g1
labelEndKnoten[] /v_a1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 18
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_1
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_g1
labelEndKnoten[] /v_g2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1007
x 10
y 12
parameter[] 2000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_g
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_g2
labelEndKnoten[] /v_a2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 18
y 14
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_2
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_d_p/v_d_m
labelEndKnoten[] /v_out/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1011
x 32
y 12
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_3
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1015
x 38
y 14
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1016
x 38
y 18
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.3
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /v_a1
labelEndKnoten[] /v_d_p
enabledShorted 1
typ 1
uniqueObjectIdentifier 1009
x 24
y 7
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_a
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /v_a2
labelEndKnoten[] /v_d_m
enabledShorted 1
typ 1
uniqueObjectIdentifier 1010
x 24
y 17
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_b
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /v_d_m
labelEndKnoten[] /v_out
enabledShorted 1
typ 1
uniqueObjectIdentifier 1012
x 32
y 18
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_c
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /v_d_p
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1013
x 28
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_d
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1014
x 28
y 14
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 42
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 24
<markdownText>
# 3-Op-Amp Instrumentation Amplifier

Classic high-CMRR **3-Op-Amp** differential measurement stage using \`LK_OPV1\` macro-models (±15 V rails).

### Inputs
- **V_cm**: 50 Hz, 4.0 Vpk (8 Vpp) common-mode interference.
- **V_diff**: 500 Hz, 0.3 Vpk (0.6 Vpp) differential sensor signal.

### Gain & CMRR
- Gain \`G = 1 + 2·R_1 / R_g = 1 + 20k / 2k = 11\`.
- Output \`V(v_out) ≈ 6.6 Vpp\` pure 500 Hz sine with the 8 Vpp 50 Hz common-mode signal rejected.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.025
dt 5.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_in_p)/V(v_in_n)/V(v_out)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Instrumentation Amp (CMRR)
numGraphs 2
signals V(v_in_p),V(v_in_n),V(v_out)
signalGraphs V(v_in_p):1,V(v_in_n):1,V(v_out):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const OPAMP_SALLEN_KEY_BUTTERWORTH_IPES = `
verbindungLeistungskreisANZAHL 17
verbindungLK (0)
<Verbindung>
label v_s1
x[] 6 6 6 
y[] 11 12 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 6 
y[] 17 18 19 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_in
x[] 6 7 7 7 7 8 
y[] 7 7 8 9 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label n1
x[] 12 13 14 
y[] 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label n1
x[] 13 13 13 13 13 14 15 16 
y[] 10 9 8 7 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label p1
x[] 18 19 20 21 22 
y[] 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label p1
x[] 18 18 18 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label v_mid
x[] 20 21 22 23 24 25 26 26 26 26 26 26 
y[] 6 6 6 6 6 6 6 7 8 9 10 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label v_mid
x[] 22 22 22 23 24 25 26 26 26 26 
y[] 12 13 14 14 14 14 14 13 12 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_mid
x[] 26 27 27 28 
y[] 11 11 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label n2
x[] 32 33 34 
y[] 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label n2
x[] 33 33 33 33 33 34 35 36 
y[] 10 9 8 7 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label p2
x[] 38 39 40 41 42 
y[] 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label p2
x[] 38 38 38 
y[] 10 11 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label v_out
x[] 40 41 42 43 44 45 46 46 46 46 46 46 
y[] 6 6 6 6 6 6 6 7 8 9 10 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (15)
<Verbindung>
label v_out
x[] 42 42 42 43 44 45 46 46 46 46 
y[] 12 13 14 14 14 14 14 13 12 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label v_out
x[] 46 47 48 48 
y[] 11 11 11 12 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 17

e (0)
<ElementLK>
labelAnfangsKnoten[] /v_s1
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 15
parameter[] 402.0 1.0 200.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 1.0 0.000000E+00 -1.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_pass
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /v_s1
enabledShorted 1
typ 4
uniqueObjectIdentifier 1002
x 6
y 9
parameter[] 402.0 1.0 5000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 1.0 0.000000E+00 -1.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_stop
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1003
x 6
y 21
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /n1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1004
x 10
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /n1
labelEndKnoten[] /p1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1005
x 16
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R2
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /n1
labelEndKnoten[] /v_mid
enabledShorted 1
typ 3
uniqueObjectIdentifier 1006
x 18
y 6
parameter[] 1.720000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C1
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /p1
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 18
y 14
parameter[] 1.470000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C2
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1008
x 18
y 18
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /p1/v_mid
labelEndKnoten[] /v_mid/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1009
x 24
y 11
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_1
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /v_mid
labelEndKnoten[] /n2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1010
x 30
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R3
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /n2
labelEndKnoten[] /p2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1011
x 36
y 10
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R4
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /n2
labelEndKnoten[] /v_out
enabledShorted 1
typ 3
uniqueObjectIdentifier 1012
x 38
y 6
parameter[] 4.160000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C3
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /p2
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1013
x 38
y 14
parameter[] 6.090000E-09 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C4
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1014
x 38
y 18
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.3
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /p2/v_out
labelEndKnoten[] /v_out/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1015
x 44
y 11
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_2
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1016
x 48
y 14
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (16)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1017
x 48
y 18
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.4
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 52
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 24
<markdownText>
# 4th-Order Sallen-Key Butterworth LPF

Two cascaded unity-gain **Sallen-Key** stages (\`LK_OPV1\`) implementing a maximally flat **1 kHz** Butterworth response (**-80 dB/dec** roll-off).

### Stages
- **Stage 1 (\`Q = 0.541\`)**: \`R1=R2=10 kΩ\`, \`C1=17.2 nF\`, \`C2=14.7 nF\`.
- **Stage 2 (\`Q = 1.307\`)**: \`R3=R4=10 kΩ\`, \`C3=41.6 nF\`, \`C4=6.09 nF\`.

### Input Test
- \`200 Hz\` (\`1 Vpk\`) passes cleanly at \`~2.0 Vpp\` while \`5 kHz\` (\`1 Vpk\`) is crushed by **>55 dB**.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.015
dt 2.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_in)/V(v_mid)/V(v_out)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name 4th-Order Butterworth LPF
numGraphs 3
signals V(v_in),V(v_mid),V(v_out)
signalGraphs V(v_in):1,V(v_mid):2,V(v_out):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const OPAMP_STATE_VARIABLE_FILTER_IPES = `
verbindungLeistungskreisANZAHL 26
verbindungLK (0)
<Verbindung>
label n_s1
x[] 6 6 6 
y[] 14 15 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label n_s2
x[] 6 6 6 
y[] 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 6 6 
y[] 20 21 22 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_in
x[] 6 7 8 9 9 9 9 9 9 9 9 9 9 9 10 
y[] 4 4 4 4 5 6 7 8 9 10 11 12 13 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label n_sum
x[] 14 15 16 17 
y[] 14 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label n_sum
x[] 14 15 15 15 15 15 15 15 
y[] 20 20 19 18 17 16 15 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label n_sum
x[] 16 16 16 16 17 
y[] 14 15 16 17 17 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label n_qp
x[] 14 15 15 15 
y[] 8 8 7 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label n_qp
x[] 15 16 16 16 16 16 17 
y[] 8 8 9 10 11 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_hp
x[] 21 22 22 23 
y[] 13 13 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label v_hp
x[] 21 22 22 22 22 
y[] 17 17 16 15 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label n_i1
x[] 27 28 29 
y[] 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label n_i1
x[] 27 27 26 26 26 26 26 26 27 28 29 
y[] 14 13 13 12 11 10 9 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label n_i1
x[] 26 26 26 26 26 27 28 29 
y[] 8 7 6 5 4 4 4 4 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label 0
x[] 28 29 
y[] 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (15)
<Verbindung>
label v_bp
x[] 33 34 34 34 34 34 34 33 
y[] 8 8 9 10 11 12 13 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label v_bp
x[] 33 34 34 34 34 34 
y[] 4 4 5 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (17)
<Verbindung>
label v_bp
x[] 34 35 35 36 
y[] 13 13 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (18)
<Verbindung>
label n_i2
x[] 40 41 42 
y[] 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (19)
<Verbindung>
label n_i2
x[] 40 40 39 39 39 39 39 39 40 41 42 
y[] 14 13 13 12 11 10 9 8 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (20)
<Verbindung>
label n_i2
x[] 39 39 39 39 39 40 41 42 
y[] 8 7 6 5 4 4 4 4 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (21)
<Verbindung>
label 0
x[] 41 42 
y[] 12 12 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (22)
<Verbindung>
label v_lp
x[] 46 47 47 47 47 47 47 46 
y[] 8 8 9 10 11 12 13 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (23)
<Verbindung>
label v_lp
x[] 46 47 47 47 47 47 
y[] 4 4 5 6 7 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (24)
<Verbindung>
label v_bp
x[] 34 34 34 34 34 34 34 34 34 34 33 32 31 30 29 28 27 26 25 24 23 22 21 20 19 18 17 16 15 14 13 12 11 10 9 8 8 8 8 8 8 8 8 8 8 8 8 8 8 8 9 10 
y[] 13 14 15 16 17 18 19 20 21 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 22 21 20 19 18 17 16 15 14 13 12 11 10 9 8 8 8 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (25)
<Verbindung>
label v_lp
x[] 47 47 47 47 47 47 47 47 47 47 47 47 47 46 45 44 43 42 41 40 39 38 37 36 35 34 33 32 31 30 29 28 27 26 25 24 23 22 21 20 19 18 17 16 15 14 13 12 11 10 9 9 9 9 9 9 10 
y[] 13 14 15 16 17 18 19 20 21 22 23 24 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 25 24 23 22 21 20 20 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 21

e (0)
<ElementLK>
labelAnfangsKnoten[] /n_s1
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 18
parameter[] 402.0 1.0 150.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 1.0 0.000000E+00 -1.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_lo
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /n_s2
labelEndKnoten[] /n_s1
enabledShorted 1
typ 4
uniqueObjectIdentifier 1002
x 6
y 12
parameter[] 402.0 1.0 1000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 1.0 0.000000E+00 -1.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_mid
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /n_s2
enabledShorted 1
typ 4
uniqueObjectIdentifier 1003
x 6
y 6
parameter[] 402.0 1.0 6000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 1.0 0.000000E+00 -1.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_hi
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1004
x 6
y 24
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /n_sum
enabledShorted 1
typ 1
uniqueObjectIdentifier 1005
x 12
y 14
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_in
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_lp
labelEndKnoten[] /n_sum
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 12
y 20
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_lp_fb
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_bp
labelEndKnoten[] /n_qp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1007
x 12
y 8
parameter[] 30000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_q_bp
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1009
x 15
y 0
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.2
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /n_qp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 15
y 4
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_q_gnd
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /n_qp/n_sum
labelEndKnoten[] /v_hp/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1010
x 19
y 13
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_sum
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /n_sum
labelEndKnoten[] /v_hp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1021
x 19
y 17
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_fb_hp
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /v_hp
labelEndKnoten[] /n_i1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1011
x 25
y 14
parameter[] 15915.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_i1
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /0/n_i1
labelEndKnoten[] /v_bp/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1012
x 31
y 13
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_i1
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /n_i1
labelEndKnoten[] /v_bp
enabledShorted 1
typ 3
uniqueObjectIdentifier 1013
x 31
y 8
parameter[] 1.000000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_i1
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /n_i1
labelEndKnoten[] /v_bp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1014
x 31
y 4
parameter[] 1.000000E+07
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_b1
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1015
x 28
y 10
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.3
<\\ElementLK>

e (16)
<ElementLK>
labelAnfangsKnoten[] /v_bp
labelEndKnoten[] /n_i2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1016
x 38
y 14
parameter[] 15915.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_i2
<\\ElementLK>

e (17)
<ElementLK>
labelAnfangsKnoten[] /0/n_i2
labelEndKnoten[] /v_lp/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1017
x 44
y 13
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_i2
<\\ElementLK>

e (18)
<ElementLK>
labelAnfangsKnoten[] /n_i2
labelEndKnoten[] /v_lp
enabledShorted 1
typ 3
uniqueObjectIdentifier 1018
x 44
y 8
parameter[] 1.000000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_i2
<\\ElementLK>

e (19)
<ElementLK>
labelAnfangsKnoten[] /n_i2
labelEndKnoten[] /v_lp
enabledShorted 1
typ 1
uniqueObjectIdentifier 1019
x 44
y 4
parameter[] 1.000000E+07
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_b2
<\\ElementLK>

e (20)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1020
x 41
y 10
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.4
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 50
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# KHN State-Variable Universal Filter

Classic **3-Op-Amp** Kerwin-Huelsman-Newcomb universal filter (\`LK_OPV1\` ±15 V) tuned to **f0 = 1 kHz, Q = 2.0**.

### 3-Tone Input
- \`150 Hz\` (\`1 Vpk\`) + \`1 kHz\` (\`1 Vpk\`) + \`6 kHz\` (\`1 Vpk\`).

### Simultaneous Outputs
- **V(v_hp)**: High-pass output isolating the **6 kHz** tone.
- **V(v_bp)**: Band-pass output resonating on **1 kHz** (Q=2).
- **V(v_lp)**: Low-pass output isolating the **150 Hz** tone.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 2.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_in)/V(v_hp)/V(v_bp)/V(v_lp)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name KHN State-Variable Filter
numGraphs 4
signals V(v_in),V(v_hp),V(v_bp),V(v_lp)
signalGraphs V(v_in):1,V(v_hp):2,V(v_bp):3,V(v_lp):4
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const OPAMP_PRECISION_RECTIFIER_IPES = `
verbindungLeistungskreisANZAHL 18
verbindungLK (0)
<Verbindung>
label v_in
x[] 6 7 8 9 10 
y[] 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 17 18 
y[] 9 9 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label n_inv1
x[] 14 15 16 17 18 
y[] 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label n_inv1
x[] 15 15 15 15 15 15 16 17 18 
y[] 11 10 9 8 7 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label n_inv1
x[] 15 15 15 15 15 16 17 18 19 20 
y[] 11 12 13 14 15 15 15 15 15 15 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label v_op1
x[] 22 23 24 
y[] 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label v_op1
x[] 22 23 23 23 23 23 
y[] 6 6 7 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label v_half
x[] 28 28 28 28 28 28 27 26 25 24 
y[] 10 11 12 13 14 15 15 15 15 15 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label v_in
x[] 8 8 8 8 8 8 8 8 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 29 29 29 30 
y[] 11 12 13 14 15 16 17 18 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 19 18 17 16 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label v_half
x[] 28 29 30 
y[] 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label n_inv2
x[] 34 35 36 37 38 
y[] 11 11 11 11 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label n_inv2
x[] 34 35 35 35 35 35 35 
y[] 16 16 15 14 13 12 11 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label n_inv2
x[] 35 35 35 35 35 35 36 37 38 
y[] 11 10 9 8 7 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label n_inv2
x[] 35 35 35 35 35 36 37 38 
y[] 6 5 4 3 2 2 2 2 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label 0
x[] 37 38 
y[] 9 9 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (15)
<Verbindung>
label v_avg
x[] 42 43 44 45 46 
y[] 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label v_avg
x[] 42 43 43 43 43 43 
y[] 6 6 7 8 9 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (17)
<Verbindung>
label v_avg
x[] 42 43 43 43 43 43 
y[] 2 2 3 4 5 6 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 16

e (0)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 13
parameter[] 402.0 0.5 500.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.5 0.000000E+00 -0.5 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog U_sig
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1002
x 6
y 17
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /n_inv1
enabledShorted 1
typ 1
uniqueObjectIdentifier 1003
x 12
y 11
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1004
x 17
y 7
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.2
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0/n_inv1
labelEndKnoten[] /v_op1/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1005
x 20
y 10
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /n_inv1
labelEndKnoten[] /v_half
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 22
y 15
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R2
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_op1
labelEndKnoten[] /n_inv1
enabledShorted 1
typ 6
uniqueObjectIdentifier 1006
x 20
y 6
parameter[] 0.05 0.6 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 504
idStringDialog D1
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_half
labelEndKnoten[] /v_op1
enabledShorted 1
typ 6
uniqueObjectIdentifier 1007
x 26
y 10
parameter[] 0.05 0.6 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 504
idStringDialog D2
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_in
labelEndKnoten[] /n_inv2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1009
x 32
y 16
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_s1
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /v_half
labelEndKnoten[] /n_inv2
enabledShorted 1
typ 1
uniqueObjectIdentifier 1010
x 32
y 11
parameter[] 5000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_s2
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1011
x 37
y 7
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.3
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /0/n_inv2
labelEndKnoten[] /v_avg/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1012
x 40
y 10
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_2
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /n_inv2
labelEndKnoten[] /v_avg
enabledShorted 1
typ 1
uniqueObjectIdentifier 1013
x 40
y 6
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_f
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /n_inv2
labelEndKnoten[] /v_avg
enabledShorted 1
typ 3
uniqueObjectIdentifier 1014
x 40
y 2
parameter[] 2.200000E-07 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_f
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /v_avg
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1015
x 46
y 12
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1016
x 46
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.4
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 50
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 24
<markdownText>
# Active Precision Full-Wave Rectifier

Super-diode rectifier using two **LK_OPV1** op-amps to accurately rectify a **0.5 Vpk 500 Hz** sine wave — smaller than a silicon diode's 0.6 V drop.

### Stage 1 (\`OP_1\`)
- Precision inverting half-wave rectifier (\`R1 = R2 = 10 kΩ\`, \`D1\`, \`D2\` inside the feedback loop) producing \`v_half = -max(v_in, 0)\`.

### Stage 2 (\`OP_2\`)
- Summing active low-pass filter (\`R_s1 = 10 kΩ\`, \`R_s2 = 5 kΩ\`, \`R_f = 10 kΩ\`, \`C_f = 220 nF\`) outputting the smoothed DC envelope \`V(v_avg) ≈ +2A/π = +0.318 V\`.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 2.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_in)/V(v_half)/V(v_avg)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Precision Rectifier
numGraphs 3
signals V(v_in),V(v_half),V(v_avg)
signalGraphs V(v_in):1,V(v_half):2,V(v_avg):3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const NONLIN_REL_FOUR_CURVES_IPES = `
verbindungLeistungskreisANZAHL 2
verbindungLK (0)
<Verbindung>
label mmf_src
x[] 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 
y[] 8 7 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label 0
x[] 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 
y[] 12 13 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 10

e (0)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /0
enabledShorted 1
typ 26
uniqueObjectIdentifier 1001
x 6
y 10
parameter[] 402.0 250.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 250.0 0.000000E+00 -250.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog MMF.1
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1002
x 6
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /n_0
enabledShorted 1
typ 24
uniqueObjectIdentifier 1003
x 14
y 8
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_g0
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /n_0
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1004
x 14
y 12
parameter[] 25000.0 0.002 0.000000E+00 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_froelich
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /n_1
enabledShorted 1
typ 24
uniqueObjectIdentifier 1005
x 22
y 8
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_g1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /n_1
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1006
x 22
y 12
parameter[] 25000.0 0.002 1.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_tanh
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /n_2
enabledShorted 1
typ 24
uniqueObjectIdentifier 1007
x 30
y 8
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_g2
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /n_2
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1008
x 30
y 12
parameter[] 25000.0 0.002 2.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_arctan
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /mmf_src
labelEndKnoten[] /n_3
enabledShorted 1
typ 24
uniqueObjectIdentifier 1009
x 38
y 8
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_g3
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /n_3
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1010
x 38
y 12
parameter[] 25000.0 0.002 3.0 50.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_pwl
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 42
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 26
<markdownText>
# Nonlinear Reluctance 4-Curve Benchmark

Compares all four **NONLIN_REL** saturation models side-by-side under identical \`50 Hz\`, \`250 A-turns\` sinusoidal MMF excitation and \`10 kA/Wb\` series air gaps.

### Core Models (\`Rm0 = 25 kA/Wb\`, \`Phi_sat = 2.0 mWb\`)
- **Rm_froelich** (\`curveKind = 0\`): Smooth rational roll-off.
- **Rm_tanh** (\`curveKind = 1\`): Sharp hyperbolic tangent saturation.
- **Rm_arctan** (\`curveKind = 2\`): Classic arctangent transition.
- **Rm_pwl** (\`curveKind = 3\`): Piecewise-linear knee (\`mu_r_sat = 50\`).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.04
dt 2.0E-05
solverType 0
FileVersion 1
dataContainerSignals[] /V(mmf_src)/I(Rm_froelich)/I(Rm_tanh)/I(Rm_arctan)/I(Rm_pwl)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name 4-Curve B-H Comparison
numGraphs 2
signals V(mmf_src),I(Rm_froelich),I(Rm_tanh),I(Rm_arctan),I(Rm_pwl)
signalGraphs V(mmf_src):1,I(Rm_froelich):2,I(Rm_tanh):2,I(Rm_arctan):2,I(Rm_pwl):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const SATURABLE_BUCK_INDUCTOR_IPES = `
verbindungLeistungskreisANZAHL 6
verbindungLK (0)
<Verbindung>
label in
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label sw
x[] 14 15 16 17 18 19 20 21 22 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label v_out
x[] 26 27 28 29 30 31 32 33 34 35 36 
y[] 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label mag_n
x[] 28 29 30 31 32 33 34 
y[] 15 15 15 15 15 15 15 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label 0
x[] 28 29 30 31 32 33 34 
y[] 19 19 19 19 19 19 19 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 8 9 10 
y[] 17 17 17 
enabled true
connectorType 1
<\\Verbindung>

elementANZAHL 10

e (0)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in
labelEndKnoten[] /sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.000000E+07 0.08 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 2.000000E-05 1.000000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M.1
coupledReferenceID[] 2002
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw
enabledShorted 1
typ 6
uniqueObjectIdentifier 1003
x 18
y 8
parameter[] 0.04 0.7 0.04 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 25
uniqueObjectIdentifier 1004
x 24
y 6
parameter[] 0.0004 7.0 20.0
parameterString[] /Rm_core/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_sat
coupledReferenceID[] 1008
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1005
x 30
y 8
parameter[] 0.0001 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1006
x 36
y 8
parameter[] 3.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1007
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1008
x 28
y 17
parameter[] 1000000.0 0.00016 2.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_core
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 24
uniqueObjectIdentifier 1009
x 34
y 17
parameter[] 1000000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_ref
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1010
x 28
y 21
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 6
y 17
parameter[] 404.0 1.0 20000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 20000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 12
y 17
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1002
copyCoupledReferenceID[] 1002
<\\ElementCONTROL>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 40
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 24
<markdownText>
# Buck Converter with Saturable Inductor

**48 V -> 23 V** buck converter (20 kHz, ~7.7 A load) using a **REL_INDUCTOR** coupled to an arctangent **NONLIN_REL** core.

### Magnetic Core
- **L_sat**: \`N = 20\` turns, \`L0 = 400 µH\`.
- **Rm_core (Arctan)**: \`Rm0 = 1.0 MA/Wb\`, \`Phi_sat = 160 µWb\` (\`I_knee ≈ 8.0 A\`).
- Watch the characteristic **shark-fin** current peak as the inductor approaches saturation on each switching cycle.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.008
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/I(L_sat)/Phi_L_sat
<graphRegisters>
count 1
<graphRegister>
id osci_1
name Saturable Buck Inductor
numGraphs 3
signals V(v_out),I(L_sat),Phi_L_sat
signalGraphs V(v_out):1,I(L_sat):2,Phi_L_sat:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const THREE_LIMB_ECORE_RELUCTANCE_IPES = `
verbindungLeistungskreisANZAHL 3
verbindungLK (0)
<Verbindung>
label mmf_c
x[] 6 6 6 6 6 7 8 9 10 
y[] 10 9 8 7 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label mmf_top
x[] 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 
y[] 6 6 6 6 6 6 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 
y[] 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

elementANZAHL 7

e (0)
<ElementLK>
labelAnfangsKnoten[] /mmf_c
labelEndKnoten[] /0
enabledShorted 1
typ 26
uniqueObjectIdentifier 1001
x 6
y 12
parameter[] 402.0 300.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 300.0 0.000000E+00 -300.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog MMF_c
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /mmf_c
labelEndKnoten[] /mmf_top
enabledShorted 1
typ 52
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 15000.0 0.004 0.000000E+00 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog Rm_center
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /mmf_top
labelEndKnoten[] /n_L
enabledShorted 1
typ 24
uniqueObjectIdentifier 1003
x 20
y 8
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_gapL
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /n_L
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1004
x 20
y 12
parameter[] 20000.0 0.002 0.000000E+00 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_limbL
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /mmf_top
labelEndKnoten[] /n_R
enabledShorted 1
typ 24
uniqueObjectIdentifier 1005
x 28
y 8
parameter[] 40000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_gapR
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /n_R
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1006
x 28
y 12
parameter[] 20000.0 0.002 0.000000E+00 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_limbR
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1007
x 6
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 34
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 24
<markdownText>
# Three-Limb E-Core Magnetic Network

Nonlinear **Froelich** reluctance model of an asymmetric E-core transformer/inductor magnetic circuit.

### Limbs
- **Center Limb**: \`MMF_c (300 A-turns, 50 Hz)\` -> \`Rm_center\` (\`Rm0 = 15 kA/Wb\`, \`Phi_sat = 4.0 mWb\`).
- **Left Outer Limb**: Small gap \`Rm_gapL (10 kA/Wb)\` -> \`Rm_limbL\` (\`2.0 mWb\`).
- **Right Outer Limb**: Large gap \`Rm_gapR (40 kA/Wb)\` -> \`Rm_limbR\` (\`2.0 mWb\`).

Flux splits unequally until the left limb approaches saturation, redistributing flux into the right limb.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.04
dt 2.0E-05
solverType 0
FileVersion 1
dataContainerSignals[] /V(mmf_top)/I(Rm_center)/I(Rm_limbL)/I(Rm_limbR)
<graphRegisters>
count 1
<graphRegister>
id osci_1
name 3-Limb E-Core Flux Division
numGraphs 2
signals V(mmf_top),I(Rm_center),I(Rm_limbL),I(Rm_limbR)
signalGraphs V(mmf_top):1,I(Rm_center):2,I(Rm_limbL):2,I(Rm_limbR):2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const EMC_SATURABLE_BUCK_THERMAL_IPES = `
verbindungLeistungskreisANZAHL 7
verbindungLK (0)
<Verbindung>
label in_bus
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eut_in
x[] 14 15 16 17 18 19 20 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label sw
x[] 24 25 26 27 28 29 30 31 32 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_out
x[] 36 37 38 39 40 41 42 43 44 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 
y[] 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label mag_n
x[] 34 35 36 37 38 39 40 
y[] 13 13 13 13 13 13 13 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label 0
x[] 34 35 36 37 38 39 40 
y[] 17 17 17 17 17 17 17 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 18 19 20 
y[] 15 15 15 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 7
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 8 8 8 8 8 8 9 10 
y[] 29 28 27 26 25 24 23 23 23 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label 0
x[] 8 9 10 
y[] 29 29 29 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label Tj_M1
x[] 14 15 16 17 18 
y[] 23 23 23 23 23 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (3)
<Verbindung>
label Tj_D1
x[] 14 15 16 17 18 
y[] 29 29 29 29 29 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (4)
<Verbindung>
label T_sink
x[] 22 23 24 25 26 26 26 26 27 28 
y[] 23 23 23 23 23 24 25 26 26 26 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (5)
<Verbindung>
label T_sink
x[] 22 23 24 25 26 26 26 26 
y[] 29 29 29 29 29 28 27 26 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (6)
<Verbindung>
label T_amb
x[] 32 33 34 35 36 
y[] 26 26 26 26 26 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 12

e (0)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 48.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 48.0 0.000000E+00 -48.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /eut_in
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 1.000000E-05 48.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_in
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1004
x 22
y 6
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 3.000000E-05 1.500000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 3e-05
kOFF 1.5e-05
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 28
y 8
parameter[] 0.05 0.8 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<Verluste>
verlustTyp 1
rON 0.05
uf 0.8
kON 0.0
kOFF 0.0
uSWnorm 48.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 25
uniqueObjectIdentifier 1006
x 34
y 6
parameter[] 0.00025 5.5 20.0
parameterString[] /Rm_core/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_sat
coupledReferenceID[] 1010
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 38
y 8
parameter[] 0.0001 23.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 44
y 8
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1009
x 6
y 12
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1010
x 34
y 15
parameter[] 1600000.0 0.0001 1.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_core
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 24
uniqueObjectIdentifier 1011
x 40
y 15
parameter[] 1600000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_ref
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1012
x 34
y 19
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 16
y 15
parameter[] 404.0 1.0 25000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 22
y 15
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1004
copyCoupledReferenceID[] 1004
<\\ElementCONTROL>

thermANZAHL 7
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_M1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 23
parameter[] 403.0 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv.1
coupledReferenceID[] 1004
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_M1
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 20
y 23
parameter[] 3.0 0.001 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.1
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_D1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3003
x 12
y 29
parameter[] 403.0 0.000000E+00
parameterString[] /D.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv.2
coupledReferenceID[] 1005
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_D1
labelEndKnoten[] /T_sink
enabledShorted 1
typ 42
uniqueObjectIdentifier 3004
x 20
y 29
parameter[] 3.5 0.001 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.2
<\\ElementTHERM>

eTH (4)
<ElementTHERM>
labelAnfangsKnoten[] /T_sink
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3005
x 30
y 26
parameter[] 2.0 0.002 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.3
<\\ElementTHERM>

eTH (5)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3006
x 36
y 28
parameter[] 401.0 25.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (6)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3007
x 8
y 31
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 48
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 40
boxHeight 28
<markdownText>
# Multi-Domain Buck (EMI + Magnetics + Thermal)

Combines **6** newly implemented components in one **48 V -> 23 V** buck converter:

- **EMC**: \`LISN.1\` (CISPR 16-1-2) exposing \`LISN.1_meas\`.
- **Magnetics**: \`L_sat\` (\`REL_INDUCTOR\`, 20 turns) coupled to \`Rm_core\` (tanh \`NONLIN_REL\`).
- **Thermal**: \`Pv.1\`/\`Pv.2\` (\`TH_PvCHIP\`) -> \`MOD.1..3\` (\`TH_MODUL\`) -> \`Tamb.1\` (\`25 °C\`).
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/LISN.1_meas/I(L_sat)/Phi_L_sat/Tj_M1/Tj_D1/T_sink/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Power, EMI & Magnetics
numGraphs 3
signals V(v_out),LISN.1_meas,I(L_sat),Phi_L_sat
signalGraphs V(v_out):1,LISN.1_meas:2,I(L_sat):3,Phi_L_sat:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Coupled Thermal Tree
numGraphs 1
signals Tj_M1,Tj_D1,T_sink,T_amb
signalGraphs Tj_M1:1,Tj_D1:1,T_sink:1,T_amb:1
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const ALL_DOMAINS_SMART_BUCK_BENCH_IPES = `
verbindungLeistungskreisANZAHL 21
verbindungLK (0)
<Verbindung>
label in_bus
x[] 6 7 8 9 10 
y[] 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (1)
<Verbindung>
label eut_in
x[] 14 15 16 17 18 19 20 
y[] 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (2)
<Verbindung>
label sw
x[] 24 25 26 27 28 29 30 31 32 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (3)
<Verbindung>
label v_out
x[] 36 37 38 39 40 41 42 43 44 
y[] 6 6 6 6 6 6 6 6 6 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (4)
<Verbindung>
label 0
x[] 6 6 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 
y[] 10 11 12 13 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (5)
<Verbindung>
label 0
x[] 16 16 16 16 16 
y[] 10 11 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (6)
<Verbindung>
label 0
x[] 28 28 28 28 28 
y[] 10 11 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (7)
<Verbindung>
label 0
x[] 38 38 38 38 38 
y[] 10 11 12 13 14 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (8)
<Verbindung>
label mag_n
x[] 34 35 36 37 38 39 40 
y[] 18 18 18 18 18 18 18 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (9)
<Verbindung>
label 0
x[] 34 35 36 37 38 39 40 
y[] 22 22 22 22 22 22 22 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (10)
<Verbindung>
label v_shunt
x[] 44 45 46 47 48 49 50 
y[] 10 10 10 10 10 10 10 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (11)
<Verbindung>
label v_cs_fb
x[] 50 49 48 48 48 48 48 
y[] 12 12 12 13 14 15 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (12)
<Verbindung>
label v_cs_fb
x[] 48 49 50 
y[] 16 16 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (13)
<Verbindung>
label v_cs_adc
x[] 54 55 56 56 56 56 56 56 55 54 
y[] 11 11 11 12 13 14 15 16 16 16 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (14)
<Verbindung>
label v_out
x[] 44 45 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 46 
y[] 6 6 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (15)
<Verbindung>
label 0
x[] 52 53 54 
y[] 27 27 27 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (16)
<Verbindung>
label v_fb_in
x[] 50 51 52 53 54 
y[] 29 29 29 29 29 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (17)
<Verbindung>
label v_fb_in
x[] 52 52 52 52 52 53 54 
y[] 29 30 31 32 33 33 33 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (18)
<Verbindung>
label v_fb_in
x[] 52 52 52 52 52 53 54 
y[] 33 34 35 36 37 37 37 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (19)
<Verbindung>
label v_fb_filt
x[] 58 59 60 60 60 60 60 60 59 58 
y[] 28 28 28 29 30 31 32 33 33 33 
enabled true
connectorType 0
<\\Verbindung>

verbindungLK (20)
<Verbindung>
label v_fb_filt
x[] 60 60 60 60 60 59 58 
y[] 33 34 35 36 37 37 37 
enabled true
connectorType 0
<\\Verbindung>

verbindungControlANZAHL 1
verbindungCONTROL (0)
<Verbindung>
label pwm_g
x[] 18 19 20 
y[] 19 19 19 
enabled true
connectorType 1
<\\Verbindung>

verbindungThermANZAHL 3
verbindungTHERM (0)
<Verbindung>
label 0
x[] 8 9 10 
y[] 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (1)
<Verbindung>
label Tj_M1
x[] 14 15 16 17 18 
y[] 28 28 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

verbindungTHERM (2)
<Verbindung>
label T_amb
x[] 22 23 24 25 26 
y[] 28 28 28 28 28 
enabled true
connectorType 2
<\\Verbindung>

elementANZAHL 22

e (0)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /0
enabledShorted 1
typ 4
uniqueObjectIdentifier 1001
x 6
y 8
parameter[] 401.0 24.0 50.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 24.0 0.000000E+00 -24.0 0.000000E+00 1.0 1.797693E+308 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog V_in
<\\ElementLK>

e (1)
<ElementLK>
labelAnfangsKnoten[] /in_bus
labelEndKnoten[] /eut_in
enabledShorted 1
typ 13
uniqueObjectIdentifier 1002
x 12
y 6
parameter[] 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog LISN.1
<\\ElementLK>

e (2)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1003
x 16
y 8
parameter[] 1.500000E-05 24.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_in
<\\ElementLK>

e (3)
<ElementLK>
labelAnfangsKnoten[] /eut_in
labelEndKnoten[] /sw
enabledShorted 1
typ 7
uniqueObjectIdentifier 1004
x 22
y 6
parameter[] 1.000000E+07 0.1 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 3.000000E-05 1.500000E-05 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /GATE.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog M.1
coupledReferenceID[] 2002
<Verluste>
verlustTyp 1
rON 0.1
uf 0.0
kON 3e-05
kOFF 1.5e-05
uSWnorm 24.0
Cosser 0.0
datnamGemesseneVerluste not_defined
lossFileHashValue 0
<\\Verluste>
<\\ElementLK>

e (4)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[] /sw
enabledShorted 1
typ 6
uniqueObjectIdentifier 1005
x 28
y 8
parameter[] 0.05 0.7 0.05 1.000000E+07 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 1.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 501
idStringDialog D.1
<\\ElementLK>

e (5)
<ElementLK>
labelAnfangsKnoten[] /sw
labelEndKnoten[] /v_out
enabledShorted 1
typ 25
uniqueObjectIdentifier 1006
x 34
y 6
parameter[] 0.00025 2.8 20.0
parameterString[] /Rm_core/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog L_sat
coupledReferenceID[] 1011
<\\ElementLK>

e (6)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /0
enabledShorted 1
typ 3
uniqueObjectIdentifier 1007
x 38
y 8
parameter[] 0.0001 11.5
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog C_out
<\\ElementLK>

e (7)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /v_shunt
enabledShorted 1
typ 1
uniqueObjectIdentifier 1008
x 44
y 8
parameter[] 4.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_load
<\\ElementLK>

e (8)
<ElementLK>
labelAnfangsKnoten[] /v_shunt
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1009
x 44
y 12
parameter[] 0.1
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_shunt
<\\ElementLK>

e (9)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1010
x 6
y 16
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.1
<\\ElementLK>

e (10)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 52
uniqueObjectIdentifier 1011
x 34
y 20
parameter[] 1600000.0 0.0001 1.0 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_core
<\\ElementLK>

e (11)
<ElementLK>
labelAnfangsKnoten[] /mag_n
labelEndKnoten[] /0
enabledShorted 1
typ 24
uniqueObjectIdentifier 1012
x 40
y 20
parameter[] 1600000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog Rm_ref
<\\ElementLK>

e (12)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1013
x 34
y 24
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.2
<\\ElementLK>

e (13)
<ElementLK>
labelAnfangsKnoten[] /v_shunt/v_cs_fb
labelEndKnoten[] /v_cs_adc/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1014
x 52
y 11
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 5.0 -5.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_cs
<\\ElementLK>

e (14)
<ElementLK>
labelAnfangsKnoten[] /v_cs_fb
labelEndKnoten[] /v_cs_adc
enabledShorted 1
typ 1
uniqueObjectIdentifier 1015
x 52
y 16
parameter[] 9000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_f1
<\\ElementLK>

e (15)
<ElementLK>
labelAnfangsKnoten[] /v_cs_fb
labelEndKnoten[] /0
enabledShorted 1
typ 1
uniqueObjectIdentifier 1016
x 48
y 18
parameter[] 1000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 503
idStringDialog R_g1
<\\ElementLK>

e (16)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1017
x 48
y 22
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog GND.3
<\\ElementLK>

e (17)
<ElementLK>
labelAnfangsKnoten[] /v_out
labelEndKnoten[] /v_fb_in
enabledShorted 1
typ 1
uniqueObjectIdentifier 1018
x 48
y 29
parameter[] 20000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_in2
<\\ElementLK>

e (18)
<ElementLK>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 31
uniqueObjectIdentifier 1019
x 52
y 25
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 501
idStringDialog GND.4
<\\ElementLK>

e (19)
<ElementLK>
labelAnfangsKnoten[] /0/v_fb_in
labelEndKnoten[] /v_fb_filt/0
enabledShorted 1
typ 22
uniqueObjectIdentifier 1020
x 56
y 28
parameter[] 1.000000E+08 50.0 0.000000E+00 0.000000E+00 100.0 100000.0 0.000000E+00 15.0 -15.0 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog OP_vfb
<\\ElementLK>

e (20)
<ElementLK>
labelAnfangsKnoten[] /v_fb_in
labelEndKnoten[] /v_fb_filt
enabledShorted 1
typ 1
uniqueObjectIdentifier 1021
x 56
y 33
parameter[] 10000.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog R_f2
<\\ElementLK>

e (21)
<ElementLK>
labelAnfangsKnoten[] /v_fb_in
labelEndKnoten[] /v_fb_filt
enabledShorted 1
typ 3
uniqueObjectIdentifier 1022
x 56
y 37
parameter[] 1.000000E-08 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX/NIX_NIX_NIX/NIX_NIX_NIX
orientierung 502
idStringDialog C_f2
<\\ElementLK>

controlANZAHL 2
c (0)
<ElementCONTROL>
labelAnfangsKnoten[]
labelEndKnoten[] /pwm_g
enabledShorted 1
typ 4
uniqueObjectIdentifier 2001
x 16
y 19
parameter[] 404.0 1.0 25000.0 0.000000E+00 0.000000E+00 0.5 0.000000E+00 0.000000E+00
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog PWM.1
<detail>
typQuelle 404
anteilDC 0.0
amplitudeAC 1.0
frequenz 25000.0
tastverhaeltnis 0.5
phase 0.0
datnamXY not_defined
externalDataFileHashValue 0
<\\detail>
<\\ElementCONTROL>

c (1)
<ElementCONTROL>
labelAnfangsKnoten[] /pwm_g
labelEndKnoten[]
enabledShorted 1
typ 6
uniqueObjectIdentifier 2002
x 22
y 19
parameter[] 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] null
orientierung 503
idStringDialog GATE.1
coupledReferenceID[] 1004
copyCoupledReferenceID[] 1004
<\\ElementCONTROL>

thermANZAHL 4
eTH (0)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[] /Tj_M1
enabledShorted 1
typ 41
uniqueObjectIdentifier 3001
x 12
y 28
parameter[] 403.0 0.000000E+00
parameterString[] /M.1/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog Pv.1
coupledReferenceID[] 1004
<\\ElementTHERM>

eTH (1)
<ElementTHERM>
labelAnfangsKnoten[] /Tj_M1
labelEndKnoten[] /T_amb
enabledShorted 1
typ 42
uniqueObjectIdentifier 3002
x 20
y 28
parameter[] 3.0 0.001 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 502
idStringDialog MOD.1
<\\ElementTHERM>

eTH (2)
<ElementTHERM>
labelAnfangsKnoten[] /T_amb
labelEndKnoten[]
enabledShorted 1
typ 48
uniqueObjectIdentifier 3003
x 26
y 30
parameter[] 401.0 30.0
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog Tamb.1
<\\ElementTHERM>

eTH (3)
<ElementTHERM>
labelAnfangsKnoten[] /0
labelEndKnoten[]
enabledShorted 1
typ 50
uniqueObjectIdentifier 3004
x 8
y 30
parameter[] 
parameterString[] /NIX_NIX_NIX/NIX_NIX_NIX/0
nameOpt[] /NIX_NIX_NIX
orientierung 503
idStringDialog TH_GND.1
<\\ElementTHERM>

sp (0)
<ElementSPECIAL>
labelAnfangsKnoten[]
labelEndKnoten[]
enabledShorted 1
typ 2001
uniqueObjectIdentifier 9001
x 62
y 4
parameter[] 
orientierung 501
idStringDialog NOTE.1
boxWidth 42
boxHeight 30
<markdownText>
# All-Domains Smart Buck Bench

Unites all **7** thermal, analog, EMC, and nonlinear-magnetics components in one **24 V -> 11.5 V** converter:

1. **LK_LISN**: CISPR-25 (\`5 µH / 50 Ω\`) exposing \`LISN.1_meas\`.
2. **REL_INDUCTOR (\`L_sat\`)** + **NONLIN_REL (\`Rm_core\`)**: Saturable output choke.
3. **TH_PvCHIP (\`Pv.1\`)** + **TH_MODUL (\`MOD.1\`)** + **TH_AMBIENT (\`Tamb.1\`)**: Coupled MOSFET thermal path (\`30 °C\` ambient).
4. **LK_OPV1 (\`OP_cs\`, \`OP_vfb\`)**: \`x10\` shunt current-sense amp (\`±5 V\` rails) and \`x-0.5\` filtered voltage-feedback conditioner.
<\\markdownText>
<\\ElementSPECIAL>

tDURATION 0.02
dt 1.0E-06
solverType 0
FileVersion 1
dataContainerSignals[] /V(v_out)/LISN.1_meas/I(L_sat)/Phi_L_sat/V(v_cs_adc)/V(v_fb_filt)/Tj_M1/T_amb
<graphRegisters>
count 2
<graphRegister>
id osci_1
name Power, EMI & Magnetics
numGraphs 3
signals V(v_out),LISN.1_meas,I(L_sat),Phi_L_sat
signalGraphs V(v_out):1,LISN.1_meas:2,I(L_sat):3,Phi_L_sat:3
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<graphRegister>
id osci_2
name Op-Amp Sense & Thermal
numGraphs 2
signals V(v_cs_adc),V(v_fb_filt),Tj_M1,T_amb
signalGraphs V(v_cs_adc):1,V(v_fb_filt):1,Tj_M1:2,T_amb:2
hiddenSignals 
yScaleMode auto
cursorsEnabled false
<\\graphRegister>
<\\graphRegisters>`;

export const EXAMPLES: CircuitExample[] = [
  {
    id: 'all-domains-smart-buck-bench',
    name: 'All-Domains Smart Buck (LISN + Saturable L + Thermal + Op-Amp Sense)',
    category: 'Power Electronics',
    description: 'Multi-domain showcase uniting CISPR-25 LISN, saturable REL_INDUCTOR/NONLIN_REL choke, TH_PvCHIP/TH_MODUL/TH_AMBIENT thermal path, and dual LK_OPV1 sensing.',
    content: ALL_DOMAINS_SMART_BUCK_BENCH_IPES,
  },
  {
    id: 'emc-saturable-buck-thermal',
    name: 'Multi-Domain Buck (CISPR-16 LISN + Saturable Choke + Thermal)',
    category: 'Power Electronics',
    description: 'Coupled 4-domain buck converter combining CISPR 16-1-2 LISN EMC sensing, a saturable REL_INDUCTOR/NONLIN_REL choke, and a dual-chip Cauer thermal stack.',
    content: EMC_SATURABLE_BUCK_THERMAL_IPES,
  },
  {
    id: 'three-limb-ecore-reluctance',
    name: 'Three-Limb E-Core Magnetic Network with Asymmetric Air Gaps',
    category: 'Magnetics & Power',
    description: 'Nonlinear 3-limb E-core reluctance circuit excited by a 300 A-turns 50 Hz MMF source with asymmetric air gaps (10 vs 40 kA/Wb) on the outer legs.',
    content: THREE_LIMB_ECORE_RELUCTANCE_IPES,
  },
  {
    id: 'saturable-buck-inductor',
    name: 'Buck Converter with Saturable Power Inductor (Shark-Fin Ripple)',
    category: 'Magnetics & Power',
    description: '48 V to 23 V 20 kHz buck converter using a REL_INDUCTOR coupled to an arctangent NONLIN_REL core, exhibiting classic shark-fin current ripple near saturation.',
    content: SATURABLE_BUCK_INDUCTOR_IPES,
  },
  {
    id: 'nonlin-rel-four-curves',
    name: 'Nonlinear Reluctance B-H Curve Benchmark (4 Core Models)',
    category: 'Magnetics & Power',
    description: 'Single 50 Hz 250 A-turns MMF source driving four parallel air-gap + NONLIN_REL branches comparing Froelich, Tanh, Arctangent, and Piecewise-Linear saturation.',
    content: NONLIN_REL_FOUR_CURVES_IPES,
  },
  {
    id: 'opamp-precision-rectifier',
    name: 'Active Precision Full-Wave Rectifier & Envelope Averager',
    category: 'Analog & Filter',
    description: 'Two-op-amp super-diode precision full-wave rectifier accurately rectifying a 0.5 Vpk 500 Hz signal (below silicon diode threshold) with active DC envelope averaging.',
    content: OPAMP_PRECISION_RECTIFIER_IPES,
  },
  {
    id: 'opamp-state-variable-filter',
    name: '3-Op-Amp State-Variable Universal Filter (HP / BP / LP)',
    category: 'Analog & Filter',
    description: 'Kerwin-Huelsman-Newcomb (KHN) 3-op-amp state-variable filter (f0=1 kHz, Q=2) separating a 3-tone input (150 Hz / 1 kHz / 6 kHz) into simultaneous HP, BP, and LP outputs.',
    content: OPAMP_STATE_VARIABLE_FILTER_IPES,
  },
  {
    id: 'opamp-sallen-key-butterworth',
    name: '4th-Order Sallen-Key Butterworth Low-Pass Filter (1 kHz)',
    category: 'Analog & Filter',
    description: 'Cascaded 2-stage unity-gain Sallen-Key 4th-order Butterworth low-pass filter (fc = 1 kHz, -80 dB/dec) cleanly separating 200 Hz passband from 5 kHz stopband.',
    content: OPAMP_SALLEN_KEY_BUTTERWORTH_IPES,
  },
  {
    id: 'opamp-instrumentation-amp',
    name: '3-Op-Amp Instrumentation Amplifier (CMRR Showcase)',
    category: 'Analog & Filter',
    description: 'Classic 3-op-amp instrumentation amplifier (gain 11) rejecting an 8 Vpp 50 Hz common-mode interference while amplifying a 0.6 Vpp 500 Hz differential signal.',
    content: OPAMP_INSTRUMENTATION_AMP_IPES,
  },
  {
    id: 'dual-lisn-emi-filter-bench',
    name: 'Dual-LISN EMI Filter Benchmark (Raw vs LC-Filtered Buck)',
    category: 'Power Electronics',
    description: 'Side-by-side CISPR-16 LISN benchmark comparing conducted emissions of an unfiltered 25 kHz buck converter against an identical LC-filtered buck.',
    content: DUAL_LISN_EMI_FILTER_BENCH_IPES,
  },
  {
    id: 'aerospace-mil461-buckboost-emc',
    name: 'Avionics Buck-Boost with MIL-STD-461 LISN & Thermal',
    category: 'Power Electronics',
    description: '28 V avionics bus inverting buck-boost converter fed through a MIL-STD-461 LISN (50 uH / 0.25 uF / 50 Ohm) with coupled thermal model in a 50 C bay.',
    content: AEROSPACE_MIL461_BUCKBOOST_EMC_IPES,
  },
  {
    id: 'automotive-cispr25-boost-emc',
    name: 'Automotive 12V-24V Boost with CISPR-25 LISN & Pi Filter',
    category: 'Power Electronics',
    description: '12 V automotive boost converter (50 kHz) fed through a CISPR-25 LISN (5 uH / 50 Ohm) and a damped LC Pi EMI input filter.',
    content: AUTOMOTIVE_CISPR25_BOOST_EMC_IPES,
  },
  {
    id: 'boost-thermal-cascade',
    name: 'Boost Converter with 4-Stage Cauer Thermal Cascade',
    category: 'Power Electronics',
    description: '24 V to 48 V 25 kHz boost converter with a 4-stage multi-layer Cauer thermal model (die -> package -> heatsink -> 35 C ambient).',
    content: BOOST_THERMAL_CASCADE_IPES,
  },
  {
    id: 'hbridge-inverter-thermal',
    name: 'H-Bridge 50 Hz Inverter with 4-Switch Thermal Stack',
    category: 'Power Electronics',
    description: '48 V full-bridge 50 Hz inverter feeding an LC-filtered 8 Ohm load with four coupled TH_PvCHIP loss injectors summed into per-leg Cauer thermal modules.',
    content: HBRIDGE_INVERTER_THERMAL_IPES,
  },
  {
    id: 'sync-buck-dual-thermal',
    name: 'Synchronous Buck with Dual-MOSFET Thermal Tree',
    category: 'Power Electronics',
    description: '48 V to 12 V 50 kHz synchronous buck with independent high-side and low-side MOSFET loss injection, TIM resistances, shared heatsink, and 40 C ambient.',
    content: SYNC_BUCK_DUAL_THERMAL_IPES,
  },
  {
    id: 'saturable-choke-reluctance',
    name: 'Saturable Power Choke & Nonlinear Magnetic Reluctance',
    category: 'Magnetics & Power',
    description: 'AC-driven saturable choke (REL_INDUCTOR coupled to tanh NONLIN_REL core) paired with a series air-gap magnetic reluctance divider driven into core saturation.',
    content: SATURABLE_CHOKE_RELUCTANCE_IPES,
  },
  {
    id: 'opamp-active-filter-limiter',
    name: 'Two-Stage Op-Amp Active Filter & Precision Limiter',
    category: 'Analog & Filter',
    description: 'Cascaded inverting active low-pass filter (fc = 530 Hz, gain -2) rejecting 20 kHz carrier noise followed by a rail-clamped +/-5 V non-inverting precision limiter.',
    content: OPAMP_ACTIVE_FILTER_LIMITER_IPES,
  },
  {
    id: 'buck-lisn-thermal',
    name: 'EMC Buck Converter (CISPR-16 LISN + Coupled Thermal)',
    category: 'Power Electronics',
    description: '48 V to 24 V buck converter fed through a CISPR 16-1-2 LISN with coupled dual-chip Cauer thermal network and shared heatsink.',
    content: BUCK_LISN_THERMAL_IPES,
  },
  {
    id: 'spwm-inverter-deadtime',
    name: 'Closed-Loop SPWM Inverter with Dead-Time (50 Hz)',
    category: 'Power Electronics',
    description: 'Full-bridge 50 Hz inverter with PI regulator and 1.0 µs dead-time shoot-through prevention.',
    content: SPWM_INVERTER_DEADTIME_IPES,
  },
  {
    id: 'buck',
    name: 'DC-DC Buck Converter (Sampled 0.5ms Control)',
    category: 'Power Electronics',
    description: '50V to 10V buck converter with 50 Hz input ripple, 2 kHz (0.5ms) discrete S/H control and feedforward.',
    content: BUCK_CONVERTER_IPES,
  },
  {
    id: 'sync-buck',
    name: 'Synchronous Buck Converter (50 kHz)',
    category: 'Power Electronics',
    description: 'High-efficiency step-down converter with complementary active MOSFET switching.',
    content: SYNC_BUCK_IPES,
  },
  {
    id: 'boost',
    name: 'DC-DC Boost Converter (Step-Up)',
    category: 'Power Electronics',
    description: 'Step-up converter (12V to 24V) with boost inductor and fast recovery diode.',
    content: BOOST_CONVERTER_IPES,
  },
  {
    id: 'buck-boost',
    name: 'Inverting Buck-Boost Converter (-16V)',
    category: 'Power Electronics',
    description: 'Negative voltage step-up/step-down converter (24V to -16V) with single inductor.',
    content: BUCK_BOOST_IPES,
  },
  {
    id: 'flyback',
    name: 'Flyback Isolated DC-DC Converter',
    category: 'Power Electronics',
    description: 'Galvanically isolated converter with magnetically coupled inductors (k=0.999).',
    content: FLYBACK_IPES,
  },
  {
    id: 'closed-loop-buck',
    name: 'Closed-Loop Regulated Buck (PI Control)',
    category: 'Power Electronics',
    description: 'Voltage-mode DC-DC converter regulated to 12.0V by embedded PI script block.',
    content: CLOSED_LOOP_BUCK_IPES,
  },
  {
    id: 'inverter',
    name: 'Single-Phase H-Bridge Inverter (50 Hz)',
    category: 'Power Electronics',
    description: 'Full-bridge DC-AC inverter converting 40V DC bus into LC-filtered 50 Hz AC square wave.',
    content: INVERTER_IPES,
  },
  {
    id: 'pfc-boost',
    name: 'Active PFC Boost Pre-Regulator (50 Hz)',
    category: 'Power Electronics',
    description: 'Active Power Factor Correction converter regulating 24V AC to 50V DC bus.',
    content: PFC_BOOST_IPES,
  },
  {
    id: 'rectifier',
    name: 'Diode Bridge Rectifier (AC to DC)',
    category: 'Power Electronics',
    description: 'Full-bridge Graetz diode rectifier with capacitive reservoir smoothing filter.',
    content: RECTIFIER_CIRCUIT_IPES,
  },
  {
    id: 'three-scopes',
    name: 'Multi-Instrument RLC (Osci 1 & Osci 2)',
    category: 'Analog & Filter',
    description: 'Second-order series RLC resonator with multi-instrument oscilloscope monitoring.',
    content: THREE_SCOPES_RLC_IPES,
  },
  {
    id: 'rlc',
    name: 'RLC Resonant Circuit',
    category: 'Analog & Filter',
    description: 'Underdamped second-order series RLC transient step response.',
    content: RLC_CIRCUIT_IPES,
  },
  {
    id: 'rc',
    name: 'RC Low-Pass Filter',
    category: 'Analog & Filter',
    description: 'First-order RC filter demonstrating step response and exponential charging.',
    content: RC_FILTER_IPES,
  },
];
