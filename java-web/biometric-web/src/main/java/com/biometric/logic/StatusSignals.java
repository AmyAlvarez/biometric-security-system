package com.biometric.logic;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Red/green LEDs and buzzer at the lockbox (wiring: hardware/wiring/README.md).
 *
 *   GRANTED     green on while a lock is open, one short beep
 *   DENIED      red blinks 3 times, two short beeps
 *   LOCKED OUT  red flashes for the whole lockout, three long beeps when it starts
 *
 * A background ticker (every 50 ms) works out what each pin should be and only changes a pin
 * when its state changes, using the Pi's `pinctrl` command (same approach as SecurityLock).
 * All three pins are driven LOW on exit. On a computer without `pinctrl` it runs SIMULATED.
 *
 * Only one program may drive these pins: don't run the Python demo app at the same time.
 */
public final class StatusSignals
{
	public static final int RED = 27;     // physical pin 13
	public static final int GREEN = 22;   // physical pin 15
	public static final int BUZZER = 23;  // physical pin 16, through the 2N3904

	private static final StatusSignals INSTANCE = new StatusSignals();

	private final boolean simulated = "1".equals(System.getenv("LOCK_SIMULATE")) || !pinctrlInstalled();
	private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor(r -> {
		Thread t = new Thread(r, "status-signals");
		t.setDaemon(true);
		return t;
	});

	// desired state, set by CameraLogic
	private boolean greenWanted = false;
	private long lockoutUntil = 0;
	private long redBlinkUntil = 0;
	private final List<long[]> beeps = new ArrayList<>();   // {start, end} in ms

	// what the pins are set to now (null = unknown, forces the first write)
	private final Boolean[] current = new Boolean[3];

	public static StatusSignals get()
	{
		return INSTANCE;
	}

	private StatusSignals()
	{
		allOff();
		ticker.scheduleAtFixedRate(this::tick, 50, 50, TimeUnit.MILLISECONDS);
		Runtime.getRuntime().addShutdownHook(new Thread(this::allOff, "status-signals-off"));
		if (simulated)
		{
			System.out.println("[StatusSignals] SIMULATED: LEDs and buzzer are not driven");
		}
	}

	// ---------------------------------------------------------------- events

	public synchronized void granted()
	{
		long now = System.currentTimeMillis();
		beep(now, 120);
		System.out.println("[StatusSignals] granted");
	}

	public synchronized void denied()
	{
		long now = System.currentTimeMillis();
		redBlinkUntil = now + 900;
		beep(now, 100);
		beep(now + 200, 100);
		System.out.println("[StatusSignals] denied");
	}

	/** A lockout just started and lasts until the given time (ms). */
	public synchronized void lockoutStarted(long until)
	{
		long now = System.currentTimeMillis();
		lockoutUntil = until;
		for (int i = 0; i < 3; i++)
		{
			beep(now + i * 800L, 600);
		}
		System.out.println("[StatusSignals] lockout");
	}

	/** Attempt during a lockout: one short beep (red is already flashing). */
	public synchronized void stillLockedOut(long until)
	{
		lockoutUntil = until;
		beep(System.currentTimeMillis(), 100);
	}

	/** Called on every CLOCK: green follows whether any lock is physically open. */
	public synchronized void update(boolean anyLockOpen, long lockedOutUntil)
	{
		greenWanted = anyLockOpen;
		lockoutUntil = lockedOutUntil;
	}

	// ---------------------------------------------------------------- ticker

	private void beep(long start, long length)
	{
		beeps.add(new long[] {start, start + length});
	}

	private void tick()
	{
		boolean red, green, buzz = false;
		synchronized (this)
		{
			long now = System.currentTimeMillis();
			boolean lockedOut = now < lockoutUntil;
			if (lockedOut)
			{
				red = (now / 300) % 2 == 0;            // steady flash for the whole lockout
			}
			else if (now < redBlinkUntil)
			{
				red = (now / 150) % 2 == 0;            // three quick blinks
			}
			else
			{
				red = false;
			}
			green = greenWanted && !lockedOut;
			beeps.removeIf(b -> b[1] <= now);
			for (long[] b : beeps)
			{
				if (now >= b[0] && now < b[1])
				{
					buzz = true;
					break;
				}
			}
		}
		set(0, RED, red);
		set(1, GREEN, green);
		set(2, BUZZER, buzz);
	}

	private void set(int slot, int pin, boolean high)
	{
		if (current[slot] != null && current[slot] == high)
		{
			return;
		}
		try
		{
			write(pin, high);
			current[slot] = high;
		}
		catch (RuntimeException e)
		{
			System.err.println("[StatusSignals] GPIO " + pin + ": " + e.getMessage());
		}
	}

	private void allOff()
	{
		for (int pin : new int[] {RED, GREEN, BUZZER})
		{
			try
			{
				write(pin, false);
			}
			catch (RuntimeException ignored)
			{
				// best effort
			}
		}
		current[0] = current[1] = current[2] = false;
	}

	private void write(int pin, boolean high)
	{
		if (simulated)
		{
			return;
		}
		try
		{
			Process p = new ProcessBuilder("pinctrl", "set", String.valueOf(pin), "op", high ? "dh" : "dl")
				.redirectErrorStream(true).start();
			if (!p.waitFor(2, TimeUnit.SECONDS))
			{
				p.destroyForcibly();
				throw new IllegalStateException("pinctrl timed out");
			}
			if (p.exitValue() != 0)
			{
				throw new IllegalStateException("pinctrl failed: " + new String(p.getInputStream().readAllBytes()).strip());
			}
		}
		catch (IOException e)
		{
			throw new IllegalStateException("can't run pinctrl: " + e.getMessage(), e);
		}
		catch (InterruptedException e)
		{
			Thread.currentThread().interrupt();
			throw new IllegalStateException("interrupted", e);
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
