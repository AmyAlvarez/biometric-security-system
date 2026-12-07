package com.biometric.logic;

// Vectors allow us to create a scalable ammount of cameras and associated database/logic controls
import java.util.Vector;

// Imports all of the necissary SQL interactive commands needed to update/access the database
import com.biometric.biometric_web.AccessLogService;
import com.biometric.biometric_web.LockStatusService;
import com.biometric.biometric_web.UserService;
import com.biometric.biometric_web.LogAccessPasswordService;

// A static memory location for all of the shared inter-file logic resources
public class GlobalFlags
{
	// Stores the interface/connection to each of the unique camera objects
	public static Vector<CameraLogic> interfaces = new Vector<>();
	// Stores the list of every pin on the Rasberry Pi that can still drive a lock (different cameras can't drive the same lock)
	public static Vector<Integer> availableInterfacePins = null;
	// Stores all of the sql database commands regarding the camera access logs
	public static AccessLogService accessLogs = null;
	// Stores all of the sql database commands regarding the states of each lock
	public static LockStatusService lockStates = null;
	// Stores all of the sql database commands regarding the stored database users
	public static UserService users = null;
	// Stores all of the sql database commands regarding the stored database users' passwords
	public static LogAccessPasswordService passwords = null;
}