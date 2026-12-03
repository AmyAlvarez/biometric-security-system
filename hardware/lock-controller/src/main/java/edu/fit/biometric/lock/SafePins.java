package edu.fit.biometric.lock;

import java.util.Set;

/**
 * Which BCM GPIO numbers a lock may use. Enforced by LockLogic.newLock(), so a typo or a web form can
 * never put a solenoid on a dangerous pin.
 *
 * Coil (output) pins exclude:
 *  - GPIO 0-8: pulled HIGH at boot, so a solenoid there would unlock every time the Pi powers up
 *  - 2/3 (I2C), 7-11 (SPI0), 14/15 (UART), 0/1 (HAT EEPROM)
 *  - 22, 23, 27: the green LED, buzzer and red LED; 24: the reed switch
 */
public final class SafePins {
    public static final Set<Integer> COIL_PINS = Set.of(12, 13, 16, 17, 18, 19, 20, 21, 25, 26);

    /** Inputs are harmless at boot, so 4-6 are allowed for door sensors as well. */
    public static final Set<Integer> REED_PINS = Set.of(4, 5, 6, 12, 13, 16, 18, 19, 20, 21, 24, 25, 26);

    private SafePins() {}
}
