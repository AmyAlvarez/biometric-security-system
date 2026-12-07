package com.biometric.logic;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One solenoid lock on a Raspberry Pi GPIO pin (BCM number), driven through the MOSFET module.
 * Uses the Pi's built-in `pinctrl` command, so no extra libraries are needed.
 *
 * Wiring (hardware/wiring/README.md): GPIO 17 = physical pin 11 -> MOSFET signal. HIGH = coil on = unlocked.
 *
 * Safety:
 *  - Starts and stays LOCKED (pin LOW) unless open() is called; any error forces it LOW.
 *  - The solenoid is rated for intermittent use, so open() auto-closes after MAX_OPEN_MS even if
 *    close() never comes (Python crashed, connection lost). After an opening, the coil rests at least
 *    as long as it was on (minimum MIN_REST_MS) before it can open again.
 *  - Only pins in SAFE_PINS are allowed: GPIO 0-8 go HIGH at boot (would unlock on power-up),
 *    2/3 are I2C, 14/15 UART, 22/23/27 are the LEDs and buzzer, 24 is the reed switch.
 *  - All locks are forced LOW when the JVM exits (shutdown hook).
 *
 * Testing on a laptop: no `pinctrl` there, so the lock runs SIMULATED (prints what it would do).
 * Set LOCK_SIMULATE=1 to simulate on the Pi too.
 *
 * Only one program may drive GPIO 17. Don't run the Python demo app (lockbox-demo/app.py) or
 * scripts/pi_component_test.py at the same time.
 */
public class SecurityLock
{
	public static final long MAX_OPEN_MS = 10_000;
	public static final long MIN_REST_MS = 2_000;
	public static final Set<Integer> SAFE_PINS = Set.of(12, 13, 16, 17, 18, 19, 20, 21, 25, 26);

	private static final boolean SIMULATED =
			"1".equals(System.getenv("LOCK_SIMULATE")) || !pinctrlInstalled();

	// Expose the active GPIO mode so the dashboard can label simulated controller status.
	public static boolean simulated()
	{
		return SIMULATED;
	}

