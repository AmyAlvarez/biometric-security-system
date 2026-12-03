import java.util.Arrays;
import java.util.Vector;
import java.util.Base64;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

public class CameraLogic
{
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

			// The pin pool is shared by every camera, so claim pins under the same lock the constructor uses.
			// Only the claim happens here; the hardware is moved below, after the shared lock is released.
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
				lockControls.updateLocks(userAccessLevel);   // bring the new lock in line with the current access level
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

//import jpype

//jpype.startJVM(classpath=["."])

//try:
//    logic = jpype.JClass("CameraLogic")
//    logic = CameraLogic()  # Create a Java KeyMaker object
//    encoded_key = str(logic.generateKey())

