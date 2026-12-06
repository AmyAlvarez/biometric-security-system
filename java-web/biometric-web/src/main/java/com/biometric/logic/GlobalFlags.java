package com.biometric.logic;

import java.util.Vector;
import com.biometric.biometric_web.AccessLogService;
import com.biometric.biometric_web.LockStatusService;
import com.biometric.biometric_web.UserService;
import com.biometric.biometric_web.LogAccessPasswordService;

public class GlobalFlags
{
	public static Vector<CameraLogic> interfaces = new Vector<>();
	public static Vector<Integer> availableInterfacePins = null;
	public static AccessLogService accessLogs = null;
	public static LockStatusService lockStates = null;
	public static UserService users = null;
	public static LogAccessPasswordService passwords = null;
}