	private static final Pattern LEVEL = Pattern.compile("\\|\\s*(hi|lo)\\b");
	private static final List<SecurityLock> ALL = new CopyOnWriteArrayList<>();
	private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "security-lock-timer");
		t.setDaemon(true);
		return t;
	});

	static
	{
		if (SIMULATED)
		{
			System.out.println("[SecurityLock] SIMULATED: no pinctrl found (or LOCK_SIMULATE=1). Pins are not driven.");
		}
		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			for (SecurityLock l : ALL)
			{
				l.forceLow();
			}
		}, "security-lock-relock"));
	}

	private final int pin;
	private boolean open = false;
	private boolean broken = false;
	private String brokenReason = null;
	private long openedAt = 0;
	private long restUntil = 0;
	private ScheduledFuture<?> autoClose = null;
	private boolean simHigh = false;

	public SecurityLock(int pin)
	{
		if (!SAFE_PINS.contains(pin))
		{
			throw new IllegalArgumentException("GPIO " + pin + " is not safe for a lock. Use one of " + SAFE_PINS);
		}
		this.pin = pin;
		ALL.add(this);
		try
		{
			write(false);   // output, LOW = locked
			if (read())
			{
				markBroken("GPIO " + pin + " reads HIGH right after being set LOW");
			}
		}
		catch (RuntimeException e)
		{
			markBroken("Could not set up GPIO " + pin + ": " + e.getMessage());
		}
		System.out.println("[SecurityLock] GPIO " + pin + " ready, locked" + (broken ? " (BROKEN: " + brokenReason + ")" : ""));
	}

	/** Energize the solenoid (unlock). Auto-closes after MAX_OPEN_MS. Ignored if broken or resting. */
	public synchronized void open()
	{
		if (broken || open)
		{
			return;
		}
		long now = System.currentTimeMillis();
		if (now < restUntil)
		{
			System.out.println("[SecurityLock] GPIO " + pin + " resting for " + (restUntil - now) + " ms, not opening");
			return;
		}
		try
		{
			write(true);
			if (!read())
			{
				markBroken("GPIO " + pin + " did not go HIGH when opening");
				return;
			}
		}
		catch (RuntimeException e)
		{
			markBroken("Error opening GPIO " + pin + ": " + e.getMessage());
			return;
		}
		open = true;
		openedAt = now;
		autoClose = TIMER.schedule(this::close, MAX_OPEN_MS, TimeUnit.MILLISECONDS);
		System.out.println("[SecurityLock] GPIO " + pin + " OPEN (auto-close in " + MAX_OPEN_MS / 1000 + " s)");
	}

	/** De-energize the solenoid (lock). Always safe to call. */
	public synchronized void close()
	{
		if (autoClose != null)
		{
			autoClose.cancel(false);
			autoClose = null;
		}
		try
		{
			write(false);
		}
		catch (RuntimeException e)
		{
			markBroken("Error closing GPIO " + pin + ": " + e.getMessage());
		}
		if (open)
		{
			long now = System.currentTimeMillis();
			restUntil = now + Math.max(MIN_REST_MS, now - openedAt);
			open = false;
			System.out.println("[SecurityLock] GPIO " + pin + " CLOSED");
		}
	}

	/**
	 * True if the pin doesn't match what it should be (stuck, failed, or another program is driving it)
	 * or a GPIO command failed. A broken lock is held LOW and refuses to open until resetBroken().
	 */
	public synchronized boolean isBroken()
	{
		if (!broken)
		{
			try
			{
				if (read() != open)
				{
					markBroken("GPIO " + pin + " reads " + (open ? "LOW" : "HIGH") + " but should be " + (open ? "HIGH" : "LOW"));
				}
			}
			catch (RuntimeException e)
			{
				markBroken("Error reading GPIO " + pin + ": " + e.getMessage());
			}
		}
		return broken;
	}

	/** Whether the coil is currently on. Becomes false by itself after the auto-close. */
	public synchronized boolean isOpen()
	{
		return open;
	}

	public synchronized String getBrokenReason()
	{
		return brokenReason;
	}

	/** Put a broken lock back in service after someone has checked it. */
	public synchronized boolean resetBroken()
	{
		try
		{
			write(false);
			if (read())
			{
				return false;
			}
		}
		catch (RuntimeException e)
		{
			return false;
		}
		broken = false;
		brokenReason = null;
		open = false;
		return true;
	}

	public int getPin()
	{
		return pin;
	}

	// ---------------------------------------------------------------- internals

	private void markBroken(String reason)
	{
		if (autoClose != null)
		{
			autoClose.cancel(false);
			autoClose = null;
		}
		forceLow();
		open = false;
		if (!broken)
		{
			System.out.println("[SecurityLock] BROKEN: " + reason);
		}
		broken = true;
		brokenReason = reason;
	}

	private void forceLow()
	{
		try
		{
			write(false);
		}
		catch (RuntimeException ignored)
		{
			// nothing more software can do
		}
	}

	private void write(boolean high)
	{
		if (SIMULATED)
		{
			simHigh = high;
			return;
		}
		pinctrl("set", String.valueOf(pin), "op", high ? "dh" : "dl");
	}

	private boolean read()
	{
		if (SIMULATED)
		{
			return simHigh;
		}
		String out = pinctrl("get", String.valueOf(pin));
		Matcher m = LEVEL.matcher(out);
		if (!m.find())
		{
			throw new IllegalStateException("unexpected pinctrl output: " + out.strip());
		}
		return m.group(1).equals("hi");
	}

	private static String pinctrl(String... args)
	{
		String[] cmd = new String[args.length + 1];
		cmd[0] = "pinctrl";
		System.arraycopy(args, 0, cmd, 1, args.length);
		try
		{
			Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
			if (!p.waitFor(2, TimeUnit.SECONDS))
			{
				p.destroyForcibly();
				throw new IllegalStateException("pinctrl timed out");
			}
			String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (p.exitValue() != 0)
			{
				throw new IllegalStateException("pinctrl " + String.join(" ", args) + " failed: " + out.strip());
			}
			return out;
		}
		catch (IOException e)
		{
			throw new IllegalStateException("can't run pinctrl: " + e.getMessage(), e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException("interrupted running pinctrl", e);
		}
	}

	private static boolean pinctrlInstalled()
	{
		for (String dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator))
		{
			if (new File(dir, "pinctrl").canExecute())
			{
				return true;
			}
		}
		return false;
	}
}
