package com.biometric.logic;

/**
 * Use Case 4: lock the terminal out after repeated failed attempts.
 *
 * Counts consecutive denials at one camera (not per user: an unknown face has no user to count
 * against). A successful attempt resets the count. While locked out, every attempt is denied and
 * the locks stay closed until the lockout expires.
 *
 * Defaults match backend/app/config.py (5 attempts, 5 minutes). Override with the environment
 * variables LOCKOUT_MAX_FAILED and LOCKOUT_SECONDS (e.g. 3 and 60 for a demo).
 */
public class LockoutTracker
{
	private final int maxFailed;
	private final long lockoutMillis;
	private int failed = 0;
	private long lockedUntil = 0;

	public LockoutTracker(int maxFailed, long lockoutMillis)
	{
		this.maxFailed = Math.max(1, maxFailed);
		this.lockoutMillis = Math.max(1000, lockoutMillis);
	}

	public static LockoutTracker fromEnvironment()
	{
		return new LockoutTracker(envInt("LOCKOUT_MAX_FAILED", 5), envInt("LOCKOUT_SECONDS", 300) * 1000L);
	}

	public synchronized boolean isLockedOut(long now)
	{
		if(lockedUntil != 0 && now >= lockedUntil)
		{
			lockedUntil = 0;
			failed = 0;
			System.out.println("[Lockout] expired");
		}
		return now < lockedUntil;
	}

	public synchronized long secondsLeft(long now)
	{
		return Math.max(0, (lockedUntil - now + 999) / 1000);
	}

	/** Count a denial. Returns true if this one started a lockout. */
	public synchronized boolean recordFailure(long now)
	{
		failed++;
		if(failed >= maxFailed)
		{
			lockedUntil = now + lockoutMillis;
			System.out.println("[Lockout] " + failed + " failed attempts in a row, locked out for " + lockoutMillis / 1000 + " s");
			return true;
		}
		return false;
	}

	public synchronized void recordSuccess()
	{
		failed = 0;
	}

	public synchronized void clear()
	{
		failed = 0;
		lockedUntil = 0;
	}

	public synchronized long getLockedUntil()
	{
		return lockedUntil;
	}

	public synchronized int getFailures()
	{
		return failed;
	}

	public int getMaxFailed()
	{
		return maxFailed;
	}

	private static int envInt(String name, int fallback)
	{
		try
		{
			String v = System.getenv(name);
			return v == null || v.isBlank() ? fallback : Integer.parseInt(v.trim());
		}
		catch (NumberFormatException e)
		{
			return fallback;
		}
	}
}
