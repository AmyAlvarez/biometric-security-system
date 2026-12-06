# Wiring notes

How the lock hardware connects to the Raspberry Pi 4. Every connection below was
bench-tested on 2026-12-02 with `scripts/pi_component_test.py` (all components passed).

## Summary

- **Lock type:** 12 V lock-style cabinet solenoid, fail-secure (bolt extended = locked when unpowered).
  Model: ATOPLEE Electromagnetic Solenoid Lock, DC 12 V 0.8 A.
- **Relay module:** none. A MOSFET switch module is used instead (silent, no contact wear,
  switches directly from 3.3 V GPIO). Model: NOYITO 400W 15A Dual MOS Transistor Driving
  Module, DC 5-36 V.
- **GPIO pin for the lock:** GPIO17 (physical pin 11)
- **GPIO pins for status LEDs:** red GPIO27 (pin 13), green GPIO22 (pin 15)
- **Lock power supply:** 12 V 2 A wall adapter into a panel-mount 5.5 x 2.1 mm DC jack.
  Separate from the Pi's own 5 V 3 A USB-C supply.
- **Camera:** Logitech C922 Pro Stream Webcam over USB (shows up as `/dev/video0`).

## Pin map

GPIO numbers are the BCM numbers used in code. Physical pins count from pin 1 at the end of
the header farthest from the USB ports; odd pins are on the inner row, even pins on the outer
(board-edge) row.

| Function | GPIO | Physical pin | Connects to |
|---|---|---|---|
| Lock trigger | 17 | 11 | MOSFET module TRIG / PWM input |
| Red LED (denied / locked) | 27 | 13 | 220 ohm resistor -> LED anode (long leg); LED cathode -> GND |
| Green LED (granted / unlocked) | 22 | 15 | 220 ohm resistor -> LED anode; LED cathode -> GND |
| Buzzer driver | 23 | 16 | 1 kohm resistor -> 2N3904 base (see buzzer circuit) |
| Door sensor (reed switch) | 24 | 18 | Reed switch -> GND. Uses the internal pull-up: LOW = door closed |
| Buzzer supply | 5 V | 2 or 4 | Buzzer + |
| Ground | GND | 6, 9, 14, 20, 25, 30, 34, 39 | MOSFET module signal GND, LED and reed returns, 2N3904 emitter |

> Pins 2 and 4 are 5 V, pins 1 and 17 are 3.3 V. Double-check ground wires land on a real GND
> pin: a ground on the wrong pin made the LEDs and reed switch fail together during testing.

## Lock circuit (12 V side)

```
12 V adapter (+) ── DC jack ──> MOSFET VIN+ ──> MOSFET OUT+ ──> solenoid (+)
12 V adapter (-) ── DC jack ──> MOSFET VIN- ──> MOSFET OUT- ──> solenoid (-)

1N4007 flyback diode across the solenoid terminals: striped end (cathode) to solenoid (+)
MOSFET module signal GND ──> Pi GND (common ground; required for the trigger to switch)
```

- The 12 V side never touches a Pi GPIO pin. The only shared wire is ground.
- The diode must point the right way. Reversed, it shorts the 12 V supply whenever the MOSFET
  turns on.
- Module terminal labels vary by seller (DC+/DC-, PWM/TRIG). Match by position.

## Buzzer circuit

The buzzer is a 5 V active buzzer, rated 3.5-5.5 V. A GPIO pin only supplies 3.3 V, so it is
switched by a 2N3904 NPN transistor.

```
GPIO23 (pin 16) ── 1 kohm ──> 2N3904 base (middle leg)
2N3904 emitter (left leg)  ──> GND
2N3904 collector (right leg) ──> buzzer (-)
buzzer (+) ──> 5 V (pin 2 or 4)
Optional: 1N4007 across the buzzer, stripe to the 5 V side
```

2N3904 legs, flat face toward you, legs down: **E B C** (left to right).

## Safety rules for any code that drives these pins

1. **Lock pin defaults low.** GPIO17 is pulled low at boot, so the lock stays shut while the Pi
   starts. Do not move the trigger to GPIO 0-8: those are pulled high at boot and would pop the
   lock on every power-up.
2. **Unlock is a timed pulse of 5 s or less**, with a rest between pulses. Lock solenoids are
   short-duty parts and overheat if held on.
3. **Always release the pin on exit or error** (try/finally in Python, a shutdown hook in Java).
4. **Only one program may own the GPIO pins at a time.** Stop the test script before starting
   the lock controller, and decide whether Python or the Java controller owns the LEDs, buzzer
   and reed switch.
5. **Never put 5 V or 12 V on a GPIO pin.** They are 3.3 V only and unprotected.

## Testing the wiring

From the repository root on the Pi:

```bash
python3 scripts/pi_component_test.py
```

Type `a` for the full sequence (LEDs, buzzer, door sensor, 3 s unlock pulse), `c` for a webcam
frame, `q` to quit (always switches the solenoid off). `pinctrl get <gpio>` shows a pin's
current state from the shell.

## Photo

TODO: add a photo of the finished wiring to this folder.
