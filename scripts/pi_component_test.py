#!/usr/bin/env python3
"""
Biometric Lockbox - Raspberry Pi 4 component test (direct GPIO wiring)

Wiring (BCM numbers, physical pin in brackets) - matches the Pi-only wiring diagram:
  GPIO17 [11] -> MOSFET module TRIG        (module signal GND -> Pi GND [9])
  GPIO27 [13] -> 220 ohm -> red LED   -> GND
  GPIO22 [15] -> 220 ohm -> green LED -> GND
  GPIO23 [16] -> 1 kohm -> NPN base; buzzer + to 5V [2], buzzer - to collector, emitter to GND
  GPIO24 [18] -> reed switch -> GND        (internal pull-up: closed = magnet near = door closed)
If you wired different pins, change only the PIN_ constants below.

Run:   python3 pi_component_test.py
Commands: h help | r red | g green | b buzzer | d door | u unlock 3 s (u1-u5) | x relock
          c camera check | a all tests | q quit
"""
import glob
import os
import sys
import threading
import time

from gpiozero import LED, Buzzer, Button, OutputDevice

PIN_LOCK, PIN_RED, PIN_GREEN, PIN_BUZZER, PIN_REED = 17, 27, 22, 23, 24

UNLOCK_S_DEFAULT = 3.0
UNLOCK_S_MAX = 5.0      # lock solenoids are short-duty parts
COOLDOWN_S = 5.0        # rest time between pulses

lock = OutputDevice(PIN_LOCK, active_high=True, initial_value=False)
red = LED(PIN_RED)
green = LED(PIN_GREEN)
buzzer = Buzzer(PIN_BUZZER)
reed = Button(PIN_REED, pull_up=True, bounce_time=0.03)   # pressed = contact closed = door closed

_state = threading.Lock()
_timer = None
_started = 0.0
_last_end = None


def door_text():
    return "CLOSED (magnet detected)" if reed.is_pressed else "OPEN (no magnet)"


reed.when_pressed = lambda: print("\n[DOOR] Changed -> CLOSED (magnet detected)")
reed.when_released = lambda: print("\n[DOOR] Changed -> OPEN (no magnet)")


def relock(reason):
    global _timer, _last_end
    with _state:
        lock.off()                      # always de-energize first
        if _timer is None:
            return False
        _timer.cancel()
        _timer = None
        _last_end = time.monotonic()
        print(f"[LOCK] Relocked ({reason}, powered {(_last_end - _started) * 1000:.0f} ms)")
        return True


def unlock(seconds=UNLOCK_S_DEFAULT):
    global _timer, _started
    with _state:
        if _timer is not None:
            print("[LOCK] Already unlocking.")
            return False
        if _last_end is not None and time.monotonic() - _last_end < COOLDOWN_S:
            wait = COOLDOWN_S - (time.monotonic() - _last_end)
            print(f"[LOCK] Cooling down - try again in {wait:.0f} s.")
            return False
        seconds = min(seconds, UNLOCK_S_MAX)
        _started = time.monotonic()
        _timer = threading.Timer(seconds, relock, args=("timed",))
        _timer.daemon = True
        lock.on()
        _timer.start()
        print(f"[LOCK] Solenoid ON for {seconds * 1000:.0f} ms - the bolt should retract now.")
        return True


def test_led(led, name):
    print(f"[LED] {name} ON for 1 s")
    led.on(); time.sleep(1); led.off()


def test_buzzer():
    print("[BUZZER] Two short beeps")
    buzzer.beep(on_time=0.15, off_time=0.15, n=2, background=False)


def camera_check():
    devices = sorted(glob.glob("/dev/video*"))
    print(f"[CAMERA] Video devices: {', '.join(devices) if devices else 'none found'}")
    try:
        import cv2
    except ImportError:
        print("[CAMERA] OpenCV not installed (sudo apt install python3-opencv) - skipping frame grab.")
        return
    cap = cv2.VideoCapture(0)
    ok, frame = cap.read()
    cap.release()
    if ok:
        path = os.path.abspath("camera_test.jpg")
        cv2.imwrite(path, frame)
        print(f"[CAMERA] Captured {frame.shape[1]}x{frame.shape[0]} frame -> {path}")
    else:
        print("[CAMERA] Could not read a frame from camera 0 (is the webcam plugged in?).")


def run_all():
    print("\n=== Full component test ===")
    test_led(red, "Red"); time.sleep(0.3)
    test_led(green, "Green"); time.sleep(0.3)
    test_buzzer()
    print(f"\n[DOOR] Current state: {door_text()}")
    print("[DOOR] Open and close the door (or move the magnet) in the next 10 s...")
    time.sleep(10)
    print("\n[LOCK] Unlock pulse test (green LED on while powered)")
    if unlock(UNLOCK_S_DEFAULT):
        green.on()
        buzzer.beep(on_time=0.1, off_time=0, n=1, background=False)
        while _timer is not None:
            time.sleep(0.05)
        green.off()
        red.on(); time.sleep(0.5); red.off()
    print("\n=== Done. Check: both LEDs lit, buzzer sounded, door changes printed, bolt retracted. ===\n")


HELP = ("Commands: h help | r red | g green | b buzzer | d door | u unlock 3 s (u1-u5) | "
        "x relock | c camera | a all tests | q quit")


def main():
    print("Biometric Lockbox - Pi component test")
    print(f"[DOOR] {door_text()}")
    print(HELP)
    try:
        while True:
            try:
                cmd = input("> ").strip().lower()
            except EOFError:
                break
            if not cmd:
                continue
            c = cmd[0]
            if c in "h?":
                print(HELP)
            elif c == "r":
                test_led(red, "Red")
            elif c == "g":
                test_led(green, "Green")
            elif c == "b":
                test_buzzer()
            elif c == "d":
                print(f"[DOOR] {door_text()}")
            elif c == "u":
                secs = UNLOCK_S_DEFAULT
                if len(cmd) > 1:
                    if cmd[1:].isdigit() and 1 <= int(cmd[1:]) <= 5:
                        secs = float(cmd[1:])
                    else:
                        print("[LOCK] Use u1 to u5 - using 3 s.")
                unlock(secs)
            elif c == "x":
                if not relock("cancelled"):
                    print("[LOCK] Already locked.")
            elif c == "c":
                camera_check()
            elif c == "a":
                run_all()
            elif c == "q":
                break
            else:
                print(f"Unknown command '{cmd}'\n{HELP}")
    except KeyboardInterrupt:
        print()
    finally:
        relock("exit")                  # never leave the solenoid powered
        for dev in (lock, red, green, buzzer, reed):
            dev.close()
        print("GPIO released. Bye.")


if __name__ == "__main__":
    main()
