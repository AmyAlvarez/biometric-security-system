package com.biometric.logic;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Vector;
import java.util.Base64;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

public class CameraLogic
{
	private static final int TEST_USER = 1;
	private int userAccessLevel;
	private LockLogic lockControls;
	private int connectedInterface;
	private String cameraCode = null;

	public CameraLogic()
	{
		lockControls = new LockLogic();

		synchronized (GlobalFlags.class)
		{
			connectedInterface = GlobalFlags.interfaces.size();
			GlobalFlags.interfaces.add(this);
			if(GlobalFlags.availableInterfacePins == null)
			{
				Integer RaspberryPiPins[] = {1, 2, 3, 4};
				GlobalFlags.availableInterfacePins = new Vector<>(Arrays.asList(RaspberryPiPins));
			}
		}
	}
	
	public synchronized boolean addLock(int pin, int level, Object o)
	{
		if (o instanceof NewLockRequest)
		{
			boolean pinClaimed = false;

			synchronized (GlobalFlags.class)
			{
				for(int i=0; i<GlobalFlags.availableInterfacePins.size(); i++)
				{
					if(GlobalFlags.availableInterfacePins.get(i) == pin)
					{
						System.out.println(GlobalFlags.availableInterfacePins.toString());
						GlobalFlags.availableInterfacePins.remove(i);
						System.out.println(GlobalFlags.availableInterfacePins.toString());
						pinClaimed = true;
						break;
					}
				}
			}

			if(pinClaimed)
			{
				lockControls.add(pin, level);
				lockControls.updateLocks(userAccessLevel);
				String sLevel;
				if(userAccessLevel==0)
					sLevel = "0";
				if(userAccessLevel==1)
					sLevel = "1";
				AccessLogService.addLog(1, "0:00:0", sLevel);
				return true;
			}
		}
		return false;
	}
	
	public synchronized String updateLocks(int level, String key)
	{
		if (key.equals(cameraCode))
		{
			if(level != userAccessLevel)
			{
				userAccessLevel = level;
				lockControls.updateLocks(level);
				if(GlobalFlags.accessLogs != null)
				{
					GlobalFlags.accessLogs.addLog(TEST_USER, LocalDateTime.now().toString(), level > 0 ? "1" : "0");
				}
				return "Success";
			}
			return "Error already at this access level!";
		}
		return "Error invalid key!";
	}
	
	public synchronized String generateKey() throws Exception
	{
		if (cameraCode == null)
		{
			KeyGenerator generator = KeyGenerator.getInstance("AES");
			generator.init(256);

			SecretKey Code = generator.generateKey();
			cameraCode = Base64.getEncoder().encodeToString(Code.getEncoded());
			return cameraCode;
		}
		return "Error key already generated!";
    }
	
	public static void main(String[] args) 
	{
		CameraLogic testCamera = new CameraLogic();
		String s;
		try
		{
			s = testCamera.generateKey();
		}
		catch (Exception e)
		{
			s = "error";
		}
		System.out.println(s+testCamera.updateLocks(1, s));
		try
		{
			s = testCamera.generateKey();
		}
		catch (Exception e)
		{
			s = "error";
		}
		System.out.println(s+testCamera.updateLocks(1, s));
		
		NewLockRequest test = new NewLockRequest("","",1, 0, 0);
		System.out.println(test.Execute());
		NewLockRequest test2 = new NewLockRequest("","",1, 0, 0);
		System.out.println(test2.Execute());
	}
	
	public synchronized void clock()
	{
		lockControls.clock();
	}

	public synchronized int getLockCount()
	{
		return lockControls.getLockCount();
	}

	public synchronized String getLocks()
	{
		return lockControls.getLockList();
	}
	
	public void end()
	{

	}
}

