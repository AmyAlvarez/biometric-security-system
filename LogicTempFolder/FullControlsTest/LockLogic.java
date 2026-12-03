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

	public int getLockCount()
	{
		return lockCount;
	}

	// Every lock as pin:level, comma separated (e.g. "1:2,3:0"), or NONE if there are no locks.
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
		
	}
	
	public void updateLocks(int level)
	{
		for(int i=0; i<lockCount; i++)
		{
			if(lockAccessLevel.get(i)<level && status.get(i)==LockStatus.OPEN)
			{
				locks.get(i).close();
				status.set(i, LockStatus.CLOSED);
			}
			else
			{
				if(status.get(i)==LockStatus.CLOSED && lockAccessLevel.get(i)>=level)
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
		}
		if(changePending)
		{
			updateDatabase();
		}
	}
}