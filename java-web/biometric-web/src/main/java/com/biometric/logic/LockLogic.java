package com.biometric.logic;

import java.util.Vector;

public class LockLogic
{
	private Vector<Integer> lockAccessLevel = new Vector<>();
	private Vector<SecurityLock> locks = new Vector<>();
	private Vector<LockStatus> status = new Vector<>();
	private Vector<Integer> lockPins = new Vector<>();
	private int lockCount = 0;

	public void add(int pin, int level)
	{
		locks.add(new SecurityLock(pin));
		lockAccessLevel.add(level);
		status.add(LockStatus.CLOSED);
		lockPins.add(pin);
		lockCount++;
	}

	/** True if this access level opens at least one lock (used to decide GRANTED vs DENIED). */
	public boolean allowsAny(int level)
	{
		for(int i=0; i<lockCount; i++)
		{
			if(level >= lockAccessLevel.get(i) && status.get(i) != LockStatus.BROKEN)
			{
				return true;
			}
		}
		return false;
	}

	/** True if any lock's solenoid is energized right now (drives the green LED). */
	public boolean anyOpen()
	{
		for(int i=0; i<lockCount; i++)
		{
			if(locks.get(i).isOpen())
			{
				return true;
			}
		}
		return false;
	}

	public int getLockCount()
	{
		return lockCount;
	}

	public String getLockList()
	{
		if(lockCount == 0)
		{
			return "NONE";
		}
		String list = "";
		for(int i=0; i<lockCount; i++)
		{
			if(i > 0)
			{
				list += ",";
			}
			list += lockPins.get(i)+":"+lockAccessLevel.get(i);
		}
		return list;
	}
	
	public void updateDatabase()
	{
		if(GlobalFlags.lockStates == null)
		{
			return;
		}
		for(int i=0; i<lockCount; i++)
		{
			String state = "UNKNOWN";
			if(status.get(i) == LockStatus.OPEN)
			{
				state = "UNLOCKED";
			}
			else if(status.get(i) == LockStatus.CLOSED)
			{
				state = "LOCKED";
			}
			GlobalFlags.lockStates.saveLockState(lockPins.get(i), state);
		}
	}
	
	public void updateLocks(int level)
	{
		for(int i=0; i<lockCount; i++)
		{
			if(level<lockAccessLevel.get(i) && status.get(i)==LockStatus.OPEN)
			{
				locks.get(i).close();
				status.set(i, LockStatus.CLOSED);
			}
			else
			{
				if(status.get(i)==LockStatus.CLOSED && level>=lockAccessLevel.get(i))
				{
					locks.get(i).open();
					status.set(i, LockStatus.OPEN);
				}
			}
		}
		updateDatabase();
	}
	
	public void clock()
	{
		boolean changePending = false;
		for(int i=0; i<lockCount; i++)
		{
			if(locks.get(i).isBroken() && status.get(i)!=LockStatus.BROKEN)
			{
				changePending = true;
				status.set(i, LockStatus.BROKEN);
			}
			else if(status.get(i)==LockStatus.OPEN && !locks.get(i).isOpen())
			{
				// SecurityLock closed itself (10 s safety limit); keep our status in step
				changePending = true;
				status.set(i, LockStatus.CLOSED);
			}
		}
		if(changePending)
		{
			updateDatabase();
		}
	}
}