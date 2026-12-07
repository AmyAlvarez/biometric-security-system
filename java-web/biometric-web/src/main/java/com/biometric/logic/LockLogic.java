package com.biometric.logic;

import java.util.ArrayList;
import java.util.List;
// Vectors allows us to generate and control several locks at once
import java.util.Vector;

public class LockLogic
{
	// Localy stores the minimum access level required by each lock in order to open
	private Vector<Integer> lockAccessLevel = new Vector<>();

	// Stores each of the lock obects
	private Vector<SecurityLock> locks = new Vector<>();

	// Stores the current status of each of the locks
	private Vector<LockStatus> status = new Vector<>();

	// Stores which pin each of the locks is connected to
	private Vector<Integer> lockPins = new Vector<>();

	// Stores how many locks this system/camera controls
	private int lockCount = 0;

	// Adds on a new valid lock object (validation was handled m=by CameraLogic.java)
	public void add(int pin, int level)
	{
		// Creates and stores the new lock object
		locks.add(new SecurityLock(pin));

		// Stores its minimum security access level
		lockAccessLevel.add(level);

		// Initializes it to the closed state
		status.add(LockStatus.CLOSED);

		// Adds where the lock is connected
		lockPins.add(pin);

		// Incraments the number of active locks by 1
		lockCount++;
	}


	// Checks if this access level will open at least one lock 
	// This is used in CameraLogic.java to see if a new update will be GRANTED or DENIED
	public boolean allowsAny(int level)
	{
		// Itterates through all of the lock objects
		for(int i=0; i<lockCount; i++)
		{
			// Checks that the current lock would be accessed and that it is still in a working state
			if(level >= lockAccessLevel.get(i) && status.get(i) != LockStatus.BROKEN)
			{
				// At least one lock will be driven to the "OPEN" state
				return true;
			}
		}
		// No locks will be moved to the "OPEN" state
		// This means there are no assoicated locks, there are no locks reliant on this level, or all reliant locks are broken
		return false;
	}

	// True if any lock's solenoid is energized right now (used to drive the green LED). 
	public boolean anyOpen()
	{
		// Itterates through all of the locks
		for(int i=0; i<lockCount; i++)
		{
			// Checks if the lock is open
			if(locks.get(i).isOpen())
			{
				// Returns that at least one solenoid is open
				return true;
			}
		}

		// Returns that no solenoids are open
		return false;
	}

    // Close the lock when the required level changes and update its state in MySQL.
    public boolean changeRequiredLevel(int pin, int level) {
        int index = lockPins.indexOf(pin);
        if (index < 0) {
            return false;
        }
        if (lockAccessLevel.get(index) != level) {
            locks.get(index).close();
            if (status.get(index) != LockStatus.BROKEN) {
                status.set(index, LockStatus.CLOSED);
            }
            lockAccessLevel.set(index, level);
            updateDatabase();
        }
        return true;
    }

    public record Snapshot(int pin, int level, String state) {}

    // Resolve the dashboard state from the current lock output and any recorded fault.
    public List<Snapshot> snapshot() {
        List<Snapshot> result = new ArrayList<>(lockCount);
        for (int i = 0; i < lockCount; i++) {
            String state = status.get(i) == LockStatus.BROKEN
                    ? "BROKEN" : (locks.get(i).isOpen() ? "UNLOCKED" : "LOCKED");
            result.add(new Snapshot(lockPins.get(i), lockAccessLevel.get(i), state));
        }
        return result;
    }

	// Returns the current number of locks stored under this camera
	public int getLockCount()
	{
		return lockCount;
	}

	// Returns the list of all locks for Test.py to recreate the camera incase it fails
	public String getLockList()
	{
		// Checks that at least 1 or more locks exist
		if(lockCount == 0)
		{
			// No locks exist
			return "NONE";
		}

		// Initializes the output String to be empty
		String list = "";

		// Itterates through all of the locks and adds them to the lis 
		for(int i=0; i<lockCount; i++)
		{
			// Checks if the list needs a divider from the previous lock
			if(i > 0)
			{
				// Adds a divider (a comma) between the last lock and the next lock
				list += ",";
			}

			// Adds the current lock's info to the list
			list += lockPins.get(i)+":"+lockAccessLevel.get(i);
		}

		// Returns the full list of all pins
		return list;
	}
	
	// Updates the database to reflect the new status of each of the locks
	public void updateDatabase()
	{
		// Checks that we actually have a database connection
		if(GlobalFlags.lockStates == null)
		{
			// No database connection detected
			return;
		}

		// Itterates through each of the locks
		for(int i=0; i<lockCount; i++)
		{
			// Initializes the lock's state as "UNKNOWN"
			String state = "UNKNOWN";

			// Checks if th lock is open
			if(status.get(i) == LockStatus.OPEN)
			{
				// Lock is open so set the state as "UNLOCKED"
				state = "UNLOCKED";
			}
			else 
			{
				// Lock is not open so is it closed
				if(status.get(i) == LockStatus.CLOSED)
				{
					// Lock is closed so set the state as "LOCKED"
					state = "LOCKED";
				}
			}

			// Update the database with the status of the lock
			GlobalFlags.lockStates.saveLockState(lockPins.get(i), state);
		}
	}
	
	// Opens or closes each of the locks based on the new user access level
	public void updateLocks(int level)
	{
		// Itterates through each of the locks
		for(int i=0; i<lockCount; i++)
		{
			// Checks if the current lock is open and we need to close it 
			if(level<lockAccessLevel.get(i) && status.get(i)==LockStatus.OPEN)
			{
				// Closes the lock
				locks.get(i).close();
				
				// Stores the lock as now being closed
				status.set(i, LockStatus.CLOSED);
			}
			else
			{
				/// Checks if the current lock is closrd and we need to open it 
				if(status.get(i)==LockStatus.CLOSED && level>=lockAccessLevel.get(i))
				{
					// Opens the lock
					locks.get(i).open();

					// Stores the lock as now being open
					status.set(i, LockStatus.OPEN);
				}
			}
		}

		// Updates the database with the newly modified lock statuses
		updateDatabase();
	}
	
	// Currently just checks if any of the locks are broke or if they were closed early according to the sensor
	public void clock()
	{
		// Sets that we are initially assuming no new locks are broken
		boolean changePending = false;

		// Itterates through each of the locks
		for(int i=0; i<lockCount; i++)
		{
			// Checks if a new lock is broken
			if(locks.get(i).isBroken() && status.get(i)!=LockStatus.BROKEN)
			{
				// Flags that we need to update the database
				changePending = true;

				// Marks the lock as being broken
				status.set(i, LockStatus.BROKEN);
			}
			// Checks if the lock was closed by the user
			else if(status.get(i)==LockStatus.OPEN && !locks.get(i).isOpen())
			{
				// SecurityLock closed itself (10 s safety limit); keep our status in step
				// Lock was closed early by the user update the system
				changePending = true;

				// Store the lock as now bbeing closed
				status.set(i, LockStatus.CLOSED);
			}
		}

		// Check if the databas needs to be updated
		if(changePending)
		{
			// Update the database
			updateDatabase();
		}
	}
}